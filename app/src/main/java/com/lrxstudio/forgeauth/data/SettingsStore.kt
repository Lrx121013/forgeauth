package com.lrxstudio.forgeauth.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * 类型安全设置存储（A-10 DataStore Preferences）。
 *
 * UI 对接契约：键集合与默认值全部集中在此，UI 只经 [SettingsStore] 的 Flow / suspend getter 读，
 * 经对应 suspend setter 写；禁止 UI 直接用字符串键。冷启动 Flow 立即给出默认值，不闪。
 *
 * 进程内必须只有一个实例（见 [VaultDI]）——`preferencesDataStore` 委托本身保证单例，
 * 但仍应统一从 VaultDI 取 [SettingsStore]，不要各处 new。
 */
class SettingsStore(context: Context) {

    private val appContext = context.applicationContext
    private val store: DataStore<Preferences> = appContext.forgeSettingsDataStore

    // ── 枚举（以 name 字符串稳定存储，重命名枚举值会丢映射，谨慎）───────────

    /** 主题皮肤（spec §7） */
    enum class ThemeKind { MATERIAL, MUIX, LUMEN }

    /** 明暗模式 */
    enum class DarkMode { SYSTEM, LIGHT, DARK }

    /** 忘 PIN 处理模式（D-17 双轨） */
    enum class PinMode { RESET_WIPE, MNEMONIC }

    /** 动效档位（spec §7 段控件含「关」） */
    enum class AnimLevel { OFF, LIGHT, FULL }

    /** 剪贴板自毁时长（秒）。0=关闭（spec §5：30/60/120/关） */
    enum class ClipboardTimeout(val seconds: Int) {
        OFF(0), S30(30), S60(60), S120(120);
        companion object {
            fun fromSeconds(s: Int): ClipboardTimeout = entries.firstOrNull { it.seconds == s } ?: S60
        }
    }

    /**
     * Widget 显码模式（C-03 裁决）：
     *  PLAIN  = 明文码 + 环进度（默认，兑现 D-12「不进 App 看码」）
     *  MASKED = 打码 + 点开解锁
     * 注意：无论何值，只要 [com.lrxstudio.forgeauth.integration.GlobalLock] 处于锁定态，
     * Widget 一律打码（验收 A-13 锁外永不显明文优先级最高）。
     */
    enum class WidgetMode { PLAIN, MASKED }

    // ── Keys ────────────────────────────────────────────────────────────
    private object Keys {
        val THEME_KIND = stringPreferencesKey("themeKind")
        val DARK_MODE = stringPreferencesKey("darkMode")
        val ACCENT = stringPreferencesKey("accent")                    // "#RRGGBB"，空串=用主题默认
        val ANIM_LEVEL = stringPreferencesKey("animLevel")
        val PIN_MODE = stringPreferencesKey("pinMode")
        val DECOY_ENABLED = booleanPreferencesKey("decoyEnabled")
        val PER_ACCOUNT_LOCK_DEFAULT = booleanPreferencesKey("perAccountLockDefault")
        val CLIPBOARD_TIMEOUT = intPreferencesKey("clipboardTimeout")  // 秒, 0=关
        val MASK_CODES = booleanPreferencesKey("maskCodes")            // D-16 打码开关（默认开）
        val REVEAL_ON_TAP = booleanPreferencesKey("revealOnTap")
        val AUTO_COPY = booleanPreferencesKey("autoCopy")
        val LANG_OVERRIDE = stringPreferencesKey("langOverride")       // ""=跟随系统; "zh"/"en"
        val FLAG_SECURE_ENABLED = booleanPreferencesKey("flagSecure")  // 防截屏全局开关（默认开）
        val WIDGET_MODE = stringPreferencesKey("widgetMode")           // PLAIN(默认)|MASKED, 见 WidgetMode
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometricEnabled") // D-11 生物解锁（默认关）
        val WIZARD_DONE = booleanPreferencesKey("wizardDone")           // D-19 首启向导完成标记
    }

