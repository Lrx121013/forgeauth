package com.lrxstudio.forgeauth.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme as miuixDark
import top.yukonga.miuix.kmp.theme.lightColorScheme as miuixLight

/**
 * 三主题渲染树分发（spec A-07：共用语义 Token 层，切换不重建数据层）。
 *
 * - MATERIAL → MaterialTheme(M3 色板，色值取自本项目语义 token)
 * - MUIX     → top.yukonga.miuix.kmp.theme.MiuixTheme + keyColor #3482FF
 *   （库 API 为 experimental，按 README 用法 MiuixTheme(colors=…)；
 *    0.9.4 无稳定按色参构造器，故亮/暗走库自带 light/darkColorScheme()，
 *    keyColor 与强调色覆盖由 ForgeXxx 组件层的语义 token 绘制承担——
 *    组件层不依赖 miuix 控件签名，保证盲编译安全。）
 * - LUMEN    → 纯手写 Compose 渲染（辉光 gradient / 呼吸 animationSpec 见 LumenSkin.kt）
 */
enum class ThemeKind { MATERIAL, MUIX, LUMEN }

/** 外观模式：亮 / 暗 / 跟随系统（原型 data-mode 段控件） */
enum class ModeKind { LIGHT, DARK, AUTO }

/** UI 侧皮肤状态（由 SettingsStore 驱动；即时切换不重建数据层 A-07） */
@Immutable
data class ForgeAppearance(
    val themeKind: ThemeKind = ThemeKind.LUMEN,      // 默认皮肤基准（§7）
    val mode: ModeKind = ModeKind.DARK,
    val accentHex: String? = null,                   // null = 跟随主题
    val motion: MotionKind = MotionKind.ON,
)

val LocalForgeColors = staticCompositionLocalOf { paletteOf(ThemeKind.LUMEN, dark = true) }
val LocalThemeKind = staticCompositionLocalOf { ThemeKind.LUMEN }
val LocalForgeRadius = staticCompositionLocalOf { ForgeRadius.of(ThemeKind.LUMEN) }
val LocalForgeMotion = staticCompositionLocalOf { ForgeMotion.of(MotionKind.ON) }
val LocalIsDark = staticCompositionLocalOf { true }

/** 十六进制强调色 → Color（解析失败返回 null=跟随主题） */
fun parseAccent(hex: String?): Color? {
    if (hex.isNullOrEmpty()) return null
    val v = hex.removePrefix("#")
    return runCatching {
        Color(("FF" + if (v.length == 6) v else v).toLong(16))
    }.getOrNull()
}

@Composable
fun ForgeAppTheme(
    appearance: ForgeAppearance = ForgeAppearance(),
    content: @Composable () -> Unit,
) {
    val dark = when (appearance.mode) {
        ModeKind.LIGHT -> false
        ModeKind.DARK -> true
        ModeKind.AUTO -> isSystemInDarkTheme()
    }
    val base = paletteOf(appearance.themeKind, dark)
    // 自定义强调色：覆盖 primary，onPrimary 按模式取墨/白（原型 setAccent 行为）
    val accent = parseAccent(appearance.accentHex)
    val colors = if (accent != null)
        base.copy(primary = accent, onPrimary = onAccentFor(dark))
    else base

    val motion = ForgeMotion.of(appearance.motion)
    val radius = ForgeRadius.of(appearance.themeKind)

    CompositionLocalProvider(
        LocalForgeColors provides colors,
        LocalThemeKind provides appearance.themeKind,
        LocalForgeRadius provides radius,
        LocalForgeMotion provides motion,
        LocalIsDark provides dark,
    ) {
        when (appearance.themeKind) {
            ThemeKind.MATERIAL -> MaterialTheme(
                // M3 渲染树：桥接语义 token → M3 ColorScheme（其余槽位取 M3 默认）
                colorScheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
                    primary = colors.primary,
                    onPrimary = colors.onPrimary,
                    primaryContainer = colors.primaryContainer,
                    onPrimaryContainer = colors.onContainer,
                    secondary = colors.accent,
                    background = colors.background,
                    onBackground = colors.text1,
                    surface = colors.surface,
                    onSurface = colors.text1,
                    surfaceVariant = colors.card,
                    onSurfaceVariant = colors.text2,
                    outline = colors.outline,
                    error = colors.error,
                ),
                content = content,
            )

            ThemeKind.MUIX -> MiuixTheme(
                // README 用法：MiuixTheme(colors = …)。experimental API。
                colors = if (dark) miuixDark() else miuixLight(),
                content = content,
            )

            ThemeKind.LUMEN -> {
                // 纯手写渲染树：不套 MaterialTheme，组件层全部吃 CompositionLocal
                content()
            }
        }
    }
}

/* 便捷读取（页面/组件内统一入口，避免各屏重复 .current 链） */
val forgeColors: ForgeColorScheme
    @Composable get() = LocalForgeColors.current
val forgeKind: ThemeKind
    @Composable get() = LocalThemeKind.current
val forgeRadius: ForgeRadius
    @Composable get() = LocalForgeRadius.current
val forgeMotion: ForgeMotion
    @Composable get() = LocalForgeMotion.current
val forgeDark: Boolean
    @Composable get() = LocalIsDark.current
