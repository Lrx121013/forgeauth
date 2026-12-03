package com.lrxstudio.forgeauth.data.cloud

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Supabase REST 传输层（C-12；GoTrue + PostgREST 共用）。
 *
 * 约束兑现（沿袭任务 3 口径）：**纯 HttpURLConnection，零新增网络依赖**；
 * base URL/anon key 每次调用从 [CloudPrefs.configOnce] 现取（运行时覆盖即时生效）；
 * 超时 connect 10s / read 20s；**IOException 重试 2 次**（600/1800ms 退避），
 * 4xx 业务错误不重试。
 *
 * 错误分类码（实测形状写死，2026-12-03 forge-cloud 对项目 qlvulemjogplsipihuxz）：
 *  - 401 + "Invalid API key"  → [KEY_BAD]（anon key 无效 → UI 惰性禁用指向教程 §4）
 *  - 404 + "PGRST205"/schema cache → [TABLE_MISSING]（表未建 → 教程 §3，链路本身已通）
 *  - 401 → [UNAUTHORIZED]（会话失效，调用侧触发 refresh 一次重试）
 *  - 403 → [FORBIDDEN]（RLS 拒绝：策略被改过）
 *  - 404 → [URL_BAD]；429/GoTrue rate_limit → [RATE_LIMIT]；
 *    GoTrue otp_expired/token_has_expired → [OTP_EXPIRED]；email_not_confirmed → [EMAIL_UNCONFIRMED]；
 *    其余 GoTrue 4xx → [OTP_INVALID]；非 JSON 响应 → [RESPONSE_BAD]；
 *    重试耗尽 → [NETWORK]；未配置 → [NOT_READY]。
 */
class SupabaseHttp {

    class SupabaseException(
        val code: String,
        override val message: String = code,
        cause: Throwable? = null,
        val httpStatus: Int = 0,
        val retryAfterSec: Int = 0,
    ) : Exception(message, cause)

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * @param authFlow true = GoTrue 认证路径（/otp、/verify、/token）：
     *                 未知 4xx 归 [OTP_INVALID]；false = PostgREST：归 [BAD_REQUEST]。
     */
    suspend fun request(
        cfg: SupabaseConfig,
        method: String,
        path: String,
        jsonBody: String? = null,
        bearer: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
        authFlow: Boolean = false,
    ): Pair<Int, String> {
        if (!cfg.isReady) throw SupabaseException(NOT_READY, "Supabase 未配置")
        var lastIo: IOException? = null
        for (attempt in 0..MAX_RETRIES) {
            if (attempt > 0) delay(BACKOFF_MS[attempt - 1])
            try {
                val (status, body) = executeOnce(cfg, method, path, jsonBody, bearer, extraHeaders)
                if (status in 200..299) return status to body
                throw classify(status, body, authFlow)
            } catch (e: IOException) {
                lastIo = e // 仅传输层异常进重试；业务错误在上方抛出，不重试
            }
        }
        throw SupabaseException(NETWORK, "网络不可达（已重试 $MAX_RETRIES 次）", lastIo)
    }

    /** 2xx 且期望 JSON object（GoTrue 会话/错误探测用）；非 JSON 抛 [RESPONSE_BAD]。 */
    suspend fun requestObject(
        cfg: SupabaseConfig, method: String, path: String,
        jsonBody: String? = null, bearer: String? = null,
        extraHeaders: Map<String, String> = emptyMap(), authFlow: Boolean = false,
    ): JsonObject {
        val (_, body) = request(cfg, method, path, jsonBody, bearer, extraHeaders, authFlow)
        if (body.isBlank()) return JsonObject(emptyMap())
        return runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrElse { throw SupabaseException(RESPONSE_BAD, "非 JSON 响应") }
    }

    /** 2xx JSON 数组（PostgREST select 结果）。空数组=无行。 */
    suspend fun requestArray(
        cfg: SupabaseConfig, path: String, bearer: String? = null,
    ): JsonArray {
        val (_, body) = request(cfg, "GET", path, bearer = bearer)
        if (body.isBlank()) return JsonArray(emptyList())
        return runCatching { json.parseToJsonElement(body).jsonArray }
            .getOrElse { throw SupabaseException(RESPONSE_BAD, "非 JSON 数组响应") }
    }

