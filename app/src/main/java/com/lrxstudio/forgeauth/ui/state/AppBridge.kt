package com.lrxstudio.forgeauth.ui.state

import android.app.Application
import android.content.Context
import android.content.Intent
import com.lrxstudio.forgeauth.core.BackupBridge
import com.lrxstudio.forgeauth.core.LockPolicy
import com.lrxstudio.forgeauth.core.NoopSyncProvider
import com.lrxstudio.forgeauth.core.SyncProvider
import com.lrxstudio.forgeauth.core.VaultRepository
import com.lrxstudio.forgeauth.data.PinLock
import com.lrxstudio.forgeauth.data.VaultDI
import com.lrxstudio.forgeauth.data.cloud.CloudDI
import com.lrxstudio.forgeauth.data.cloud.CloudGraph
import com.lrxstudio.forgeauth.integration.ClipboardGuardService
import com.lrxstudio.forgeauth.integration.Dlp
import com.lrxstudio.forgeauth.integration.GlobalLock
import com.lrxstudio.forgeauth.integration.ShortcutHandler

/**
 * UI → data/integration 的对接边界（S-08 对接 pass 已完成）。
 *
 * 装配契约（lead 裁决 ⑤）：
 *   ForgeApplication.onCreate 第一件事 VaultDI.init(this)，随后 AppBridge.attach(this)。
 *   未装配就取依赖 → 直接抛（VaultDI 的 IllegalStateException / lateinit），
 *   不 catch、不静默回退——与数据层「明确报错」原则一致。
 *
 * 保留的 UI 侧抽象仅两件：
 *   - SettingsStore 接口（消费面）→ 委托 DataSettingsBridge（裁决 ①）
 *   - CodeEngine 接缝 → 直接换 core.Otp（见 CodeEngine.kt）
 * 未发明任何新仓库接口名（全部用 core/Model.kt + core/Contracts.kt 契约）。
 */
object AppBridge {

    private lateinit var appContext: Context

    /** ForgeApplication.onCreate 调用（必须在 VaultDI.init 之后） */
    fun attach(app: Application) {
        appContext = app.applicationContext
    }

    val attached: Boolean get() = ::appContext.isInitialized

    val vault: VaultRepository get() = VaultDI.repo
    val lock: LockPolicy get() = VaultDI.lock

    /** PIN 管理面（setRealPin/setFakePin/hasAnyPin/clearAllPins——data 具体类） */
    val pin: PinLock get() = VaultDI.lock

    val backup: BackupBridge get() = VaultDI.gateway
    val sync: SyncProvider get() = NoopSyncProvider

    private val bridge: DataSettingsBridge by lazy { DataSettingsBridge(appContext) }
    val settings: SettingsStore get() = bridge

    // ── C-08 云服务访问器（forge-cloud 追加；不重构既有成员）────────────────
    /**
     * 云服务组合根：cloud.prefs / cloud.api / cloud.sync（EmaasSyncProvider）。
     * CloudDI.init 幂等且零 IO，可现取现 init；前提是 VaultDI 已 init
     * （装配顺序见 ForgeApplication 接线注释 / EmasInit.kt 类头）。
     */
    val cloud: CloudGraph get() = CloudDI.init(appContext)

    /** core.SyncProvider 视角（C-08：noop → emas；O-01 接口兑现）。 */
    val cloudSync: SyncProvider get() = cloud.sync
}

// ════════════════════════════ integration 挂钩 ════════════════════════════

/**
 * 与 integration（forge-data 落盘）的类型化挂钩。无 setClassName 反射——同模块直接调。
 */
object IntegrationHooks {

    /** 深链/捷径指令解析（ShortcutHandler.parse：forgeauth://scan|search|lock） */
    fun parseCommand(intent: Intent?): ShortcutHandler.Command =
        ShortcutHandler.parse(intent)

    /**
     * otpauth:// VIEW / SEND text/plain 深链提取；
     * 返回 null 表示非导入类 intent（由 parseCommand 走捷径分支）。
     */
    fun extractOtpauth(intent: Intent?): String? {
        if (intent?.action == Intent.ACTION_VIEW && intent.data?.scheme == "otpauth") {
            return intent.dataString
        }
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            if (text.contains("otpauth://")) {
                return text.substringAfterLast("otpauth://").let { "otpauth://$it" }
                    .lineSequence().firstOrNull()?.trim()
            }
        }
        return null
    }

    /** 复制码后起剪贴板自毁（lead 裁决 ③：extra 名已双向兼容） */
    fun clipboardGuard(ctx: Context, clearAfterSec: Int) {
        if (clearAfterSec <= 0) return
        ClipboardGuardService.schedule(ctx, clearAfterSec)
    }

    /** FLAG_SECURE（lead 裁决：Dlp.apply；回前台 onResumeSecure） */
    fun applyDlp(activity: android.app.Activity, enabled: Boolean) {
        Dlp.apply(activity, enabled)
    }

    fun onResumeSecure(activity: android.app.Activity, enabled: Boolean) {
        Dlp.onResumeSecure(activity, enabled)
    }

    /** 全局锁态（磁贴/Widget 同源；解锁内聚刷 Widget，lead 裁决 ②） */
    fun globalLock() = GlobalLock
}
