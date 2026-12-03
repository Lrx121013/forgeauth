package com.lrxstudio.forgeauth

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lrxstudio.forgeauth.integration.ShortcutHandler
import com.lrxstudio.forgeauth.ui.nav.ForgeNavHost
import com.lrxstudio.forgeauth.ui.state.AppBridge
import com.lrxstudio.forgeauth.ui.state.ForgeViewModel
import com.lrxstudio.forgeauth.ui.state.IntegrationHooks
import com.lrxstudio.forgeauth.ui.theme.ForgeAppTheme
import java.util.Locale

/**
 * 单 Activity 入口（D-03）。
 * 深链/捷径（S-08 对接完成）：
 * - forgeauth://scan|search|lock → integration.ShortcutHandler.parse（裁决清单 ③）
 * - otpauth:// VIEW / SEND text/plain → IntegrationHooks.extractOtpauth → 添加页预填
 * - FLAG_SECURE → integration.Dlp（onCreate/onResume 双挂）
 */
class MainActivity : FragmentActivity() { // FragmentActivity：androidx.biometric 要求


    /** 快照状态：NavHost 依赖它做解锁后的延迟路由 */
    private var pendingOtpauth by mutableStateOf<String?>(null)
    private var pendingCommand by mutableStateOf<ShortcutHandler.Command?>(null)

    override fun attachBaseContext(newBase: android.content.Context) {
        // D-05 语言覆盖；data 未装配时（首帧前理论上已 init）异常按跟随系统
        val tag = runCatching {
            AppBridge.settings.security.value.languageTag
        }.getOrNull()
        super.attachBaseContext(I18n.apply(newBase, tag))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        applyDlp()

        setContent {
            val vm: ForgeViewModel = viewModel()
            val appearance by vm.appearance.collectAsState()
            ForgeAppTheme(appearance = appearance) {
                ForgeNavHost(
                    pendingOtpauth = pendingOtpauth,
                    pendingCommand = pendingCommand?.name,
                    vm = vm,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
        applyDlp()
        // lock 捷径即时生效（磁贴/shortcuts 同链）
        if (pendingCommand == ShortcutHandler.Command.LOCK) {
            pendingCommand = null
            IntegrationHooks.globalLock().lock()
        }
    }

    override fun onResume() {
        super.onResume()
        applyDlp()
    }

    private fun applyDlp() {
        val enabled = runCatching { AppBridge.settings.security.value.blockScreenshots }
            .getOrDefault(true)
        IntegrationHooks.onResumeSecure(this, enabled)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val cmd = IntegrationHooks.parseCommand(intent)
        if (cmd != ShortcutHandler.Command.NO_OP) pendingCommand = cmd
        pendingOtpauth = IntegrationHooks.extractOtpauth(intent) ?: pendingOtpauth
    }
}

/** per-app locale 工具（D-05；values/values-en 由资源限定符驱动） */
object I18n {
    fun apply(ctx: android.content.Context, languageTag: String?): android.content.Context {
        if (languageTag.isNullOrEmpty()) return ctx // 跟随系统
        val locale = Locale(languageTag)
        Locale.setDefault(locale)
        val cfg = android.content.res.Configuration(ctx.resources.configuration)
        cfg.setLocale(locale)
        return ctx.createConfigurationContext(cfg)
    }
}