    // ── 内部 ──────────────────────────────────────────────────────────

    private fun executeOnce(
        cfg: SupabaseConfig, method: String, path: String,
        body: String?, bearer: String?, extra: Map<String, String>,
    ): Pair<Int, String> {
        val conn = (URL(cfg.endpoint() + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("apikey", cfg.anonKey)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ForgeAuth/1.0 (cloud-sync)")
            bearer?.let { setRequestProperty("Authorization", "Bearer $it") }
            extra.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            // 不跟随重定向：代理网关 302 会被暴露为坏响应而不是吞成 HTML
            instanceFollowRedirects = false
        }
        try {
            if (body != null) conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return status to text
        } finally {
            conn.disconnect()
        }
    }

    /** 状态+形状 → 稳定码（实测特征：health 200 / 401 Invalid API key / 404 PGRST205）。 */
    private fun classify(status: Int, body: String, authFlow: Boolean): SupabaseException {
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        val msg = obj?.let {
            (it["message"] ?: it["msg"] ?: it["error_description"] ?: it["error"])
                ?.jsonPrimitive?.contentOrNull
        }.orEmpty().ifBlank { body.take(160) }
        val errCode = obj?.get("error_code")?.jsonPrimitive?.contentOrNull.orEmpty() // GoTrue
        val pgrst = obj?.get("code")?.jsonPrimitive?.contentOrNull.orEmpty()          // PostgREST

        val retry = obj?.get("retry_after")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0

        return when {
            status == 401 && (msg.contains("Invalid API key", true) || msg.contains("Invalid API_KEY")) ->
                SupabaseException(KEY_BAD, "anon key 无效（教程 §4）", httpStatus = status)
            status == 401 -> SupabaseException(UNAUTHORIZED, msg.ifBlank { "会话失效" }, httpStatus = status)
            status == 403 -> SupabaseException(FORBIDDEN, msg.ifBlank { "RLS 拒绝" }, httpStatus = status)
            status == 404 && (pgrst == "PGRST205" || body.contains("schema cache")) ->
                SupabaseException(TABLE_MISSING, "云表未创建（教程 §3 SQL）", httpStatus = status)
            status == 404 -> SupabaseException(URL_BAD, msg.ifBlank { "URL/路径不存在" }, httpStatus = status)
            status == 429 || errCode.contains("rate_limit") ->
                SupabaseException(RATE_LIMIT, msg.ifBlank { "发送过于频繁" }, httpStatus = status, retryAfterSec = retry)
            errCode.contains("otp_expired") || errCode.contains("token_has_expired") ->
                SupabaseException(OTP_EXPIRED, msg.ifBlank { "验证码已过期" }, httpStatus = status)
            errCode.contains("email_not_confirmed") ->
                SupabaseException(EMAIL_UNCONFIRMED, msg.ifBlank { "邮箱未确认" }, httpStatus = status)
            status in 400..499 && authFlow ->
                SupabaseException(OTP_INVALID, msg.ifBlank { "验证码错误" }, httpStatus = status)
            status in 400..499 -> SupabaseException(BAD_REQUEST, msg, httpStatus = status)
            else -> SupabaseException(RESPONSE_BAD, msg.ifBlank { "HTTP $status" }, httpStatus = status)
        }
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 20_000
        const val MAX_RETRIES = 2
        private val BACKOFF_MS = longArrayOf(600L, 1800L)

        // 稳定错误码（UI 映射可读文案；勿改名）
        const val NOT_READY = "NOT_READY"
        const val KEY_BAD = "KEY_BAD"
        const val NETWORK = "NETWORK"
        const val RESPONSE_BAD = "RESPONSE_BAD"
        const val URL_BAD = "URL_BAD"
        const val TABLE_MISSING = "TABLE_MISSING"
        const val UNAUTHORIZED = "UNAUTHORIZED"
        const val FORBIDDEN = "FORBIDDEN"
        const val RATE_LIMIT = "RATE_LIMIT"
        const val OTP_EXPIRED = "OTP_EXPIRED"
        const val OTP_INVALID = "OTP_INVALID"
        const val EMAIL_UNCONFIRMED = "EMAIL_UNCONFIRMED"
        const val BAD_REQUEST = "BAD_REQUEST"
    }
}
