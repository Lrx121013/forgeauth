package com.lrxstudio.forgeauth.ui.theme

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * ForgeXxx 组件层 —— 页面只写语义组件，三皮肤各一套实现（任务书要求）。
 * 尺寸全部引用 Tokens.kt，禁止硬编码（R-12）。
 */

// ────────────────── 形状 ──────────────────

/** 卡片圆角形状：语义令牌 8px + 皮肤系数（M8 / L14 / Miuix20-squircle 近似） */
@Composable
fun forgeCardShape() = RoundedCornerShape(forgeRadius.card)

@Composable
fun forgeDialogShape() = RoundedCornerShape(ForgeRadius.dialog)

// ────────────────── 按压反馈（三皮肤） ──────────────────

/**
 * 通用可按压容器：
 * - Material：背景 card2 按压态（M3 stateLayer 等效）
 * - Miuix：整体缩放 0.985（原型 .row:active transform）
 * - Lumen：水波光晕 + 0.994 缩放（LumenSkin.pressWave 同参数）
 * content 收到 pressed 态以绘制自身叠加层。
 */
@Composable
fun ForgePressable(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.(pressed: Boolean) -> Unit,
) {
    val cs = forgeColors
    val m = forgeMotion
    val kind = forgeKind
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            !pressed -> 1f
            kind == ThemeKind.MUIX -> 0.985f
            kind == ThemeKind.LUMEN -> 0.994f
            else -> 1f
        },
        animationSpec = tween(if (m.enabled) m.interactionMs else 0, easing = ForgeMotion.Ease),
        label = "forgePress",
    )
    Box(
        modifier = modifier
            .scale(scale)
            .background(
                if (pressed && enabled) cs.card2.copy(alpha = 0.8f) else Color.Transparent,
                forgeCardShape(),
            )
            .then(
                if (kind == ThemeKind.LUMEN && pressed && enabled)
                    Modifier.border(1.dp, cs.primary.copy(alpha = 0.6f), forgeCardShape())
                else Modifier
            )
            .combinedClickable(
                enabled = enabled,
                interactionSource = src,
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) { content(pressed) }
}

// ────────────────── 顶栏 56px ──────────────────

@Composable
fun ForgeTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val cs = forgeColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(ForgeDimens.appBarH)
            .padding(horizontal = ForgeSpacing.sp3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            ForgeIconButton(onClick = onBack, glyph = "←")
        }
        Text(
            text = title,
            fontSize = ForgeType.fs20,
            fontWeight = FontWeight.Bold,
            color = cs.text1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (!subtitle.isNullOrEmpty()) {
            Text(
                text = subtitle,
                fontSize = ForgeType.fs12,
                color = cs.text3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(start = ForgeSpacing.sp2)
                    .weight(1f, fill = false),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        actions()
    }
}

/** 图标按钮（触控 ≥44；原型 .iconbtn 圆底） */
@Composable
fun ForgeIconButton(
    onClick: () -> Unit,
    glyph: String,
    modifier: Modifier = Modifier,
    tint: Color? = null,
) {
    val cs = forgeColors
    ForgePressable(
        modifier = modifier
            .size(ForgeDimens.touchMin)
            .clip(CircleShape),
        onClick = onClick,
    ) { _ ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                glyph,
                fontSize = 18.sp,
                color = tint ?: cs.text2,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

// ────────────────── 卡片 ──────────────────

@Composable
fun ForgeCard(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val cs = forgeColors
    Box(
        modifier = modifier
            .clip(forgeCardShape())
            .background(cs.card)
            .then(
                if (forgeKind == ThemeKind.LUMEN)
                    Modifier.border(1.dp, cs.outline.copy(alpha = 0.5f), forgeCardShape())
                else Modifier
            ),
        content = content,
    )
}

// ────────────────── 按钮 ──────────────────

enum class ForgeButtonVariant { FILLED, GHOST, DANGER }

@Composable
fun ForgeButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ForgeButtonVariant = ForgeButtonVariant.FILLED,
    enabled: Boolean = true,
) {
    val cs = forgeColors
    val bg = when (variant) {
        ForgeButtonVariant.FILLED -> cs.primary
        ForgeButtonVariant.GHOST -> Color.Transparent
        ForgeButtonVariant.DANGER -> cs.error
    }
    val fg = when (variant) {
        ForgeButtonVariant.FILLED -> cs.onPrimary
        ForgeButtonVariant.GHOST -> cs.primary
        ForgeButtonVariant.DANGER -> Color.White
    }
    ForgePressable(
        modifier = modifier
            .heightIn(min = ForgeDimens.touchMin)
            .widthIn(min = 88.dp)
            .clip(forgeCardShape())
            .background(bg)
            .then(
                if (variant == ForgeButtonVariant.GHOST)
                    Modifier.border(1.dp, cs.outline, forgeCardShape())
                else Modifier
            )
            .alpha(if (enabled) 1f else 0.5f),
        enabled = enabled,
        onClick = onClick,
    ) { _ ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = ForgeSpacing.sp4),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, fontSize = ForgeType.fs14, fontWeight = FontWeight.SemiBold, color = fg)
        }
    }
}

