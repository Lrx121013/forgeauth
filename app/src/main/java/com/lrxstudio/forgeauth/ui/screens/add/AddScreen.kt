package com.lrxstudio.forgeauth.ui.screens.add

import android.content.Intent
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
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.lrxstudio.forgeauth.R
import com.lrxstudio.forgeauth.core.OtpAccount
import com.lrxstudio.forgeauth.core.OtpAlgorithm
import com.lrxstudio.forgeauth.core.OtpType
import com.lrxstudio.forgeauth.core.OtpUri
import com.lrxstudio.forgeauth.core.TemplateConfig
import com.lrxstudio.forgeauth.core.TemplateKind
import com.lrxstudio.forgeauth.ui.nav.Routes
import com.lrxstudio.forgeauth.ui.state.AppBridge
import com.lrxstudio.forgeauth.ui.state.ForgeViewModel
import com.lrxstudio.forgeauth.ui.theme.ForgeButton
import com.lrxstudio.forgeauth.ui.theme.ForgeButtonVariant
import com.lrxstudio.forgeauth.ui.theme.ForgeDimens
import com.lrxstudio.forgeauth.ui.theme.ForgePressable
import com.lrxstudio.forgeauth.ui.theme.ForgeSegmented
import com.lrxstudio.forgeauth.ui.theme.ForgeSpacing
import com.lrxstudio.forgeauth.ui.theme.ForgeTextField
import com.lrxstudio.forgeauth.ui.theme.ForgeType
import com.lrxstudio.forgeauth.ui.theme.IconColorPalette
import com.lrxstudio.forgeauth.ui.theme.forgeCardShape
import com.lrxstudio.forgeauth.ui.theme.forgeColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 添加/编辑账户（D-08/D-09；原型 #scr-add）。
 * 扫码：zxing-android-embedded CaptureActivity 全屏取景（A-03）。
 *   —— 原型取景框 180×180 为示意元素；真机以系统相机预览全屏 + 叠加取景框绘制为准。
 * 校验：secret 仅 A–Z2–7（自动大写去空格）、period 10–120、label 必填；
 *      非法=行内红字+不提交（spec §5 错误态矩阵 #4）。
 * otpauth:// URI 粘贴 → 自动解析预填（OtpUri.parse，core 实现）。
 */
