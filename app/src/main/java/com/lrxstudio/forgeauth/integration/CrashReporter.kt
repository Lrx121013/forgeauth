package com.lrxstudio.forgeauth.integration

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.lrxstudio.forgeauth.MainActivity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃自诊断（S-09 排障钩子，永久保留）：
 * - Thread.setDefaultUncaughtExceptionHandler 兜所有未捕获异常（主线程/协程主调度）
 * - 堆栈写 getExternalFilesDir(crash)/crash-<ts>.txt（导出经 SAF 备份时一并可见）
 * - 高优先级通知「ForgeAuth 异常」正文=栈前 1200 字符（点开跳 MainActivity）
 * - 隐私红线：仅本机存储与本地通知，绝不上传（INTERNET 不参与此路径）
 */
object CrashReporter {
    private const val CHANNEL = "forge_crash"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val stack = dump(thread, throwable)
                val file = write(app, stack)
                notifyCrash(app, stack, file)
            } catch (_: Throwable) { /* 诊断自身失败不得掩盖原异常 */ }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun dump(thread: Thread, t: Throwable): String = buildString {
        appendLine("Time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
        appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} API ${Build.VERSION.SDK_INT}")
        appendLine("Thread: ${thread.name}")
        var e: Throwable? = t
        var depth = 0
        while (e != null && depth < 6) {
            appendLine("== ${if (depth == 0) "Exception" else "Caused by"}: ${e::class.java.name}: ${e.message}")
            e.stackTrace.take(24).forEach { appendLine("    at $it") }
            e = e.cause
            depth++
        }
    }

    private fun write(app: Context, stack: String): File? = try {
        val dir = File(app.getExternalFilesDir(null) ?: app.filesDir, "crash").apply { mkdirs() }
        val f = File(dir, "crash-${System.currentTimeMillis()}.txt")
        f.writeText(stack)
        // 只留最近 5 份
        dir.listFiles()?.sortedByDescending { it.name }?.drop(5)?.forEach { it.delete() }
        f
    } catch (_: Throwable) { null }

    private fun notifyCrash(app: Context, stack: String, file: File?) {
        try {
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "ForgeAuth 异常", NotificationManager.IMPORTANCE_HIGH)
                )
            }
            val intent = Intent(app, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                app, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val body = stack.take(1200) + (file?.let { "\n[saved: ${it.name}]" } ?: "")
            val n: Notification = NotificationCompat.Builder(app, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentTitle("ForgeAuth 遇到异常（诊断模式）")
                .setContentText(body.lineSequence().drop(3).firstOrNull()?.take(100))
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(4701, n)
        } catch (_: Throwable) { }
    }
}
