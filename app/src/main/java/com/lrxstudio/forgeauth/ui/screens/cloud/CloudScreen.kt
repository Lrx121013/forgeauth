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
import com.lrxstudio.forgeauth.data.cloud.SupabaseHttp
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
 * 云服务设置屏（C-12 Supabase 版；EMAS 版随 C-11 撤除）。
 *
 * 区块：
 *  ① 云同步开关（默认关）→ 关时 ③④ 置灰；②⑤ 不受门控（连接配置随时可改；
 *     反馈=C-10 裁决解耦，anon key 内置即 ready）
 *  ② 连接配置：Project URL / Anon Key 运行时覆盖（留空=内置默认，
 *     SupabaseConfig.DEFAULT_*）+「检测连通」（链路/ key / 表三连验）
 *  ③ 云账号：OTP 统一登录/注册（[CloudAuthSheet]）、登录态邮箱、退出
 *  ④ 上传/下载（D-25 冲突弹确认）+ 上次同步时间 + 自动拉取开关
 *  ⑤ 意见反馈（PostgREST feedbacks 插入，分类键 bug/idea/other，4KB 预检）
 *
 * 惰性禁用：表未创建（实测 404 PGRST205 → TABLE_MISSING）置 [tableMissing]，
 * 上传/下载/登录按钮保持置灰 + 指向教程 §3 SQL，直到「检测连通」通过。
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
    val savedUrl by prefs.projectUrl.collectAsState("")
    val savedKey by prefs.anonKey.collectAsState("")
    val email by prefs.email.collectAsState("")
    val loggedIn by prefs.loggedIn.collectAsState(false)
    val autoPull by prefs.autoPull.collectAsState(true)
    val lastPushAt by prefs.lastPushAt.collectAsState(0L)
    val lastPullAt by prefs.lastPullAt.collectAsState(0L)

    var urlInput by remember { mutableStateOf(savedUrl) }
    var keyInput by remember { mutableStateOf(savedKey) }
    LaunchedEffect(savedUrl) { if (urlInput.isEmpty()) urlInput = savedUrl }
    LaunchedEffect(savedKey) { if (keyInput.isEmpty()) keyInput = savedKey }

    var sheetOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var tableMissing by remember { mutableStateOf(false) }
    var conflictAt by remember { mutableStateOf<Pair<Long, Long>?>(null) }  // cloud, local
    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toast) { if (toast != null) { delay(2000); toast = null } }

    // C-12 反馈表单态
    var fbCat by remember { mutableStateOf(0) }
    var fbContent by remember { mutableStateOf("") }
    var fbBusy by remember { mutableStateOf(false) }

    /** 同步结果 → 可读文案；Conflict 转确认弹层，TABLE_MISSING 置灰按钮 */
    fun report(o: SyncOutcome) {
        busy = false
        when (o) {
            is SyncOutcome.Conflict -> conflictAt = o.cloudUpdatedAt to o.localUpdatedAt
            is SyncOutcome.Error -> {
                if (o.code == SupabaseHttp.TABLE_MISSING) tableMissing = true
                toast = ctx.getString(R.string.cloud_toast_failed) + "：" +
                    ctx.getString(cloudErrorRes(o.code))
            }
            else -> {
                tableMissing = false
                toast = ctx.getString(when (o) {
                    is SyncOutcome.Pushed -> R.string.cloud_toast_pushed
                    is SyncOutcome.Pulled -> R.string.cloud_toast_pulled
                    else -> R.string.cloud_toast_uptodate
                })
            }
        }
    }

    val dim = if (cloudEnabled) 1f else 0.4f
    val syncReady = cloudEnabled && loggedIn && !busy && !tableMissing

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
            // ══ ① 云同步开关（默认关，C-12）══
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

            // ══ ② 连接配置（留空=内置默认；随时可改，不受①门控）══
            ForgeSectionTitle(stringResource(R.string.cloud_section_conn))
            ForgeCard {
                Column(Modifier.fillMaxWidth().padding(ForgeSpacing.sp3)) {
                    Text(stringResource(R.string.cloud_conn_desc),
                        fontSize = ForgeType.fs12, color = cs.text3)
                    ForgeTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = stringResource(R.string.cloud_url_label),
                        placeholder = stringResource(R.string.cloud_url_ph),
                        singleLine = true,
                        keyboardType = KeyboardType.Uri,
                        modifier = Modifier.fillMaxWidth().padding(top = ForgeSpacing.sp2),
                    )
                    ForgeTextField(
                        value = keyInput,
                        onValueChange = { keyInput = it },
                        label = stringResource(R.string.cloud_key_label),
                        placeholder = stringResource(R.string.cloud_key_ph),
                        singleLine = true,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        onImeAction = {
                            scope.launch {
                                prefs.setProjectUrl(urlInput)
                                prefs.setAnonKey(keyInput)
                                toast = ctx.getString(R.string.cloud_toast_conn_saved)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = ForgeSpacing.sp1),
                    )
                    Row(
                        Modifier.padding(top = ForgeSpacing.sp2),
                        horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
                    ) {
                        ForgeButton(
                            text = stringResource(R.string.cloud_conn_check),
                            onClick = {
                                busy = true
                                scope.launch {
                                    toast = try {
                                        sync.checkSchema()
                                        tableMissing = false
                                        ctx.getString(R.string.cloud_toast_conn_ok)
                                    } catch (e: Exception) {
                                        val code = e.cloudCode()
                                        if (code == SupabaseHttp.TABLE_MISSING) tableMissing = true
                                        ctx.getString(R.string.cloud_toast_failed) + "：" +
                                            ctx.getString(cloudErrorRes(code))
                                    }
                                    busy = false
                                }
                            },
                            variant = ForgeButtonVariant.GHOST,
                            enabled = !busy,
                        )
                        ForgeButton(
                            text = stringResource(R.string.common_save),
                            onClick = {
                                scope.launch {
                                    prefs.setProjectUrl(urlInput)
                                    prefs.setAnonKey(keyInput)
                                    toast = ctx.getString(R.string.cloud_toast_conn_saved)
                                }
                            },
                            enabled = urlInput != savedUrl || keyInput != savedKey,
                        )
                    }
                    if (tableMissing) {
                        Text(stringResource(R.string.cloud_table_missing_hint),
                            fontSize = ForgeType.fs12, color = cs.error,
                            modifier = Modifier.padding(top = ForgeSpacing.sp2))
                    }
                }
            }

            // ══ ③ 云账号（OTP 统一注册/登录）══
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
                                busy = true
                                scope.launch {
                                    runCatching { cloud.auth.logout() }
                                    toast = ctx.getString(R.string.cloud_toast_logged_out)
                                    busy = false
                                }
                            },
                            variant = ForgeButtonVariant.GHOST,
                            enabled = !busy,
                        )
                    }
                } else {
                    ForgeSettingRow(onClick = if (cloudEnabled && !tableMissing) ({ sheetOpen = true }) else null) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.cloud_login_entry),
                                fontSize = ForgeType.fs16, color = cs.text1,
                                modifier = Modifier.alpha(dim * if (tableMissing) 0.4f else 1f))
                            Text(stringResource(R.string.cloud_login_entry_sub),
                                fontSize = ForgeType.fs12, color = cs.text3)
                        }
                    }
                }
            }

            // ══ ④ 手动上传 / 下载（D-25）══
            ForgeSectionTitle(stringResource(R.string.cloud_section_sync))
            ForgeCard {
                Column(Modifier.fillMaxWidth().padding(ForgeSpacing.sp3).alpha(dim)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2)) {
                        ForgeButton(
                            text = stringResource(R.string.cloud_upload),
                            onClick = {
                                busy = true
                                scope.launch { report(sync.manualPush()) }
                            },
                            enabled = syncReady,
                            modifier = Modifier.weight(1f),
                        )
                        ForgeButton(
                            text = stringResource(R.string.cloud_download),
                            onClick = {
                                busy = true
                                scope.launch { report(sync.manualPull()) }
                            },
                            variant = ForgeButtonVariant.GHOST,
                            enabled = syncReady,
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

            // ══ ⑤ 意见反馈（C-12 feedbacks 表；不受①门控，C-10 裁决延续）══
            val fbCats = listOf(
                stringResource(R.string.cloud_fb_cat_bug),
                stringResource(R.string.cloud_fb_cat_idea),
                stringResource(R.string.cloud_fb_cat_other),
            )
            val fbCatKeys = listOf("bug", "idea", "other")   // 上送稳定键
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
                    ForgeButton(
                        text = stringResource(R.string.cloud_fb_send),
                        onClick = {
                            fbBusy = true
                            scope.launch {
                                toast = try {
                                    sync.sendFeedback(fbCatKeys[fbCat], fbContent.trim())
                                    fbContent = ""
                                    ctx.getString(R.string.cloud_fb_sent)
                                } catch (e: Exception) {
                                    val code = e.cloudCode()
                                    if (code == SupabaseHttp.TABLE_MISSING) tableMissing = true
                                    ctx.getString(R.string.cloud_toast_failed) + "：" +
                                        ctx.getString(cloudErrorRes(code))
                                }
                                fbBusy = false
                            }
                        },
                        enabled = !fbBusy && fbContent.isNotBlank() && !tableMissing,
                        modifier = Modifier.fillMaxWidth().padding(top = ForgeSpacing.sp2),
                    )
                }
            }

            Text(stringResource(R.string.cloud_tutorial_ref),
                fontSize = ForgeType.fs12, color = cs.text3,
                modifier = Modifier.padding(top = ForgeSpacing.sp1))
        }
    }

    // ── OTP 登录/注册面板：成功即存会话并触发自动拉取（D-25）──
    CloudAuthSheet(
        visible = sheetOpen,
        onDismiss = { sheetOpen = false },
        onDone = { session ->
            sheetOpen = false
            if (session != null) {
                busy = true
                scope.launch { report(sync.autoPullIfNewer()) }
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

/** Supabase 错误码 → 可读资源（key 无效/表未建/限频/会话… 全部指向教程小节）。 */
internal fun cloudErrorRes(code: String): Int = when (code) {
    "NOT_READY" -> R.string.cloud_err_notready
    "KEY_BAD" -> R.string.cloud_err_keybad
    "TABLE_MISSING" -> R.string.cloud_err_table
    "URL_BAD" -> R.string.cloud_err_url
    "RESPONSE_BAD" -> R.string.cloud_err_response
    SupabaseHttp.NETWORK -> R.string.cloud_err_network
    "UNAUTHORIZED", "NOT_LOGGED_IN" -> R.string.cloud_err_session
    "FORBIDDEN" -> R.string.cloud_err_rls
    SupabaseHttp.RATE_LIMIT -> R.string.cloud_err_rate
    "OTP_EXPIRED" -> R.string.cloud_err_code_exp
    "OTP_INVALID", "CODE_WRONG", "CODE_MISSING", "BAD_PARAMS" -> R.string.cloud_err_code_bad
    "EMAIL_UNCONFIRMED" -> R.string.cloud_err_unconf
    "CLOUD_DISABLED" -> R.string.cloud_err_disabled
    "NO_REMOTE" -> R.string.cloud_err_noremote
    "KEY_LOST" -> R.string.cloud_err_keylost
    "DEK_MISMATCH" -> R.string.cloud_err_foreign
    "FEEDBACK_TOO_FREQUENT" -> R.string.cloud_fb_err_freq
    "CONTENT_TOO_LARGE" -> R.string.cloud_fb_err_big
    else -> R.string.cloud_err_generic
}

private fun fmtTime(ms: Long, ctx: android.content.Context): String =
    if (ms <= 0L) ctx.getString(R.string.cloud_never)
    else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
