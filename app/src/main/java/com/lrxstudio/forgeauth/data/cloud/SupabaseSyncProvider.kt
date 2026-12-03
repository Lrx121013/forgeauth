package com.lrxstudio.forgeauth.data.cloud

import android.content.Context
import com.lrxstudio.forgeauth.core.Crypto
import com.lrxstudio.forgeauth.core.KeyProvider
import com.lrxstudio.forgeauth.core.SyncProvider
import com.lrxstudio.forgeauth.core.VaultData
import com.lrxstudio.forgeauth.data.VaultFileStore
import java.io.File
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put

/**
 * Supabase 云同步 Provider（C-12；实现 core.SyncProvider，PostgREST 直连）。
 *
 * ── 端到端加密（延续 C-03/C-06 红线）────────────────────────────────
 *  **v1 = VaultFileStore 信封密文原文**（filesDir/vault.json 的字节：
 *  iv(12)||ct||tag，DEK AES-GCM 整包），Supabase 侧零明文、零 DEK：
 *   push: repo.save(snapshot) 强制盘内一致 → 读 vault.json 原文 → base64
 *         → POST /rest/v1/vaults?on_conflict=uid（Prefer merge-duplicated）
 *   pull: GET 行 v1 → base64 → Crypto.decryptGcm(DEK) → VaultData
 *  DEK 经 vault.key 信封 wKs → Keystore unwrap 取得（[VaultFileStore] 未暴露
 *  密文导出接口，按任务书直接读信封原文，零改 data 层）。
 *  跨设备：新设备先助记词恢复（恢复的是**同一把 DEK**，见 C-03 recoverWithMnemonic），
 *  再 pull 才能解开云端密文（教程 §6）。
 *
 * ── 行键 ────────────────────────────────────────────────────────────
 *  uid = auth.uid()（GoTrue user.id）。lead 原话「uid:"me"」与 RLS 策略
 *  (auth.uid()::text = uid) 不能共存（字面量 'me' 永远过不了 CHECK），
 *  按 RLS 字面意图取真实 uid —— 已列入汇报偏离清单①。
 *
 * ── 冲突策略（C-08 D-25 语义延续）───────────────────────────────────
 *   - 手动上传：显式动作即裁决，无条件推当前盘内密文。
 *   - 手动下载：云端旧 → [SyncOutcome.Conflict]，UI 弹确认后 force 覆盖。
 *   - 自动拉取：云端新才落盘，全程静默。
 *  401 → [GoTrueAuth.refresh] 一次 → 重试（access 1h 过期的临界兜底）。
 */
