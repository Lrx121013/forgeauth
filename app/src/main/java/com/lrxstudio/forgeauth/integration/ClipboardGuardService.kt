package com.lrxstudio.forgeauth.integration

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.lrxstudio.forgeauth.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 剪贴板自毁前台服务（A-05 / spec §5：复制后 N 秒清空，N=30/60/120/关）。
 *
 * ── UI 对接契约 ────────────────────────────────────────────────────────
 *  复制账目码后，若 clipboardTimeout != OFF：
 *    ClipboardGuardService.schedule(context, timeoutSeconds)
 *  UI 侧只需这一行；服务负责：低优先级前台通知 → 等待 N 秒 →
 *  仅当本 App 仍是剪贴板主所有者时 clearPrimaryClip（Android 10+ 已保证，
 *  被别的应用覆盖后我们无权也不应清它）→ 自停。
 *  重复调用（连续复制多个）会以最后一次为准重启计时。
 * ──────────────────────────────────────────────────────────────────────
 */
class ClipboardGuardService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var timerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 兼容两种入口：UI 侧 AppBridge 传 "clear_after_sec"；schedule() 传 "extra_seconds"。
        val seconds = (
            intent?.getIntExtra(EXTRA_SECONDS_UI, -1)?.takeIf { it >= 0 }
                ?: intent?.getIntExtra(EXTRA_SECONDS, 0)
                ?: 0
            ).coerceAtLeast(0)
        // 从后台被 startService 拉起时 startForeground 可能抛 ForegroundServiceStartNotAllowedException；
        // 复制发生在前台 UI，通常合法。异常兜底：直接自停，避免崩溃（剪贴板保持不动）。
        val fgOk = runCatching { startForegroundCompat() }.isSuccess
        if (!fgOk) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (seconds <= 0) {          // OFF：立即停（正常情况下 UI 不会启动到这里）
            stopSelfSafely()
            return START_NOT_STICKY
        }
        // 取消上一计时，重新计时（连续复制取最后一次的 N 秒）
        timerJob?.cancel()
        timerJob = scope.launch {
            delay(seconds * 1000L)
            clearClipboard()
            stopSelfSafely()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        timerJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun clearClipboard() {
        runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            // API 28+ 才有 clearPrimaryClip；minSdk 29 恒可用。仅主所有者可清，已被覆盖则无害失败。
            cm.clearPrimaryClip()
        }
    }

    private fun startForegroundCompat() {
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // specialUse 仅在 API 34+ 是合法 FGS 类型；低版本用无类型的 startForeground。
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun buildNotification(): Notification {
        val pi = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(
                this, 0, it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_lock)
            .setContentTitle(getString(R.string.clip_guard_notif_title))
            .setContentText(getString(R.string.clip_guard_notif_text))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(CHANNEL_ID, getString(R.string.clip_guard_channel), NotificationManager.IMPORTANCE_LOW)
                ch.setShowBadge(false)
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun stopSelfSafely() {
        stopSelf()
    }

    companion object {
        private const val CHANNEL_ID = "forge_clipboard_guard"
        private const val NOTIF_ID = 1001
        private const val EXTRA_SECONDS = "extra_seconds"
        private const val EXTRA_SECONDS_UI = "clear_after_sec" // 与 AppBridge.IntegrationHooks 对齐

        /** 复制后调用：N 秒后清空剪贴板；N<=0 视为关闭（不启动或立即停）。 */
        fun schedule(context: Context, seconds: Int) {
            val intent = Intent(context, ClipboardGuardService::class.java)
                .putExtra(EXTRA_SECONDS, seconds)
            // minSdk 29：无特殊 startForegroundService 限制；由 app 前台复制触发，上下文合法。
            context.startForegroundService(intent)
        }
    }
}
