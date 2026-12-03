package com.lrxstudio.forgeauth.data.cloud

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Supabase Auth（GoTrue）REST 客户端 —— 邮箱 OTP 统一注册/登录（C-12）。
 *
 * 端点契约（用户裁决「注册/登录统一 OTP」，教程 §2；不引 supabase-kt，
 * 传输统一走 [SupabaseHttp]，错误码见其 KDoc）：
 *  - POST /auth/v1/otp   {"email", "create_user":true} → 200（邮件送达，60s 限频由 GoTrue 裁决）
 *  - POST /auth/v1/verify {"type":"email","email","token"} → {access_token, refresh_token,
 *    expires_in, user{id,email}} —— 新邮箱自动注册（create_user），老邮箱即登录，**无密码流**
 *  - POST /auth/v1/token?grant_type=refresh_token {"refresh_token"} → 同上（access 约 1h 过期
 *    前自动续；refresh 轮换取代存储，会话失效≈7 天后需重新收码）
 *  - POST /auth/v1/logout（Bearer）→ 204，随后清本地会话
 *
 * 会话落 [CloudPrefs]（app 私有 DataStore，教程 §6 泄漏面说明）。
 */
class GoTrueAuth(private val prefs: CloudPrefs, private val http: SupabaseHttp) {

    /** 验证成功产物 */
    data class AuthOk(val email: String, val uid: String)

    /** 发送登录/注册验证码邮件（同邮箱 60s 限频=GoTrue 原生 RATE_LIMIT）。 */
    suspend fun sendOtp(email: String) {
        val cfg = prefs.configOnce()
        val body = buildJsonObject {
            put("email", email.trim().lowercase())
            put("create_user", true)   // 未注册邮箱自动建号（OTP 统一流的前提）
        }.toString()
        http.requestObject(cfg, "POST", "/auth/v1/otp", jsonBody = body, authFlow = true)
    }

    /** 校验 6 位码 → 存会话 → 返回展示用 email/uid。 */
    suspend fun verifyOtp(email: String, token: String): AuthOk {
        val cfg = prefs.configOnce()
        val body = buildJsonObject {
            put("type", "email")
            put("email", email.trim().lowercase())
            put("token", token.trim())
        }.toString()
        val obj = http.requestObject(cfg, "POST", "/auth/v1/verify", jsonBody = body, authFlow = true)
        return applySession(cfg, obj, fallbackEmail = email.trim().lowercase())
    }

    /**
     * access token 剩余寿命不足（含 60s 安全窗）时刷新；成功返回新 access。
     * 无会话/刷新失败 → 清会话并抛 UNAUTHORIZED（UI 引导重新收码）。
     */
    suspend fun ensureAccessToken(): String {
        val s = prefs.sessionOnce()
        if (s.access.isEmpty() && s.refresh.isEmpty()) {
            throw SupabaseHttp.SupabaseException(SupabaseHttp.UNAUTHORIZED, "尚未登录云账号")
        }
        if (s.access.isNotEmpty() && System.currentTimeMillis() < s.expAt) return s.access
        if (!refresh()) throw SupabaseHttp.SupabaseException(SupabaseHttp.UNAUTHORIZED, "会话已过期，请重新验证邮箱")
        return prefs.sessionOnce().access
    }

    /** 主动刷新（401 重试路径也走这里）。成功=true；失败=清会话返回 false。 */
    suspend fun refresh(): Boolean {
        val s = prefs.sessionOnce()
        if (s.refresh.isEmpty()) return false
        val cfg = prefs.configOnce()
        val body = buildJsonObject { put("refresh_token", s.refresh) }.toString()
        return runCatching {
            val obj = http.requestObject(
                cfg, "POST", "/auth/v1/token?grant_type=refresh_token",
                jsonBody = body, authFlow = true,
            )
            applySession(cfg, obj, fallbackEmail = s.email)
            true
        }.getOrDefault(false).also { if (!it) prefs.logout() }
    }

    /** 退出登录：远端 revoke（尽力而为）+ 本地清会话（保留 email/覆盖配置）。 */
    suspend fun logout() {
        val cfg = prefs.configOnce()
        val s = prefs.sessionOnce()
        if (cfg.isReady && s.access.isNotEmpty()) {
            runCatching {
                http.request(cfg, "POST", "/auth/v1/logout", bearer = s.access)
            }
        }
        prefs.logout()
    }

    // ── 内部 ──────────────────────────────────────────────────────────

    private suspend fun applySession(cfg: SupabaseConfig, obj: JsonObject, fallbackEmail: String): AuthOk {
        val access = obj["access_token"]?.jsonPrimitive?.contentOrNull
            ?: throw SupabaseHttp.SupabaseException(SupabaseHttp.RESPONSE_BAD, "会话响应缺 access_token")
        val refreshT = obj["refresh_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
        val user = obj["user"]?.jsonObject
        val uid = user?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty()
        val email = user?.get("email")?.jsonPrimitive?.contentOrNull ?: fallbackEmail
        prefs.saveSession(
            access = access,
            refresh = refreshT,
            // 60s 安全窗：提前刷新，规避临界过期
            expAt = System.currentTimeMillis() + (expiresIn - 60).coerceAtLeast(60) * 1000,
            uid = uid,
            emailAddr = email,
        )
        return AuthOk(email = email, uid = uid)
    }
}
