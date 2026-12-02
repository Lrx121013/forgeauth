package com.lrxstudio.forgeauth.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A-07 语义令牌层 —— 三主题 × 亮暗 = 六组合全部落数。
 * 数值 1:1 回扣 prototype-v1.html `:root` + `[data-theme=…][data-mode=…]` CSS 变量
 * （spec §7「标注数值清单」与「主题预览基准」）。
 * 页面层只读本文件的令牌，禁止散落魔法数（R-12 验收 A/B/C 组行对照此处）。
 */

// ────────────────────────────── 色彩令牌 ──────────────────────────────

/** 语义色彩槽位（对应原型 --bg/--surface/--card/--card2/--primary/…） */
data class ForgeColorScheme(
    val background: Color,        // --bg
    val surface: Color,           // --surface（弹层/Sheet 底）
    val card: Color,              // --card
    val card2: Color,             // --card2（按压态/次级底）
    val primary: Color,           // --primary
    val onPrimary: Color,         // --on-primary
    val primaryContainer: Color,  // --primary-c
    val onContainer: Color,       // --on-c
    val accent: Color,            // --accent
    val text1: Color,             // --text
    val text2: Color,             // --text2
    val text3: Color,             // --text3
    val outline: Color,           // --outline
    val error: Color,             // --err
    /** Lumen 专属辉光主色；其余主题为 null（不画 glow/shadow 光晕） */
    val glow: Color?,
    /** Lumen 呼吸渐变次色（码区 radial 渐变 #6C8CFF@20%）；其余 null */
    val glowSecondary: Color?,
)

private object Palette {
    // ---- Material3（spec §7：primary #6750A4 亮 / #D0BCFF 暗，tonal 表面）----
    val MaterialLight = ForgeColorScheme(
        background = Color(0xFFFEF7FF), surface = Color(0xFFF3EDF7),
        card = Color(0xFFECE6F0), card2 = Color(0xFFE7E0EC),
        primary = Color(0xFF6750A4), onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFEADDFF), onContainer = Color(0xFF21005D),
        accent = Color(0xFF6C8CFF),
        text1 = Color(0xFF1D1B20), text2 = Color(0xFF49454F), text3 = Color(0xFF625B71),
        outline = Color(0xFF79747E), error = Color(0xFFB3261E),
        glow = null, glowSecondary = null,
    )
    val MaterialDark = ForgeColorScheme(
        background = Color(0xFF141218), surface = Color(0xFF1D1B20),
        card = Color(0xFF2B2930), card2 = Color(0xFF36343B),
        primary = Color(0xFFD0BCFF), onPrimary = Color(0xFF381E72),
        primaryContainer = Color(0xFF4F378B), onContainer = Color(0xFFEADDFF),
        accent = Color(0xFF6C8CFF),
        text1 = Color(0xFFE6E0E9), text2 = Color(0xFFCAC4D0), text3 = Color(0xFF938F99),
        outline = Color(0xFF938F99), error = Color(0xFFF2B8B5),
        glow = null, glowSecondary = null,
    )

    // ---- Miuix / HyperOS（keyColor #3482FF；亮底 #FFFFFF / 暗底 #1C1C1E）----
    val MiuixLight = ForgeColorScheme(
        background = Color(0xFFF2F2F7), surface = Color(0xFFFFFFFF),
        card = Color(0xFFFFFFFF), card2 = Color(0xFFF5F5F7),
        primary = Color(0xFF3482FF), onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDCE9FF), onContainer = Color(0xFF0B4FBF),
        accent = Color(0xFF3482FF),
        text1 = Color(0xFF1A1A1A), text2 = Color(0xFF5C5C60), text3 = Color(0xFF8E8E93),
        outline = Color(0xFFD6D6DA), error = Color(0xFFD70015),
        glow = null, glowSecondary = null,
    )
    val MiuixDark = ForgeColorScheme(
        background = Color(0xFF000000), surface = Color(0xFF1C1C1E),
        card = Color(0xFF1C1C1E), card2 = Color(0xFF2C2C2E),
        primary = Color(0xFF3482FF), onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFF1E3A6E), onContainer = Color(0xFFCFE2FF),
        accent = Color(0xFF5A9BFF),
        text1 = Color(0xFFFFFFFF), text2 = Color(0xFFB8B8BD), text3 = Color(0xFF8E8E93),
        outline = Color(0xFF3A3A3C), error = Color(0xFFFF453A),
        glow = null, glowSecondary = null,
    )

    // ---- Lumen 自研（默认皮肤；深炭蓝 #0C1116 / 卡片 #161D26 / 薄荷 #34E0C8 / 靛蓝 #6C8CFF）----
    val LumenDark = ForgeColorScheme(
        background = Color(0xFF0C1116), surface = Color(0xFF101720),
        card = Color(0xFF161D26), card2 = Color(0xFF1C2530),
        primary = Color(0xFF34E0C8), onPrimary = Color(0xFF04231E),
        primaryContainer = Color(0xFF123B39), onContainer = Color(0xFF8FF5E6),
        accent = Color(0xFF6C8CFF),
        text1 = Color(0xFFE9F2F6), text2 = Color(0xFF9FB4C0), text3 = Color(0xFF6C8291),
        outline = Color(0xFF2A3644), error = Color(0xFFFF6B7A),
        glow = Color(0xFF34E0C8), glowSecondary = Color(0x336C8CFF),
    )
    // 亮模式：雾白底 + 同色系深调强调（§7 主题预览基准末行）
    val LumenLight = ForgeColorScheme(
        background = Color(0xFFF4F8FA), surface = Color(0xFFFFFFFF),
        card = Color(0xFFFFFFFF), card2 = Color(0xFFEDF3F6),
        primary = Color(0xFF0E9C88), onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFD4F5EE), onContainer = Color(0xFF04564A),
        accent = Color(0xFF3F5FD6),
        text1 = Color(0xFF0F1B22), text2 = Color(0xFF405663), text3 = Color(0xFF7A8F9B),
        outline = Color(0xFFCBD9E0), error = Color(0xFFC62828),
        glow = Color(0xFF0E9C88), glowSecondary = Color(0x333F5FD6),
    )
}

