package com.lrxstudio.forgeauth.integration

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.IOException

/** 全局锁定标记的持久层（独立文件，避免与 settings 冷启动耦合）。 */
private val Context.lockDataStore by preferencesDataStore(name = "forge_lock")

/**
 * 全局锁定标记（磁贴「立即锁定」、捷径 lock、UI 生命周期、Widget 共用同一状态）。
 *
 * 为什么持久化：QS 磁贴 / App 捷径可能在 MainActivity 未存活时被触发，若只放内存标记，
 * 冷启动后 UI 读不到「已锁」。故写一份到独立 DataStore 文件，同时维护内存 StateFlow 供
 * 同进程 UI/Widget 即时订阅。进程内标记为主，持久层保证「锁屏跨冷启动也生效」。
 *
 * ── UI 对接契约 ────────────────────────────────────────────────────────
 *  - [isLocked]  : StateFlow<Boolean>，Home/详情/Widget 渲染前必读；true → 只显示遮罩/打码，
 *                  绝不显示明文（验收 A-13：锁外永不显明文）。
 *  - [lock]      : 置锁（非挂起，落盘异步）。磁贴、捷径、超时锁都调它。
 *  - [unlock]    : 过 PIN/生物后由 UI 调用清锁（内部会顺带刷新 Widget）。
 *  - [warm]      : Application.onCreate 里调一次，把磁盘标记载入内存。
 *
 *  注：锁标记只表示「需要重新认证」，真正的认证仍走 PinLock/LockPolicy（data 层）。
 * ──────────────────────────────────────────────────────────────────────
 */
object GlobalLock {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val KEY_LOCKED = booleanPreferencesKey("global_locked")

    private val _locked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _locked.asStateFlow()

    /** 同步读取（Widget/Service 无法挂起时用；warm 后即准确）。 */
    val lockedNow: Boolean get() = _locked.value

    @Volatile private var appContext: Context? = null

    /** 置锁：内存立即 true（同进程 UI/Widget 即时生效），落盘异步。 */
    fun lock() {
        if (_locked.value) return
        _locked.value = true
        persist(true)
    }

    /** 清锁：UI 认证通过后调用；同时主动刷新 Widget（解锁后允许按 widgetMode 显码）。 */
    fun unlock(context: Context? = null) {
        context?.let { appContext = it.applicationContext }
        if (!_locked.value) return
        _locked.value = false
        persist(false)
        appContext?.let { runCatching { ForgeWidget.updateAll(it) } }
    }

    /** 载入磁盘标记到内存（app 启动时调用）。 */
    fun warm(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        scope.launch {
            runCatching {
                val p = ctx.lockDataStore.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.first()
                _locked.value = p[KEY_LOCKED] ?: false
            }
        }
    }

    private fun persist(value: Boolean) {
        val ctx = appContext ?: return
        scope.launch { ctx.lockDataStore.edit { it[KEY_LOCKED] = value } }
    }
}
