package com.lrxstudio.forgeauth.integration

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.lrxstudio.forgeauth.MainActivity
import com.lrxstudio.forgeauth.R

/**
 * QS 磁贴「立即锁定保险库」（D-12）。
 *
 * 点击 → 置全局锁标记（[GlobalLock.lock]）→ 拉起 MainActivity 并带 forgeauth://lock 深链
 * → 刷新磁贴状态。UI 的 MainActivity 在 onCreate/onNewIntent 用
 * [ShortcutHandler.parse] 识别 LOCK 指令，切到锁屏（与捷径共用同一入口，无逻辑漂移）。
 *
 * API 注意（targetSdk 34+）：startActivityAndCollapse(Intent) 已失效并抛异常，
 * 必须用 startActivityAndCollapse(PendingIntent)（API 24 起可用，minSdk 29 满足）。
 */
class ForgeTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        // 1) 置锁（内存立即生效，落盘异步）
        GlobalLock.lock()
        // 2) 拉起 App 锁屏：deep link 让 MainActivity 走统一路由
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = android.net.Uri.parse("forgeauth://lock")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            component = ComponentName(packageName, MainActivity::class.java.name)
        }
        val pi = PendingIntent.getActivity(
            this, REQ_LOCK, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        runCatching { startActivityAndCollapse(pi) }
            .onFailure {
                // 个别 ROM 可能限制后台拉起；锁标记已置位，用户下次进 App 即锁屏。
                // 兜底：至少把 App 唤到前台（不带 deep link 也行，靠 GlobalLock 生效）。
                runCatching { startActivitySafely(pi) }
            }
        // 3) 刷新磁贴
        refreshTile()
    }

    /** 磁贴状态反映「已锁定=激活态」。未锁定显示可点击；锁定后高亮表示保险库已上锁。 */
    private fun refreshTile() {
        val tile = qsTile ?: return
        tile.state = if (GlobalLock.lockedNow) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = getString(R.string.tile_lock_now)
        tile.updateTile()
    }

    @Suppress("DEPRECATION")
    private fun startActivitySafely(pi: PendingIntent) {
        startActivity(pi.intent ?: Intent())
    }

    private companion object {
        const val REQ_LOCK = 0x4C4F // "LO"
    }
}
