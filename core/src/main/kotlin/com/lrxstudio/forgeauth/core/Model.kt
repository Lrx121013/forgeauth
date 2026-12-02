package com.lrxstudio.forgeauth.core

import kotlinx.serialization.Serializable

/**
 * ForgeAuth 领域模型契约（S-08 全体开发的公共接口，lead 所有）。
 * 修改前必须通报 lead（R-11）。
 */

enum class OtpType { TOTP, HOTP, STEAM, TEMPLATE }

enum class OtpAlgorithm { SHA1, SHA256, SHA512 }

/** type=TEMPLATE 的子种类与参数 */
@Serializable
data class TemplateConfig(
    val kind: TemplateKind,
    /** url 模式：占位 {code}/{otp}/{time}/{label} */
    val pattern: String = "{code}",
    /** md5 模式：参与摘要的模板串 */
    val md5Input: String = "{secret}{code}",
    val outLength: Int = 6,
)

enum class TemplateKind { URL, TEXT, MD5 }

@Serializable
data class OtpAccount(
    val id: String,
    val label: String,
    val issuer: String = "",
    /** Base32；STEAM 同样存 Base32 */
    val secret: String,
    val type: OtpType = OtpType.TOTP,
    val algorithm: OtpAlgorithm = OtpAlgorithm.SHA1,
    val digits: Int = 6,
    val period: Int = 30,
    /** HOTP 计数器 */
    val counter: Long = 0,
    val icon: String = "🔑",
    val color: String = "",
    val groupId: String = "",
    val pinned: Boolean = false,
    val sortOrder: Int = 0,
    /** 逐账目二次验证 */
    val requireUnlock: Boolean = false,
    /** 伪装库可见（仅伪装视图展示的账目） */
    val decoyVisible: Boolean = false,
    val template: TemplateConfig? = null,
    val copyCount: Int = 0,
    val lastUsedAt: Long = 0,
    val createdAt: Long = 0,
    /** 非空 → 回收站，30 天后清理 */
    val deletedAt: Long = 0,
)

@Serializable
data class VaultGroup(val id: String, val name: String, val order: Int = 0)

@Serializable
data class VaultData(
    /** 存储格式版本（C-02：JSON 单文件方案） */
    val schema: Int = 1,
    val accounts: List<OtpAccount> = emptyList(),
    val groups: List<VaultGroup> = emptyList(),
    val updatedAt: Long = 0,
)

/**
 * 存储仓库（data 层实现：加密 JSON 单文件，A-01+C-02）。
 */
interface VaultRepository {
    suspend fun load(): VaultData
    suspend fun save(data: VaultData)
    /** 订阅内存中的最新快照 */
    fun observe(): kotlinx.coroutines.flow.Flow<VaultData>
}

/**
 * 备份桥（文件导入/导出，SAF 由 data 层接线）。
 */
interface BackupBridge {
    suspend fun exportVault(password: CharArray?, plaintext: Boolean): ByteArray
    suspend fun importVault(bytes: ByteArray, password: CharArray?): VaultData
    /** 返回可被 otpauth:// 识别的批量 URI 文本 */
    suspend fun exportOtpauthUris(ids: List<String>?): String
    /** 嗅探来源格式：aegis / andotp / 2fas / freeotp / google-restore / forgeauth / uri-list */
    fun detectFormat(bytes: ByteArray): String
}

/**
 * 云端同步占位（O-01：v1 空实现；Supabase 走 v1.1 变更流程）。
 */
interface SyncProvider {
    val id: String get() = "noop"
    suspend fun push(snapshot: VaultData): Result<Unit> = Result.success(Unit)
    suspend fun pull(): Result<VaultData> = Result.failure(NotImplementedError())
}

/** 锁定/冷却策略接口（spec §5 规则，data 层实现） */
interface LockPolicy {
    fun verifyPin(pin: String): PinOutcome
    fun recordFailure(): Int
    fun cooldownRemainingMs(): Long
    fun isResetAllowed(): Boolean
    /** 助记词恢复（D-17 双轨） */
    fun recoverWithMnemonic(words: String): Boolean
}

enum class PinMode { VAULT, DECOY, COOLDOWN, FAIL, INVALID }

data class PinOutcome(val mode: PinMode, val failCount: Int = 0, val cooldownMs: Long = 0)