    // ── 原始流（读侧统一容错；写侧异常照抛由调用方处理）─────────────────
    private val safePrefs: Flow<Preferences> = store.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    // ── 类型安全 Flow + 集中默认值 ──────────────────────────────────────
    val themeKind: Flow<ThemeKind> = safePrefs.map { it[Keys.THEME_KIND].toEnum(ThemeKind.LUMEN) }
    val darkMode: Flow<DarkMode> = safePrefs.map { it[Keys.DARK_MODE].toEnum(DarkMode.SYSTEM) }
    val accent: Flow<String> = safePrefs.map { it[Keys.ACCENT] ?: "" }
    val animLevel: Flow<AnimLevel> = safePrefs.map { it[Keys.ANIM_LEVEL].toEnum(AnimLevel.FULL) }
    val pinMode: Flow<PinMode> = safePrefs.map { it[Keys.PIN_MODE].toEnum(PinMode.RESET_WIPE) }
    val decoyEnabled: Flow<Boolean> = safePrefs.map { it[Keys.DECOY_ENABLED] ?: false }
    val perAccountLockDefault: Flow<Boolean> = safePrefs.map { it[Keys.PER_ACCOUNT_LOCK_DEFAULT] ?: false }
    val clipboardTimeout: Flow<ClipboardTimeout> = safePrefs.map { ClipboardTimeout.fromSeconds(it[Keys.CLIPBOARD_TIMEOUT] ?: 60) }
    val maskCodes: Flow<Boolean> = safePrefs.map { it[Keys.MASK_CODES] ?: true }
    val revealOnTap: Flow<Boolean> = safePrefs.map { it[Keys.REVEAL_ON_TAP] ?: true }
    val autoCopy: Flow<Boolean> = safePrefs.map { it[Keys.AUTO_COPY] ?: false }
    val langOverride: Flow<String> = safePrefs.map { it[Keys.LANG_OVERRIDE] ?: "" }
    val flagSecureEnabled: Flow<Boolean> = safePrefs.map { it[Keys.FLAG_SECURE_ENABLED] ?: true }
    val widgetMode: Flow<WidgetMode> = safePrefs.map { it[Keys.WIDGET_MODE].toEnum(WidgetMode.PLAIN) }
    val biometricEnabled: Flow<Boolean> = safePrefs.map { it[Keys.BIOMETRIC_ENABLED] ?: false }
    val wizardDone: Flow<Boolean> = safePrefs.map { it[Keys.WIZARD_DONE] ?: false }

    /** 一次性快照（Widget/Service 等非 Compose 场景同步取值） */
    suspend fun snapshot(): SettingsSnapshot {
        val p = safePrefs.first()
        return SettingsSnapshot(
            themeKind = p[Keys.THEME_KIND].toEnum(ThemeKind.LUMEN),
            darkMode = p[Keys.DARK_MODE].toEnum(DarkMode.SYSTEM),
            accent = p[Keys.ACCENT] ?: "",
            animLevel = p[Keys.ANIM_LEVEL].toEnum(AnimLevel.FULL),
            pinMode = p[Keys.PIN_MODE].toEnum(PinMode.RESET_WIPE),
            decoyEnabled = p[Keys.DECOY_ENABLED] ?: false,
            perAccountLockDefault = p[Keys.PER_ACCOUNT_LOCK_DEFAULT] ?: false,
            clipboardTimeout = ClipboardTimeout.fromSeconds(p[Keys.CLIPBOARD_TIMEOUT] ?: 60),
            maskCodes = p[Keys.MASK_CODES] ?: true,
            revealOnTap = p[Keys.REVEAL_ON_TAP] ?: true,
            autoCopy = p[Keys.AUTO_COPY] ?: false,
            langOverride = p[Keys.LANG_OVERRIDE] ?: "",
            flagSecureEnabled = p[Keys.FLAG_SECURE_ENABLED] ?: true,
            widgetMode = p[Keys.WIDGET_MODE].toEnum(WidgetMode.PLAIN),
            biometricEnabled = p[Keys.BIOMETRIC_ENABLED] ?: false,
            wizardDone = p[Keys.WIZARD_DONE] ?: false,
        )
    }

