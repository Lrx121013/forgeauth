package com.lrxstudio.forgeauth

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lrxstudio.forgeauth.ui.nav.ForgeNavHost
import com.lrxstudio.forgeauth.ui.state.AppBridge
import com.lrxstudio.forgeauth.ui.state.ForgeViewModel
import com.lrxstudio.forgeauth.ui.state.IntegrationHooks
import com.lrxstudio.forgeauth.ui.theme.ForgeAppTheme
import java.util.Locale

/**
 * 单 Activity 入口（D-03）。
 * - 深链：otpauth:// VIEW、SEND text/plain、forgeauth:// 自有动作
 *   → 优先 integration.ShortcutHandler（TODO 边界，见 AppBridge），未接通时 UI 兜底。
 * - FLAG_SECURE：防截屏开关驱动（spec §5，Dlp.kt 归属 data 侧，接通后替换）。
 */
class MainActivity : ComponentActivity() {

    /** 快照状态：解锁后 NavHost 的 LaunchedEffect 依赖它自动跳添加页 */
    private var pendingOtpauth by mutableStateOf<String?>(null)
    private var pendingAction: String? = null   // "scan" | "search" | "lock"（App 捷径，归 ShortcutHandler）

    override fun attachBaseContext(newBase: android.content.Context) {
        // D-05 语言覆盖（null=跟随系统）；变更处（设置/向导）触发 recreate
        val tag = runCatching { AppBridge.settings.security.value.languageTag }.getOrNull()
        super.attachBaseContext(I18n.apply(newBase, tag))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent, onCreate = true)
        applyDlp()

        setContent {
            val vm: ForgeViewModel = viewModel()
            val appearance by vm.appearance.collectAsState()
            ForgeAppTheme(appearance = appearance) {
                ForgeNavHost(pendingOtpauth = pendingOtpauth, vm = vm)
            }
            // App 捷径动作 → integration.ShortcutHandler（TODO S-08 对接；
            // 当前 ShortcutHandler 通过 pendingAction 记录，未落盘时由深链兜底）
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent, onCreate = false)
        applyDlp()
    }

    override fun onResume() {
        super.onResume()
        // TODO(S-08 对接)：data 层就绪后改为「回前台按 autoLock 策略重新上锁」
        applyDlp()
    }

    private fun applyDlp() {
        val enabled = runCatching { AppBridge.settings.security.value.blockScreenshots }.getOrDefault(true)
        IntegrationHooks.applyDlp(this, enabled)
    }

    /** 解析三类入口 intent；返回是否已被 ShortcutHandler 消化 */
    private fun handleIntent(intent: Intent?, onCreate: Boolean): Boolean {
        if (intent == null) return false
        // 1) App 捷径（forge_shortcuts.xml 的 shortcut id 经 EXTRA 传入）
        intent.getStringExtra("shortcut_action")?.let { pendingAction = it }
        // 2) otpauth:// VIEW
        if (intent.action == Intent.ACTION_VIEW && intent.data?.scheme == "otpauth") {
            pendingOtpauth = intent.dataString
            return true
        }
        // 3) forgeauth:// 自有深链（如 forgeauth://add?otpauth=...）
        if (intent.action == Intent.ACTION_VIEW && intent.data?.scheme == "forgeauth") {
            intent.data?.getQueryParameter("otpauth")?.let { pendingOtpauth = Uri.decode(it) }
                ?: run { pendingAction = intent.data?.host }
            return true
        }
        // 4) SEND text/plain：内容可能是 otpauth URI 或批量 URI 文本
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            if (text.contains("otpauth://")) {
                pendingOtpauth = text.substringAfterLast("otpauth://").let { "otpauth://$it" }
                    .lineSequence().firstOrNull()?.trim()
            } else if (text.isNotBlank()) {
                pendingOtpauth = null
                pendingAction = "import_text"
            }
            return true
        }
        return false
    }
}

/** per-app locale 工具（D-05；values/values-en 由资源限定符驱动） */
object I18n {
    fun tag(system: String): String = when (Locale.getDefault().language) {
        "zh" -> "zh"
        else -> system // "en"
    }

    fun apply(ctx: android.content.Context, languageTag: String?): android.content.Context {
        if (languageTag == null) return ctx // 跟随系统
        val locale = Locale(languageTag)
        Locale.setDefault(locale)
        val cfg = android.content.res.Configuration(ctx.resources.configuration)
        cfg.setLocale(locale)
        return ctx.createConfigurationContext(cfg)
    }
}