// ────────────────── 输入框 44px ──────────────────

@Composable
fun ForgeTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String? = null,
    modifier: Modifier = Modifier,
    error: Boolean = false,
    errorMsg: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    monospace: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    keyboardType: KeyboardType = KeyboardType.Text,
    onImeAction: (() -> Unit)? = null,
) {
    val cs = forgeColors
    Column(modifier = modifier) {
        if (label != null) {
            Text(
                label,
                fontSize = ForgeType.fs12,
                fontWeight = FontWeight.SemiBold,
                color = if (error) cs.error else cs.text2,
                modifier = Modifier.padding(bottom = ForgeSpacing.sp1),
            )
        }
        val borderColor = if (error) cs.error else cs.outline
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = TextStyle(
                fontSize = ForgeType.fs16,
                color = if (error) cs.error else cs.text1,
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            ),
            cursorBrush = SolidColor(cs.primary),
            keyboardOptions = KeyboardOptions(imeAction = imeAction, keyboardType = keyboardType),
            keyboardActions = KeyboardActions(
                onDone = { onImeAction?.invoke() },
                onGo = { onImeAction?.invoke() },
            ),
            decorationBox = { inner ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(ForgeDimens.touchMin)
                        .clip(forgeCardShape())
                        .background(cs.card)
                        .border(1.dp, borderColor, forgeCardShape())
                        .padding(horizontal = ForgeSpacing.sp3),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(placeholder, fontSize = ForgeType.fs16, color = cs.text3)
                    }
                    inner()
                }
            },
        )
        if (error && !errorMsg.isNullOrEmpty()) {
            // 错误态：行内红字 12px + 不提交（spec §5 / 原型 .badmsg）
            Text(
                errorMsg,
                fontSize = ForgeType.fs12,
                color = cs.error,
                modifier = Modifier
                    .padding(top = ForgeSpacing.sp1)
                    .height(16.dp),
            )
        }
    }
}

// ────────────────── 开关 ──────────────────

@Composable
fun ForgeSwitch(checked: Boolean, modifier: Modifier = Modifier, onCheckedChange: (Boolean) -> Unit) {
    val cs = forgeColors
    when (forgeKind) {
        ThemeKind.MATERIAL -> Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            colors = SwitchDefaults.colors(
                checkedThumbColor = cs.onPrimary,
                checkedTrackColor = cs.primary,
            ),
        )
        else -> {
            // Miuix / Lumen：手写胶囊开关（宽 44×高 24 ≈ 原型触控）
            val src = remember { MutableInteractionSource() }
            Box(
                modifier
                    .height(24.dp)
                    .widthIn(min = 44.dp)
                    .clip(CircleShape)
                    .background(if (checked) cs.primary else cs.card2)
                    .clickable(interactionSource = src, indication = null) { onCheckedChange(!checked) }
                    .padding(2.dp),
                contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(if (checked) cs.onPrimary else cs.text3),
                )
            }
        }
    }
}

// ────────────────── 复选（多选条行内） ──────────────────

@Composable
fun ForgeCheckbox(checked: Boolean, modifier: Modifier = Modifier) {
    val cs = forgeColors
    Box(
        modifier
            .size(18.dp)
            .clip(RoundedCornerShape(4.dp))
            .border(2.dp, if (checked) cs.primary else cs.outline, RoundedCornerShape(4.dp))
            .background(if (checked) cs.primary else Color.Transparent),
    )
}