@Composable
fun AddScreen(
    vm: ForgeViewModel,
    nav: NavHostController,
    initialOtpauth: String? = null,
    initialTab: String = "scan",
    editId: String? = null,
) {
    val cs = forgeColors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(initialTab) } // scan | manual | import
    var scanError by remember { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }

    // ── 表单态 ──
    var label by remember { mutableStateOf("") }
    var issuer by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(OtpType.TOTP) }
    var digits by remember { mutableStateOf(6) }
    var period by remember { mutableStateOf(30) }
    var counter by remember { mutableStateOf(0L) }
    var algorithm by remember { mutableStateOf(OtpAlgorithm.SHA1) }
    var icon by remember { mutableStateOf("🔐") }
    var color by remember { mutableStateOf("") }
    var tplKind by remember { mutableStateOf(TemplateKind.TEXT) }
    var tplPattern by remember { mutableStateOf("{code}") }
    var advOpen by remember { mutableStateOf(false) }

    // 编辑模式回填
    LaunchedEffect(editId) {
        if (editId != null) {
            AppBridge.vault.load().accounts.firstOrNull { it.id == editId }?.let { a ->
                label = a.label; issuer = a.issuer; secret = a.secret; type = a.type
                digits = a.digits; period = a.period; counter = a.counter; algorithm = a.algorithm
                icon = a.icon; color = a.color
                a.template?.let { tplKind = it.kind; tplPattern = it.pattern }
                tab = "manual"; advOpen = a.algorithm != OtpAlgorithm.SHA1 || a.color.isNotEmpty()
            }
        }
    }
    // 深链预填（otpauth://）：handler 段之后应用
    fun finish(msg: String? = null) { toast = msg }

    LaunchedEffect(toast) { if (toast != null) { delay(1800); toast = null } }

    /** Parsed → 表单全字段预填 */
    fun fillAll(p: OtpUri.Parsed) {
        if (p.label.isNotBlank()) label = p.label
        if (p.issuer.isNotBlank()) issuer = p.issuer
        if (p.secret.isNotBlank()) secret = p.secret
        type = p.type
        digits = p.digits
        period = p.period
        counter = p.counter
        algorithm = p.algorithm
    }

    // 深链/扫码统一入口：otpauth:// 解析
    val onScanned: (String) -> Unit = { text ->
        when {
            text.contains("otpauth://") ->
                applyUri(
                    text.substringAfterLast("otpauth://").let { "otpauth://$it" },
                    ctx.getString(R.string.add_err_not_otpauth),
                    { scanError = it },
                ) { p -> fillAll(p); tab = "manual" }
            text.startsWith("totp://") || text.startsWith("otpauth-migration://") ->
                // Google 迁移码 → BackupBridge 导入通道（A-04）
                scope.launch {
                    val g = AppBridge.backup
                    if (g == null) scanError = ctx.getString(R.string.settings_data_pending)
                    else runCatching { g.importVault(text.toByteArray(), null) }
                        .onSuccess {
                            it.accounts.forEach { a -> vm.saveAccount(a.copy(id = java.util.UUID.randomUUID().toString())) }
                            nav.popBackStack()
                        }
                        .onFailure { scanError = ctx.getString(R.string.add_import_failed) }
                }
            else -> scanError = ctx.getString(R.string.add_err_not_otpauth)
        }
    }
    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { onScanned(it) }
    }

    LaunchedEffect(initialOtpauth) {
        if (!initialOtpauth.isNullOrBlank()) onScanned(initialOtpauth)
    }

    // ── 校验（格式规则与 spec §5 一致；Base32 判定走 core.Base32，UI 不造规则） ──
    val secretClean = secret.uppercase().filter { it in 'A'..'Z' || it in '2'..'7' }
    val secretOk = secretClean.isNotEmpty() && com.lrxstudio.forgeauth.core.Base32.isValid(secretClean)
    val needPeriod = type == OtpType.TOTP || type == OtpType.STEAM
    val periodOk = !needPeriod || period in 10..120
    val labelOk = label.isNotBlank()
    val formOk = secretOk && periodOk && labelOk

    Column(Modifier.fillMaxSize().background(cs.background)) {
        // 顶栏 56：返回 + 标题 + [扫码|手动] 段控件（原型 .seg3 width 150）
        Row(
            Modifier.fillMaxWidth().height(ForgeDimens.appBarH).padding(horizontal = ForgeSpacing.sp3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("←", fontSize = ForgeType.fs20, color = cs.text2,
                modifier = Modifier.size(ForgeDimens.touchMin).clip(forgeCardShape())
                    .clickable { nav.popBackStack() },
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(
                stringResource(if (editId != null) R.string.add_edit_title else R.string.add_title),
                fontSize = ForgeType.fs20, fontWeight = FontWeight.Bold, color = cs.text1,
                modifier = Modifier.weight(1f),
            )
            ForgeSegmented(
                options = listOf(stringResource(R.string.add_tab_scan), stringResource(R.string.add_tab_manual)),
                selectedIndex = if (tab == "manual" || tab == "import") 1 else 0,
                onSelect = { tab = if (it == 0) "scan" else "manual" },
                modifier = Modifier.size(width = 150.dp, height = ForgeDimens.segH),
            )
        }

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = ForgeSpacing.sp3, vertical = ForgeSpacing.sp2),
            verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp3),
        ) {
            if (tab == "scan") {
                // 错误条（原型 .errbanner：非 otpauth:// 解码失败，不入库）
                scanError?.let { err ->
                    Box(
                        Modifier.fillMaxWidth().clip(forgeCardShape())
                            .background(cs.error.copy(alpha = 0.12f))
                            .border(1.dp, cs.error, forgeCardShape())
                            .padding(horizontal = ForgeSpacing.sp3, vertical = ForgeSpacing.sp2)
                            .clickable { scanError = null },
                    ) { Text(err, fontSize = ForgeType.fs12, color = cs.error) }
                }
                // 取景占位：真机由 CaptureActivity 全屏接管（zxing A-03），
                // 原型 180×180 四角括号+扫描线为示意（注释标注 R-12 C 组）
                ScanPlaceholder(
                    onPick = {
                        val opts = ScanOptions().apply {
                            setDesiredBeamWidth(0.85f)
                            setBeepEnabled(false)
                            setOrientationLocked(false)
                            setPrompt(ctx.getString(R.string.add_scan_prompt))
                        }
                        scanLauncher.launch(opts)
                    },
                )
                Text(
                    stringResource(R.string.add_scan_fullscreen_note),
                    fontSize = ForgeType.fs12, color = cs.text3,
                )
            } else if (tab == "import") {
                ImportTab(vm, nav) { toast = it }
            } else {
                // ── 手动表单（原型 #formManual，字段顺序一致） ──
                ForgeTextField(
                    value = label, onValueChange = { label = it },
                    label = stringResource(R.string.add_f_label),
                    error = label.isNotEmpty() && !labelOk,
                    errorMsg = stringResource(R.string.add_err_label),
                )
                ForgeTextField(
                    value = issuer, onValueChange = { issuer = it },
                    label = stringResource(R.string.add_f_issuer),
                )
                // secret：粘贴 otpauth URI 自动识别预填
                ForgeTextField(
                    value = secret,
                    onValueChange = { v ->
                        if (v.contains("otpauth://")) onScanned(v)
                        else secret = v.uppercase().replace(" ", "") // spec §5：自动大写去空格
                    },
                    label = stringResource(R.string.add_f_secret),
                    error = secret.isNotEmpty() && !secretOk,
                    errorMsg = stringResource(R.string.add_err_invalid_base32),
                    monospace = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2)) {
                    LabeledSelect(
                        label = stringResource(R.string.add_f_type),
                        options = OtpType.entries.map { it.name },
                        selectedIndex = type.ordinal,
                        modifier = Modifier.weight(1f),
                    ) { i ->
                        val nt = OtpType.entries[i]
                        type = nt
                        // STEAM 自动锁 7 位 + SHA1（spec §5）
                        if (nt == OtpType.STEAM) {
                            digits = 7
                            algorithm = OtpAlgorithm.SHA1
                        }
                    }
                    SelectField(
                        label = stringResource(R.string.add_f_digits),
                        options = (5..8).map { it.toString() },
                        selectedIndex = (digits - 5).coerceIn(0, 3),
                        enabled = type != OtpType.STEAM,
                        modifier = Modifier.weight(1f),
                    ) { digits = it + 5 }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2)) {
                    if (needPeriod) {
                        val pv = period.toString()
                        ForgeTextField(
                            value = pv,
                            onValueChange = { period = it.filter(Char::isDigit).toIntOrNull() ?: period },
                            label = stringResource(R.string.add_f_period),
                            error = !periodOk,
                            errorMsg = stringResource(R.string.add_err_period),
                            keyboardType = KeyboardType.Number,
                            modifier = Modifier.weight(1f),
                        )
                    } else Spacer(Modifier.weight(1f))
                    if (type == OtpType.HOTP) {
                        StepperField(
                            label = stringResource(R.string.add_f_counter),
                            value = counter,
                            onChange = { counter = it.coerceAtLeast(0) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                // TEMPLATE：kind 三档 + pattern 编辑器（spec §5 templateCfg）
                if (type == OtpType.TEMPLATE) {
                    Column(verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2)) {
                        ForgeSegmented(
                            options = listOf(
                                stringResource(R.string.add_tpl_url),
                                stringResource(R.string.add_tpl_text),
                                stringResource(R.string.add_tpl_md5),
                            ),
                            selectedIndex = tplKind.ordinal,
                            onSelect = { tplKind = TemplateKind.entries[it] },
                        )
                        ForgeTextField(
                            value = tplPattern,
                            onValueChange = { tplPattern = it },
                            label = stringResource(R.string.add_tpl_pattern),
                            errorMsg = stringResource(R.string.add_tpl_pattern_hint),
                            error = tplPattern.isBlank(),
                            monospace = true,
                        )
                    }
                }

                // 高级折叠（算法/图标颜色 6 色/emoji）
                Text(
                    stringResource(R.string.add_advanced) + (if (advOpen) " ▴" else " ▾"),
                    fontSize = ForgeType.fs14,
                    color = cs.primary,
                    modifier = Modifier.height(ForgeDimens.touchMin).clip(forgeCardShape())
                        .clickable { advOpen = !advOpen }
                        .padding(horizontal = ForgeSpacing.sp2),
                    maxLines = 1,
                )
                if (advOpen) {
                    Column(
                        Modifier.fillMaxWidth().clip(forgeCardShape())
                            .border(1.dp, cs.outline, forgeCardShape())
                            .padding(ForgeSpacing.sp3),
                        verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp3),
                    ) {
                        SelectField(
                            label = stringResource(R.string.add_f_algorithm),
                            options = OtpAlgorithm.entries.map { it.name },
                            selectedIndex = algorithm.ordinal,
                            enabled = type != OtpType.STEAM,
                        ) { algorithm = OtpAlgorithm.entries[it] }
                        Column {
                            Text(stringResource(R.string.add_f_color), fontSize = ForgeType.fs12,
                                fontWeight = FontWeight.SemiBold, color = cs.text2,
                                modifier = Modifier.padding(bottom = ForgeSpacing.sp1))
                            Row(horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2)) {
                                IconColorPalette.list.forEach { hex ->
                                    val c = parseColorHex(hex) ?: return@forEach
                                    Box(
                                        Modifier.size(ForgeDimens.swatch)
                                            .clip(forgeCardShape())
                                            .background(c)
                                            .border(
                                                if (color == hex) 2.dp else 0.dp,
                                                cs.text1, forgeCardShape(),
                                            )
                                            .clickable { color = if (color == hex) "" else hex },
                                    )
                                }
                            }
                        }
                        ForgeTextField(
                            value = icon, onValueChange = { icon = it.take(4) },
                            label = stringResource(R.string.add_f_icon),
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2)) {
                    ForgeButton(
                        text = stringResource(if (editId != null) R.string.common_save else R.string.common_save),
                        onClick = {
                            if (!formOk) { finish(ctx.getString(R.string.add_invalid_toast)); return@ForgeButton }
                            val acc = OtpAccount(
                                id = editId ?: java.util.UUID.randomUUID().toString(),
                                label = label.trim(), issuer = issuer.trim(), secret = secretClean,
                                type = type, algorithm = algorithm,
                                digits = if (type == OtpType.STEAM) 7 else digits,
                                period = period, counter = counter,
                                icon = icon.ifBlank { "🔑" }, color = color,
                                template = if (type == OtpType.TEMPLATE)
                                    TemplateConfig(kind = tplKind, pattern = tplPattern) else null,
                            )
                            vm.saveAccount(acc)
                            nav.popBackStack()
                        },
                        enabled = formOk,
                    )
                    ForgeButton(
                        text = stringResource(R.string.common_cancel),
                        onClick = { nav.popBackStack() },
                        variant = ForgeButtonVariant.GHOST,
                    )
                }
            }
        }
    }
    toast?.let { msg ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.padding(bottom = 120.dp).clip(forgeCardShape())
                .background(Color.Black.copy(alpha = 0.78f))
                .padding(horizontal = ForgeSpacing.sp3, vertical = ForgeSpacing.sp2)) {
                Text(msg, fontSize = ForgeType.fs12, color = Color.White)
            }
        }
    }
}

