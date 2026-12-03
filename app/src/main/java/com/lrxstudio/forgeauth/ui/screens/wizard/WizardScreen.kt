package com.lrxstudio.forgeauth.ui.screens.wizard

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.lrxstudio.forgeauth.R
import com.lrxstudio.forgeauth.ui.state.ForgeViewModel
import com.lrxstudio.forgeauth.ui.theme.ForgeButton
import com.lrxstudio.forgeauth.ui.theme.ForgeButtonVariant
import com.lrxstudio.forgeauth.ui.theme.ForgeCard
import com.lrxstudio.forgeauth.ui.theme.ForgeDimens
import com.lrxstudio.forgeauth.ui.theme.ForgeLinearProgress
import com.lrxstudio.forgeauth.ui.theme.ForgePressable
import com.lrxstudio.forgeauth.ui.theme.ForgeSegmented
import com.lrxstudio.forgeauth.ui.theme.ForgeSpacing
import com.lrxstudio.forgeauth.ui.theme.ForgeSwitch
import com.lrxstudio.forgeauth.ui.theme.ForgeTextField
import com.lrxstudio.forgeauth.ui.theme.ForgeType
import com.lrxstudio.forgeauth.ui.theme.ModeKind
import com.lrxstudio.forgeauth.ui.theme.ThemeKind
import com.lrxstudio.forgeauth.ui.theme.ForgeRadius
import com.lrxstudio.forgeauth.ui.theme.forgeCardShape
import com.lrxstudio.forgeauth.ui.theme.forgeColors

/**
 * 首启 6 步向导（D-19）：语言 → PIN → 生物 → 主题 → 导入 → 伪装库引导。
 * 每步可回退；进度条 4px（原型 §9「未给数元素自取」）。
 */
@Composable
fun WizardScreen(vm: ForgeViewModel, nav: NavHostController) {
    var step by remember { mutableStateOf(0) } // 0..5
    val appearance by vm.appearance.collectAsState()
    val security by vm.security.collectAsState()
    val cs = forgeColors

    Column(Modifier.fillMaxSize().background(cs.background)) {
        // 顶栏：返回（回退一步）+ 进度条 4px
        Row(
            Modifier
                .fillMaxWidth()
                .height(ForgeDimens.appBarH)
                .padding(horizontal = ForgeSpacing.sp3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (step > 0) {
                Text(
                    "←",
                    fontSize = ForgeType.fs20,
                    color = cs.text2,
                    modifier = Modifier
                        .size(ForgeDimens.touchMin)
                        .clip(forgeCardShape())
                        .clickable { step-- },
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.size(ForgeSpacing.sp2))
            Text(
                stringResource(R.string.wizard_title),
                fontSize = ForgeType.fs20,
                fontWeight = FontWeight.Bold,
                color = cs.text1,
            )
            Spacer(Modifier.weight(1f))
            Text(
                "${step + 1}/6",
                fontSize = ForgeType.fs14,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                color = cs.text3,
            )
        }
        ForgeLinearProgress((step + 1) / 6f, Modifier.padding(horizontal = ForgeSpacing.sp3))

        Box(Modifier.weight(1f).padding(ForgeSpacing.sp4)) {
            when (step) {
                0 -> StepLanguage(vm)
                1 -> StepPin(vm) { step++ }
                2 -> StepBiometric(vm)
                3 -> StepTheme(vm)
                4 -> StepImport(vm, nav)
                5 -> StepDecoyGuide(vm)
            }
        }

        // 底部：上一步 / 下一步 / 完成
        Row(
            Modifier
                .fillMaxWidth()
                .padding(ForgeSpacing.sp4),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ForgeButton(
                text = stringResource(R.string.wizard_back),
                onClick = { if (step > 0) step-- },
                variant = ForgeButtonVariant.GHOST,
                enabled = step > 0,
            )
            if (step < 5) {
                ForgeButton(text = stringResource(R.string.wizard_next), onClick = { step++ })
            } else {
                ForgeButton(
                    text = stringResource(R.string.wizard_finish),
                    onClick = {
                        vm.finishWizard()
                        nav.navigate(com.lrxstudio.forgeauth.ui.nav.Routes.LOCK) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }
        }
    }
}


/** 步骤 1：语言（跟随系统/中/英，即时生效） */
@Composable
private fun StepLanguage(vm: ForgeViewModel) {
    val security by vm.security.collectAsState()
    StepScaffold(
        title = stringResource(R.string.wizard_lang_title),
        desc = stringResource(R.string.wizard_lang_desc),
    ) {
        val opts = listOf(
            stringResource(R.string.mode_auto),
            "简体中文",
            "English",
        )
        val idx = when (security.languageTag) {
            null -> 0
            "zh" -> 1
            else -> 2
        }
        val act = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
        ForgeSegmented(
            options = opts,
            selectedIndex = idx,
            onSelect = { i ->
                vm.updateSecurity { cur -> cur.copy(languageTag = when (i) { 0 -> null; 1 -> "zh"; else -> "en" }) }
                // 语言即时生效需重建 Activity 上下文（attachBaseContext 重走）
                act?.recreate()
            },
        )
    }
}

/** 步骤 2：设置 PIN（4-8 位，两次一致） */
@Composable
private fun StepPin(vm: ForgeViewModel, onDone: () -> Unit) {
    val cs = forgeColors
    var pin1 by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    val valid = pin1.length in 4..8 && pin1 == pin2
    StepScaffold(stringResource(R.string.wizard_pin_title), stringResource(R.string.wizard_pin_desc)) {
        Column(verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp3)) {
            ForgeTextField(
                value = pin1,
                onValueChange = { pin1 = it.filter(Char::isDigit).take(8) },
                label = stringResource(R.string.wizard_pin_set),
                keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                error = pin1.isNotEmpty() && pin1.length < 4,
                errorMsg = stringResource(R.string.wizard_pin_too_short),
            )
            ForgeTextField(
                value = pin2,
                onValueChange = { pin2 = it.filter(Char::isDigit).take(8) },
                label = stringResource(R.string.wizard_pin_confirm),
                keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                error = pin2.isNotEmpty() && pin1 != pin2,
                errorMsg = stringResource(R.string.wizard_pin_mismatch),
            )
            // PinLock.setRealPin（data 真实写入，PBKDF2 派生在 data/keystore）
            ForgeButton(
                text = stringResource(R.string.wizard_pin_save),
                onClick = { vm.setRealPin(pin1); onDone() },
                enabled = valid,
            )
        }
    }
}

/** 步骤 3：生物识别（可跳过） */
@Composable
private fun StepBiometric(vm: ForgeViewModel) {
    val security by vm.security.collectAsState()
    StepScaffold(stringResource(R.string.wizard_bio_title), stringResource(R.string.wizard_bio_desc)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(forgeCardShape())
                .background(forgeColors.card)
                .padding(ForgeSpacing.sp3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.wizard_bio_switch), fontSize = ForgeType.fs16, color = forgeColors.text1)
                Text(
                    stringResource(R.string.wizard_bio_note),
                    fontSize = ForgeType.fs12,
                    color = forgeColors.text3,
                )
            }
            ForgeSwitch(
                checked = security.biometricEnabled,
                onCheckedChange = { on -> vm.updateSecurity { it.copy(biometricEnabled = on) } },
            )
        }
    }
}