    // ── 写入 ────────────────────────────────────────────────────────────
    suspend fun setThemeKind(v: ThemeKind) = store.edit { it[Keys.THEME_KIND] = v.name }
    suspend fun setDarkMode(v: DarkMode) = store.edit { it[Keys.DARK_MODE] = v.name }
    suspend fun setAccent(v: String) = store.edit { it[Keys.ACCENT] = v }
    suspend fun setAnimLevel(v: AnimLevel) = store.edit { it[Keys.ANIM_LEVEL] = v.name }
    suspend fun setPinMode(v: PinMode) = store.edit { it[Keys.PIN_MODE] = v.name }
    suspend fun setDecoyEnabled(v: Boolean) = store.edit { it[Keys.DECOY_ENABLED] = v }
    suspend fun setPerAccountLockDefault(v: Boolean) = store.edit { it[Keys.PER_ACCOUNT_LOCK_DEFAULT] = v }
    suspend fun setClipboardTimeout(v: ClipboardTimeout) = store.edit { it[Keys.CLIPBOARD_TIMEOUT] = v.seconds }
    suspend fun setMaskCodes(v: Boolean) = store.edit { it[Keys.MASK_CODES] = v }
    suspend fun setRevealOnTap(v: Boolean) = store.edit { it[Keys.REVEAL_ON_TAP] = v }
    suspend fun setAutoCopy(v: Boolean) = store.edit { it[Keys.AUTO_COPY] = v }
    suspend fun setLangOverride(v: String) = store.edit { it[Keys.LANG_OVERRIDE] = v }
    suspend fun setFlagSecureEnabled(v: Boolean) = store.edit { it[Keys.FLAG_SECURE_ENABLED] = v }
    suspend fun setWidgetMode(v: WidgetMode) = store.edit { it[Keys.WIDGET_MODE] = v.name }
    suspend fun setBiometricEnabled(v: Boolean) = store.edit { it[Keys.BIOMETRIC_ENABLED] = v }
    suspend fun setWizardDone(v: Boolean) = store.edit { it[Keys.WIZARD_DONE] = v }

    /** D-17 助记词轨道便捷位（= pinMode==MNEMONIC）；真源仍是 pinMode，UI 桥接可读此。 */
    val mnemonicEnabled: Flow<Boolean> = pinMode.map { it == PinMode.MNEMONIC }

    private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
        this?.let { s -> enumValues<T>().firstOrNull { it.name == s } } ?: default

    /** 冻结读取用的设置快照 */
    data class SettingsSnapshot(
        val themeKind: ThemeKind,
        val darkMode: DarkMode,
        val accent: String,
        val animLevel: AnimLevel,
        val pinMode: PinMode,
        val decoyEnabled: Boolean,
        val perAccountLockDefault: Boolean,
        val clipboardTimeout: ClipboardTimeout,
        val maskCodes: Boolean,
        val revealOnTap: Boolean,
        val autoCopy: Boolean,
        val langOverride: String,
        val flagSecureEnabled: Boolean,
        val widgetMode: WidgetMode,
        val biometricEnabled: Boolean,
        val wizardDone: Boolean,
    )

    companion object {
        /** DataStore 文件名（进程内唯一） */
        internal const val NAME = "forge_settings"
    }
}

/**
 * 顶层单例委托（AndroidX 官方推荐：整 App 一个 Preferences DataStore）。
 * 扩展属性委托对同一 property 只创建一次实例，即使被不同 Context 调用。
 */
private val Context.forgeSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = SettingsStore.NAME)