// ────────────────── 子件 ──────────────────

/** 扫码取景示意（全屏调起前的静态帧；四角括号 24px/3px + 扫描线 2px 呼吸 2.4s） */
@Composable
private fun ScanPlaceholder(onPick: () -> Unit) {
    val cs = forgeColors
    ForgePressable(
        Modifier.fillMaxWidth().height(220.dp).clip(forgeCardShape())
            .background(Color(0xFF0B0F14)),
        onClick = onPick,
    ) { _ ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(ForgeDimens.viewfinder)) {
                // 四角括号 24×24、3px 描边（原型 .vframe i）
                ViewCorner(cs.primary, Alignment.TopStart)
                ViewCorner(cs.primary, Alignment.TopEnd)
                ViewCorner(cs.primary, Alignment.BottomStart)
                ViewCorner(cs.primary, Alignment.BottomEnd)
                // 扫描线（高 2px，主色渐变）
                Box(
                    Modifier.align(Alignment.Center)
                        .fillMaxWidth(0.88f).height(ForgeDimens.scanLineH)
                        .background(Brush.horizontalGradient(
                            listOf(Color.Transparent, cs.primary, Color.Transparent),
                        )),
                )
            }
            Text(
                stringResource(R.string.add_scan_tap),
                fontSize = ForgeType.fs12, color = cs.text2,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = ForgeSpacing.sp2),
            )
        }
    }
}