/** 步骤 4：主题三卡片 + 亮暗（即时预览，A-07 切换不重建数据） */
@Composable
private fun StepTheme(vm: ForgeViewModel) {
    val appearance by vm.appearance.collectAsState()
    StepScaffold(stringResource(R.string.wizard_theme_title), stringResource(R.string.wizard_theme_desc)) {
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
        Spacer(Modifier.height(ForgeSpacing.sp3))
        val modeIdx = appearance.mode.ordinal
        ForgeSegmented(
            options = listOf(
                stringResource(R.string.mode_light),
                stringResource(R.string.mode_dark),
                stringResource(R.string.mode_auto),
            ),
            selectedIndex = modeIdx,
            onSelect = { vm.setAppearance(appearance.copy(mode = ModeKind.entries[it])) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 步骤 5：导入入口（扫码/迁移码/备份文件 → AddScreen 导入页） */
@Composable
private fun StepImport(vm: ForgeViewModel, nav: NavHostController) {
    StepScaffold(stringResource(R.string.wizard_import_title), stringResource(R.string.wizard_import_desc)) {
        Column(verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2)) {
            listOf(
                Triple(R.string.add_scan, R.string.wizard_import_scan_sub, "scan"),
                Triple(R.string.wizard_import_backup, R.string.wizard_import_backup_sub, "import"),
                Triple(R.string.wizard_import_later, R.string.wizard_import_later_sub, ""),
            ).forEach { (res, sub, tab) ->
                ImportRow(
                    title = stringResource(res),
                    sub = stringResource(sub),
                ) {
                    if (tab.isEmpty()) nav.navigate(com.lrxstudio.forgeauth.ui.nav.Routes.add(tab = "manual"))
                    else nav.navigate(com.lrxstudio.forgeauth.ui.nav.Routes.add(tab = tab))
                }
            }
        }
    }
}

/** 步骤 6：伪装库引导（D-18/D-19；双 PIN + decoyVisible 标记说明） */
@Composable
private fun StepDecoyGuide(vm: ForgeViewModel) {
    var enabled by remember { mutableStateOf(false) }
    var fake by remember { mutableStateOf("") }
    StepScaffold(stringResource(R.string.wizard_decoy_title), stringResource(R.string.wizard_decoy_desc)) {
        Column(verticalArrangement = Arrangement.spacedBy(ForgeSpacing.sp3)) {
            ForgeCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(ForgeSpacing.sp3),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.wizard_decoy_switch),
                        Modifier.weight(1f),
                        fontSize = ForgeType.fs16,
                        color = forgeColors.text1,
                    )
                    ForgeSwitch(enabled) { enabled = it }
                }
            }
            if (enabled) {
                ForgeTextField(
                    value = fake,
                    onValueChange = { fake = it.filter(Char::isDigit).take(8) },
                    label = stringResource(R.string.wizard_decoy_fake_pin),
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                    errorMsg = stringResource(R.string.wizard_decoy_hint),
                    error = false,
                )
                // PinLock.setFakePin（data：与真 PIN 同库异哈希，D-18）
                ForgeButton(
                    text = stringResource(R.string.wizard_decoy_save),
                    onClick = {
                        if (fake.length in 4..8) {
                            vm.setFakePin(fake)
                            vm.updateSecurity { it.copy(decoyEnabled = true) }
                        }
                    },
                    enabled = fake.length in 4..8,
                )
                Text(
                    stringResource(R.string.wizard_decoy_footnote),
                    fontSize = ForgeType.fs12,
                    color = forgeColors.text3,
                )
            }
        }
    }
}

