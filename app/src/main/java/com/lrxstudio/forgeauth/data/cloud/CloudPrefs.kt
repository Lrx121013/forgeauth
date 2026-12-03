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
 * 云服务偏好独立存储（C-08，forge-cloud）。
 *
 * 走 forge-data 的「一包一文件」先例（forge_settings / forge_pin / forge_lock），
 * 新建 `forge_cloud_prefs`，**不动** data/SettingsStore 既有键（R-11 边界）。
 *
 * 内容：云同步开关（默认关，C-07 修订文案口径）、网关地址、会话 token、
 * 登录邮箱、反馈开关（D-27 默认关）、登录后可自动拉取开关、上次推/拉时间。
 *
 * ⚠ token 为会话凭据，明文存 DataStore（app 私有目录）——与 pin 哈希同级别
 * 的本机信任边界；泄漏面 = 已 root + 拔库，此时 vault 密文同样在库里，不新增
 * 本质风险（真数据密钥在 Keystore，服务端 token 只能读写自己那份密文）。
 */
class CloudPrefs(context: Context) {

    private val store: DataStore<Preferences> = context.applicationContext.forgeCloudDataStore

    internal object Keys {
        val CLOUD_ENABLED = booleanPreferencesKey("cloudEnabled")       // C-07 默认关
        val GATEWAY_URL = stringPreferencesKey("gatewayUrl")            // 教程 §3.5 触发地址
        val TOKEN = stringPreferencesKey("sessionToken")                // 云函数会话 token
        val EMAIL = stringPreferencesKey("email")                       // 仅展示/预填用
        val FEEDBACK_ENABLED = booleanPreferencesKey("feedbackEnabled") // D-27 默认关
        val AUTO_PULL = booleanPreferencesKey("autoPullOnOpen")         // D-25 登录后可自动拉取
        val LAST_PUSH_AT = longPreferencesKey("lastPushAt")
        val LAST_PULL_AT = longPreferencesKey("lastPullAt")
    }

    private val safePrefs: Flow<Preferences> = store.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    // ── 响应式读（UI 用）──────────────────────────────────────────────
    val cloudEnabled: Flow<Boolean> = safePrefs.map { it[Keys.CLOUD_ENABLED] ?: false }
    val gatewayUrl: Flow<String> = safePrefs.map { it[Keys.GATEWAY_URL] ?: "" }
    val email: Flow<String> = safePrefs.map { it[Keys.EMAIL] ?: "" }
    val loggedIn: Flow<Boolean> = safePrefs.map { !it[Keys.TOKEN].isNullOrEmpty() }
    val feedbackEnabled: Flow<Boolean> = safePrefs.map { it[Keys.FEEDBACK_ENABLED] ?: false }
    val autoPull: Flow<Boolean> = safePrefs.map { it[Keys.AUTO_PULL] ?: true }
    val lastPushAt: Flow<Long> = safePrefs.map { it[Keys.LAST_PUSH_AT] ?: 0L }
    val lastPullAt: Flow<Long> = safePrefs.map { it[Keys.LAST_PULL_AT] ?: 0L }

    // ── 一次性读（Provider/同步路径用）───────────────────────────────
    suspend fun enabledOnce(): Boolean = safePrefs.first().let { it[Keys.CLOUD_ENABLED] ?: false }
    suspend fun tokenOnce(): String = safePrefs.first().let { it[Keys.TOKEN] ?: "" }
    suspend fun gatewayOnce(): String = safePrefs.first().let { it[Keys.GATEWAY_URL] ?: "" }
    suspend fun autoPullOnce(): Boolean = safePrefs.first().let { it[Keys.AUTO_PULL] ?: true }

    // ── 写 ────────────────────────────────────────────────────────────
    suspend fun setCloudEnabled(v: Boolean) = store.edit { it[Keys.CLOUD_ENABLED] = v }
    suspend fun setGatewayUrl(v: String) = store.edit { it[Keys.GATEWAY_URL] = v.trim() }
    suspend fun setFeedbackEnabled(v: Boolean) = store.edit { it[Keys.FEEDBACK_ENABLED] = v }
    suspend fun setAutoPull(v: Boolean) = store.edit { it[Keys.AUTO_PULL] = v }
    suspend fun setSession(token: String, emailAddr: String) = store.edit {
        it[Keys.TOKEN] = token
        it[Keys.EMAIL] = emailAddr
    }
    suspend fun setLastPushAt(ms: Long) = store.edit { it[Keys.LAST_PUSH_AT] = ms }
    suspend fun setLastPullAt(ms: Long) = store.edit { it[Keys.LAST_PULL_AT] = ms }

    /** 退出登录：只清 token，保留邮箱与网关地址方便重登（账本云端副本不删）。 */
    suspend fun logout() = store.edit { it[Keys.TOKEN] = "" }

    companion object {
        /** DataStore 文件名（进程内唯一；forge-data 各成员分文件先例） */
        internal const val NAME = "forge_cloud_prefs"
    }
}

private val Context.forgeCloudDataStore: DataStore<Preferences> by preferencesDataStore(name = CloudPrefs.NAME)
