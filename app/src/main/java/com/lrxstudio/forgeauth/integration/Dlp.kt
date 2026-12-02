package com.lrxstudio.forgeauth.integration

import android.app.Activity
import android.view.View
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * 防截屏 / 后台缩略图遮蔽（spec §5：FLAG_SECURE 全局开，可在设置关闭）。
 *
 * ── UI 对接契约 ────────────────────────────────────────────────────────
 *  1) 防截屏：在 Activity.onCreate（或主题切换/开关变化后）调用
 *       [Dlp.apply](activity, enabled = settings.flagSecureEnabled)
 *     enabled=true → 加 FLAG_SECURE（截屏/投屏/后台缩略图均变黑）；
 *     enabled=false → 清除（UI 关闭时须弹警告，spec §5「关时警告」）。
 *
 *  2) 后台缩略图遮蔽（当 FLAG_SECURE 关闭时仍需「敏感页离前台不露码」）：
 *     在敏感页 onStop() 前盖一层不透明遮罩，onStart() 撤掉。
 *     用法（UI 侧 Composable 或 Activity 生命周期回调里）：
 *       val scrim = Dlp.attachPrivacyScrim(activity)   // 幂等，返回盖上的遮罩 View
 *       // ... 离开/锁定时
 *       Dlp.detachPrivacyScrim(activity)               // onStart/resume 时撤掉
 *     注意：scrim 仅覆盖窗口内容，需在盖上前把真实码打码，避免盖下瞬间已泄露；
 *     FLAG_SECURE 开启时系统已把缩略图变黑，可不调用 scrim（二选一即可）。
 *
 *  3) 锁屏时若还想隐藏多任务里已有的旧缩略图，建议同时：
 *       立即 lockTask 或触发 [Dlp.apply] 后由系统刷新（Android 12+ 自动黑化）。
 *
 * minSdk 29：以上 API 全部可用（WindowInsetsControllerCompat 走 androidx.core）。
 * ──────────────────────────────────────────────────────────────────────
 */
object Dlp {

    /** 幂等设置/清除 FLAG_SECURE。enabled=false 时清标志（调用方负责弹「关时警告」）。 */
    fun apply(activity: Activity, enabled: Boolean) {
        val window = activity.window ?: return
        if (enabled) window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        ) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    /**
     * 盖上隐私遮罩（返回其 View，重复调用会先移除旧遮罩再盖新，保持幂等）。
     * 用固定 tag 定位；纯黑不透明，尺寸 MATCH_PARENT 覆盖 decorView。
     */
    fun attachPrivacyScrim(activity: Activity): View {
        val decor = activity.window.decorView as android.view.ViewGroup
        detachPrivacyScrim(activity) // 清掉可能残留的
        val scrim = View(activity).apply {
            tag = SCRIM_TAG
            setBackgroundColor(0xFF000000.toInt())
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            )
            // 吃掉事件，避免盖着时还能点到下方列表
            isClickable = true
            isFocusable = true
        }
        decor.addView(scrim)
        return scrim
    }

    /** 撤掉隐私遮罩（不存在时静默返回）。 */
    fun detachPrivacyScrim(activity: Activity) {
        val decor = activity.window?.decorView as? android.view.ViewGroup ?: return
        decor.findViewWithTag<View>(SCRIM_TAG)?.let { decor.removeView(it) }
    }

    /**
     * 便捷：在「回到前台」时撤遮罩并（可选）恢复 FLAG_SECURE 策略。
     * UI 在 onStart 里可一行调用。
     */
    fun onResumeSecure(activity: Activity, secureEnabled: Boolean) {
        detachPrivacyScrim(activity)
        apply(activity, secureEnabled)
    }

    // 内部标识
    private const val SCRIM_TAG = "forge_privacy_scrim"

    // 兼容旧写法：保留 Insets 相关 API 入口（当前 FLAG_SECURE 已够，留口子给未来隐藏导航栏截屏）
    @Suppress("unused")
    private fun hideSystemBars(activity: Activity) {
        val w = activity.window ?: return
        WindowCompat.setDecorFitsSystemWindows(w, false)
        WindowInsetsControllerCompat(w, w.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
