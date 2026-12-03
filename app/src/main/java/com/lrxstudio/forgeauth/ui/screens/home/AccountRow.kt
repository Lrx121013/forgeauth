package com.lrxstudio.forgeauth.ui.screens.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lrxstudio.forgeauth.R
import com.lrxstudio.forgeauth.core.OtpAccount
import com.lrxstudio.forgeauth.core.OtpType
import com.lrxstudio.forgeauth.ui.state.CodeEngineHolder
import com.lrxstudio.forgeauth.ui.state.ForgeViewModel
import com.lrxstudio.forgeauth.ui.state.SecuritySettings
import com.lrxstudio.forgeauth.ui.state.formatCode
import com.lrxstudio.forgeauth.ui.state.maskCode
import com.lrxstudio.forgeauth.ui.theme.ForgeCheckbox
import com.lrxstudio.forgeauth.ui.theme.ForgeDimens
import com.lrxstudio.forgeauth.ui.theme.ForgeMotion
import com.lrxstudio.forgeauth.ui.theme.ForgePressable
import com.lrxstudio.forgeauth.ui.theme.ForgeSpacing
import com.lrxstudio.forgeauth.ui.theme.ForgeTag
import com.lrxstudio.forgeauth.ui.theme.ForgeType
import com.lrxstudio.forgeauth.ui.theme.LumenSkin
import com.lrxstudio.forgeauth.ui.theme.ThemeKind
import com.lrxstudio.forgeauth.ui.theme.forgeCardShape
import com.lrxstudio.forgeauth.ui.theme.forgeColors
import com.lrxstudio.forgeauth.ui.theme.forgeKind
import com.lrxstudio.forgeauth.ui.theme.forgeMotion
import com.lrxstudio.forgeauth.ui.theme.parseAccent

/**
 * 账目行 64px（原型 .row / rowHTML）：
 * [勾选框44] 头像40 · 主列(label16 + tags / issuer14) · 码32等宽(min-w 88) · [HOTP +1] · 环20/2 · 秒数22w。
 * 点击=显形/复制（D-16 由 settings 决定）；长按=多选。
 */
