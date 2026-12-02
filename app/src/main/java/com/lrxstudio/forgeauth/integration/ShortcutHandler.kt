package com.lrxstudio.forgeauth.integration

import android.content.Intent
import android.net.Uri

/**
 * 深链 / App 捷径解析（D-12）。处理 forgeauth://scan|search|lock。
 * 静态捷径见 res/xml/forge_shortcuts.xml，其 intent data 即这些 URI。
 *
 * ── UI 对接契约（供 MainActivity 调用）────────────────────────────────
 *  onCreate / onNewIntent 里：
 *
 *    override fun onNewIntent(intent: Intent) {
 *        super.onNewIntent(intent)
 *        when (val cmd = ShortcutHandler.parse(intent)) {
 *            ShortcutHandler.Command.SCAN  -> { /* 进扫码页 */ }
 *            ShortcutHandler.Command.SEARCH-> { /* 聚焦搜索栏 */ }
 *            ShortcutHandler.Command.LOCK  -> { /* 置全局锁并回锁屏 */ }
 *            ShortcutHandler.Command.NO_OP, is ShortcutHandler.Command.UNKNOWN -> {}
 *        }
 *    }
 *
 *  冷启动同用 parse(getIntent())。
 *  若返回 Command.LOCK：UI 应调用
 *    GlobalLock.lock(context)            // 见 integration 内 GlobalLock
 *  再切到锁屏（磁贴与捷径共用同一锁标记，避免两处逻辑漂移）。
 *
 *  parse() 只读、不跳转、无副作用。scheme 非 forgeauth 一律 NO_OP。
 *  另外 MainActivity 的 SEND(otpauth 分享) / VIEW otpauth:// 由 UI 直接处理，
 *  不经本类（本类只管 forgeauth:// 私有 scheme）。
 * ──────────────────────────────────────────────────────────────────────
 */
object ShortcutHandler {

    enum class Command { SCAN, SEARCH, LOCK, NO_OP, UNKNOWN }

    /**
     * 从 Intent 解析指令；无法识别返回 [Command.NO_OP]（非本 scheme 的普通启动）。
     * 兼容两条入口：
     *  1) EXTRA_ACTION("shortcut_action")——MainActivity 现有路由用的字符串 extra；
     *  2) forgeauth://<host>——静态捷径 / 磁贴深链（host ∈ scan|search|lock）。
     */
    fun parse(intent: Intent?): Command {
        if (intent == null) return Command.NO_OP
        // 1) extra 优先（UI 已在用 shortcut_action）
        intent.getStringExtra(EXTRA_ACTION)?.lowercase()?.let { a ->
            a.toCommand()?.let { return it }
        }
        // 2) 深链 data URI
        val data: Uri = intent.data ?: return Command.NO_OP
        if (data.scheme !in SCHEMES) return Command.NO_OP
        // 支持 forgeauth://scan 与带 query 的 forgeauth://add?...（add 非本类职责 → UNKNOWN 之外仍 NO_OP 交 UI）
        val key = (data.host ?: data.lastPathSegment ?: "").lowercase()
        return when (key) {
            "scan" -> Command.SCAN
            "search" -> Command.SEARCH
            "lock" -> Command.LOCK
            "" -> Command.NO_OP
            else -> Command.UNKNOWN
        }
    }

    private fun String.toCommand(): Command? = when (this) {
        "scan" -> Command.SCAN
        "search" -> Command.SEARCH
        "lock" -> Command.LOCK
        else -> null
    }

    /** 便捷：给 UI 直接构造可 startActivity 的锁定深链（磁贴也用）。 */
    fun lockIntent(context: android.content.Context, targetClass: Class<*>): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("forgeauth://lock"), context, targetClass)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private val SCHEMES = setOf("forgeauth")

    /** 与 MainActivity 现有路由一致的 extra 键。 */
    const val EXTRA_ACTION = "shortcut_action"
}
