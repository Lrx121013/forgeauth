package com.lrxstudio.forgeauth.data

import android.content.Context
import com.lrxstudio.forgeauth.core.Crypto
import com.lrxstudio.forgeauth.core.KeyProvider
import com.lrxstudio.forgeauth.core.Mnemonic
import com.lrxstudio.forgeauth.core.VaultData
import com.lrxstudio.forgeauth.core.VaultRepository
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 保险库文件仓库（A-01 + C-02 + C-03）。
 *
 * 文件布局（filesDir 下）：
 *  - vault.json  = 原始字节：iv(12)||ct||tag  —— 整份 VaultData JSON 用 **DEK** AES-GCM 加密
 *  - vault.key   = 明文 JSON 信封：{ v, wKs(base64), wMn?(base64) }
 *        wKs = AndroidKeystore 主密钥包裹 DEK（[KeyProvider.wrap]，日常在线解包）
 *        wMn = KEK(PBKDF2(助记词 entropy))  包裹 DEK（[Crypto.encryptGcm]，可选恢复副本；关助记词则删此字段）
 *
 * 行为要点：
 *  - 首次运行无文件 → [load] 返回空 VaultData（不落盘），首次 [save] 才生成 DEK + 信封 + vault.json。
 *  - 原子写：临时文件 → `Files.move(ATOMIC_MOVE, REPLACE_EXISTING)`。
 *  - [observe] 暴露内存 [StateFlow] 快照；UI 冷启动拿到的是最近一次 load/save 的结果。
 *  - 损坏（解密/tag 校验/JSON 解析失败）→ 抛 [VaultCorruptException]，UI 走恢复流程；
 *    不静默返回空库，避免把「读坏了」误当「空库」进而覆盖真数据。
 *  - Keystore 丢失（[KeyProvider.unwrap] 返回 null）→ 抛 [VaultKeyLostException]，
 *    UI 询问助记词恢复（仅当信封里有 wMn）。
 *  - DEK 明文只在内存驻留，缓存于 [dekCache]；[releaseKey] 可主动 fill(0) 擦除
 *    （锁屏时可选调用；开启助记词时短暂明文是既定代价，见 C-03）。
 *
 * 并发：单 Mutex 串行化文件与信封读写；StateFlow 保证订阅者看到一致快照。
 */
