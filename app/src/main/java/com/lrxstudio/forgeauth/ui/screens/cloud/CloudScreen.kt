package com.lrxstudio.forgeauth.ui.screens.cloud

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.lrxstudio.forgeauth.R
import com.lrxstudio.forgeauth.data.cloud.HttpAuthApi
import com.lrxstudio.forgeauth.data.cloud.SyncOutcome
import com.lrxstudio.forgeauth.ui.state.AppBridge
import com.lrxstudio.forgeauth.ui.state.ForgeViewModel
import com.lrxstudio.forgeauth.ui.theme.ForgeButton
import com.lrxstudio.forgeauth.ui.theme.ForgeButtonVariant
import com.lrxstudio.forgeauth.ui.theme.ForgeCard
import com.lrxstudio.forgeauth.ui.theme.ForgeDimens
import com.lrxstudio.forgeauth.ui.theme.ForgeDialog
import com.lrxstudio.forgeauth.ui.theme.ForgeSectionTitle
import com.lrxstudio.forgeauth.ui.theme.ForgeSegmented
import com.lrxstudio.forgeauth.ui.theme.ForgeSettingRow
import com.lrxstudio.forgeauth.ui.theme.ForgeSpacing
import com.lrxstudio.forgeauth.ui.theme.ForgeSwitch
import com.lrxstudio.forgeauth.ui.theme.ForgeTextField
import com.lrxstudio.forgeauth.ui.theme.ForgeTopBar
import com.lrxstudio.forgeauth.ui.theme.ForgeType
import com.lrxstudio.forgeauth.ui.theme.forgeCardShape
import com.lrxstudio.forgeauth.ui.theme.forgeColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 云服务设置屏（C-06/C-08，教程 §3.6；forge-cloud 独占目录）。
 *
 * 结构（沿用设置屏 Forge* 组件族与 §7 数值约定）：
 *  ① 云同步开关（默认关，C-07）→ 关时下方功能置灰（alpha+onClick=null）、入口保留指向教程
 *  ② 网关地址（EMAS 云函数 HTTP 触发地址，教程 §3.5）+ 连通检测
 *  ③ 云账号：注册 / 登录（[CloudAuthSheet]）、登录态、退出登录
 *  ④ 手动上传 / 手动下载（D-25：云端较旧 → 弹确认后 force 覆盖）+ 上次同步时间 + 自动拉取开关
 *  ⑤ 意见反馈（C-09：云函数 sendFeedback 表单，替代 EMAS feedback SDK，
 *     不申请任何系统权限；允许匿名、登录自动署名）
 *
 * 数据流：AppBridge.cloud（CloudDI 装配）→ EmaasSyncProvider → HttpAuthApi。
 * 账本永不明文出手机（C-06 红线；DEK 加解密在 EmaasSyncProvider 内完成）。
 */
