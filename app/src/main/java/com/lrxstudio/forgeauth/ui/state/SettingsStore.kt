package com.lrxstudio.forgeauth.ui.state

import com.lrxstudio.forgeauth.data.SettingsStore as DataSettingsStore
import com.lrxstudio.forgeauth.ui.theme.ForgeAppearance
import com.lrxstudio.forgeauth.ui.theme.ModeKind
import com.lrxstudio.forgeauth.ui.theme.MotionKind
import com.lrxstudio.forgeauth.ui.theme.ThemeKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * UI → data 设置契约（spec A-10）。
 *
 * S-08 对接后语义（lead 指令 ②）：
 * - 本接口保留（UI 消费面稳定）；
 * - 实现 [DataBackedSettingsStore] 完全委托 data.SettingsStore（字段以其为准）；
 * - InMemorySettingsStore 仅保留给 FakeBridgeProvider（UI 预览/测试）。
 *
 * 已知映射差异（已报 lead，暂按下列取值）：
 * - MotionKind(4 档: OFF/ON/LOW/HIGH) ↔ AnimLevel(3 档: OFF/LIGHT/FULL)：
 *   写入 ON→FULL、HIGH→FULL、LOW→LIGHT、OFF→OFF；读回 FULL→ON。
 *   「强(1.6s)」暂与「开」同存储，待裁决。
 */
interface SettingsStore {
    val appearance: StateFlow<ForgeAppearance>
    val security: StateFlow<SecuritySettings>

    suspend fun setAppearance(a: ForgeAppearance)
    suspend fun setSecurity(s: SecuritySettings)
}

/**
 * 安全/行为类设置（UI 只读面；真源 data SettingsStore，规则数值在 LockPolicy）。
 */
data class SecuritySettings(
    val maskCodes: Boolean = true,            // D-16 默认打码
    val revealOnTap: Boolean = true,          // D-16 点击显形
    val autoCopy: Boolean = false,            // D-16 点行=复制
    val clipboardClearSec: Int = 60,          // §5 30/60/120/0
    val blockScreenshots: Boolean = true,     // §5 FLAG_SECURE
    val biometricEnabled: Boolean = false,    // D-11
    val wizardDone: Boolean = false,          // D-19
    val languageTag: String? = null,          // D-05 null=跟随
    val mnemonicEnabled: Boolean = false,     // D-17 pinMode==MNEMONIC
    val decoyEnabled: Boolean = false,        // D-11 双 PIN
    val perAccountLockDefault: Boolean = false, // 逐账目默认锁
    val pinConfigured: Boolean = false,       // 派生：PinLock.hasAnyPin()
)

/**
 * 委托实现：combine data.SettingsStore 的类型安全 Flow → UI 状态。
 * scope 由 AppBridge 装配时传入（进程级）。
 */