@Composable
fun AccountRow(
    vm: ForgeViewModel,
    account: OtpAccount,
    security: SecuritySettings,
    epoch: Long,
    revealed: Boolean,
    selected: Boolean,
    sessionUnlocked: Boolean,
    onTap: () -> Unit,
    onLong: () -> Unit,
    onHotp: () -> Unit,
) {
    val cs = forgeColors
    val showCode = !security.maskCodes || revealed
    val raw = rememberCode(account, epoch)
    val codeText = if (showCode) formatCode(raw, account.type) else maskCode(account)
    val isSteam = account.type == OtpType.STEAM
    val isHotp = account.type == OtpType.HOTP

    ForgePressable(
        modifier = Modifier
            .fillMaxWidth()
            .height(ForgeDimens.rowH)
            .padding(horizontal = ForgeSpacing.sp1),
        onLongClick = onLong,
        onClick = onTap,
    ) { _ ->
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = ForgeSpacing.sp1),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ForgeSpacing.sp2),
        ) {
            if (selected) {
                Box(Modifier.size(ForgeDimens.touchMin), contentAlignment = Alignment.Center) {
                    ForgeCheckbox(checked = true)
                }
            }

            // 头像 40：emoji + 可选账户色（Lumen 细描边）
            val iconTint = parseAccent(account.color).takeUnless { account.color.isEmpty() } ?: cs.primary
            Box(
                Modifier
                    .size(40.dp)
                    .clip(forgeCardShape())
                    .background(cs.card2)
                    .then(
                        if (forgeKind == ThemeKind.LUMEN)
                            Modifier.border(1.dp, cs.outline, forgeCardShape()) else Modifier,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(account.icon.ifEmpty { "🔑" }, fontSize = 19.sp, color = iconTint)
            }

            // 主列：label 16 + tags；issuer 14
            Column(Modifier.weight(1f).padding(end = ForgeSpacing.sp1)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        account.label,
                        fontSize = ForgeType.label16,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 19.sp,
                        color = cs.text1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (account.requireUnlock && !sessionUnlocked) ForgeTag("🔒")
                    if (account.pinned) ForgeTag(stringResource(R.string.tag_pinned))
                    ForgeTag(account.type.name)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        account.issuer,
                        fontSize = ForgeType.issuer14,
                        lineHeight = 16.sp,
                        color = cs.text3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // 码 32px 等宽：显形态 Lumen 渐变辉光
            Text(
                codeText,
                fontFamily = FontFamily.Monospace,
                fontSize = ForgeType.code32,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                lineHeight = 38.sp,
                color = if (showCode) cs.primary else cs.text1,
                modifier = Modifier
                    .widthIn(min = 88.dp)
                    .then(if (showCode && forgeKind == ThemeKind.LUMEN) LumenSkin.codeGlow() else Modifier),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // HOTP：行内 +1 步进；其余：倒计时环 20/2 + 秒数
            if (isHotp) {
                Box(
                    Modifier
                        .widthIn(min = ForgeDimens.touchMin)
                        .height(ForgeDimens.touchMin)
                        .clip(forgeCardShape())
                        .clickable(onClick = onHotp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("+1", fontSize = ForgeType.fs12, fontWeight = FontWeight.Bold, color = cs.primary)
                }
            } else {
                val remain = CodeEngineHolder.current.remainingSec(account, epoch)
                CountdownRing(
                    progress = CodeEngineHolder.current.progress(account, epoch),
                    warn = remain <= ForgeMotion.ringWarnSec,
                )
                Text(
                    "$remain",
                    fontSize = ForgeType.fs12,
                    fontFamily = FontFamily.Monospace,
                    color = cs.text3,
                    modifier = Modifier.widthIn(min = 22.dp),
                )
            }
        }
    }
}

/** 当前码缓存（每秒每行一次生成；engine 纯函数） */
@Composable
private fun rememberCode(account: OtpAccount, epoch: Long): String =
    androidx.compose.runtime.remember(account.id, account.counter, epoch) {
        runCatching { CodeEngineHolder.current.codeFor(account, epoch) }.getOrDefault("••••••")
    }

/**
 * 倒计时环（spec §7：直径 20px、线宽 2px；剩 ≤5s 转 error）。
 * Lumen 呼吸辉光（breathe var(--breath)，drop-shadow 4px primary）。
 */
@Composable
fun CountdownRing(progress: Float, warn: Boolean, modifier: Modifier = Modifier) {
    val cs = forgeColors
    val m = forgeMotion
    val sweep by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(if (m.enabled) 1000 else 0),
        label = "ringSweep",
    )
    val breath = LumenSkin.breathPulse()
    val isLumen = forgeKind == ThemeKind.LUMEN
    val motionOn = forgeMotion.enabled
    Box(
        modifier
            .size(ForgeDimens.ringD)
            .graphicsLayer {
                // Lumen 呼吸：drop-shadow 等效透明度脉动（关动效恒 1）
                if (isLumen && motionOn) alpha = 0.72f + 0.28f * breath
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = ForgeDimens.ringStroke.toPx()
            val r = (size.minDimension - stroke) / 2
            val c = androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2)
            // 轨道 --outline
            drawArc(
                color = cs.outline,
                startAngle = 0f, sweepAngle = 360f, useCenter = false,
                style = Stroke(width = stroke),
                size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                topLeft = androidx.compose.ui.geometry.Offset(c.x - r, c.y - r),
            )
            // 弧 --primary（warn → --err；线端 round）
            drawArc(
                color = if (warn) cs.error else cs.primary,
                startAngle = -90f,
                sweepAngle = 360f * sweep.coerceIn(0f, 1f),
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
                size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                topLeft = androidx.compose.ui.geometry.Offset(c.x - r, c.y - r),
            )
        }
    }
}