/** 六组合取色 */
fun paletteOf(kind: ThemeKind, dark: Boolean): ForgeColorScheme = when (kind) {
    ThemeKind.MATERIAL -> if (dark) Palette.MaterialDark else Palette.MaterialLight
    ThemeKind.MUIX -> if (dark) Palette.MiuixDark else Palette.MiuixLight
    ThemeKind.LUMEN -> if (dark) Palette.LumenDark else Palette.LumenLight
}

/** 自定义强调色覆盖 primary 用：暗底上文字取深墨、亮底上取白（原型 setAccent 同逻辑） */
fun onAccentFor(dark: Boolean): Color = if (dark) Color(0xFF04231E) else Color(0xFFFFFFFF)

// ────────────────────────────── 尺寸令牌 ──────────────────────────────

/** 4px 基数间距体系（原型 --sp1..--sp6） */
object ForgeSpacing {
    val sp1 = 4.dp
    val sp2 = 8.dp
    val sp3 = 12.dp   // 内边距（小）
    val sp4 = 16.dp   // 内边距（大）
    val sp6 = 24.dp   // 区块间隔
}

/** 锁定尺寸（spec §7 清单 → 一一对应，禁止改动） */
object ForgeDimens {
    val fab = 56.dp                 // FAB 56×56
    val touchMin = 44.dp            // 触控目标 ≥44
    val rowH = 64.dp                // 主屏账目行高 / 设置分组行 ≥64
    val groupHeaderH = 48.dp        // 组头
    val searchH = 48.dp             // 搜索栏
    val ringD = 20.dp               // 倒计时环直径
    val ringStroke = 2.dp           // 倒计时环线宽
    val bioBtn = 44.dp              // 锁屏生物按钮
    val keyH = 72.dp                // 数字键盘键 72×72（≥44 触控）
    val appBarH = 56.dp             // App 顶栏
    val emptyIllustration = 96.dp   // 空状态插画位
    val segH = 36.dp                // 段控件高（外层热区 44）
    val viewfinder = 180.dp         // 扫码取景框 180×180（原型示意；真机全屏取景）
    val themePreviewH = 64.dp       // 主题卡迷你预览高
    val swatch = 44.dp              // 色板 44×44
    val widgetW = 160.dp            // Widget 单码卡
    val widgetH = 80.dp
    val dotSize = 12.dp             // 锁屏 PIN 点 12px / 间距 12px
    val cornerBracket = 24.dp       // 取景框四角括号 24×24、3px 描边
    val cornerBracketStroke = 3.dp
    val scanLineH = 2.dp            // 扫描线 2px
    val progressBar = 4.dp          // 向导进度条 4px（4 基数）
    val selbarH = 44.dp             // 多选条按钮 ≥44
}

