package com.lrxstudio.forgeauth.data.cloud

import android.content.Context
import com.lrxstudio.forgeauth.data.VaultDI
import java.util.concurrent.atomic.AtomicReference

/**
 * 云服务组合根（C-12 Supabase 版；仿 [VaultDI] CAS 幂等风格）。
 *
 * ⚠ 装配顺序：`CloudDI.init()` 必须在 `VaultDI.init()` **之后**
 * （构造 [SupabaseSyncProvider] 要拿 VaultDI.repo）。
 * ForgeApplication.onCreate 接线（C-11 起 attachBaseContext 已删）：
 *
 * ```kotlin
 * VaultDI.init(this)      // 既有
 * AppBridge.attach(this)  // 既有
 * CloudDI.init(this)      // C-12（零 IO；anon key 无效/表未建都不影响这里）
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
    val auth: GoTrueAuth get() = current.auth
    val sync: SupabaseSyncProvider get() = current.sync

    /** 深度重置（与 VaultDI.reset 成对；一般别调）。 */
    fun reset() { ref.set(null) }
}

/**
 * 单例装配图。构造只做对象拼接、零 IO（DataStore 委托懒触发，
 * HttpURLConnection 调用时才打开），Application.onCreate 里安全。
 */
class CloudGraph internal constructor(appContext: Context) {

    val prefs: CloudPrefs = CloudPrefs(appContext)

    private val http: SupabaseHttp = SupabaseHttp()

    /** GoTrue 邮件 OTP 认证（C-12；REST 直连，无 supabase-kt 依赖）。 */
    val auth: GoTrueAuth = GoTrueAuth(prefs, http)

    /** core.SyncProvider 实现（O-01 接口兑现，C-12：noop → supabase）。 */
    val sync: SupabaseSyncProvider = SupabaseSyncProvider(
        context = appContext,
        prefs = prefs,
        http = http,
        auth = auth,
        repo = VaultDI.repo,
        keyProvider = VaultDI.keyProvider,
    )
}