class SupabaseSyncProvider(
    context: Context,
    private val prefs: CloudPrefs,
    private val http: SupabaseHttp,
    private val auth: GoTrueAuth,
    private val repo: VaultFileStore,
    private val keyProvider: KeyProvider,
) : SyncProvider {

    private val app = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override val id: String get() = "supabase"

    // ── core.SyncProvider ─────────────────────────────────────────────

    /** 上传盘内信封密文原文（先 save 保证 snapshot↔vault.json 一致）。 */
    override suspend fun push(snapshot: VaultData): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            requireEnabled()
            val cfg = prefs.configOnce()
            val uid = prefs.uidOnce()
            if (uid.isEmpty()) throw authless()
            repo.save(snapshot)                                  // 原子写（mutex 内），盘=快照
            val stamped = repo.load()                            // save 内部重盖的 updatedAt 真值
            val cipher = File(app.filesDir, "vault.json").readBytes()  // ← 信封密文原文
            val body = buildJsonObject {
                put("uid", uid)
                put("v1", Base64.getEncoder().encodeToString(cipher))
                put("updated_at", stamped.updatedAt)
            }.toString()
            authed(cfg, "POST", "/rest/v1/vaults?on_conflict=uid", body,
                mapOf("Prefer" to "resolution=merge-duplicated, return=minimal"))
            Unit
        }
    }

    /** 拉本账号最新行并解密；无行 → failure(NO_REMOTE)。 */
    override suspend fun pull(): Result<VaultData> = withContext(Dispatchers.IO) {
        runCatching {
            requireEnabled()
            val cfg = prefs.configOnce()
            val rows = authedArray(cfg, "/rest/v1/vaults?select=v1,updated_at&order=updated_at.desc&limit=1")
            val row = rows.firstOrNull()?.jsonObject
                ?: throw SupabaseHttp.SupabaseException("NO_REMOTE", "云端还没有备份")
            val b64 = row["v1"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val dek = obtainDek()
                ?: throw SupabaseHttp.SupabaseException("KEY_LOST", "本机无法解出保险库密钥（Keystore 异常）")
            try {
                val plain = Crypto.decryptGcm(dek, Base64.getDecoder().decode(b64.trim()))
                json.decodeFromString(VaultData.serializer(), String(plain, Charsets.UTF_8))
            } catch (e: SecurityException) {
                // 非本 DEK 密文（异设备未走助记词）→ 可读引导，不算损坏
                throw SupabaseHttp.SupabaseException("DEK_MISMATCH", e.message ?: "云端密文非本机密钥加密")
            } finally {
                dek.fill(0)
            }
        }
    }

    // ── UI 编排（AppBridge.cloud.sync 具体类型）───────────────────────

    /** 手动上传当前本地库（显式动作即裁决，不比对）。 */
    suspend fun manualPush(): SyncOutcome {
        val local = runCatching { repo.load() }.getOrElse { return SyncOutcome.from(it) }
        return push(local).fold(
            onSuccess = { prefs.setLastPushAt(System.currentTimeMillis()); SyncOutcome.Pushed },
            onFailure = { SyncOutcome.from(it) },
        )
    }

    /** 手动下载：D-25 云端不新于本地 → Conflict（UI 确认后 force=true 再调）。 */
    suspend fun manualPull(force: Boolean = false): SyncOutcome {
        val cloud = pull().getOrElse { return SyncOutcome.from(it) }
        val local = runCatching { repo.load() }.getOrElse { return SyncOutcome.from(it) }
        return when {
            cloud.updatedAt > local.updatedAt || force -> {
                repo.save(cloud)
                prefs.setLastPullAt(System.currentTimeMillis())
                SyncOutcome.Pulled
            }
            cloud.updatedAt == local.updatedAt -> SyncOutcome.UpToDate
            else -> SyncOutcome.Conflict(cloud.updatedAt, local.updatedAt)
        }
    }

    /** 登录/开屏自动拉取（[CloudPrefs.autoPull] 控制）：新者胜、无提示。 */
    suspend fun autoPullIfNewer(): SyncOutcome {
        if (!prefs.enabledOnce() || !prefs.autoPullOnce()) return SyncOutcome.UpToDate
        val cloud = pull().getOrElse { return SyncOutcome.from(it) }
        val local = runCatching { repo.load() }.getOrElse { return SyncOutcome.from(it) }
        return if (cloud.updatedAt > local.updatedAt) {
            repo.save(cloud)
            prefs.setLastPullAt(System.currentTimeMillis())
            SyncOutcome.Pulled
        } else SyncOutcome.UpToDate
    }

    // ── 反馈（C-12：feedbacks 表，Dashboard 查看；不受云同步开关门控）──

    /**
     * 匿名可发（RLS: anon+authenticated insert）。客户端 60s 冷却 + 4KB 预检，
     * 与服务端策略双保险；登录态带 Bearer 方便 Dashboard 溯源（可选列由 RLS 决定可见性）。
     */
    suspend fun sendFeedback(category: String, content: String) {
        val cfg = prefs.configOnce()   // 就绪判定含 NOT_READY
        if (content.isBlank()) throw SupabaseHttp.SupabaseException("BAD_PARAMS", "反馈内容不能为空")
        if (content.length > FEEDBACK_MAX) throw SupabaseHttp.SupabaseException("CONTENT_TOO_LARGE", "反馈内容超过 4KB 上限")
        val last = prefs.lastFeedbackOnce()
        if (System.currentTimeMillis() - last < FEEDBACK_INTERVAL_MS) {
            throw SupabaseHttp.SupabaseException("FEEDBACK_TOO_FREQUENT", "发送过于频繁，请 60 秒后再试")
        }
        val s = prefs.sessionOnce()
        val body = buildJsonObject {
            put("category", category)
            put("content", content.trim())
        }.toString()
        http.request(cfg, "POST", "/rest/v1/feedbacks", body,
            bearer = s.access.ifEmpty { null },
            extraHeaders = mapOf("Prefer" to "return=minimal"))
        prefs.setLastFeedbackAt(System.currentTimeMillis())
    }

    /** 云屏「检测连通」：链路/ key/ 表三连验（401=KEY_BAD、404 PGRST205=TABLE_MISSING、200=OK）。 */
    suspend fun checkSchema() {
        val cfg = prefs.configOnce()
        http.request(cfg, "GET", "/rest/v1/vaults?select=updated_at&limit=1")
        Unit
    }

    // ── 内部 ──────────────────────────────────────────────────────────

    private suspend fun requireEnabled() {
        if (!prefs.enabledOnce()) {
            throw SupabaseHttp.SupabaseException("CLOUD_DISABLED", "云同步开关未开启")
        }
    }

    private fun authless() = SupabaseHttp.SupabaseException("UNAUTHORIZED", "尚未登录云账号")

    /** 带会话请求；401 → refresh 一次 → 重试（仅一次，防循环）。 */
    private suspend fun authed(
        cfg: SupabaseConfig, method: String, path: String, body: String?, headers: Map<String, String> = emptyMap(),
    ) {
        try {
            http.request(cfg, method, path, body, bearer = auth.ensureAccessToken(), extraHeaders = headers)
        } catch (e: SupabaseHttp.SupabaseException) {
            if (e.code != SupabaseHttp.UNAUTHORIZED || !auth.refresh()) throw e
            http.request(cfg, method, path, body, bearer = auth.ensureAccessToken(), extraHeaders = headers)
        }
    }

    private suspend fun authedArray(cfg: SupabaseConfig, path: String): JsonArray = try {
        http.requestArray(cfg, path, bearer = auth.ensureAccessToken())
    } catch (e: SupabaseHttp.SupabaseException) {
        if (e.code != SupabaseHttp.UNAUTHORIZED || !auth.refresh()) throw e
        http.requestArray(cfg, path, bearer = auth.ensureAccessToken())
    }

    /** 从 C-03 信封解 DEK（只读；与 VaultFileStore 的缓存互不干扰，用后 fill(0)）。 */
    private fun obtainDek(): ByteArray? {
        val env = File(app.filesDir, "vault.key")
        if (!env.exists()) return null
        val wKs = runCatching {
            Json.parseToJsonElement(env.readText(Charsets.UTF_8))
                .jsonObject["wKs"]?.jsonPrimitive?.contentOrNull
        }.getOrNull() ?: return null
        val blob = runCatching { Base64.getDecoder().decode(wKs) }.getOrNull() ?: return null
        return keyProvider.unwrap(blob)
    }

    companion object {
        const val FEEDBACK_MAX = 4096
        const val FEEDBACK_INTERVAL_MS = 60_000L
    }
}

/** D-25 编排结果（UI 逐分支映射可读文案；C-12 沿用）。 */
sealed interface SyncOutcome {
    data object Pushed : SyncOutcome
    data object Pulled : SyncOutcome
    data object UpToDate : SyncOutcome
    /** 云端较旧。UI 提示后可 force 重拉。 */
    data class Conflict(val cloudUpdatedAt: Long, val localUpdatedAt: Long) : SyncOutcome
    data class Error(val code: String, val msg: String) : SyncOutcome

    companion object {
        fun from(t: Throwable): Error = when (t) {
            is SupabaseHttp.SupabaseException -> Error(t.code, t.message)
            else -> Error("INTERNAL", t.message ?: t.javaClass.simpleName)
        }
    }
}
