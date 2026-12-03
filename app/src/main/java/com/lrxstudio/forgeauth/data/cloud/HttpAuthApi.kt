package com.lrxstudio.forgeauth.data.cloud

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putAll

/**
 * 云函数 auth 的 HTTP 客户端（C-06/C-08；契约见 cloudfunctions/auth/README.md）。
 *
 * 约束兑现（任务 3）：
 *  - **纯 HttpURLConnection，零新增网络依赖**（不引 okhttp，v1 依赖面不变）；
 *  - base URL 来自设置 [CloudPrefs.gatewayOnce]（教程 §3.5 的触发地址，整段 POST）；
 *  - 超时 connect 10s / read 20s；**IOException 重试 2 次**（600ms / 1800ms 退避），
 *    业务错误（HTTP 200 + ok:false）**不重试**（限频/口令错误重试只会雪上加霜）。
 *
 * 降级错误码（无云环境/未配置时用，UI 映射可读文案指向教程）：
 *  - [ERR_GATEWAY_BAD] 网关地址空/非 http(s) 开头 / 触发路径不存在（404）
 *  - [ERR_NETWORK]     DNS/连接/读取失败（含重试耗尽）
 *  - [ERR_RESPONSE_BAD] 返回体不是云函数 JSON 协议（HTML 报错页等）
 * 服务端码原样透传（EMAIL_TAKEN / CODE_TOO_FREQUENT / TOKEN_INVALID …）。
 */
class HttpAuthApi(private val prefs: CloudPrefs) {

    /** 统一异常：code = 服务端码或本端降级码；retryAfter 仅 CODE_TOO_FREQUENT 有值 */
    class CloudApiException(
        val code: String,
        override val message: String = code,
        cause: Throwable? = null,
        val retryAfter: Int = 0,
    ) : Exception(message, cause)

    data class AuthSession(val token: String, val uid: String)
    data class CloudVault(val v1Base64: String, val updatedAt: Long)

    private val json = Json { ignoreUnknownKeys = true }

    // ── 认证面 ────────────────────────────────────────────────────────
    /** 云屏「检测连通」按钮：走函数 ping 动作（不要求登录/SMTP 配置）。 */
    suspend fun checkGateway() { post("ping", buildJsonObject { }) }

    suspend fun sendCode(email: String, scene: String) {
        post("sendCode", buildJsonObject { put("email", email); put("scene", scene) })
    }

    suspend fun register(email: String, code: String, password: String): AuthSession {
        val obj = post("register", buildJsonObject {
            put("email", email); put("code", code); put("password", password)
        })
        return obj.session()
    }

    suspend fun loginCode(email: String, code: String): AuthSession {
        val obj = post("login", buildJsonObject { put("email", email); put("code", code) })
        return obj.session()
    }

    suspend fun loginPassword(email: String, password: String): AuthSession {
        val obj = post("login", buildJsonObject { put("email", email); put("password", password) })
        return obj.session()
    }

    // ── 账本面（v1 = base64 DEK 密文，服务端零明文，C-06）────────────
    suspend fun putVault(token: String, v1Base64: String, updatedAt: Long) {
        post("putVault", buildJsonObject {
            put("token", token); put("v1", v1Base64); put("updatedAt", updatedAt)
        })
    }

    /** 返回 null = 该账号云端还没有备份。 */
    suspend fun getVault(token: String): CloudVault? {
        val obj = post("getVault", buildJsonObject { put("token", token) })
        val v1 = obj["v1"]?.jsonPrimitive?.contentOrNull ?: return null
        return CloudVault(v1, obj["updatedAt"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L)
    }

    // ── 反馈面（C-09：替代 EMAS feedback SDK，免隐私权限）──────────────
    /**
     * 意见反馈 → 云函数经 DirectMail 发到管理邮箱（教程 §3.3/§3.4 MAIL_TO）。
     * token 传 null = 匿名（服务端按 IP 限频）；登录态按 token 限频。
     * content 服务端限 4KB（超限回 CONTENT_TOO_LARGE）。
     */
    suspend fun sendFeedback(category: String, content: String, contact: String, token: String?) {
        post("sendFeedback", buildJsonObject {
            put("category", category)
            put("content", content)
            if (contact.isNotBlank()) put("contact", contact)
            if (!token.isNullOrEmpty()) put("token", token)
        })
    }

    // ── 传输 ──────────────────────────────────────────────────────────
    private suspend fun post(action: String, payload: JsonObject): JsonObject =
        withContext(Dispatchers.IO) {
            val base = prefs.gatewayOnce()
            if (base.isBlank() || !(base.startsWith("https://") || base.startsWith("http://"))) {
                throw CloudApiException(ERR_GATEWAY_BAD, "网关地址未配置")
            }
            val body = buildJsonObject { putAll(payload); put("action", action) }.toString()
            var lastIo: IOException? = null
            for (attempt in 0..MAX_RETRIES) {
                if (attempt > 0) delay(BACKOFF_MS[attempt - 1])
                try {
                    return@withContext executeOnce(base, body)
                } catch (e: IOException) {
                    lastIo = e // 仅传输层异常进重试；协议/业务错误已在本方法内抛出
                }
            }
            throw CloudApiException(ERR_NETWORK, "网络不可达（已重试 ${MAX_RETRIES} 次）", lastIo)
        }

    private fun executeOnce(base: String, body: String): JsonObject {
        val conn = (URL(base).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ForgeAuth/1.0 (cloud-sync)")
            // 明确不跟随重定向：云网关 302 跳登录页会被当坏响应暴露出来，而不是吞成 HTML
            instanceFollowRedirects = false
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status == 404) {
                throw CloudApiException(ERR_GATEWAY_BAD, "HTTP 404（触发路径不存在，核对教程 §3.5）")
            }
            if (text.isBlank()) {
                throw CloudApiException(ERR_RESPONSE_BAD, "HTTP $status 空响应")
            }
            val obj = try {
                json.parseToJsonElement(text).jsonObject
            } catch (e: Exception) {
                throw CloudApiException(ERR_RESPONSE_BAD, "HTTP $status 非 JSON 响应（网关地址核对教程 §3.5）", e)
            }
            if (obj["ok"]?.jsonPrimitive?.booleanOrNull == true) return obj
            val code = obj["code"]?.jsonPrimitive?.contentOrNull ?: ERR_RESPONSE_BAD
            val msg = obj["msg"]?.jsonPrimitive?.contentOrNull ?: code
            val retry = obj["retryAfter"]?.jsonPrimitive?.intOrNull ?: 0
            throw CloudApiException(code, msg, retryAfter = retry)
        } finally {
            conn.disconnect()
        }
    }

    private fun JsonObject.session(): AuthSession = AuthSession(
        token = this["token"]?.jsonPrimitive?.contentOrNull
            ?: throw CloudApiException(ERR_RESPONSE_BAD, "响应缺少 token"),
        uid = this["uid"]?.jsonPrimitive?.contentOrNull ?: "",
    )

    companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 20_000
        const val MAX_RETRIES = 2
        private val BACKOFF_MS = longArrayOf(600L, 1800L)

        // 本端降级码（与服务端码同一命名空间，UI 统一映射）
        const val ERR_GATEWAY_BAD = "GATEWAY_BAD"
        const val ERR_NETWORK = "NETWORK"
        const val ERR_RESPONSE_BAD = "RESPONSE_BAD"
    }
}
