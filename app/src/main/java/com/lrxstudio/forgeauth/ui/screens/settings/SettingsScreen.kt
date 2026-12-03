package com.lrxstudio.forgeauth.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.lrxstudio.forgeauth.R
import com.lrxstudio.forgeauth.ui.nav.Routes
import com.lrxstudio.forgeauth.ui.screens.wizard.ThemePreviewCard
import com.lrxstudio.forgeauth.ui.state.AppBridge
import com.lrxstudio.forgeauth.ui.state.DataSettingsBridge
import com.lrxstudio.forgeauth.ui.state.ForgeViewModel
import com.lrxstudio.forgeauth.ui.theme.AccentPalette
import com.lrxstudio.forgeauth.ui.theme.ForgeBottomSheet
import com.lrxstudio.forgeauth.ui.theme.ForgeButton
import com.lrxstudio.forgeauth.ui.theme.ForgeButtonVariant
import com.lrxstudio.forgeauth.ui.theme.ForgeCard
import com.lrxstudio.forgeauth.ui.theme.ForgeDimens
import com.lrxstudio.forgeauth.ui.theme.ForgeDialog
import com.lrxstudio.forgeauth.ui.theme.ForgePressable
import com.lrxstudio.forgeauth.ui.theme.ForgeSegmented
import com.lrxstudio.forgeauth.ui.theme.ForgeSettingRow
import com.lrxstudio.forgeauth.ui.theme.ForgeSheetTitle
import com.lrxstudio.forgeauth.ui.theme.ForgeSpacing
import com.lrxstudio.forgeauth.ui.theme.ForgeSwitch
import com.lrxstudio.forgeauth.ui.theme.ForgeSectionTitle
import com.lrxstudio.forgeauth.ui.theme.ForgeTextField
import com.lrxstudio.forgeauth.ui.theme.ForgeType
import com.lrxstudio.forgeauth.ui.theme.MotionKind
import com.lrxstudio.forgeauth.ui.theme.ModeKind
import com.lrxstudio.forgeauth.ui.theme.ThemeKind
import com.lrxstudio.forgeauth.ui.theme.forgeCardShape
import com.lrxstudio.forgeauth.ui.theme.forgeColors
import kotlinx.coroutines.launch

/**
 * 设置主页（原型 #scr-theme 结构 = spec §7 主题设置屏；全量设置见任务清单）。
 * decoyMode=true → C-01 精简：条目可见性只经 SettingsFilter 判定（裁决单列逻辑）。
 */