// ────────────────── 分段控件（seg3：内高 36 / 热区 44） ──────────────────

@Composable
fun ForgeSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = forgeColors
    Row(
        modifier = modifier
            .height(ForgeDimens.segH)
            .clip(forgeCardShape())
            .background(cs.card2)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { i, label ->
            val sel = i == selectedIndex
            Box(
                Modifier
                    .weight(1f)
                    .height(ForgeDimens.segH - 4.dp)
                    .clip(RoundedCornerShape((forgeRadius.card.value - 2).coerceAtLeast(4f).dp))
                    .background(if (sel) cs.primary else Color.Transparent)
                    // 外层热区 ≥44
                    .clickable { onSelect(i) }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = ForgeType.fs12,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                    color = if (sel) cs.onPrimary else cs.text2,
                    maxLines = 1,
                )
            }
        }
    }
}

// ────────────────── FAB 56×56（点=扫码 / 长按=菜单，行为由页面接） ──────────────────

@Composable
fun ForgeFab(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: String = "＋",
) {
    val cs = forgeColors
    val kind = forgeKind
    ForgePressable(
        modifier = modifier
            .size(ForgeDimens.fab)
            .clip(RoundedCornerShape(fabRadiusOf(kind)))
            .background(cs.primary),
        onClick = onClick,
        onLongClick = onLongClick,
    ) { _ ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(glyph, fontSize = 26.sp, color = cs.onPrimary, lineHeight = 26.sp)
        }
    }
}

// ────────────────── 徽标 tag（10px 圆角 3） ──────────────────

@Composable
fun ForgeTag(text: String, modifier: Modifier = Modifier) {
    val cs = forgeColors
    Text(
        text = text,
        fontSize = 10.sp,
        lineHeight = 14.sp,
        fontFamily = FontFamily.Monospace,
        color = cs.onContainer,
        modifier = modifier
            .padding(start = ForgeSpacing.sp1)
            .background(cs.primaryContainer, RoundedCornerShape(3.dp))
            .padding(horizontal = 4.dp),
        maxLines = 1,
    )
}

// ────────────────── 底部弹层（对话框圆角 16，maxHeight 70%） ──────────────────

@Composable
fun ForgeBottomSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = forgeColors
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(if (forgeMotion.enabled) 150 else 0)),
        exit = fadeOut(tween(if (forgeMotion.enabled) 150 else 0)),
        modifier = modifier,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(
                    animationSpec = tween(if (forgeMotion.enabled) 200 else 0, easing = ForgeMotion.Ease),
                ) { it },
                exit = fadeOut(tween(if (forgeMotion.enabled) 150 else 0)),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = ForgeRadius.dialog, topEnd = ForgeRadius.dialog))
                        .background(cs.surface)
                        .clickable(enabled = false) {} // 吞掉穿透点击，不关面板
                        .padding(
                            start = ForgeSpacing.sp4,
                            end = ForgeSpacing.sp4,
                            top = ForgeSpacing.sp4,
                            bottom = ForgeSpacing.sp6,
                        ),
                    content = content,
                )
            }
        }
    }
}

/** 弹层标题（.sheetin h3 = 20px） */
@Composable
fun ForgeSheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        fontSize = ForgeType.fs20,
        fontWeight = FontWeight.Bold,
        color = forgeColors.text1,
        modifier = modifier.padding(bottom = ForgeSpacing.sp2),
    )
}