/** otpauth 解析应用 */
private fun applyUri(
    uri: String,
    decodeFailMsg: String,
    onError: (String) -> Unit,
    onOk: (OtpUri.Parsed) -> Unit,
) {
    runCatching { OtpUri.parse(uri) }.onSuccess { p ->
        if (p.secret.isBlank() && p.label.isBlank()) onError(decodeFailMsg)
        else onOk(p)
    }.onFailure { onError(decodeFailMsg) }
}

@Composable
private fun LabeledSelect(
    label: String,
    options: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val cs = forgeColors
    Column(modifier) {
        Text(label, fontSize = ForgeType.fs12, fontWeight = FontWeight.SemiBold, color = cs.text2,
            modifier = Modifier.padding(bottom = ForgeSpacing.sp1))
        Box(
            Modifier.fillMaxWidth().height(ForgeDimens.touchMin).clip(forgeCardShape())
                .background(cs.card).border(1.dp, cs.outline, forgeCardShape())
                .clickable(enabled = enabled) { open = true }
                .padding(horizontal = ForgeSpacing.sp3),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(options.getOrElse(selectedIndex) { "" },
                    fontSize = ForgeType.fs16, color = if (enabled) cs.text1 else cs.text3,
                    modifier = Modifier.weight(1f))
                Text("▾", fontSize = ForgeType.fs12, color = cs.text3)
            }
        }
        SelectSheet(open, options, selectedIndex, { open = false }, onSelect)
    }
}

