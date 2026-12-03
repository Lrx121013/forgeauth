package com.lrxstudio.forgeauth.integration

import android.app.Application
import android.content.Context
import com.lrxstudio.forgeauth.data.cloud.CloudDI
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * EMAS 运维 SDK 收敛点（C-07 混合策略 / C-26 Sophix / C-27 反馈，
 * docs/EMAS-云服务配置教程.md §1、§5）。
 *
 * ══ ForgeApplication 接线（lead 执行；本文件是全部云侧初始化）══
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
 *         EmasInit.feedback(this) // C-27 反馈（默认关，内部自查开关）
 *     }
 * }
 * ```
 *
 * ── 为什么反射 ────────────────────────────────────────────────────────
 * EMAS SDK（com.aliyun.ams:alicloud-android-hotfix:3.4.2 /
 * alicloud-android-feedback:3.5.4）在 Maven Central **不存在**（已核实：
 * search.maven.org g:"com.aliyun.ams" numFound=0），仅在
 * https://maven.aliyun.com/repository/public 可解析 —— 启用需要
 * settings.gradle.kts 加仓库（lead 所有）+ app/build.gradle.kts 解注释
 * 依赖行（C-07 已就位）。反射让**离线 CI 与加仓库前的构建零风险**：
 * 依赖不在 → ClassNotFoundException → 静默跳过；依赖加上 → 立即生效，
 * 本文件一字不改。API 签名取自实际 AAR javap（3.4.2/3.5.4，非记忆）：
 *  - com.taobao.sophix.SophixManager: getInstance(); setContext(Application);
 *    setAppVersion(String); setAesKey(String); setEnableDebug(boolean);
 *    initialize(); queryAndLoadNewPatch()
 *  - com.alibaba.sdk.android.feedback.impl.FeedbackAPI:
 *    init(Application); openFeedbackActivity(); setLogEnabled(boolean)
 *
 * ── 安全跳过（离线 CI 无 secrets 也能构建+运行）───────────────────────
 * 无 assets/aliyun-emas-services.json（教程 §1.3 的 CI 注入产物）或
 * debug 包时，全部直接 return —— SDK 缺凭据会抛异常，绝不放进执行路径。
 */
object EmasInit {

    private const val SERVICES_JSON = "aliyun-emas-services.json"

    @Volatile private var feedbackReady = false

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
     * C-27 EMAS 移动用户反馈。调用时机：Application.onCreate（CloudDI.init 之后，
     * 需要读 [CloudPrefs.feedbackEnabled]）。**默认关**：开关关 → 不初始化。
     */
    fun feedback(app: Application) {
        if (!hasServicesJson(app)) return
        val enabled = runCatching {
            runBlocking { CloudDI.prefs.feedbackEnabled.first() }
        }.getOrDefault(false)
        if (!enabled) return
        runCatching {
            val api = Class.forName("com.alibaba.sdk.android.feedback.impl.FeedbackAPI")
            api.getMethod("init", Application::class.java).invoke(null, app)
            feedbackReady = true
            Unit
        }
    }

    /**
     * 打开反馈页（云屏/关于页入口调用）。
     * @return false = 未启用/未初始化（UI 提示「反馈未启用」，见教程 §1/§5）。
     */
    fun openFeedback(): Boolean {
        if (!feedbackReady) return false
        return runCatching {
            Class.forName("com.alibaba.sdk.android.feedback.impl.FeedbackAPI")
                .getMethod("openFeedbackActivity").invoke(null)
            true
        }.getOrDefault(false)
    }

    private fun isDebuggable(ctx: Context): Boolean =
        (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
}
