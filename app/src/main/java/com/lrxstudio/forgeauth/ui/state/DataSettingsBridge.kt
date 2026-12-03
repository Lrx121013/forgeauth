package com.lrxstudio.forgeauth.ui.state

import android.content.Context
import com.lrxstudio.forgeauth.data.SettingsStore as DataSettingsStore
import com.lrxstudio.forgeauth.data.VaultDI
import com.lrxstudio.forgeauth.ui.theme.ForgeAppearance
import com.lrxstudio.forgeauth.ui.theme.ModeKind
import com.lrxstudio.forgeauth.ui.theme.MotionKind
import com.lrxstudio.forgeauth.ui.theme.ThemeKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * UI.state.SettingsStore 接口的 data 委托实现（lead 裁决 ①）。
 *
 * - 全权委托 VaultDI.settings 的 Flow/getter/setter，零重复存储；
 * - 字段映射按裁决表；
 * - MotionKind(4 档) ↔ AnimLevel(3 档) 映射（ON/HIGH→FULL、LOW→LIGHT、OFF→OFF；
 *   读回 FULL→ON）——语义差异已报 lead 备案。
 *
 * 单例：进程内一个 scope（Eagerly 共享，避免每处 new 都起协程）。
 */
class DataSettingsBridge(context: Context) : SettingsStore {

    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val d: DataSettingsStore
        get() = VaultDI.settings(app) // 未 init 会抛 IllegalStateException（lead 指令：不 catch）

    // ── appearance：themeKind × darkMode × accent × animLevel ──
    override val appearance: StateFlow<ForgeAppearance> by lazy {
        combine(d.themeKind, d.darkMode, d.accent, d.animLevel) { t, m, a, n ->
            ForgeAppearance(
                themeKind = when (t) {
                    DataSettingsStore.ThemeKind.MATERIAL -> ThemeKind.MATERIAL
                    DataSettingsStore.ThemeKind.MUIX -> ThemeKind.MUIX
                    DataSettingsStore.ThemeKind.LUMEN -> ThemeKind.LUMEN
                },
                mode = when (m) {
                    DataSettingsStore.DarkMode.SYSTEM -> ModeKind.AUTO
                    DataSettingsStore.DarkMode.LIGHT -> ModeKind.LIGHT
                    DataSettingsStore.DarkMode.DARK -> ModeKind.DARK
                },
                accentHex = a.ifEmpty { null },
                motion = when (n) {
                    DataSettingsStore.AnimLevel.OFF -> MotionKind.OFF
                    DataSettingsStore.AnimLevel.LIGHT -> MotionKind.LOW
                    DataSettingsStore.AnimLevel.FULL -> MotionKind.ON
                },
            )
        }.stateIn(scope, SharingStarted.Eagerly, ForgeAppearance())
    }

    // ── security：多源嵌套 combine（combine 参数上限 5，分两组合并） ──
    override val security: StateFlow<SecuritySettings> by lazy {
        val grpA = combine(
            d.maskCodes, d.revealOnTap, d.autoCopy, d.clipboardTimeout, d.flagSecureEnabled,
        ) { mask, reveal, copy, clip, secure ->
            Quint(mask, reveal, copy, clip, secure)
        }
        val grpB = combine(
            d.biometricEnabled, d.wizardDone, d.langOverride, d.decoyEnabled, d.mnemonicEnabled,
        ) { bio, wizard, lang, decoy, mnemonic ->
            Quint2(bio, wizard, lang, decoy, mnemonic)
        }
        combine(grpA, grpB) { a, b ->
            SecuritySettings(
                maskCodes = a.mask,
                revealOnTap = a.reveal,
                autoCopy = a.copy,
                clipboardClearSec = a.clip.seconds,
                blockScreenshots = a.secure,
                biometricEnabled = b.bio,
                wizardDone = b.wizard,
                languageTag = b.lang.ifEmpty { null },
                decoyEnabled = b.decoy,
                mnemonicEnabled = b.mnemonic, // 直接用 data 派生 Flow（lead 指令①）
                perAccountLockDefault = false, // 单独 flow，见下方补充合并
                pinConfigured = false,         // VM 用 PinLock.hasAnyPin() 合并覆盖
            )
        }
            .let { base ->
                combine(base, d.perAccountLockDefault) { s, pal ->
                    s.copy(perAccountLockDefault = pal)
                }
            }
            .stateIn(scope, SharingStarted.Eagerly, SecuritySettings())
    }

    private data class Quint(
        val mask: Boolean, val reveal: Boolean, val copy: Boolean,
        val clip: DataSettingsStore.ClipboardTimeout, val secure: Boolean,
    )

    private data class Quint2(
        val bio: Boolean, val wizard: Boolean, val lang: String,
        val decoy: Boolean, val mnemonic: Boolean,
    )

    // ── 写入委托 ──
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
                MotionKind.ON, MotionKind.HIGH -> DataSettingsStore.AnimLevel.FULL // 备案：4→3
            },
        )
    }

    override suspend fun setSecurity(s: SecuritySettings) {
        d.setMaskCodes(s.maskCodes)
        d.setRevealOnTap(s.revealOnTap)
        d.setAutoCopy(s.autoCopy)
        d.setClipboardTimeout(DataSettingsStore.ClipboardTimeout.fromSeconds(s.clipboardClearSec))
        d.setFlagSecureEnabled(s.blockScreenshots)
        d.setBiometricEnabled(s.biometricEnabled)
        d.setWizardDone(s.wizardDone)
        d.setDecoyEnabled(s.decoyEnabled)
        d.setPerAccountLockDefault(s.perAccountLockDefault)
        d.setLangOverride(s.languageTag ?: "")
    }

    /** D-17 双轨切换（pinMode 真源，UI 便捷位） */
    suspend fun setMnemonicTrack(enabled: Boolean) = d.setPinMode(
        if (enabled) DataSettingsStore.PinMode.MNEMONIC
        else DataSettingsStore.PinMode.RESET_WIPE,
    )

    /** 系统件预览用 */
    suspend fun setWidgetMode(masked: Boolean) = d.setWidgetMode(
        if (masked) DataSettingsStore.WidgetMode.MASKED else DataSettingsStore.WidgetMode.PLAIN,
    )
}