class DataBackedSettingsStore(
    private val d: DataSettingsStore,
    scope: CoroutineScope,
) : SettingsStore {

    override val appearance: StateFlow<ForgeAppearance> = combine(
        d.themeKind, d.darkMode, d.accent, d.animLevel,
    ) { theme, mode, accent, anim ->
        ForgeAppearance(
            themeKind = when (theme) {
                DataSettingsStore.ThemeKind.MATERIAL -> ThemeKind.MATERIAL
                DataSettingsStore.ThemeKind.MUIX -> ThemeKind.MUIX
                DataSettingsStore.ThemeKind.LUMEN -> ThemeKind.LUMEN
            },
            mode = when (mode) {
                DataSettingsStore.DarkMode.SYSTEM -> ModeKind.AUTO
                DataSettingsStore.DarkMode.LIGHT -> ModeKind.LIGHT
                DataSettingsStore.DarkMode.DARK -> ModeKind.DARK
            },
            accentHex = accent.ifEmpty { null },
            motion = when (anim) {
                DataSettingsStore.AnimLevel.OFF -> MotionKind.OFF
                DataSettingsStore.AnimLevel.LIGHT -> MotionKind.LOW
                DataSettingsStore.AnimLevel.FULL -> MotionKind.ON
            },
        )
    }.stateIn(scope, SharingStarted.Eagerly, ForgeAppearance())

    override val security: StateFlow<SecuritySettings> = combine(
        d.maskCodes, d.revealOnTap, d.autoCopy, d.clipboardTimeout,
        d.flagSecureEnabled, d.biometricEnabled, d.wizardDone, d.langOverride,
    ) { mask, reveal, copy, clip, secure, bio, wizard, lang ->
        SecuritySettings(
            maskCodes = mask,
            revealOnTap = reveal,
            autoCopy = copy,
            clipboardClearSec = clip.seconds,
            blockScreenshots = secure,
            biometricEnabled = bio,
            wizardDone = wizard,
            languageTag = lang.ifEmpty { null },
            mnemonicEnabled = d.snapshot().pinMode == DataSettingsStore.PinMode.MNEMONIC,
            decoyEnabled = d.snapshot().decoyEnabled,
            perAccountLockDefault = d.snapshot().perAccountLockDefault,
        )
    }.stateIn(scope, SharingStarted.Eagerly, SecuritySettings())

    override suspend fun setAppearance(a: ForgeAppearance) {
        d.setThemeKind(
            when (a.themeKind) {
                ThemeKind.MATERIAL -> DataSettingsStore.ThemeKind.MATERIAL
                ThemeKind.MUIX -> DataSettingsStore.ThemeKind.MUIX
                ThemeKind.LUMEN -> DataSettingsStore.ThemeKind.LUMEN
            },
        )
        d.setDarkMode(
            when (a.mode) {
                ModeKind.AUTO -> DataSettingsStore.DarkMode.SYSTEM
                ModeKind.LIGHT -> DataSettingsStore.DarkMode.LIGHT
                ModeKind.DARK -> DataSettingsStore.DarkMode.DARK
            },
        )
        d.setAccent(a.accentHex ?: "")
        d.setAnimLevel(
            when (a.motion) {
                MotionKind.OFF -> DataSettingsStore.AnimLevel.OFF
                MotionKind.LOW -> DataSettingsStore.AnimLevel.LIGHT
                MotionKind.ON, MotionKind.HIGH -> DataSettingsStore.AnimLevel.FULL // 待裁决：4→3 档映射
            },
        )
    }

    /**
     * 全量写回（UI 侧 copy() 后整包提交；逐项 diff 写入避免漏项）。
     * 注意：pinMode 的读写走独立 setter（setPinMode），不在此面。
     */
    override suspend fun setSecurity(s: SecuritySettings) {
        d.setMaskCodes(s.maskCodes)
        d.setRevealOnTap(s.revealOnTap)
        d.setAutoCopy(s.autoCopy)
        d.setClipboardTimeout(DataSettingsStore.ClipboardTimeout.fromSeconds(s.clipboardClearSec))
        d.setFlagSecureEnabled(s.blockScreenshots)
        d.setBiometricEnabled(s.biometricEnabled)
        d.setWizardDone(s.wizardDone)
        d.setLangOverride(s.languageTag ?: "")
        d.setDecoyEnabled(s.decoyEnabled)
        d.setPerAccountLockDefault(s.perAccountLockDefault)
    }

    /** D-17 双轨切换专用 */
    suspend fun setMnemonicTrack(enabled: Boolean) =
        d.setPinMode(
            if (enabled) DataSettingsStore.PinMode.MNEMONIC
            else DataSettingsStore.PinMode.RESET_WIPE,
        )
}

/**
 * 开发期内存实现（FakeBridgeProvider / UI 预览用；生产走 DataBackedSettingsStore）。
 */
class InMemorySettingsStore(initialAppearance: ForgeAppearance = ForgeAppearance()) : SettingsStore {
    private val _appearance = kotlinx.coroutines.flow.MutableStateFlow(initialAppearance)
    override val appearance: StateFlow<ForgeAppearance> = _appearance
    private val _security = kotlinx.coroutines.flow.MutableStateFlow(SecuritySettings())
    override val security: StateFlow<SecuritySettings> = _security

    override suspend fun setAppearance(a: ForgeAppearance) { _appearance.value = a }
    override suspend fun setSecurity(s: SecuritySettings) { _security.value = s }
}
