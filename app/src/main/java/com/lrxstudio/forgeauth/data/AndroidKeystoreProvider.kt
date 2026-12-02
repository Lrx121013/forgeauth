package com.lrxstudio.forgeauth.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.lrxstudio.forgeauth.core.KeyProvider
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AndroidKeyStore 侧主密钥（实现 core.[KeyProvider]，C-03 密钥信封的硬件层）。
 *
 * 主密钥：AES-256-GCM，**不可导出**（`nonExportable`），设备硬件绑定；
 * StrongBox 可用（API 28+ 且硬件具备）时优先落 StrongBox，否则回落普通 TEE/软件 Keystore。
 * 用途：仅包裹/解包 DEK（见 [wrap]/[unwrap]），不直接加密 vault.json。
 *
 * 支持按需重建：[deleteMasterKey] 抹掉后下次 [getOrCreateMasterKey] 生成新密钥。
 * 注意：主密钥丢失/重置后旧的 W-ks 无法解开 —— 若未开启助记词副本，vault 数据不可恢复
 * （此语义的警告文案由 ui 成员负责，spec C-03）。
 *
 * 线程安全：getOrCreate 用同步块串行；wrap/unwrap 每次新建 Cipher（Cipher 非线程安全）。
 *
 * ── 契约对接：签名严格来自 core/Contracts.kt 的 KeyProvider，勿改 ──
 */
class AndroidKeystoreProvider(
    private val alias: String = DEFAULT_ALIAS,
    private val preferStrongBox: Boolean = true,
) : KeyProvider {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    private val lock = Any()

    override fun getOrCreateMasterKey(): SecretKey = synchronized(lock) {
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        generateMasterKey()
    }

    override fun deleteMasterKey() = synchronized(lock) {
        runCatching { keyStore.deleteEntry(alias) }
        Unit
    }

    /** 用 Keystore 主密钥加密封包 DEK，返回 iv(12)||ct||tag。 */
    override fun wrap(plain: ByteArray): ByteArray = synchronized(lock) {
        val cipher = Cipher.getInstance(TRANSFORM)
        // AndroidKeyStore + setRandomizedEncryptionRequired(true)：加密时由平台生成随机 IV，
        // 我们不得自带 IV；cipher.iv 取回（12B）后前置到密文。GCM 默认 128bit tag。
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey(), SecureRandom())
        val iv = cipher.iv ?: ByteArray(12).also { SecureRandom().nextBytes(it) }
        val ct = cipher.doFinal(plain)
        iv + ct
    }

    /** 解包 DEK；密钥丢失/数据损坏返回 null（调用方据此判断需要助记词恢复）。 */
    override fun unwrap(blob: ByteArray): ByteArray? = synchronized(lock) {
        if (blob.size < MIN_BLOB) return null
        runCatching {
            val key = getOrCreateMasterKey()
            val iv = blob.copyOfRange(0, GCM_IV_LEN)
            val ct = blob.copyOfRange(GCM_IV_LEN, blob.size)
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ct)
        }.getOrNull()
    }

    // ── 内部 ────────────────────────────────────────────────────────────

    private fun generateMasterKey(): SecretKey {
        val spec = baseSpecBuilder().build()
        return generateWith(spec)
    }

    private fun baseSpecBuilder(): KeyGenParameterSpec.Builder {
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(false) // vault 主密钥与 PIN 解耦：PIN 是另一层（见 PinLock）
        return builder
    }

    /** 先试 StrongBox，硬件不支持时（ProviderException/KeyStoreException）回落到常规 Keystore。 */
    private fun generateWith(base: KeyGenParameterSpec): SecretKey {
        // StrongBox 需单独用 setIsStrongBoxBacked(true) 重建 spec
        if (preferStrongBox) {
            runCatching {
                return generateRaw(strongBoxSpec())
            }
            // 失败（无 StrongBox 硬件）→ 落到下方普通生成
        }
        return generateRaw(base)
    }

    private fun strongBoxSpec(): KeyGenParameterSpec =
        baseSpecBuilder().setIsStrongBoxBacked(true).build()

    private fun generateRaw(spec: KeyGenParameterSpec): SecretKey {
        val kpg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        kpg.init(spec)
        kpg.generateKey()
        return (keyStore.getKey(alias, null) as? SecretKey) ?: error("AndroidKeyStore 密钥生成后读取失败")
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_ALIAS = "forgeauth_master_key"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val GCM_IV_LEN = 12
        const val GCM_TAG_BITS = 128
        const val MIN_BLOB = GCM_IV_LEN + 16
    }
}