// ───────────────────────── 小工具 ─────────────────────────

@Composable
private fun StepScaffold(title: String, desc: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Text(title, fontSize = ForgeType.fs24, fontWeight = FontWeight.Bold, color = forgeColors.text1)
        Spacer(Modifier.height(ForgeSpacing.sp2))
        Text(desc, fontSize = ForgeType.fs14, color = forgeColors.text2)
        Spacer(Modifier.height(ForgeSpacing.sp6))
        content()
    }
}

/** 主题迷你预览卡（原型 .thcard：预览高 64 + 名称 + 说明，选中描边+辉光） */
@Composable
fun ThemePreviewCard(
    kind: ThemeKind,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val pal = com.lrxstudio.forgeauth.ui.theme.paletteOf(kind, dark)
    ForgePressable(
        modifier = modifier
            .clip(forgeCardShape())
            .background(forgeColors.card)
            .then(
                if (selected) Modifier.border(2.dp, pal.primary, forgeCardShape()) else Modifier,
            ),
        onClick = onClick,
    ) { _ ->
        Column(Modifier.padding(ForgeSpacing.sp2)) {
            // 预览体（高 64）：底色 + 行块 + 码块
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(ForgeDimens.themePreviewH)
                    .clip(forgeCardShape())
                    .background(pal.background)
                    .padding(5.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.fillMaxWidth(0.7f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(pal.card2))
                    Box(
                        Modifier
                            .fillMaxWidth(0.86f)
                            .height(16.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(pal.primaryContainer),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Text(
                            "123 456",
                            fontSize = 10.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = pal.onContainer,
                            modifier = Modifier.padding(end = 3.dp),
                        )
                    }
                    Box(Modifier.fillMaxWidth(0.5f).height(8.dp).clip(RoundedCornerShape(3.dp)).background(pal.card2))
                }
            }
            Spacer(Modifier.height(ForgeSpacing.sp1))
            Text(
                stringResource(
                    when (kind) {
                        ThemeKind.MATERIAL -> R.string.theme_material
                        ThemeKind.MUIX -> R.string.theme_miuix
                        ThemeKind.LUMEN -> R.string.theme_lumen
                    },
                ),
                fontSize = ForgeType.fs12,
                fontWeight = FontWeight.SemiBold,
                color = forgeColors.text1,
            )
            Text(
                stringResource(
                    when (kind) {
                        ThemeKind.MATERIAL -> R.string.theme_material_sub
                        ThemeKind.MUIX -> R.string.theme_miuix_sub
                        ThemeKind.LUMEN -> R.string.theme_lumen_sub
                    },
                ),
                fontSize = 10.sp,
                lineHeight = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp),
                color = forgeColors.text3,
                maxLines = 2,
            )
        }
    }
}


@Composable
private fun ImportRow(title: String, sub: String, onClick: () -> Unit) {
    ForgePressable(
        Modifier
            .fillMaxWidth()
            .height(ForgeDimens.rowH)
            .clip(forgeCardShape())
            .background(forgeColors.card),
        onClick = onClick,
    ) { _ ->
        Row(Modifier.fillMaxSize().padding(horizontal = ForgeSpacing.sp3), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = ForgeType.fs16, color = forgeColors.text1)
                Text(sub, fontSize = ForgeType.fs12, color = forgeColors.text3)
            }
            Text("›", fontSize = ForgeType.fs20, color = forgeColors.text3)
        }
    }
}