@Composable
fun CloudScreen(vm: ForgeViewModel, nav: NavHostController) {
    val cs = forgeColors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val cloud = AppBridge.cloud
    val prefs = cloud.prefs
    val sync = cloud.sync

    val cloudEnabled by prefs.cloudEnabled.collectAsState(false)
    val savedGateway by prefs.gatewayUrl.collectAsState("")
    val email by prefs.email.collectAsState("")
    val loggedIn by prefs.loggedIn.collectAsState(false)
    val autoPull by prefs.autoPull.collectAsState(true)
    val lastPushAt by prefs.lastPushAt.collectAsState(0L)
    val lastPullAt by prefs.lastPullAt.collectAsState(0L)

    var gatewayInput by remember { mutableStateOf(savedGateway) }
    // DataStore 首帧可能还是默认空值 → 到达后回填（用户没输入时才覆盖）
    LaunchedEffect(savedGateway) { if (gatewayInput.isEmpty()) gatewayInput = savedGateway }

    var sheetOpen by remember { mutableStateOf(false) }
    var authMode by remember { mutableStateOf(1) }          // 0 注册 / 1 验证码登录 / 2 密码登录
    var busy by remember { mutableStateOf(false) }
    var conflictAt by remember { mutableStateOf<Pair<Long, Long>?>(null) }  // cloud, local
    var toast by remember { mutableStateOf<String?>(null) }
    // C-09 反馈表单态
    var fbCat by remember { mutableStateOf(0) }
    var fbContent by remember { mutableStateOf("") }
    var fbContact by remember { mutableStateOf("") }
    var fbBusy by remember { mutableStateOf(false) }
    LaunchedEffect(toast) { if (toast != null) { delay(2000); toast = null } }

    /** 同步结果 → 可读文案；Conflict 转给确认弹层 */
    fun report(o: SyncOutcome) {
        busy = false
        when (o) {
            is SyncOutcome.Conflict -> conflictAt = o.cloudUpdatedAt to o.localUpdatedAt
            is SyncOutcome.Error -> toast = ctx.getString(R.string.cloud_toast_failed) + "：" +
                ctx.getString(cloudErrorRes(o.code))
            else -> toast = when (o) {
                is SyncOutcome.Pushed -> ctx.getString(R.string.cloud_toast_pushed)
                is SyncOutcome.Pulled -> ctx.getString(R.string.cloud_toast_pulled)
                else -> ctx.getString(R.string.cloud_toast_uptodate)
            }
        }
    }

    val dim = if (cloudEnabled) 1f else 0.4f

    Column(Modifier.fillMaxSize().background(cs.background)) {
        ForgeTopBar(
            title = stringResource(R.string.cloud_title),
            subtitle = stringResource(R.string.cloud_subtitle),
            onBack = { nav.popBackStack() },
        )

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ForgeSpacing.sp3)
                .padding(bottom = ForgeSpacing.sp6),
            verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp1),
        ) {
            // ══ ① 云同步开关（默认关）══
            ForgeSectionTitle(stringResource(R.string.cloud_section_service))
            ForgeCard {
                ForgeSettingRow {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.cloud_switch_label),
                            fontSize = ForgeType.fs16, color = cs.text1)
                        Text(
                            if (cloudEnabled) stringResource(R.string.cloud_switch_desc_on)
                            else stringResource(R.string.cloud_switch_desc_off),
                            fontSize = ForgeType.fs12, color = cs.text3,
                        )
                    }
                    ForgeSwitch(checked = cloudEnabled, onCheckedChange = {
                        scope.launch { prefs.setCloudEnabled(it) }
                    })
                }
            }
            if (!cloudEnabled) {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = ForgeSpacing.sp1)
                        .clip(forgeCardShape())
                        .background(cs.card2.copy(alpha = 0.6f))
                        .padding(ForgeSpacing.sp3),
                ) {
                    Text(stringResource(R.string.cloud_off_hint),
                        fontSize = ForgeType.fs12, color = cs.text2)
                }
            }

            // ══ ② 网关地址 ══
            ForgeSectionTitle(stringResource(R.string.cloud_section_gateway))
            ForgeCard {
                Column(Modifier.fillMaxWidth().padding(ForgeSpacing.sp3).alpha(dim)) {
                    ForgeTextField(
                        value = gatewayInput,
                        onValueChange = { if (cloudEnabled) gatewayInput = it },
                        label = stringResource(R.string.cloud_gateway_label),
                        placeholder = stringResource(R.string.cloud_gateway_ph),
                        singleLine = true,
                        imeAction = ImeAction.Done,
                        onImeAction = {
                            if (cloudEnabled) scope.launch {
                                prefs.setGatewayUrl(gatewayInput)
                                toast = ctx.getString(R.string.cloud_toast_gateway_saved)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        Modifier.padding(top = ForgeSpacing.sp2),
                        horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
                    ) {
                        ForgeButton(
                            text = stringResource(R.string.cloud_gateway_check),
                            onClick = {
                                busy = true
                                scope.launch {
                                    toast = try {
                                        cloud.api.checkGateway()
                                        ctx.getString(R.string.cloud_toast_gateway_ok)
                                    } catch (e: Exception) {
                                        val code = (e as? HttpAuthApi.CloudApiException)?.code
                                            ?: HttpAuthApi.ERR_NETWORK
                                        ctx.getString(R.string.cloud_toast_failed) + "：" +
                                            ctx.getString(cloudErrorRes(code))
                                    }
                                    busy = false
                                }
                            },
                            variant = ForgeButtonVariant.GHOST,
                            enabled = cloudEnabled && !busy && gatewayInput.isNotBlank(),
                        )
                        ForgeButton(
                            text = stringResource(R.string.common_save),
                            onClick = {
                                scope.launch {
                                    prefs.setGatewayUrl(gatewayInput)
                                    toast = ctx.getString(R.string.cloud_toast_gateway_saved)
                                }
                            },
                            enabled = cloudEnabled && gatewayInput != savedGateway,
                        )
                    }
                }
            }

            // ══ ③ 云账号 ══
            ForgeSectionTitle(stringResource(R.string.cloud_section_account))
            ForgeCard {
                if (loggedIn) {
                    ForgeSettingRow {
                        Column(Modifier.weight(1f)) {
                            Text(email.ifEmpty { stringResource(R.string.cloud_logged_in_anon) },
                                fontSize = ForgeType.fs16, color = cs.text1)
                            Text(stringResource(R.string.cloud_logged_in),
                                fontSize = ForgeType.fs12, color = cs.text3)
                        }
                        ForgeButton(
                            text = stringResource(R.string.cloud_logout),
                            onClick = {
                                scope.launch { prefs.logout() }
                                toast = ctx.getString(R.string.cloud_toast_logged_out)
                            },
                            variant = ForgeButtonVariant.GHOST,
                            enabled = !busy,
                        )
                    }
                } else {
                    ForgeSettingRow(onClick = if (cloudEnabled) ({ authMode = 1; sheetOpen = true }) else null) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.cloud_login_entry),
                                fontSize = ForgeType.fs16, color = cs.text1,
                                modifier = Modifier.alpha(dim))
                            Text(stringResource(R.string.cloud_login_entry_sub),
                                fontSize = ForgeType.fs12, color = cs.text3)
                        }
                    }
                    ForgeSettingRow(onClick = if (cloudEnabled) ({ authMode = 0; sheetOpen = true }) else null) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.cloud_register_entry),
                                fontSize = ForgeType.fs16, color = cs.text1,
                                modifier = Modifier.alpha(dim))
                            Text(stringResource(R.string.cloud_register_entry_sub),
                                fontSize = ForgeType.fs12, color = cs.text3)
                        }
                    }
                }
            }

            // ══ ④ 手动上传 / 下载（D-25）══
            ForgeSectionTitle(stringResource(R.string.cloud_section_sync))
            ForgeCard {
                Column(Modifier.fillMaxWidth().padding(ForgeSpacing.sp3).alpha(dim)) {
                    val act = cloudEnabled && loggedIn && !busy
                    Row(horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2)) {
                        ForgeButton(
                            text = stringResource(R.string.cloud_upload),
                            onClick = {
                                busy = true
                                scope.launch { report(sync.manualPush()) }
                            },
                            enabled = act,
                            modifier = Modifier.weight(1f),
                        )
                        ForgeButton(
                            text = stringResource(R.string.cloud_download),
                            onClick = {
                                busy = true
                                scope.launch { report(sync.manualPull()) }
                            },
                            variant = ForgeButtonVariant.GHOST,
                            enabled = act,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        stringResource(R.string.cloud_last_sync,
                            fmtTime(maxOf(lastPushAt, lastPullAt), ctx)),
                        fontSize = ForgeType.fs12, color = cs.text3,
                        modifier = Modifier.padding(top = ForgeSpacing.sp2),
                    )
                }
            }
            ForgeCard {
                ForgeSettingRow {
                    Column(Modifier.weight(1f).alpha(dim)) {
                        Text(stringResource(R.string.cloud_autopull),
                            fontSize = ForgeType.fs16, color = cs.text1)
                        Text(stringResource(R.string.cloud_autopull_sub),
                            fontSize = ForgeType.fs12, color = cs.text3)
                    }
                    ForgeSwitch(checked = autoPull, onCheckedChange = {
                        if (cloudEnabled) scope.launch { prefs.setAutoPull(it) }
                    })
                }
            }

            // ══ ⑤ 意见反馈（C-09：云函数 sendFeedback，不依赖 EMAS feedback SDK）══
            // 走网关即可用（允许匿名；已登录自动署名）。4KB/60s 限频由服务端裁决，
            // 本端只做长度预检与按钮置灰。
            val fbCats = listOf(
                stringResource(R.string.cloud_fb_cat_bug),
                stringResource(R.string.cloud_fb_cat_idea),
                stringResource(R.string.cloud_fb_cat_other),
            )
            val fbCatKeys = listOf("bug", "idea", "other")   // 上送稳定键（邮件/留档不随 UI 语言变）
            ForgeSectionTitle(stringResource(R.string.cloud_section_feedback))
            ForgeCard {
                Column(Modifier.fillMaxWidth().padding(ForgeSpacing.sp3)) {
                    Text(stringResource(R.string.cloud_fb_desc),
                        fontSize = ForgeType.fs12, color = cs.text3)
                    Row(
                        Modifier.padding(top = ForgeSpacing.sp2)
                            .fillMaxWidth().height(ForgeDimens.segH),
                        horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
                    ) {
                        ForgeSegmented(
                            options = fbCats,
                            selectedIndex = fbCat,
                            onSelect = { fbCat = it },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    ForgeTextField(
                        value = fbContent,
                        onValueChange = { if (it.length <= 4096) fbContent = it },
                        label = stringResource(R.string.cloud_fb_content),
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth().padding(top = ForgeSpacing.sp2),
                    )
                    Text(
                        stringResource(R.string.cloud_fb_counter, fbContent.length),
                        fontSize = ForgeType.fs12,
                        color = if (fbContent.isBlank() || fbContent.length > 4096) cs.error else cs.text3,
                    )
                    ForgeTextField(
                        value = fbContact,
                        onValueChange = { fbContact = it },
                        label = stringResource(R.string.cloud_fb_contact),
                        placeholder = stringResource(R.string.cloud_fb_contact_ph),
                        singleLine = true,
                        keyboardType = KeyboardType.Text,
                        modifier = Modifier.fillMaxWidth().padding(top = ForgeSpacing.sp1),
                    )
                    ForgeButton(
                        text = stringResource(R.string.cloud_fb_send),
                        onClick = {
                            fbBusy = true
                            scope.launch {
                                val res = runCatching {
                                    cloud.api.sendFeedback(
                                        category = fbCatKeys[fbCat],
                                        content = fbContent.trim(),
                                        contact = fbContact.trim(),
                                        token = prefs.tokenOnce(),
                                    )
                                }
                                res.onSuccess {
                                    fbContent = ""; fbContact = ""
                                    toast = ctx.getString(R.string.cloud_fb_sent)
                                }.onFailure { e ->
                                    val code = (e as? HttpAuthApi.CloudApiException)?.code
                                        ?: HttpAuthApi.ERR_NETWORK
                                    toast = ctx.getString(cloudErrorRes(code))
                                }
                                fbBusy = false
                            }
                        },
                        enabled = !fbBusy && fbContent.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().padding(top = ForgeSpacing.sp2),
                    )
                }
            }

            Text(stringResource(R.string.cloud_tutorial_ref),
                fontSize = ForgeType.fs12, color = cs.text3,
                modifier = Modifier.padding(top = ForgeSpacing.sp1))
        }
    }

    // ── 注册/登录面板 ──
    CloudAuthSheet(
        visible = sheetOpen,
        mode = authMode,
        onModeChange = { authMode = it },
        onDismiss = { sheetOpen = false },
        onDone = { session ->
            sheetOpen = false
            if (session != null) {
                busy = true
                scope.launch { report(sync.onLoggedIn(session.token, session.email)) }
            }
        },
    )

    // ── D-25 冲突确认：云端比本地旧 ──
    conflictAt?.let { (cloudMs, localMs) ->
        ForgeDialog(
            visible = true,
            onDismiss = { conflictAt = null },
            title = stringResource(R.string.cloud_conflict_title),
            text = stringResource(R.string.cloud_conflict_body, fmtTime(cloudMs, ctx), fmtTime(localMs, ctx)),
            confirmLabel = stringResource(R.string.cloud_conflict_force),
            danger = true,
            onConfirm = {
                conflictAt = null
                busy = true
                scope.launch {
                    val o = sync.manualPull(force = true)
                    busy = false
                    toast = when (o) {
                        is SyncOutcome.Pulled -> ctx.getString(R.string.cloud_toast_pulled)
                        is SyncOutcome.Error -> ctx.getString(R.string.cloud_toast_failed) + "：" +
                            ctx.getString(cloudErrorRes(o.code))
                        else -> ctx.getString(R.string.cloud_toast_uptodate)
                    }
                }
            },
        )
    }

    // ── toast（与 SettingsScreen 同款样式）──
    toast?.let { msg ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Box(
                Modifier
                    .padding(bottom = 120.dp)
                    .clip(forgeCardShape())
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = ForgeSpacing.sp3, vertical = ForgeSpacing.sp2),
            ) { Text(msg, fontSize = ForgeType.fs12, color = Color.White) }
        }
    }
}

