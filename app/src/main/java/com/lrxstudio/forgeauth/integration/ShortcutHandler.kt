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

    /** 从 Intent 解析指令；无法识别返回 [Command.NO_OP]（非本 scheme 的普通启动）。 */
    fun parse(intent: Intent?): Command {
        val data: Uri = intent?.data ?: return Command.NO_OP
        if (data.scheme !in SCHEMES) return Command.NO_OP
        // 支持 forgeauth://scan 与 forgeauth://host? 两种：以 host 或 lastPathSegment 判定
        val key = (data.host ?: data.lastPathSegment ?: "").lowercase()
        return when (key) {
            "scan" -> Command.SCAN
            "search" -> Command.SEARCH
            "lock" -> Command.LOCK
            "" -> Command.NO_OP
            else -> Command.UNKNOWN
        }
    }

    /** 便捷：给 UI 直接构造可 startActivity 的锁定深链（磁贴也用）。 */
    fun lockIntent(context: android.content.Context, targetClass: Class<*>): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("forgeauth://lock"), context, targetClass)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private val SCHEMES = setOf("forgeauth")
}