/** 居中确认对话框（圆角 16=对话框令牌；三主题共用 token 绘制） */
@Composable
fun ForgeDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String,
    text: String? = null,
    confirmLabel: String? = null,
    onConfirm: (() -> Unit)? = null,
    danger: Boolean = false,
    content: @Composable (ColumnScope.() -> Unit)? = null,
) {
    if (!visible) return
    val cs = forgeColors
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 320.dp)
                .padding(horizontal = ForgeSpacing.sp6)
                .clip(forgeDialogShape())
                .background(cs.surface)
                .padding(ForgeSpacing.sp4),
        ) {
            Text(title, fontSize = ForgeType.fs20, fontWeight = FontWeight.Bold, color = cs.text1)
            if (text != null) {
                Text(
                    text,
                    fontSize = ForgeType.fs14,
                    color = cs.text2,
                    modifier = Modifier.padding(top = ForgeSpacing.sp2),
                )
            }
            content?.invoke(this)
            if (confirmLabel != null && onConfirm != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = ForgeSpacing.sp4),
                    horizontalArrangement = Arrangement.End,
                ) {
                    ForgeButton(
                        text = androidx.compose.ui.res.stringResource(com.lrxstudio.forgeauth.R.string.common_cancel),
                        onClick = onDismiss,
                        variant = ForgeButtonVariant.GHOST,
                    )
                    Spacer(Modifier.width(ForgeSpacing.sp2))
                    ForgeButton(
                        text = confirmLabel,
                        onClick = onConfirm,
                        variant = if (danger) ForgeButtonVariant.DANGER else ForgeButtonVariant.FILLED,
                    )
                }
            }
        }
    }
}

// ────────────────── 线性进度（向导 4px） ──────────────────

@Composable
fun ForgeLinearProgress(progress: Float, modifier: Modifier = Modifier) {
    val cs = forgeColors
    Box(
        modifier
            .fillMaxWidth()
            .height(ForgeDimens.progressBar)
            .clip(CircleShape)
            .background(cs.card2),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(ForgeDimens.progressBar)
                .clip(CircleShape)
                .background(
                    // Brush 与 Color 混型无 background 重载 → 统一 Brush（SolidColor 亦是 Brush）
                    if (forgeKind == ThemeKind.LUMEN)
                        androidx.compose.ui.graphics.Brush.horizontalGradient(
                            listOf(cs.primary, cs.accent),
                        )
                    else
                        androidx.compose.ui.graphics.SolidColor(cs.primary),
                ),
        )
    }
}

// ────────────────── 骨架行 shimmer（loading 态 64px/行） ──────────────────

@Composable
fun ForgeSkeletonRow(modifier: Modifier = Modifier) {
    val cs = forgeColors
    val m = forgeMotion
    // 原型 .skel i::after shimmer 1.2s linear infinite；关动效时静止
    val pulse: Float = if (m.enabled) {
        val t = rememberInfiniteTransition(label = "shimmer")
        val a by t.animateFloat(
            initialValue = 0.55f, targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(ForgeMotion.shimmerMs / 2, easing = ForgeMotion.Ease),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "shimmerA",
        )
        a
    } else 1f
    Box(
        modifier
            .fillMaxWidth()
            .height(ForgeDimens.rowH)
            .clip(forgeCardShape())
            .background(cs.card)
            .alpha(pulse),
    )
}

// ────────────────── 行/区块通用 ──────────────────

/** 设置分组行：min-height 64、下分隔 outline（原型 .mrow） */
@Composable
fun ForgeSettingRow(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val cs = forgeColors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = ForgeDimens.rowH)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = ForgeSpacing.sp3, vertical = ForgeSpacing.sp2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp3),
        content = content,
    )
}

/** 设置区块标题（12px 大写感 letterSpacing） */
@Composable
fun ForgeSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        fontSize = ForgeType.fs12,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        color = forgeColors.text3,
        modifier = modifier.padding(horizontal = ForgeSpacing.sp1, vertical = ForgeSpacing.sp1),
    )
}

// ────────────────── 空状态（插画位 96 + 标题 + 描述 + 按钮） ──────────────────

@Composable
fun ForgeEmptyState(
    title: String,
    desc: String,
    actionLabel: String,
    onAction: () -> Unit,
    glyph: String = "🔐",
    modifier: Modifier = Modifier,
) {
    val cs = forgeColors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(ForgeSpacing.sp6),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(ForgeDimens.emptyIllustration)
                .clip(forgeCardShape())
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(
                        listOf(cs.primaryContainer, cs.card2),
                    )
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(glyph, fontSize = 36.sp)
        }
        Spacer(Modifier.height(ForgeSpacing.sp4))
        Text(title, fontSize = ForgeType.fs16, color = cs.text1, textAlign = TextAlign.Center)
        Spacer(Modifier.height(ForgeSpacing.sp1))
        Text(
            desc,
            fontSize = ForgeType.fs12,
            color = cs.text3,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(bottom = ForgeSpacing.sp4),
        )
        ForgeButton(text = actionLabel, onClick = onAction)
    }
}