/**
 * 圆角：语义令牌 8px + 皮肤系数（spec §9 原型歧义取值）。
 * 对话框恒 16px，不随皮肤。
 */
data class ForgeRadius(val card: androidx.compose.ui.unit.Dp) {
    companion object {
        val cardSemantic = 8.dp     // --r-card 语义锁定值
        val dialog = 16.dp          // --r-dlg
        fun of(kind: ThemeKind): ForgeRadius = when (kind) {
            ThemeKind.MATERIAL -> ForgeRadius(8.dp)   // M3 原样
            ThemeKind.LUMEN -> ForgeRadius(14.dp)     // 皮肤层系数
            ThemeKind.MUIX -> ForgeRadius(20.dp)      // squircle
        }
    }
}

/** FAB 圆角皮肤系数（原型：material 16 / miuix 28 / lumen=卡片 14） */
fun fabRadiusOf(kind: ThemeKind) = when (kind) {
    ThemeKind.MATERIAL -> 16.dp
    ThemeKind.MUIX -> 28.dp
    ThemeKind.LUMEN -> 14.dp
}

// ────────────────────────────── 字阶 ──────────────────────────────

/** 字阶 12/14/16/20/24/32（spec §7；码字 32px 等宽） */
object ForgeType {
    val fs12 = 12.sp
    val fs14 = 14.sp
    val fs16 = 16.sp
    val fs20 = 20.sp
    val fs24 = 24.sp
    val code32 = 32.sp              // --code-fs，配 FontFamily.Monospace
    val issuer14 = 14.sp            // --issuer-fs
    val label16 = 16.sp             // 行内 label 走 fs16
}

// ────────────────────────────── 动效令牌 ──────────────────────────────

enum class MotionKind { OFF, ON, LOW, HIGH }

/**
 * 动效强度（原型 [data-motion]）：
 * off → --breath:0s  --dur:0ms（禁用 shimmer/scanline/breathe）
 * on  → 3.2s / 200ms；low → 6.4s / 260ms；high → 1.6s / 150ms
 */
data class ForgeMotion(
    val breathMs: Int,        // Lumen 呼吸周期
    val interactionMs: Int,   // 通用过渡 --dur
    val enabled: Boolean,
) {
    companion object {
        fun of(kind: MotionKind): ForgeMotion = when (kind) {
            MotionKind.OFF -> ForgeMotion(0, 0, false)
            MotionKind.ON -> ForgeMotion(3200, 200, true)
            MotionKind.LOW -> ForgeMotion(6400, 260, true)
            MotionKind.HIGH -> ForgeMotion(1600, 150, true)
        }
        /** cubic-bezier(.2,0,0,1)（M3 emphasized 同源） */
        val Ease = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
        val shimmerMs = 1200   // 骨架 shimmer 1.2s
        val scanlineMs = 2400 // 扫描线往复 2.4s
        val ringWarnSec = 5   // 剩余 ≤5s 转 error 色
    }
}

// ────────────────────────────── 色板 ──────────────────────────────

/** 设置·强调色 6 色板（原型 #accents：跟随主题渐变 + 5 实色；标注 44×44·6 色） */
object AccentPalette {
    data class Swatch(val hex: String, val color: Color?, val isFollowTheme: Boolean = false)
    val list = listOf(
        Swatch("follow", Color.Unspecified, isFollowTheme = true), // linear-gradient(34E0C8→6C8CFF)
        Swatch("#34E0C8", Color(0xFF34E0C8)),
        Swatch("#6C8CFF", Color(0xFF6C8CFF)),
        Swatch("#6750A4", Color(0xFF6750A4)),
        Swatch("#3482FF", Color(0xFF3482FF)),
        Swatch("#FF8A3D", Color(0xFFFF8A3D)),
    )
}

/** 添加页·图标颜色 6 色（原型 #iconColors；默认按 label 首字符哈希 → 不选色） */
object IconColorPalette {
    val list = listOf(
        "#6750A4", "#3482FF", "#34E0C8", "#6C8CFF", "#FF8A3D", "#FF5C7A",
    )
}