@Composable
private fun SelectField(
    label: String,
    options: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
) = LabeledSelect(label, options, selectedIndex, modifier, enabled, onSelect)

@Composable
private fun SelectSheet(
    open: Boolean,
    options: List<String>,
    selected: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    com.lrxstudio.forgeauth.ui.theme.ForgeBottomSheet(open, onDismiss) {
        com.lrxstudio.forgeauth.ui.theme.ForgeSheetTitle(options.getOrElse(selected) { "" })
        options.forEachIndexed { i, o ->
            Row(
                Modifier.fillMaxWidth().height(ForgeDimens.touchMin)
                    .clickable { onSelect(i); onDismiss() }
                    .padding(horizontal = ForgeSpacing.sp2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(o, fontSize = ForgeType.fs16,
                    color = if (i == selected) forgeColors.primary else forgeColors.text1)
            }
        }
    }
}

@Composable
private fun StepperField(
    label: String,
    value: Long,
    onChange: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = forgeColors
    Column(modifier) {
        Text(label, fontSize = ForgeType.fs12, fontWeight = FontWeight.SemiBold, color = cs.text2,
            modifier = Modifier.padding(bottom = ForgeSpacing.sp1))
        Row(
            Modifier.height(ForgeDimens.touchMin),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
        ) {
            StepperBtn("−") { onChange(value - 1) }
            Text("$value", fontFamily = FontFamily.Monospace, fontSize = ForgeType.fs16,
                color = cs.text1, modifier = Modifier.size(width = 44.dp, height = ForgeDimens.touchMin),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            StepperBtn("+1") { onChange(value + 1) }
        }
    }
}

@Composable
private fun StepperBtn(text: String, onClick: () -> Unit) {
    val cs = forgeColors
    Box(
        Modifier.size(ForgeDimens.touchMin).clip(forgeCardShape())
            .background(cs.card).border(1.dp, cs.outline, forgeCardShape())
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = ForgeType.fs20, color = cs.text1)
    }
}

/**
 * 导入 tab：SAF 选文件 → BackupBridge.importVault（嗅探格式 D-09）。
 * data gateway 未装配时显示「等待数据层」占位（TODO 已由 VaultDI 接通）。
 */
@Composable
private fun ImportTab(vm: ForgeViewModel, nav: NavHostController, msg: (String) -> Unit) {
    val cs = forgeColors
    val ctx = LocalContext.current
    val picking = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        vm.importFrom(uri) { ok, text -> msg(text); if (ok) nav.popBackStack() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp3)) {
        Text(
            stringResource(R.string.add_import_desc),
            fontSize = ForgeType.fs14, color = cs.text2,
        )
        ForgeButton(
            text = stringResource(R.string.add_import_pick),
            onClick = { picking.launch(arrayOf("*/*")) },
        )
        Column(Modifier.clip(forgeCardShape()).background(cs.card).padding(ForgeSpacing.sp3)) {
            listOf(
                R.string.add_import_google, R.string.add_import_aegis, R.string.add_import_andotp,
                R.string.add_import_2fas, R.string.add_import_freeotp,
            ).forEach { res ->
                Row(
                    Modifier.fillMaxWidth().height(ForgeDimens.touchMin),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("○", color = cs.accent, fontSize = ForgeType.fs14)
                    Spacer(Modifier.size(ForgeSpacing.sp2))
                    Text(stringResource(res), fontSize = ForgeType.fs14, color = cs.text2)
                }
            }
        }
        Text(
            stringResource(R.string.add_import_note),
            fontSize = ForgeType.fs12, color = cs.text3,
        )
        Spacer(Modifier.size(ForgeSpacing.sp2))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.add_paste_hint),
                fontSize = ForgeType.fs12, color = cs.text3,
            )
        }
    }
}

// ── 预填辅助 ──

private fun parseColorHex(hex: String): Color? =
    runCatching { Color(("FF" + hex.removePrefix("#")).toLong(16)) }.getOrNull()

/** 取景框角括号（BoxScope 内定位） */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.ViewCorner(color: Color, align: Alignment) {
    Box(Modifier.align(align)) {
        Box(
            Modifier
                .size(ForgeDimens.cornerBracket)
                .border(ForgeDimens.cornerBracketStroke, color, RoundedCornerShape(2.dp)),
        )
    }
}