@Composable
fun SettingsScreen(vm: ForgeViewModel, nav: NavHostController, decoyMode: Boolean) {
    val cs = forgeColors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val appearance by vm.appearance.collectAsState()
    val security by vm.security.collectAsState()

    fun hidden(e: SettingsEntry) = decoyMode && e.isHiddenInDecoyMode()

    // 各弹层可见性
    var pinSheet by remember { mutableStateOf(false) }
    var decoySheet by remember { mutableStateOf(false) }
    var mnemonicSheet by remember { mutableStateOf(false) }
    var resetDialog by remember { mutableStateOf(false) }
    var dlpWarnDialog by remember { mutableStateOf(false) }
    var exportEncSheet by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(toast) { if (toast != null) { kotlinx.coroutines.delay(1800); toast = null } }

    // SAF 启动器（§5：备份走系统文件选择器）
    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.pendingExport?.let { bytes ->
            runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } }
                .onSuccess { toast = ctx.getString(R.string.backup_done) }
                .onFailure { toast = ctx.getString(R.string.backup_failed) }
        }
        vm.pendingExport = null
    }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFrom(uri) { ok, _ ->
            toast = ctx.getString(if (ok) R.string.backup_import_done else R.string.backup_failed)
        }
    }

    Column(Modifier.fillMaxSize().background(cs.background)) {
        com.lrxstudio.forgeauth.ui.theme.ForgeTopBar(
            title = stringResource(R.string.settings_title),
            subtitle = if (decoyMode) null else stringResource(R.string.settings_subtitle),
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
            // ══ 主题（A-07 三渲染树即时切换，不重建数据层）══
            ForgeSectionTitle(stringResource(R.string.settings_theme_section))
            ForgeCard {
                Column(Modifier.fillMaxWidth().padding(ForgeSpacing.sp2)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2)) {
                        ThemeKind.entries.forEach { kind ->
                            ThemePreviewCard(
                                kind = kind,
                                selected = appearance.themeKind == kind,
                                modifier = Modifier.weight(1f),
                                onClick = { vm.setAppearance(appearance.copy(themeKind = kind)) },
                            )
                        }
                    }
                }
            }

            // 外观模式：亮/暗/跟随（段控件 36/热区 44）
            ForgeSectionTitle(stringResource(R.string.settings_mode_section))
            ForgeCard {
                ForgeSettingRow {
                    Text(stringResource(R.string.settings_mode_row), Modifier.weight(1f),
                        fontSize = ForgeType.fs16, color = cs.text1)
                    ForgeSegmented(
                        options = listOf(
                            stringResource(R.string.mode_light),
                            stringResource(R.string.mode_dark),
                            stringResource(R.string.mode_auto),
                        ),
                        selectedIndex = appearance.mode.ordinal,
                        onSelect = { vm.setAppearance(appearance.copy(mode = ModeKind.entries[it])) },
                        modifier = Modifier.size(width = 180.dp, height = ForgeDimens.segH),
                    )
                }
            }

            // 强调色 6 色板（44×44；「跟随主题」渐变首位）
            ForgeSectionTitle(stringResource(R.string.settings_accent_section))
            ForgeCard {
                ForgeSettingRow {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_accent_row), fontSize = ForgeType.fs16, color = cs.text1)
                        Text(stringResource(R.string.settings_accent_sub), fontSize = ForgeType.fs12, color = cs.text3)
                    }
                }
                Row(
                    Modifier.padding(horizontal = ForgeSpacing.sp3)
                        .padding(bottom = ForgeSpacing.sp3),
                    horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
                ) {
                    AccentPalette.list.forEach { sw ->
                        val active = if (sw.isFollowTheme) appearance.accentHex == null
                                     else appearance.accentHex == sw.hex
                        Box(
                            Modifier
                                .size(ForgeDimens.swatch)
                                .clip(forgeCardShape())
                                .background(
                                    if (sw.isFollowTheme)
                                        Brush.horizontalGradient(listOf(Color(0xFF34E0C8), Color(0xFF6C8CFF)))
                                    else androidx.compose.ui.graphics.SolidColor(sw.color ?: Color.Gray),
                                )
                                .border(
                                    if (active) 2.dp else 0.dp, cs.text1, forgeCardShape(),
                                )
                                .clickable {
                                    vm.setAppearance(appearance.copy(accentHex = sw.hex.takeUnless { sw.isFollowTheme }))
                                },
                        )
                    }
                }
            }

            // 动效强度（开/弱/强/关；data 映射见 DataSettingsBridge 注释）
            ForgeSectionTitle(stringResource(R.string.settings_motion_section))
            ForgeCard {
                ForgeSettingRow {
                    ForgeSegmented(
                        options = listOf(
                            stringResource(R.string.motion_on),
                            stringResource(R.string.motion_low),
                            stringResource(R.string.motion_high),
                            stringResource(R.string.motion_off),
                        ),
                        selectedIndex = MotionKind.entries.indexOf(appearance.motion),
                        onSelect = { vm.setAppearance(appearance.copy(motion = MotionKind.entries[it])) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // 语言（D-05；改动 recreate 即时生效）
            ForgeSectionTitle(stringResource(R.string.settings_lang_section))
            ForgeCard {
                ForgeSettingRow {
                    Text(stringResource(R.string.settings_lang_row), Modifier.weight(1f),
                        fontSize = ForgeType.fs16, color = cs.text1)
                    ForgeSegmented(
                        options = listOf(stringResource(R.string.mode_auto), "简体中文", "English"),
                        selectedIndex = when (security.languageTag) { null -> 0; "zh" -> 1; else -> 2 },
                        onSelect = { i ->
                            vm.updateSecurity { it.copy(languageTag = when (i) { 0 -> null; 1 -> "zh"; else -> "en" }) }
                            (ctx as? android.app.Activity)?.recreate()
                        },
                        modifier = Modifier.size(width = 180.dp, height = ForgeDimens.segH),
                    )
                }
            }

            // ══ 安全组（D-11；条目可见性 = SettingsFilter C-01）══
            ForgeSectionTitle(stringResource(R.string.settings_security_section))
            ForgeCard {
                // PIN 修改
                ForgeSettingRow(onClick = { pinSheet = true }) {
                    SettingTexts(R.string.settings_pin, R.string.settings_pin_sub)
                }
                // 生物开关
                ForgeSettingRow {
                    SettingTexts(R.string.settings_bio, R.string.settings_bio_sub)
                    ForgeSwitch(security.biometricEnabled) { on ->
                        vm.updateSecurity { it.copy(biometricEnabled = on) }
                    }
                }
                // 逐账目默认锁
                if (!hidden(SettingsEntry.PER_ACCOUNT_LOCK_DEFAULT)) {
                    ForgeSettingRow {
                        SettingTexts(R.string.settings_perlock, R.string.settings_perlock_sub)
                        ForgeSwitch(security.perAccountLockDefault) { on ->
                            vm.updateSecurity { it.copy(perAccountLockDefault = on) }
                        }
                    }
                }
                // 剪贴板自毁时限 30/60/120/关
                ForgeSettingRow {
                    Text(stringResource(R.string.settings_clipboard), Modifier.weight(1f),
                        fontSize = ForgeType.fs16, color = cs.text1)
                    val secs = listOf(30, 60, 120, 0)
                    ForgeSegmented(
                        options = secs.map { if (it == 0) stringResource(R.string.clip_off) else "$it" },
                        selectedIndex = secs.indexOf(security.clipboardClearSec).coerceAtLeast(0),
                        onSelect = { i ->
                            vm.updateSecurity { cur -> cur.copy(clipboardClearSec = secs[i]) }
                        },
                        modifier = Modifier.size(width = 150.dp, height = ForgeDimens.segH),
                    )
                }
                // 防截屏（关时二次警告，spec §5）
                ForgeSettingRow {
                    SettingTexts(R.string.settings_dlp, R.string.settings_dlp_sub)
                    ForgeSwitch(security.blockScreenshots) { on ->
                        if (!on) dlpWarnDialog = true
                        else vm.updateSecurity { it.copy(blockScreenshots = false) }
                    }
                }
                // 打码/复制交互（D-16）
                ForgeSettingRow {
                    SettingTexts(R.string.settings_mask, R.string.settings_mask_sub)
                    ForgeSwitch(security.maskCodes) { on -> vm.updateSecurity { it.copy(maskCodes = on) } }
                }
                ForgeSettingRow {
                    SettingTexts(R.string.settings_autocopy, R.string.settings_autocopy_sub)
                    ForgeSwitch(security.autoCopy) { on -> vm.updateSecurity { it.copy(autoCopy = on) } }
                }
                // 显形方式
                ForgeSettingRow {
                    SettingTexts(R.string.settings_reveal, R.string.settings_reveal_sub)
                    ForgeSwitch(security.revealOnTap) { on -> vm.updateSecurity { it.copy(revealOnTap = on) } }
                }
                // 隐藏库 / 双 PIN（C-01 伪装模式隐藏）
                if (!hidden(SettingsEntry.DECOY_AND_DUAL_PIN)) {
                    ForgeSettingRow(onClick = { decoySheet = true }) {
                        SettingTexts(R.string.settings_decoy, R.string.settings_decoy_sub)
                        Text("›", color = cs.text3, fontSize = ForgeType.fs16)
                    }
                }
            }

            // 助记词 / 重置（C-01 隐藏）
            if (!hidden(SettingsEntry.MNEMONIC_AND_RESET)) {
                ForgeCard {
                    ForgeSettingRow(onClick = { mnemonicSheet = true }) {
                        SettingTexts(R.string.settings_mnemonic, R.string.settings_mnemonic_sub)
                        Text("›", color = cs.text3, fontSize = ForgeType.fs16)
                    }
                    ForgeSettingRow(onClick = { resetDialog = true }) {
                        Text(
                            stringResource(R.string.settings_reset),
                            fontSize = ForgeType.fs16, color = cs.error,
                        )
                    }
                }
            }

            // ══ 备份组（D-09/D-10）══
            ForgeSectionTitle(stringResource(R.string.settings_backup_section))
            ForgeCard {
                ForgeSettingRow(onClick = { exportEncSheet = true }) {
                    SettingTexts(R.string.backup_export_enc, R.string.backup_export_enc_sub)
                }
                ForgeSettingRow(onClick = {
                    vm.exportVault(null, plaintext = true) { bytes ->
                        vm.pendingExport = bytes
                        createDoc.launch("forgeauth-plain.json")
                    }
                }) {
                    SettingTexts(R.string.backup_export_plain, R.string.backup_export_plain_sub)
                }
                ForgeSettingRow(onClick = {
                    vm.exportSelected(emptySet()) { bytes ->
                        vm.pendingExport = bytes
                        createDoc.launch("forgeauth-uris.txt")
                    }
                }) {
                    SettingTexts(R.string.backup_export_uris, R.string.backup_export_uris_sub)
                }
                ForgeSettingRow(onClick = { openDoc.launch(arrayOf("*/*")) }) {
                    SettingTexts(R.string.backup_import, R.string.backup_import_sub)
                }
                // C-12：原 WebDAV「计划中」占位兑现为 Supabase 云服务入口
                ForgeSettingRow(onClick = { nav.navigate(Routes.CLOUD) }) {
                    SettingTexts(R.string.cloud_title, R.string.cloud_subtitle)
                    Text("›", color = cs.text3, fontSize = ForgeType.fs16)
                }
            }

            // 回收站入口（C-01 隐藏；主屏顶栏同源）
            if (!hidden(SettingsEntry.RECYCLE_BIN)) {
                ForgeCard {
                    ForgeSettingRow(onClick = { nav.navigate(Routes.RECYCLE) }) {
                        SettingTexts(R.string.recycle_title, R.string.recycle_sub)
                        Text("›", color = cs.text3, fontSize = ForgeType.fs16)
                    }
                }
            }

            // 统计入口
            ForgeCard {
                ForgeSettingRow(onClick = { nav.navigate(Routes.STATS) }) {
                    SettingTexts(R.string.stats_title, R.string.stats_sub)
                    Text("›", color = cs.text3, fontSize = ForgeType.fs16)
                }
            }

            // ══ 系统集成件预览（spec §7 Widget 160×80 / QS 磁贴）══
            ForgeSectionTitle(stringResource(R.string.settings_intg_section))
            Row(
                Modifier.fillMaxWidth().padding(vertical = ForgeSpacing.sp2),
                horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp3),
                verticalAlignment = Alignment.Top,
            ) {
                // Widget 单码卡 160×80
                ForgeCard(
                    Modifier
                        .size(ForgeDimens.widgetW, ForgeDimens.widgetH)
                        .background(cs.card),
                ) {
                    Column(
                        Modifier.fillMaxSize().padding(ForgeSpacing.sp2),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(Modifier.fillMaxWidth()) {
                            Text("ForgeAuth", fontSize = 10.sp, color = cs.text3, modifier = Modifier.weight(1f))
                            Text("◷ 12s", fontSize = 10.sp, color = cs.text3)
                        }
                        Text(
                            stringResource(R.string.widget_locked_label),
                            fontSize = ForgeType.fs24,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 2.sp,
                            color = cs.primary,
                            maxLines = 1,
                        )
                        Box(
                            Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                                .background(cs.outline),
                        ) {
                            Box(
                                Modifier.fillMaxWidth(0.6f).height(3.dp)
                                    .clip(RoundedCornerShape(2.dp)).background(cs.primary),
                            )
                        }
                    }
                }
                // QS 磁贴 72×72
                Box(
                    Modifier
                        .size(72.dp)
                        .clip(forgeCardShape())
                        .background(cs.card2)
                        .border(1.dp, cs.outline, forgeCardShape())
                        .padding(ForgeSpacing.sp1),
                ) {
                    Text("🔒", fontSize = 16.sp)
                    Text(
                        stringResource(R.string.tile_lock_now),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = cs.primary,
                        modifier = Modifier.align(Alignment.BottomStart),
                    )
                }
            }

            // ══ 关于（A-11/A-12：v1.0.0 · MIT · 零网络；署名 Lrxstudio · Lrx）══
            ForgeSectionTitle(stringResource(R.string.settings_about_section))
            ForgeCard {
                ForgeSettingRow {
                    Column {
                        Text(
                            stringResource(R.string.about_version, "1.0.0"),
                            fontSize = ForgeType.fs16, color = cs.text1,
                        )
                        Text(
                            stringResource(R.string.about_author),
                            fontSize = ForgeType.fs12, color = cs.text3,
                        )
                        Text(
                            stringResource(R.string.about_license),
                            fontSize = ForgeType.fs12, color = cs.text3,
                        )
                        Text(
                            stringResource(R.string.about_no_network),
                            fontSize = ForgeType.fs12, color = cs.accent,
                        )
                    }
                }
            }
        }
    }

    // ════════════ 弹层区 ════════════

    // PIN 修改（旧 PIN 校验走 LockPolicy，规则不在 UI；防 ANR 走 Default 线程）
    var oldPin by remember(pinSheet) { mutableStateOf("") }
    var newPin by remember(pinSheet) { mutableStateOf("") }
    var pinErr by remember(pinSheet) { mutableStateOf<String?>(null) }
    ForgeBottomSheet(visible = pinSheet, onDismiss = { pinSheet = false }) {
        ForgeSheetTitle(stringResource(R.string.settings_pin))
        ForgeTextField(
            value = oldPin, onValueChange = { oldPin = it.filter(Char::isDigit).take(8) },
            label = stringResource(R.string.settings_pin_old),
            keyboardType = KeyboardType.NumberPassword,
            error = pinErr != null, errorMsg = pinErr,
        )
        Spacer(Modifier.height(ForgeSpacing.sp3))
        ForgeTextField(
            value = newPin, onValueChange = { newPin = it.filter(Char::isDigit).take(8) },
            label = stringResource(R.string.settings_pin_new),
            keyboardType = KeyboardType.NumberPassword,
        )
        Spacer(Modifier.height(ForgeSpacing.sp4))
        ForgeButton(
            text = stringResource(R.string.common_save),
            onClick = {
                scope.launch {
                    val out = vm.verifyPinForChange(oldPin)
                    if (out.mode == com.lrxstudio.forgeauth.core.PinMode.VAULT) {
                        if (newPin.length in 4..8) {
                            vm.setRealPin(newPin)
                            pinSheet = false; pinErr = null
                        } else pinErr = ctx.getString(R.string.wizard_pin_too_short)
                    } else pinErr = ctx.getString(R.string.settings_pin_wrong)
                }
            },
            enabled = oldPin.isNotEmpty() && newPin.length in 4..8,
        )
    }

    // 伪装库设置：开关 + 假 PIN + decoyVisible 引导（C-01 在伪装模式内不可达）
    var fakePin by remember(decoySheet) { mutableStateOf("") }
    ForgeBottomSheet(visible = decoySheet, onDismiss = { decoySheet = false }) {
        ForgeSheetTitle(stringResource(R.string.settings_decoy))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.settings_decoy), Modifier.weight(1f),
                fontSize = ForgeType.fs16, color = cs.text1)
            ForgeSwitch(security.decoyEnabled) { on ->
                vm.updateSecurity { it.copy(decoyEnabled = on) }
                if (!on) vm.clearFakePin()
            }
        }
        if (security.decoyEnabled) {
            Spacer(Modifier.height(ForgeSpacing.sp3))
            ForgeTextField(
                value = fakePin,
                onValueChange = { fakePin = it.filter(Char::isDigit).take(8) },
                label = stringResource(R.string.settings_decoy_fake),
                keyboardType = KeyboardType.NumberPassword,
            )
            Spacer(Modifier.height(ForgeSpacing.sp2))
            ForgeButton(
                text = stringResource(R.string.settings_decoy_set),
                onClick = { if (fakePin.length in 4..8) { vm.setFakePin(fakePin); decoySheet = false } },
                enabled = fakePin.length in 4..8,
            )
            Text(
                stringResource(R.string.settings_decoy_guide),
                fontSize = ForgeType.fs12, color = cs.text3,
                modifier = Modifier.padding(top = ForgeSpacing.sp3),
            )
        }
    }

    // 助记词：生成 + 双轨切换（D-17/O-02）
    var words by remember(mnemonicSheet) { mutableStateOf<String?>(null) }
    ForgeBottomSheet(visible = mnemonicSheet, onDismiss = { mnemonicSheet = false }) {
        ForgeSheetTitle(stringResource(R.string.settings_mnemonic))
        Text(stringResource(R.string.settings_mnemonic_sub), fontSize = ForgeType.fs14, color = cs.text2)
        Spacer(Modifier.height(ForgeSpacing.sp3))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.settings_mnemonic_track), Modifier.weight(1f),
                fontSize = ForgeType.fs16, color = cs.text1)
            ForgeSwitch(security.mnemonicEnabled) { on ->
                vm.setMnemonicTrack(on)
                vm.updateSecurity { it.copy(mnemonicEnabled = on) }
            }
        }
        if (security.mnemonicEnabled) {
            words?.let { w ->
                ForgeCard(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = ForgeSpacing.sp3),
                ) {
                    Text(
                        w,
                        fontSize = ForgeType.fs16,
                        fontFamily = FontFamily.Monospace,
                        color = cs.text1,
                        modifier = Modifier.padding(ForgeSpacing.sp3),
                    )
                }
                Text(
                    stringResource(R.string.settings_mnemonic_warn),
                    fontSize = ForgeType.fs12, color = cs.error,
                    modifier = Modifier.padding(top = ForgeSpacing.sp2),
                )
            }
            Spacer(Modifier.height(ForgeSpacing.sp3))
            ForgeButton(
                text = stringResource(R.string.settings_mnemonic_gen),
                onClick = { words = vm.generateMnemonic() },
            )
        }
    }

    // 加密备份导出：设密码
    var encPw by remember(exportEncSheet) { mutableStateOf("") }
    ForgeBottomSheet(visible = exportEncSheet, onDismiss = { exportEncSheet = false }) {
        ForgeSheetTitle(stringResource(R.string.backup_export_enc))
        ForgeTextField(
            value = encPw, onValueChange = { encPw = it },
            label = stringResource(R.string.backup_password),
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
        )
        Spacer(Modifier.height(ForgeSpacing.sp3))
        ForgeButton(
            text = stringResource(R.string.backup_export_go),
            onClick = {
                vm.exportVault(encPw.toCharArray(), plaintext = false) { bytes ->
                    vm.pendingExport = bytes
                    createDoc.launch("forgeauth-backup.json")
                }
                exportEncSheet = false
            },
            enabled = encPw.isNotEmpty(),
        )
    }

    // 防截屏关闭警告（spec §5 关时警告）
    ForgeDialog(
        visible = dlpWarnDialog,
        onDismiss = { dlpWarnDialog = false },
        title = stringResource(R.string.settings_dlp_warn_title),
        text = stringResource(R.string.settings_dlp_warn_desc),
        confirmLabel = stringResource(R.string.common_confirm),
        danger = true,
        onConfirm = {
            dlpWarnDialog = false
            vm.updateSecurity { it.copy(blockScreenshots = false) }
        },
    )

    // 重置（默认轨道=抹除；开助记词则提示恢复轨道，§5 输入 DELETE）
    var deleteTyped by remember(resetDialog) { mutableStateOf("") }
    ForgeDialog(
        visible = resetDialog,
        onDismiss = { resetDialog = false },
        title = stringResource(R.string.lock_reset_title),
        text = stringResource(
            if (security.mnemonicEnabled) R.string.reset_both_desc else R.string.reset_wipe_only_desc,
        ),
        confirmLabel = stringResource(R.string.lock_reset_wipe_btn),
        danger = true,
        content = {
            ForgeTextField(
                value = deleteTyped,
                onValueChange = { deleteTyped = it },
                placeholder = "DELETE",
            )
        },
        onConfirm = {
            if (deleteTyped == "DELETE") {
                resetDialog = false
                vm.eraseAll()
                nav.navigate(Routes.WIZARD) { popUpTo(0) { inclusive = true } }
            } else {
                toast = ctx.getString(R.string.reset_need_delete)
            }
        },
    )

    toast?.let { msg ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Box(
                Modifier
                    .padding(bottom = 120.dp)
                    .clip(forgeCardShape())
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = ForgeSpacing.sp3, vertical = ForgeSpacing.sp2),
            ) {
                Text(msg, fontSize = ForgeType.fs12, color = Color.White)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.SettingTexts(titleRes: Int, subRes: Int) {
    val cs = forgeColors
    Column(Modifier.weight(1f)) {
        Text(stringResource(titleRes), fontSize = ForgeType.fs16, color = cs.text1)
        Text(stringResource(subRes), fontSize = ForgeType.fs12, color = cs.text3)
    }
}
