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
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * EMAS 云同步 Provider（C-06/C-08；实现 core.SyncProvider，教程 §5 收口项）。
 *
 * ── 端到端加密（C-06 红线）────────────────────────────────────────────
 *  上/下行都只搬运 **DEK 密文**，服务端（含阿里云）永不见明文：
 *   push: VaultData → JSON → Crypto.encryptGcm(DEK) → base64 → auth.putVault
 *   pull: auth.getVault → base64 → Crypto.decryptGcm(DEK) → VaultData
 *  DEK 取自 C-03 密钥信封（filesDir/vault.key 的 wKs 字段 → Keystore unwrap），
 *  与 [VaultFileStore] 同源同密钥 —— 云副本与本地文件用同一把 DEK，
 *  多设备 = 同一账号 + 各自 Keystore 各自解包（vault 密文跨设备可解的前提是
 *  「同一手机」；异设备 Keystore 不同、W-ks 不可跨机解，**换机恢复必须走
 *  助记词**（C-03 W-mn → DEK）后再 pull。此语义写进教程 §3.6 与设置页提示）。
 *
 * ── 冲突策略（C-08 D-25）─────────────────────────────────────────────
 *  「updatedAt 新者胜 + 提示」：
 *   - 手动上传：无条件把当前快照推上云（用户显式动作即裁决）。
 *   - 手动下载：云端旧 → 回 [SyncOutcome.Conflict]，UI 弹确认后才强覆盖本地。
 *   - 自动拉取（登录/开屏）：云端新才落盘，等/旧不动，全程静默。
 *
 * 失败一律走 [SyncOutcome.Error]（code 可读映射在 ui/screens/cloud）。
 */
