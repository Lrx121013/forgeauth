package com.lrxstudio.forgeauth.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lrxstudio.forgeauth.ui.screens.add.AddScreen
import com.lrxstudio.forgeauth.ui.screens.cloud.CloudScreen
import com.lrxstudio.forgeauth.ui.screens.home.HomeScreen
import com.lrxstudio.forgeauth.ui.screens.lock.LockScreen
import com.lrxstudio.forgeauth.ui.screens.recycle.RecycleScreen
import com.lrxstudio.forgeauth.ui.screens.settings.SettingsScreen
import com.lrxstudio.forgeauth.ui.screens.stats.StatsScreen
import com.lrxstudio.forgeauth.ui.screens.wizard.WizardScreen
import com.lrxstudio.forgeauth.ui.state.ForgeViewModel

/** 路由表（单 Activity + navigation-compose） */
object Routes {
    const val SPLASH = "splash"
    const val WIZARD = "wizard"
    const val LOCK = "lock"
    const val HOME = "home"                          // 主屏；decoy 复用同构（D-18）
    const val ADD = "add?otpauth={otpauth}&tab={tab}&editId={editId}" // tab=scan|manual|import
    const val SETTINGS = "settings?decoyMode={decoyMode}" // C-01 精简设置页开关
    const val RECYCLE = "recycle"
    const val STATS = "stats"
    const val CLOUD = "cloud"                        // C-08 云服务设置屏（forge-cloud 追加）

    fun add(otpauth: String? = null, tab: String = "scan", editId: String? = null) =
        "add?otpauth=${otpauth ?: ""}&tab=$tab&editId=${editId ?: ""}"
    fun settings(decoy: Boolean) = "settings?decoyMode=$decoy"
}

@Composable
fun ForgeNavHost(
    pendingOtpauth: String? = null,   // MainActivity 收到的 otpauth:// / SEND 深链
    pendingCommand: String? = null,   // ShortcutHandler.Command 名（scan|search|lock）
    nav: NavHostController = rememberNavController(),
    vm: ForgeViewModel = viewModel(),
) {
    val session by vm.session.collectAsState()
    val security by vm.security.collectAsState()

    // 根路由裁决：首启未完成向导 → 向导；已完成且锁定 → 锁屏
    val wizardKnown = session.wizardDone ?: security.wizardDone
    LaunchedEffect(wizardKnown, session.locked) {
        val start = when {
            !wizardKnown && !session.locked -> null        // 向导进行中
            !wizardKnown -> Routes.WIZARD
            session.locked -> Routes.LOCK
            else -> null
        }
        if (start != null) nav.navigate(start) {
            popUpTo(0) { inclusive = true }                 // 清栈根
        }
    }

    // 深链：解锁后自动跳添加页（ShortcutHandler 的 UI 侧消化）
    LaunchedEffect(pendingOtpauth, session.locked) {
        if (pendingOtpauth != null && !session.locked) {
            nav.navigate(Routes.add(pendingOtpauth))
        }
    }

    // forgeauth:// 捷径指令：解锁后路由（lock 由 Activity 即时上锁走上方根裁决）
    LaunchedEffect(pendingCommand, session.locked) {
        if (session.locked || pendingCommand == null) return@LaunchedEffect
        when (pendingCommand) {
            "SCAN" -> nav.navigate(Routes.add(tab = "scan"))
            "SEARCH" -> nav.navigate(Routes.HOME)
            else -> Unit
        }
    }

    NavHost(navController = nav, startDestination = Routes.SPLASH) {
        composable(Routes.SPLASH) { /* 根裁决中的空帧（不闪 UI） */ }

        composable(Routes.WIZARD) {
            WizardScreen(vm = vm, nav = nav)
        }
        composable(Routes.LOCK) {
            LockScreen(vm = vm, nav = nav)
        }
        composable(Routes.HOME) {
            HomeScreen(vm = vm, nav = nav)
        }
        composable(
            route = Routes.ADD,
            arguments = listOf(
                navArgument("otpauth") { type = NavType.StringType; defaultValue = "" },
                navArgument("tab") { type = NavType.StringType; defaultValue = "scan" },
                navArgument("editId") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            AddScreen(
                vm = vm,
                nav = nav,
                initialOtpauth = entry.arguments?.getString("otpauth")
                    ?.ifEmpty { null } ?: pendingOtpauth,
                initialTab = entry.arguments?.getString("tab") ?: "scan",
                editId = entry.arguments?.getString("editId")?.ifEmpty { null },
            )
        }
        composable(
            route = Routes.SETTINGS,
            arguments = listOf(
                navArgument("decoyMode") { type = NavType.StringType; defaultValue = "false" },
            ),
        ) { entry ->
            SettingsScreen(
                vm = vm,
                nav = nav,
                // C-01：伪装库内进入设置 → decoyMode=true → SettingsFilter 精简
                decoyMode = entry.arguments?.getString("decoyMode") == "true",
            )
        }
        composable(Routes.RECYCLE) { RecycleScreen(vm = vm, nav = nav) }
        composable(Routes.STATS) { StatsScreen(vm = vm, nav = nav) }
        // C-08 云服务（forge-cloud 追加；设置页入口由 lead 接线后跳这里）
        composable(Routes.CLOUD) { CloudScreen(vm = vm, nav = nav) }
    }
}