/** 云函数/网络错误码 → 可读资源（无云环境降级全靠这里，指向教程）。 */
internal fun cloudErrorRes(code: String): Int = when (code) {
    "CODE_TOO_FREQUENT" -> R.string.cloud_err_freq
    "CODE_EXPIRED" -> R.string.cloud_err_expired
    "CODE_WRONG", "CODE_MISSING" -> R.string.cloud_err_code_bad
    "EMAIL_TAKEN" -> R.string.cloud_err_taken
    "EMAIL_UNKNOWN" -> R.string.cloud_err_unknown
    "BAD_PASSWORD" -> R.string.cloud_err_pass
    "TOKEN_INVALID", "NOT_LOGGED_IN" -> R.string.cloud_err_session
    "CLOUD_DISABLED" -> R.string.cloud_err_disabled
    "NO_REMOTE_VAULT" -> R.string.cloud_err_noremote
    "KEY_LOST" -> R.string.cloud_err_keylost
    "PAYLOAD_TOO_LARGE" -> R.string.cloud_err_toobig
    "FEEDBACK_TOO_FREQUENT" -> R.string.cloud_fb_err_freq
    "CONTENT_TOO_LARGE" -> R.string.cloud_fb_err_big
    "GATEWAY_BAD", "RESPONSE_BAD" -> R.string.cloud_err_gateway
    "NETWORK" -> R.string.cloud_err_network
    "SMTP_NOT_CONFIGURED", "SMTP_FAIL" -> R.string.cloud_err_smtp
    "DB_NOT_CONFIGURED", "BAD_CONFIG" -> R.string.cloud_err_config
    else -> R.string.cloud_err_generic
}

private fun fmtTime(ms: Long, ctx: android.content.Context): String =
    if (ms <= 0L) ctx.getString(R.string.cloud_never)
    else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
