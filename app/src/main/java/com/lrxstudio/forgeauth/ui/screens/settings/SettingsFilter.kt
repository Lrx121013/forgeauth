package com.lrxstudio.forgeauth.ui.screens.settings

import com.lrxstudio.forgeauth.R

/**
 * C-01 精简设置页（spec §9 变更记录，用户确认采纳）。
 *
 * 规则：decoyMode=true（伪装库内进入设置）时，移除一切会暴露
 * 「第二库存在」的条目；其余设置正常可用。
 *
 * 实现原则（任务书单列要求）：
 * - 单一事实源：隐藏哪些条目只在这里定义，SettingsScreen 渲染时逐行查询；
 * - UI 层零判断散落：页面代码不得写 `if (!decoyMode)` 内联过滤，
 *   统一走 isEntryHidden，保证 R-12 验收可直接对照本表。
 */
enum class SettingsEntry {
    /** 隐藏库 / 双 PIN 路由 */
    DECOY_AND_DUAL_PIN,
    /** 回收站入口 */
    RECYCLE_BIN,
    /** 助记词 / 重置 */
    MNEMONIC_AND_RESET,
    /** 伪装可见性标记（逐账目 decoyVisible） */
    DECOY_VISIBLE_TOGGLE,
    // —— 以下条目伪装库内保持可用 ——
    THEME, ACCENT, MOTION, LANGUAGE, PIN_CHANGE, BIOMETRIC,
    PER_ACCOUNT_LOCK_DEFAULT, CLIPBOARD_TIMEOUT, SCREENSHOT_BLOCK,
    BACKUP_EXPORT, BACKUP_IMPORT, URI_BATCH_EXPORT, WEBAV_PLACEHOLDER,
    ABOUT, STATS,
}

/** C-01 隐藏矩阵：decoyMode=true 时被移除的条目 */
fun SettingsEntry.isHiddenInDecoyMode(): Boolean = when (this) {
    SettingsEntry.DECOY_AND_DUAL_PIN,
    SettingsEntry.RECYCLE_BIN,
    SettingsEntry.MNEMONIC_AND_RESET,
    SettingsEntry.DECOY_VISIBLE_TOGGLE,
    -> true
    else -> false
}

/**
 * 伪装模式下账户数口径（露馅防御）：
 * decoyMode 的关于页统计只数 decoyVisible 账目，与主屏「账户 N」一致。
 */
fun decoyAccountCount(allVisibleToDecoy: Int): Int = allVisibleToDecoy

/** 字符串表：隐藏条目在本文件集中定义资源 id，避免 UI 内硬编码（E-02） */
object SettingsStrings {
    val entriesForFullMode: List<SettingsEntry> = SettingsEntry.entries.toList()
    val entriesForDecoyMode: List<SettingsEntry> =
        SettingsEntry.entries.filterNot { it.isHiddenInDecoyMode() }
}
