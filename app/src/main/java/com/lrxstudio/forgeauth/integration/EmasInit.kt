package com.lrxstudio.forgeauth.integration

import android.app.Application
import android.content.Context

/**
 * EMAS 运维 SDK 收敛点（C-07 混合策略 / C-26 Sophix，
 * docs/EMAS-云服务配置教程.md §1、§5）。C-09：反馈 SDK 永久缓接，
 * 本文件只剩热修复一条活路径。
 *
 * ══ ForgeApplication 接线（lead 已落盘）══
 *
 * ```kotlin
 * class ForgeApplication : Application() {
 *     override fun attachBaseContext(base: Context) {
 *         // C-26：Sophix 官方模板要求在 super.attachBaseContext 之前初始化。
 *         // 注意必须用入参 base 读 assets/包信息（this 此刻尚未 attach，
 *         // 直接 this.assets 会 NPE）——EmasInit.sophix 已按此设计。
 *         EmasInit.sophix(this, base)
 *         super.attachBaseContext(base)
 *     }
 *     override fun onCreate() {
 *         super.onCreate()
 *         VaultDI.init(this)      // 既有，必须最先
 *         AppBridge.attach(this)  // 既有
 *         CloudDI.init(this)      // C-08 新增（依赖 VaultDI 已 init）
 *         EmasInit.feedback(this) // C-09 起为兼容接线的空实现
 *     }
 * }
 * ```
 *
 * ── 为什么反射 ────────────────────────────────────────────────────────
 * Sophix（com.aliyun.ams:alicloud-android-hotfix:3.4.2）在 Maven Central
 * **不存在**（已核实：search.maven.org g:"com.aliyun.ams" numFound=0），仅在
 * https://maven.aliyun.com/repository/public 可解析 —— lead 已加仓库并启用
 * 依赖（C-08 落地）。反射让 SDK 缺席时构建/运行都不破：
 * 类不在 → ClassNotFoundException → 静默跳过。API 签名取自实际 AAR javap
 * （3.4.2，非记忆）：
 *  - com.taobao.sophix.SophixManager: getInstance(); setContext(Application);
 *    setAppVersion(String); setAesKey(String); setEnableDebug(boolean);
 *    initialize(); queryAndLoadNewPatch()
 * （alicloud-android-feedback:3.5.4 签名同批核实过，因 C-09 不再使用。）
 *
 * ── 安全跳过（离线 CI 无 secrets 也能构建+运行）───────────────────────
 * 无 assets/aliyun-emas-services.json（教程 §1.3 的 CI 注入产物）或
 * debug 包时，sophix() 直接 return —— SDK 缺凭据会抛异常，绝不放进执行路径。
 */
object EmasInit {

    private const val SERVICES_JSON = "aliyun-emas-services.json"

    /** 凭据文件是否随包（CI 从 secrets.EMAS_SERVICES_JSON_B64 注入，教程 §1.3）。 */
    fun hasServicesJson(ctx: Context): Boolean =
        runCatching { ctx.assets.open(SERVICES_JSON).use { it.read(ByteArray(1)) >= 0 } }.getOrDefault(false)

    /**
     * C-26 Sophix 热修复。调用时机：**Application.attachBaseContext、
     * super 之前**（官方模板要求，见类头接线注释）。C-07：热修复默认开。
     *
     * ⚠ 此时刻 `app.assets`/`app.packageManager` 尚未 attach 会 NPE，
     * 一律改用入参 [base] 读取；SDK 的 setContext 仍传 Application（官方签名）。
     */
    fun sophix(app: Application, base: Context = app) {
        if (isDebuggable(base)) return        // 官方模板 if (!BuildConfig.DEBUG) 等价
        if (!hasServicesJson(base)) return    // 无凭据（离线 CI/未注入 secrets）→ 跳过
        runCatching {
            val cls = Class.forName("com.taobao.sophix.SophixManager")
            var mgr: Any = cls.getMethod("getInstance").invoke(null)
            fun chain(name: String, paramTypes: Array<Class<*>>, vararg args: Any?) {
                mgr = cls.getMethod(name, *paramTypes).invoke(mgr, *args)
            }
            chain("setContext", arrayOf(Application::class.java), app)
            chain(
                "setAppVersion", arrayOf(String::class.java),
                base.packageManager.getPackageInfo(base.packageName, 0).versionName ?: "1.0.0",
            )
            chain("setAesKey", arrayOf(String::class.java), null as String?)
            chain("setEnableDebug", arrayOf(java.lang.Boolean.TYPE), false)
            cls.getMethod("initialize").invoke(mgr)
            Unit
        }
        // 失败不崩：热修复是运维增强项，异常吞掉即可（EMAS 控制台可见拉取状态）
    }

    /**
     * C-27/C-09 EMAS 移动用户反馈 —— **永久缓接（空实现）**。
     *
     * lead 决策（C-09，2026-12-03）：alicloud-android-feedback AAR 会自动
     * merge RECORD_AUDIO / CAMERA / WRITE_EXTERNAL_STORAGE / READ_MEDIA_AUDIO
     * 四项隐私权限，违背 D-22「权限清单封闭」。**不要恢复此路径**。
     * 反馈入口已改走云函数 `auth` 的 `sendFeedback` action
     * （契约见 cloudfunctions/auth/README.md；UI 在 CloudScreen ⑤ 区块）。
     * 方法保留仅为兼容 ForgeApplication.onCreate 既有接线，调用无副作用。
     */
    fun feedback(app: Application) {
        // no-op（C-09）
    }

    private fun isDebuggable(ctx: Context): Boolean =
        (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
}
