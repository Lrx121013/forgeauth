package com.lrxstudio.forgeauth.data.cloud

import android.content.Context
import com.lrxstudio.forgeauth.data.VaultDI
import java.util.concurrent.atomic.AtomicReference

/**
 * 云服务组合根（仿 [VaultDI] 的 CAS 幂等风格，forge-data 已收口写法）。
 *
 * ⚠ 装配顺序：`CloudDI.init()` 必须在 `VaultDI.init()` **之后**
 * （构造 [EmaasSyncProvider] 要拿 VaultDI.repo / VaultDI.keyProvider）。
 * ForgeApplication.onCreate 接线（lead 执行，EmasInit.kt 顶注有完整顺序）：
 *
 * ```kotlin
 * VaultDI.init(this)      // 既有
 * AppBridge.attach(this)  // 既有
 * CloudDI.init(this)      // C-08 新增：云模块（不触发任何 IO）
 * ```
 *
 * 未 init 直接访问 → IllegalStateException（与数据层「明确报错」原则一致）。
 */
object CloudDI {

    private val ref = AtomicReference<CloudGraph?>(null)

    /** 幂等：重复调用返回同一 Graph；要求 VaultDI 已 init。 */
    fun init(context: Context): CloudGraph {
        ref.get()?.let { return it }
        val fresh = CloudGraph(context.applicationContext)
        val existing = ref.getAndSet(fresh)
        return existing ?: fresh
    }

    private val current: CloudGraph
        get() = ref.get() ?: error("CloudDI 未初始化：在 ForgeApplication.onCreate（VaultDI.init 之后）调 CloudDI.init(this)")

    val prefs: CloudPrefs get() = current.prefs
    val api: HttpAuthApi get() = current.api
    val sync: EmaasSyncProvider get() = current.sync

    /** 深度重置（与 VaultDI.reset 成对；一般别调）。 */
    fun reset() { ref.set(null) }
}

/**
 * 单例装配图。构造只做对象拼接，零 IO（DataStore 委托懒触发、HttpURLConnection
 * 在调用时才打开），Application.onCreate 里安全。
 */
class CloudGraph internal constructor(appContext: Context) {

    val prefs: CloudPrefs = CloudPrefs(appContext)

    val api: HttpAuthApi = HttpAuthApi(prefs)

    /**
     * core.SyncProvider 实现（C-08）。VaultDI 未 init 时这里抛
     * IllegalStateException —— 即上面的装配顺序约束。
     */
    val sync: EmaasSyncProvider = EmaasSyncProvider(
        context = appContext,
        prefs = prefs,
        api = api,
        repo = VaultDI.repo,
        keyProvider = VaultDI.keyProvider,
    )
}