class VaultFileStore(
    context: Context,
    private val keyProvider: KeyProvider,
    private val json: Json = defaultJson,
) : VaultRepository {

    private val dir: File = context.applicationContext.filesDir
    private val vaultFile: File get() = File(dir, VAULT_NAME)
    private val keyFile: File get() = File(dir, KEY_NAME)

    private val mutex = Mutex()
    private val loaded = AtomicBoolean(false)

    @Volatile private var dekCache: ByteArray? = null
    private val _snapshot = MutableStateFlow(VaultData())
    val snapshot: StateFlow<VaultData> = _snapshot.asStateFlow()

    override fun observe(): StateFlow<VaultData> = _snapshot.asStateFlow()

    // ── VaultRepository ──────────────────────────────────────────────────

    override suspend fun load(): VaultData = mutex.withLock {
        if (!vaultFile.exists()) {
            loaded.set(true)
            return VaultData().also { _snapshot.value = it }   // 首次运行：空库，不落盘
        }
        val dek = obtainDekLocked()                            // 可能抛 VaultKeyLostException
        val blob = try {
            vaultFile.readBytes()
        } catch (e: IOException) {
            throw VaultCorruptException("vault.json 读取失败", e)
        }
        val data = try {
            val plain = Crypto.decryptGcm(dek, blob)
            json.decodeFromString(VaultData.serializer(), String(plain, Charsets.UTF_8))
        } catch (e: Exception) {
            throw VaultCorruptException("vault.json 解密/解析失败", e)
        }
        loaded.set(true)
        _snapshot.value = data
        data
    }

    override suspend fun save(data: VaultData): Unit = mutex.withLock {
        val dek = obtainDekLocked()
        val plain = json.encodeToString(VaultData.serializer(), data.copy(updatedAt = System.currentTimeMillis()))
            .toByteArray(Charsets.UTF_8)
        val blob = Crypto.encryptGcm(dek, plain)
        atomicWrite(vaultFile, blob)
        _snapshot.value = data
        Unit
    }

    // ── 助记词恢复 / 密钥管理（C-03）────────────────────────────────────

    /**
     * 用助记词恢复 DEK（PinLock.recoverWithMnemonic 委派到此）。
     * 流程：words → entropy → KEK → 解 wMn 得 DEK → 重包 wKs（新设备 Keystore）写回信封。
     * 成功返回 true 并让后续 [load] 直接可用；失败（无 wMn / 词错 / tag 不符）返回 false，不落盘。
     */
    suspend fun recoverWithMnemonic(words: String): Boolean = mutex.withLock {
        val envelope = readEnvelope() ?: return false
        val wMn = envelope.wMn ?: return false               // 未开启助记词
        val entropy = Mnemonic.wordsToEntropy(words) ?: return false
        val kek = Mnemonic.kek(entropy)
        val dek = runCatching { Crypto.decryptGcm(kek, wMn.decodeBase64()) }.getOrNull() ?: return false
        // 重包并写回 wKs（本机 Keystore 已换/丢失场景下，重建硬件副本）
        val wKs = keyProvider.wrap(dek).encodeBase64()
        writeEnvelope(envelope.copy(wKs = wKs))
        dekCache?.fill(0)
        dekCache = dek.copyOf()                              // 缓存新 DEK（用后由 releaseKey 擦）
        loaded.set(true)
        true
    }

    /**
     * 生成助记词并创建/刷新 wMn，返回 12 词供用户抄录。
     * 每次调用都用新熵重新封装 DEK 并覆盖 wMn（旧词随即失效）——
     * 因此「已开启」状态下再次调用是「轮换助记词」，UI 应再次展示新词。
     */
    suspend fun enableMnemonicRecovery(): String = mutex.withLock {
        val dek = obtainDekLocked()
        val entropy = Crypto.random(16)                     // 128bit → 12 词
        val words = Mnemonic.entropyToWords(entropy)
        val kek = Mnemonic.kek(entropy)
        val wMn = Crypto.encryptGcm(kek, dek).encodeBase64()
        val base = readEnvelope() ?: Envelope(v = 1, wKs = keyProvider.wrap(dek).encodeBase64())
        writeEnvelope(base.copy(wMn = wMn))
        entropy.fill(0); kek.fill(0)
        words
    }

    /** 关闭助记词：删除 wMn 字段（C-03「关闭即删」）。 */
    suspend fun disableMnemonicRecovery(): Unit = mutex.withLock {
        val env = readEnvelope() ?: return
        writeEnvelope(env.copy(wMn = null))
        Unit
    }

    /** 是否已有助记词恢复副本（UI 显示状态用）。 */
    suspend fun hasMnemonicRecovery(): Boolean = mutex.withLock { readEnvelope()?.wMn != null }

    /** 抹除全部数据（D-17 默认重置轨：二次确认后调）。删 vault + 信封，清缓存。 */
    suspend fun wipeAll(): Unit = mutex.withLock {
        runCatching { vaultFile.delete() }
        runCatching { keyFile.delete() }
        dekCache?.fill(0); dekCache = null
        loaded.set(false)
        _snapshot.value = VaultData()
        Unit
    }

    /** 主动擦除内存 DEK（可选，锁屏时调用降低驻留窗口）。下次 load/save 会再 unwrap。 */
    fun releaseKey() {
        dekCache?.fill(0)
        dekCache = null
    }

    // ── 内部 ────────────────────────────────────────────────────────────

    /**
     * 取得 DEK：命中缓存直接返回；否则从信封解 wKs。无信封 → 首存 → 生成新 DEK + 建信封。
     * wKs 解不开（Keystore 变更/丢失）→ 抛 [VaultKeyLostException]。
     * 需持有 [mutex]。
     */
    private fun obtainDekLocked(): ByteArray {
        dekCache?.let { return it }
        val env = readEnvelope()
        if (env == null) {
            // 无信封：只有当 vault.json 也不存在时才允许新建（首存）。
            // 若 vault.json 存在却丢了信封 → 无法解密 → 视为密钥丢失。
            check(!vaultFile.exists()) { "vault.json 存在但信封缺失" }
            val dek = Crypto.random(32)
            val wKs = keyProvider.wrap(dek).encodeBase64()
            writeEnvelope(Envelope(v = 1, wKs = wKs, wMn = null))
            dekCache = dek
            return dek
        }
        val dek = keyProvider.unwrap(env.wKs.decodeBase64())
            ?: throw VaultKeyLostException("Keystore 主密钥不可用，需助记词恢复")
        dekCache = dek
        return dek
    }

    private fun readEnvelope(): Envelope? =
        if (!keyFile.exists()) null else runCatching {
            json.decodeFromString(Envelope.serializer(), keyFile.readText(Charsets.UTF_8))
        }.getOrNull()

    private fun writeEnvelope(env: Envelope) {
        atomicWrite(keyFile, json.encodeToString(Envelope.serializer(), env).toByteArray(Charsets.UTF_8))
    }

    /** tmp 写入 + fsync + 原子 rename，避免断电/崩溃留下半截文件。 */
    private fun atomicWrite(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.outputStream().use { out ->
            out.write(bytes)
            out.flush()
            runCatching { out.fd.sync() }
        }
        java.nio.file.Files.move(
            tmp.toPath(), target.toPath(),
            java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
        )
    }

    private companion object {
        const val VAULT_NAME = "vault.json"
        const val KEY_NAME = "vault.key"
        val defaultJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }

    @Serializable
    internal data class Envelope(
        val v: Int,
        val wKs: String,        // base64(iv||ct||tag)
        val wMn: String? = null, // base64(iv||ct||tag) 或 null
    )
}

// ── 可识别异常（UI 据此分流：损坏 vs 密钥丢失）──────────────────────────
class VaultCorruptException(msg: String, cause: Throwable? = null) : Exception(msg, cause)
class VaultKeyLostException(msg: String, cause: Throwable? = null) : Exception(msg, cause)

private fun ByteArray.encodeBase64(): String = Base64.getEncoder().encodeToString(this)
private fun String.decodeBase64(): ByteArray = Base64.getDecoder().decode(this)
