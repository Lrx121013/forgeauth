package com.lrxstudio.forgeauth.ui.theme

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Lumen 皮肤渲染原语（spec D-15 动效拉满；回扣原型 [data-theme=lumen] 规则）：
 * - breathe  呼吸 drop-shadow：animation:breathe var(--breath)（开 3.2s / 弱 6.4s / 强 1.6s / 关 0）
 * - 按压水波：.row:active{box-shadow:inset 0 0 0 1px primary + 0 0 22px glow; transform:scale(.994)}
 * - 码区渐变：linear 90° transparent→primary@10% + radial 次色@20%（::after）
 */
object LumenSkin {

    /** 呼吸光强 0→1→0（关动效时恒 0，不建 transition 省帧） */
    @Composable
    fun breathPulse(): Float {
        val m = LocalForgeMotion.current
        if (!m.enabled || m.breathMs <= 0) return 0f
        val t = rememberInfiniteTransition(label = "lumenBreath")
        val p by t.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(m.breathMs / 2, easing = ForgeMotion.Ease),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "lumenBreathP",
        )
        return p
    }

    /** 外层光晕：模拟 box-shadow 0 0 18px primary@22%（Lumen 卡片/按钮） */
    @Composable
    fun glow(strength: Float = 1f): Brush =
        Brush.radialGradient(
            colors = listOf(
                (LocalForgeColors.current.glow ?: Color.Transparent)
                    .copy(alpha = 0.22f * strength),
                Color.Transparent,
            ),
        )

    /** 按压水波 + 微缩（原型 :active scale .994 + inset 描边发光） */
    @Composable
    fun pressWave(
        modifier: Modifier = Modifier,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)? = null,
        content: @Composable () -> Unit,
    ) {
        val cs = LocalForgeColors.current
        val m = LocalForgeMotion.current
        val src = remember { MutableInteractionSource() }
        val pressed by src.collectIsPressedAsState()
        val shape = RoundedCornerShape(LocalForgeRadius.current.card)
        val scale by androidx.compose.animation.core.animateFloatAsState(
            targetValue = if (pressed) 0.994f else 1f,
            animationSpec = tween(if (m.enabled) m.interactionMs else 0, easing = ForgeMotion.Ease),
            label = "lumenPressScale",
        )
        Box(
            modifier = modifier
                .scale(scale)
                .background(
                    if (pressed) cs.card2.copy(alpha = 0.9f) else Color.Transparent,
                    shape,
                )
                .drawWithContent {
                    drawContent()
                    if (pressed) {
                        // inset 0 0 0 1px primary + 外圈 glow
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    (cs.glow ?: cs.primary).copy(alpha = 0.28f),
                                    Color.Transparent,
                                ),
                                center = Offset(size.width / 2, size.height / 2),
                                radius = maxOf(size.width, size.height) * 0.75f,
                            ),
                        )
                        drawOutline(
                            outline = shape.createOutline(size, layoutDirection, this),
                            color = cs.primary.copy(alpha = 0.9f),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f),
                        )
                    }
                }
                .combinedClickable(
                    interactionSource = src,
                    indication = null,
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
        ) { content() }
    }

    /** 码区显形渐变底（.rcode.rev：linear transparent→primary@10% + radial secondary@20%） */
    @Composable
    fun codeGlow(): Modifier {
        val cs = LocalForgeColors.current
        if (cs.glow == null) return Modifier
        return Modifier.background(
            Brush.linearGradient(
                colors = listOf(Color.Transparent, cs.glow.copy(alpha = 0.10f)),
            ),
            RoundedCornerShape(4.dp),
        ).drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.radialGradient(
                    center = Offset(size.width * 0.8f, size.height / 2),
                    radius = size.maxDimension * 0.9f,
                    colors = listOf(
                        (cs.glowSecondary ?: Color.Transparent).copy(alpha = 0.20f),
                        Color.Transparent,
                    ),
                ),
            )
        }
    }
}
