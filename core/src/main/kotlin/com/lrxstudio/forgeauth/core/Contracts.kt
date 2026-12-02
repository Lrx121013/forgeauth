package com.lrxstudio.forgeauth.core

/**
 * ForgeAuth 公共契约 v1（lead 所有，2026-12-03 裁决 C-03）。
 * forge-core 必须**逐签名**提供这些 object/interface（Kotlin object 实现，
 * 名称即 API 名）；forge-data 与 UI 按此编译对接。改签名需经 lead。
 *
 * ── 密钥信封设计（C-03，裁决 forge-data 冲突）──────────────────
 * DEK(vault 数据密钥, 32B 随机) 永不离开设备，密文文件里存两份
 * 包裹副本：
 *   W-ks : AES-GCM(Keystore 主密钥, DEK)   —— 日常在线解包，硬件绑定
 *   W-mn : AES-GCM(KEK, DEK)               —— 可选助记词副本；
 *        KEK = PBKDF2-HMAC-SHA256(entropy, "forgeauth-mnemonic-v1", 600k, 32B)
 *   vault.json = AES-GCM(DEK, VaultData JSON)
 * 恢复路径：12 词 → entropy → KEK → 解 W-mn → DEK → 解密库 →
 * 在新设备用新 Keystore 重包 W-ks。未开启助记词时删 W-mn，
 * Keystore 丢失 = 数据不可恢复（此语义写进设置页警告文案）。
 * entropy 派生方式**不是** BIP32 seed 语义，仅本 App 自洽（O-02）。
 * ──────────────────────────────────────────────────────────
 */

/** Keystore 侧主密钥访问（Android 实现在 app/data/AndroidKeystoreProvider） */
interface KeyProvider {
    /** 返回不可导出的 AndroidKeyStore AES-256-GCM 密钥句柄 */
    fun getOrCreateMasterKey(): javax.crypto.SecretKey
    fun deleteMasterKey()
    /** 用 Keystore 密钥加/解密（仅本机可解，包裹 DEK 用） */
    fun wrap(plain: ByteArray): ByteArray    // iv(12)||ct||tag
    fun unwrap(blob: ByteArray): ByteArray?  // 密钥丢失/损坏返回 null
}

/** 软件密钥原语（纯 JCE，JVM 可测） */
object CryptoApi
/** forge-core 提供 object Crypto： */
// fun encryptGcm(key: ByteArray, plain: ByteArray): ByteArray   // iv(12)||ct||tag
// fun decryptGcm(key: ByteArray, blob: ByteArray): ByteArray
// fun pbkdf2(pw: CharArray, salt: ByteArray, iters: Int = 600_000, len: Int = 32): ByteArray
// fun sha256(b: ByteArray): ByteArray
// fun random(n: Int): ByteArray

/** forge-core 提供 object Otp： */
// fun currentCode(acc: OtpAccount, atMs: Long): String   // 按 type 分发 TOTP/HOTP/STEAM/TEMPLATE
// fun secondsLeft(acc: OtpAccount, atMs: Long): Int
// fun nextCounter(acc: OtpAccount): Long                 // HOTP 步进用

/** forge-core 提供 object Backup： */
// fun encode(vault: VaultData, pw: CharArray?, plaintext: Boolean): ByteArray
// fun decode(bytes: ByteArray, pw: CharArray?): VaultData     // 自有格式；他源解析用下面的 Parser
// fun detect(bytes: ByteArray): String                        // forgeauth|aegis|andotp|2fas|freeotp|google-restore|uri-list
// fun parseForeign(bytes: ByteArray, format: String, pw: CharArray?): VaultData
// fun toOtpauthUris(vault: VaultData, ids: List<String>?): String

/** forge-core 提供 object Mnemonic（标准 BIP39 英文词表 + SHA256 校验位）： */
// fun generate(): String                       // 12 词
// fun entropyToWords(entropy: ByteArray): String
// fun wordsToEntropy(words: String): ByteArray?  // 校验失败返回 null
// fun kek(entropy: ByteArray): ByteArray         // PBKDF2 → 32B KEK（C-03 盐与参数）
