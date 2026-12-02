package com.lrxstudio.forgeauth.ui.state

import android.content.Context
import android.content.Intent
import com.lrxstudio.forgeauth.core.OtpAccount
import com.lrxstudio.forgeauth.core.PinMode
import com.lrxstudio.forgeauth.core.PinOutcome
import com.lrxstudio.forgeauth.core.VaultData
import com.lrxstudio.forgeauth.core.VaultGroup
import com.lrxstudio.forgeauth.core.LockPolicy
import com.lrxstudio.forgeauth.core.BackupBridge
import com.lrxstudio.forgeauth.core.SyncProvider
import com.lrxstudio.forgeauth.core.VaultRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * UI → data/integration 的对接边界（R-11：不发明仓库接口名，全部使用 core/Model.kt 契约）。
 *
 * 现状：forge-data 的 data/VaultDI.kt / integration/ShortcutHandler.kt / Dlp.kt 尚未落盘。
 * 按任务书「先以 TODO 边界写 UI」：本对象默认装配**内存 fake**（示例数据=原型 ACC/DECOY，
 * 非真实密钥），文件出现后把 provider 换成真实实现即可，页面零改动。
 *
 * TODO(S-08 对接清单)
 * - [ ] AppBridge.repo   ← data.VaultDI.vaultRepository()
 * - [ ] AppBridge.lock   ← data.VaultDI.lockPolicy()
 * - [ ] AppBridge.backup ← data.VaultDI.backupBridge()
 * - [ ] AppBridge.settings ← data.VaultDI.settings()
 * - [ ] IntegrationHooks.handleIntent ← integration.ShortcutHandler（深链/SEND/otpauth 导入）
 * - [ ] IntegrationHooks.clipboardGuard ← integration.ClipboardGuardService（前台服务定时清空）
 * - [ ] IntegrationHooks.applyDlp ← integration.Dlp（FLAG_SECURE 应用）
 */
object AppBridge {

    /** 装配注入点：data 层就绪后在 ForgeApplication 里替换 */
    var provider: BridgeProvider = FakeBridgeProvider
        set(value) {
            field = value
            _wired.value = value
        }

    private val _wired = MutableStateFlow<BridgeProvider>(FakeBridgeProvider)
    val wired: StateFlow<BridgeProvider> = _wired.asStateFlow()

    val vault: VaultRepository get() = provider.vault
    val lock: LockPolicy get() = provider.lock
    val backup: BackupBridge? get() = provider.backup
    val sync: SyncProvider? get() = provider.sync
    val settings: SettingsStore get() = provider.settings
}

/** 依赖提供面（唯一允许 UI 感知的构造入口） */
interface BridgeProvider {
    val vault: VaultRepository
    val lock: LockPolicy
    val backup: BackupBridge?
    val sync: SyncProvider?
    val settings: SettingsStore
}

// ════════════════════════════ 内存 fake（开发期） ════════════════════════════

/**
 * 原型同款示例数据（prototype-v1.html ACC/DECOY；secret 为 RFC 测试向量/随机串，
 * 全部「示例数据」，非真实密钥）。TODO(S-08 对接) 删除本 fake。
 */
object FakeBridgeProvider : BridgeProvider {
    override val vault: VaultRepository = DemoVaultRepo
    override val lock: LockPolicy = DemoLockPolicy
    override val backup: BackupBridge? = null
    override val sync: SyncProvider? = null
    override val settings: SettingsStore = InMemorySettingsStore()
}

object DemoVaultRepo : VaultRepository {
    private val mutex = Mutex()
    private val snapshot = MutableStateFlow(
        VaultData(
            schema = 1,
            accounts = listOf(
                OtpAccount("1", "GitHub", "github.com", "JBSWY3DPEHPK3PXP",
                    type = com.lrxstudio.forgeauth.core.OtpType.TOTP,
                    digits = 6, period = 30, icon = "🐙", groupId = "g_top", pinned = true, sortOrder = 0),
                OtpAccount("2", "企业邮箱", "mail.example-corp.cn", "KRSXG5BAMFWWK4QZ",
                    type = com.lrxstudio.forgeauth.core.OtpType.TOTP,
                    algorithm = com.lrxstudio.forgeauth.core.OtpAlgorithm.SHA256,
                    digits = 8, period = 30, icon = "📮", groupId = "g_work", sortOrder = 1),
                OtpAccount("3", "内网 VPN", "vpn.example-corp.cn", "NBQG2Z3AMZXHEY3A",
                    type = com.lrxstudio.forgeauth.core.OtpType.HOTP,
                    counter = 37, icon = "🛰", groupId = "g_work", requireUnlock = true, sortOrder = 2),
                OtpAccount("4", "示例银行", "online.example-bank.cn", "O4VQON5ZGKQON5ZG",
                    type = com.lrxstudio.forgeauth.core.OtpType.TOTP,
                    digits = 6, period = 30, icon = "🏦", groupId = "g_bank", requireUnlock = true, sortOrder = 3),
                OtpAccount("5", "Steam", "store.steampowered.com", "LBQHEYHGBJWZSFGB",
                    type = com.lrxstudio.forgeauth.core.OtpType.STEAM,
                    digits = 7, period = 30, icon = "🎮", groupId = "g_play", sortOrder = 4),
                // 伪装库可见（D-18）
                OtpAccount("91", "论坛邮箱", "forum.example-bbs.cn", "OR4XKZDQ",
                    type = com.lrxstudio.forgeauth.core.OtpType.TOTP, icon = "💬",
                    groupId = "g_top", decoyVisible = true, sortOrder = 5),
                OtpAccount("92", "游戏账号", "account.example-game.com", "KRSXG5BN",
                    type = com.lrxstudio.forgeauth.core.OtpType.TOTP, icon = "🕹",
                    groupId = "g_top", decoyVisible = true, sortOrder = 6),
                // 回收站样例（deletedAt 非空 → 30 天倒计时）
                OtpAccount("81", "老邮箱", "mail.example-old.cn", "JBSWY3DP",
                    deletedAt = System.currentTimeMillis() - 3L * 86400_000L, icon = "📧", sortOrder = 90),
                OtpAccount("82", "测试站", "test.example.dev", "JBSWY3DQ",
                    deletedAt = System.currentTimeMillis() - 18L * 86400_000L, icon = "🧪", sortOrder = 91),
                OtpAccount("83", "旧论坛", "bbs.example.net", "JBSWY3DR",
                    deletedAt = System.currentTimeMillis() - 27L * 86400_000L, icon = "🗨", sortOrder = 92),
            ),
            groups = listOf(
                VaultGroup("g_top", "置顶", 0),
                VaultGroup("g_work", "工作", 1),
                VaultGroup("g_bank", "银行", 2),
                VaultGroup("g_play", "娱乐", 3),
            ),
            updatedAt = System.currentTimeMillis(),
        ),
    )