class EmaasSyncProvider(
    context: Context,
    private val prefs: CloudPrefs,
    private val api: HttpAuthApi,
    private val repo: VaultFileStore,
    private val keyProvider: KeyProvider,
) : SyncProvider {

    private val app = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override val id: String get() = "emas"

    // ── core.SyncProvider ─────────────────────────────────────────────

    /** 把 snapshot 用现有 DEK 加密成 base64 密文上传（服务端只见密文）。 */
    override suspend fun push(snapshot: VaultData): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            requireEnabled()
            val token = prefs.tokenOnce()
            if (token.isEmpty()) throw HttpAuthApi.CloudApiException("NOT_LOGGED_IN", "尚未登录云账号")
            val ts = if (snapshot.updatedAt > 0) snapshot.updatedAt else System.currentTimeMillis()
            val payload = snapshot.copy(updatedAt = ts)
            val dek = obtainDek()
                ?: throw HttpAuthApi.CloudApiException("KEY_LOST", "本机无法解出保险库密钥（Keystore 异常）")
            try {
                val plain = json.encodeToString(VaultData.serializer(), payload).toByteArray(Charsets.UTF_8)
                val blob = Crypto.encryptGcm(dek, plain)
                api.putVault(token, Base64.getEncoder().encodeToString(blob), ts)
            } finally {
                dek.fill(0)
            }
            Unit
        }
    }

    /** 拉云端密文并用本机 DEK 解密返回 VaultData；云端无备份返回失败(NO_REMOTE_VAULT)。 */
    override suspend fun pull(): Result<VaultData> = withContext(Dispatchers.IO) {
        runCatching {
            requireEnabled()
            val token = prefs.tokenOnce()
            if (token.isEmpty()) throw HttpAuthApi.CloudApiException("NOT_LOGGED_IN", "尚未登录云账号")
            val remote = api.getVault(token)
                ?: throw HttpAuthApi.CloudApiException("NO_REMOTE_VAULT", "云端还没有备份")
            val dek = obtainDek()
                ?: throw HttpAuthApi.CloudApiException("KEY_LOST", "本机无法解出保险库密钥（Keystore 异常）")
            try {
                val cipher = Base64.getDecoder().decode(remote.v1Base64.trim())
                val plain = Crypto.decryptGcm(dek, cipher) // GCM tag 校验不过 = 非本 DEK 密文，抛 SecurityException
                json.decodeFromString(VaultData.serializer(), String(plain, Charsets.UTF_8))
            } finally {
                dek.fill(0)
            }
        }
    }

    // ── UI 编排（AppBridge.cloud 暴露具体类型，云屏用这组）────────────

    /** 手动上传当前本地库（显式动作即裁决，不比对）。 */
    suspend fun manualPush(): SyncOutcome {
        val local = runCatching { repo.load() }.getOrElse { return SyncOutcome.from(it) }
        return push(local).fold(
            onSuccess = {
                prefs.setLastPushAt(System.currentTimeMillis())
                SyncOutcome.Pushed
            },
            onFailure = { SyncOutcome.from(it) },
        )
    }

    /**
     * 手动下载。D-25：云端不新于本地 → [SyncOutcome.Conflict]（UI 提示后
     * force=true 再来一次即覆盖本地）。成功落盘走 [VaultFileStore.save]。
     */
    suspend fun manualPull(force: Boolean = false): SyncOutcome {
        val cloud = pull().getOrElse { return SyncOutcome.from(it) }
        val local = runCatching { repo.load() }.getOrElse { return SyncOutcome.from(it) }
        return when {
            cloud.updatedAt > local.updatedAt || force -> {
                repo.save(cloud)   // save 内部重新盖 updatedAt（data 层语义），账目数据以云端为准
                prefs.setLastPullAt(System.currentTimeMillis())
                SyncOutcome.Pulled
            }
            cloud.updatedAt == local.updatedAt -> SyncOutcome.UpToDate
            else -> SyncOutcome.Conflict(cloud.updatedAt, local.updatedAt)
        }
    }

    /**
     * 登录/开屏自动拉取（D-25「登录后可自动拉取」，[CloudPrefs.autoPull] 控制）：
     * 云端更新 → 落盘；本地更新或相等 → 什么都不做（新者胜，无需提示）。
     */
    suspend fun autoPullIfNewer(): SyncOutcome {
        if (!prefs.enabledOnce() || !prefs.autoPullOnce()) {
            return SyncOutcome.UpToDate
        }
        val cloud = pull().getOrElse { return SyncOutcome.from(it) }
        val local = runCatching { repo.load() }.getOrElse { return SyncOutcome.from(it) }
        return if (cloud.updatedAt > local.updatedAt) {
            repo.save(cloud)
            prefs.setLastPullAt(System.currentTimeMillis())
            SyncOutcome.Pulled
        } else {
            SyncOutcome.UpToDate
        }
    }

    /** 登录成功后的联动（教程 §3.6）：写会话 + 自动拉取。返回自动拉取结果供 UI 提示。 */
    suspend fun onLoggedIn(token: String, email: String): SyncOutcome {
        prefs.setSession(token, email)
        return autoPullIfNewer()
    }

    // ── 内部 ──────────────────────────────────────────────────────────

    private suspend fun requireEnabled() {
        if (!prefs.enabledOnce()) {
            throw HttpAuthApi.CloudApiException("CLOUD_DISABLED", "云同步开关未开启")
        }
    }

    /**
     * 从 C-03 信封解 DEK（只读，不碰 [VaultFileStore] 的 mutex/缓存 —— 与它并行
     * 安全：Keystore 操作在 AndroidKeystoreProvider 内部 synchronized；这里拿到
     * 的 DEK 副本用完即 fill(0)，不回写任何文件）。
     */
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
}

/** D-25 编排结果（UI 逐分支映射可读文案）。 */
sealed interface SyncOutcome {
    data object Pushed : SyncOutcome
    data object Pulled : SyncOutcome
    data object UpToDate : SyncOutcome
    /** 云端较旧：localUpdatedAt 新。UI 提示后可 force 重拉。 */
    data class Conflict(val cloudUpdatedAt: Long, val localUpdatedAt: Long) : SyncOutcome
    data class Error(val code: String, val msg: String) : SyncOutcome

    companion object {
        fun from(t: Throwable): Error = when (t) {
            is HttpAuthApi.CloudApiException -> Error(t.code, t.message)
            else -> Error("INTERNAL", t.message ?: t.javaClass.simpleName)
        }
    }
}
