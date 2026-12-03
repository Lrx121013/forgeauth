package com.lrxstudio.forgeauth.data.cloud

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 云服务偏好独立存储（C-12 Supabase 版，forge-cloud）。
 *
 * 沿用「一包一文件」先例（forge_settings / forge_pin / forge_lock），
 * 文件 `forge_cloud_prefs`，**不动** data/SettingsStore 既有键（R-11 边界）。
 *
 * 内容：云同步开关（C-12 默认关）、URL/anonKey 运行时覆盖（空=用
 * [SupabaseConfig] 内置默认）、GoTrue 会话（access/refresh token + 过期时刻
 * + uid + email）、自动拉取开关、上次推/拉时间、上次反馈时间（客户端 60s 冷却）。
 * 旧 EMAS 时代的 gatewayUrl/sessionToken 键随 C-11 移除（未发布过，无迁移负担）。
 *
 * ⚠ access/refresh token 明文存 app 私有 DataStore：refresh token 只能经
 * RLS 操作本账号自己的 vaults 行，泄漏面与已 root 场景下的本机密文一致，
 * 不新增本质风险（教程 §6）。
 */
class CloudPrefs(context: Context) {

    private val store: DataStore<Preferences> = context.applicationContext.forgeCloudDataStore

    internal object Keys {
        val CLOUD_ENABLED = booleanPreferencesKey("cloudEnabled")     // C-12 默认关
        val AUTO_PULL = booleanPreferencesKey("autoPullOnOpen")       // D-25 登录后可自动拉取
        val PROJECT_URL = stringPreferencesKey("projectUrl")          // ""=用内置默认
        val ANON_KEY = stringPreferencesKey("anonKey")                // ""=用内置默认
        val ACCESS_TOKEN = stringPreferencesKey("accessToken")
        val REFRESH_TOKEN = stringPreferencesKey("refreshToken")
        val ACCESS_EXP_AT = longPreferencesKey("accessExpAt")         // 墙钟 ms（含 60s 安全窗）
        val UID = stringPreferencesKey("uid")                         // auth.uid()（RLS 绑行键）
        val EMAIL = stringPreferencesKey("email")                     // 展示/预填
        val LAST_PUSH_AT = longPreferencesKey("lastPushAt")
        val LAST_PULL_AT = longPreferencesKey("lastPullAt")
        val LAST_FEEDBACK_AT = longPreferencesKey("lastFeedbackAt")   // 客户端 60s 冷却
    }

    private val safePrefs: Flow<Preferences> = store.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    // ── 响应式读（UI 用）──────────────────────────────────────────────
    val cloudEnabled: Flow<Boolean> = safePrefs.map { it[Keys.CLOUD_ENABLED] ?: false }
    val autoPull: Flow<Boolean> = safePrefs.map { it[Keys.AUTO_PULL] ?: true }
    val projectUrl: Flow<String> = safePrefs.map { it[Keys.PROJECT_URL] ?: "" }
    val anonKey: Flow<String> = safePrefs.map { it[Keys.ANON_KEY] ?: "" }
    val email: Flow<String> = safePrefs.map { it[Keys.EMAIL] ?: "" }
    val loggedIn: Flow<Boolean> = safePrefs.map { !it[Keys.ACCESS_TOKEN].isNullOrEmpty() }
    val lastPushAt: Flow<Long> = safePrefs.map { it[Keys.LAST_PUSH_AT] ?: 0L }
    val lastPullAt: Flow<Long> = safePrefs.map { it[Keys.LAST_PULL_AT] ?: 0L }

    // ── 一次性读（Provider/Auth 路径用）──────────────────────────────
    suspend fun enabledOnce(): Boolean = safePrefs.first().let { it[Keys.CLOUD_ENABLED] ?: false }
    suspend fun autoPullOnce(): Boolean = safePrefs.first().let { it[Keys.AUTO_PULL] ?: true }
    suspend fun uidOnce(): String = safePrefs.first().let { it[Keys.UID] ?: "" }

    /** 生效配置：运行时覆盖优先，空回落内置默认（[SupabaseConfig]）。 */
    suspend fun configOnce(): SupabaseConfig = safePrefs.first().let { p ->
        SupabaseConfig(
            url = (p[Keys.PROJECT_URL]?.takeIf { it.isNotBlank() }) ?: SupabaseConfig.DEFAULT_URL,
            anonKey = (p[Keys.ANON_KEY]?.takeIf { it.isNotBlank() }) ?: SupabaseConfig.DEFAULT_ANON_KEY,
        )
    }

    suspend fun sessionOnce(): Session = safePrefs.first().let { p ->
        Session(
            access = p[Keys.ACCESS_TOKEN] ?: "",
            refresh = p[Keys.REFRESH_TOKEN] ?: "",
            expAt = p[Keys.ACCESS_EXP_AT] ?: 0L,
            uid = p[Keys.UID] ?: "",
            email = p[Keys.EMAIL] ?: "",
        )
    }

    suspend fun lastFeedbackOnce(): Long = safePrefs.first().let { it[Keys.LAST_FEEDBACK_AT] ?: 0L }

    // ── 写 ────────────────────────────────────────────────────────────
    suspend fun setCloudEnabled(v: Boolean) = store.edit { it[Keys.CLOUD_ENABLED] = v }
    suspend fun setAutoPull(v: Boolean) = store.edit { it[Keys.AUTO_PULL] = v }
    suspend fun setProjectUrl(v: String) = store.edit { it[Keys.PROJECT_URL] = v.trim() }
    suspend fun setAnonKey(v: String) = store.edit { it[Keys.ANON_KEY] = v.trim() }

    /** GoTrue 会话写回（verify/refresh 通用；email/uid 允许空串=不更新）。 */
    suspend fun saveSession(access: String, refresh: String, expAt: Long, uid: String, emailAddr: String) =
        store.edit {
            it[Keys.ACCESS_TOKEN] = access
            it[Keys.REFRESH_TOKEN] = refresh
            it[Keys.ACCESS_EXP_AT] = expAt
            if (uid.isNotEmpty()) it[Keys.UID] = uid
            if (emailAddr.isNotEmpty()) it[Keys.EMAIL] = emailAddr
        }

    suspend fun setLastPushAt(ms: Long) = store.edit { it[Keys.LAST_PUSH_AT] = ms }
    suspend fun setLastPullAt(ms: Long) = store.edit { it[Keys.LAST_PULL_AT] = ms }
    suspend fun setLastFeedbackAt(ms: Long) = store.edit { it[Keys.LAST_FEEDBACK_AT] = ms }

    /** 退出登录：清会话键（access/refresh/exp/uid），保留 email 与 URL/key 覆盖方便重登。 */
    suspend fun logout() = store.edit {
        it[Keys.ACCESS_TOKEN] = ""
        it[Keys.REFRESH_TOKEN] = ""
        it[Keys.ACCESS_EXP_AT] = 0L
        it[Keys.UID] = ""
    }

    /** 会话快照（仅存储层内部与 auth 使用）。 */
    data class Session(
        val access: String, val refresh: String,
        val expAt: Long, val uid: String, val email: String,
    ) {
        val loggedIn: Boolean get() = access.isNotEmpty()
    }

    companion object {
        /** DataStore 文件名（进程内唯一；forge-data 各成员分文件先例） */
        internal const val NAME = "forge_cloud_prefs"
    }
}

private val Context.forgeCloudDataStore: DataStore<Preferences> by preferencesDataStore(name = CloudPrefs.NAME)