    override suspend fun load(): VaultData = snapshot.value
    override suspend fun save(data: VaultData) = mutex.withLock {
        snapshot.value = data.copy(updatedAt = System.currentTimeMillis())
    }
    override fun observe(): Flow<VaultData> = snapshot.asStateFlow()
}

/**
 * 演示 LockPolicy（与原型锁屏行为一致）：真 PIN=1234 → VAULT；假 PIN=0000 → DECOY；
 * 失败 5 次冷却 30s 指数递增、10 次后仅提供重置（规则数值与 spec §5 对齐）。
 * TODO(S-08 对接)：换 data 层 PBKDF2 实现，本 fake 删除。
 */
object DemoLockPolicy : LockPolicy {
    var failCount = 0
    var cooldownUntil = 0L

    override fun verifyPin(pin: String): PinOutcome = when {
        cooldownRemainingMs() > 0 -> PinOutcome(PinMode.COOLDOWN, failCount, cooldownRemainingMs())
        pin == "1234" -> PinOutcome(PinMode.VAULT).also { failCount = 0; cooldownUntil = 0 }
        pin == "0000" -> PinOutcome(PinMode.DECOY).also { failCount = 0; cooldownUntil = 0 }
        else -> {
            failCount++
            if (failCount >= 10) PinOutcome(PinMode.FAIL, failCount)
            else if (failCount >= 5) {
                val secs = 30L * (1L shl (failCount - 5).coerceAtMost(4)) // 30→60→120…
                cooldownUntil = System.currentTimeMillis() + secs * 1000
                PinOutcome(PinMode.COOLDOWN, failCount, secs * 1000)
            } else PinOutcome(PinMode.FAIL, failCount)
        }
    }

    override fun recordFailure(): Int = ++failCount
    override fun cooldownRemainingMs(): Long =
        (cooldownUntil - System.currentTimeMillis()).coerceAtLeast(0)
    override fun isResetAllowed(): Boolean = failCount >= 10
    override fun recoverWithMnemonic(words: String): Boolean =
        words.trim().split(Regex("\\s+")).size == 12 // 演示校验；真实实现 BIP39（O-02）
}

// ════════════════════════════ integration 边界 ════════════════════════════

/**
 * 与 integration 成员（forge-data）的解耦挂钩：
 * 目标类未落盘前用 setClassName 显式调用，出现即接通，UI 不产生编译依赖。
 */
object IntegrationHooks {

    /**
     * otpauth:// VIEW、SEND text/plain、forgeauth:// 深链 → ShortcutHandler。
     * TODO(S-08 对接) integration.ShortcutHandler 就绪后改为直接类型调用。
     */
    fun handleIntent(ctx: Context, intent: Intent): Boolean {
        return runCatching {
            val cls = "com.lrxstudio.forgeauth.integration.ShortcutHandler"
            val target = Intent(ctx, Class.forName(cls))
                .setAction(intent.action)
                .putExtras(intent)
            ctx.startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false) // ShortcutHandler 未出现 → 由 UI 自行处理（见 NavHost deepLink）
    }

    /** 复制后剪贴板自毁服务（A-05 / spec §5：N 秒清空，30/60/120/关） */
    fun clipboardGuard(ctx: Context, clearAfterSec: Int) {
        if (clearAfterSec <= 0) return
        runCatching {
            ctx.startService(
                Intent().setClassName(
                    ctx.packageName,
                    "com.lrxstudio.forgeauth.integration.ClipboardGuardService",
                ).putExtra("clear_after_sec", clearAfterSec),
            )
        } // ClipboardGuardService 未落盘时静默；服务在 Manifest 已声明
    }

    /**
     * FLAG_SECURE 应用（Dlp.kt 归属 forge-data）。
     * TODO(S-08 对接)：integration/Dlp 就绪后委托 Dlp.apply(activity, enabled)。
     * 未就绪时由 MainActivity 直接按设置位应用，行为等价。
     */
    fun applyDlp(activity: android.app.Activity, enabled: Boolean) {
        if (enabled) activity.window.setFlags(
            android.view.WindowManager.LayoutParams.FLAG_SECURE,
            android.view.WindowManager.LayoutParams.FLAG_SECURE,
        ) else activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }
}
