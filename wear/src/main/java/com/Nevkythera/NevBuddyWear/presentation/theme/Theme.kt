package com.Nevkythera.NevBuddyWear.presentation.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import com.Nevkythera.NevBuddyWear.data.CloudSettings

/**
 * NevBuddy 主题：Material 3 Expressive，默认标准蓝。
 *
 * Wear Compose Material3 的 ColorScheme 与通用 M3 不是同一个类（多出 primaryDim /
 * surfaceContainer 等角色），这里为四个主题色各自构造完整方案。
 * 显示大小通过等比缩放 Density.density 实现（dp 与 sp 一起缩放，图标/按钮/间距/文字都跟随），
 * 复刻 Neva 的做法，替换原「字体大小」三档设置。
 */

/**
 * 把主界面按「显示大小」缩放后的 [Density] 带进 dialog 的独立窗口。
 *
 * Wear AlertDialog 底层是独立的 Compose Dialog window，它自己的 AndroidComposeView 会用
 * 系统 density 硬覆盖 LocalDensity，于是在主题里按 displayScale 算出的缩放 density 传不进
 * dialog 内容。自定义 CompositionLocal 不受这个平台覆盖影响，故在 dialog 各槽位里用
 * [DialogScaledDensity] 把它重新 provide 回 LocalDensity。
 */
val LocalNevBuddyDensity = compositionLocalOf<Density> { Density(1f, 1f) }

@Composable
fun DialogScaledDensity(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDensity provides LocalNevBuddyDensity.current) {
        content()
    }
}

/** 标准蓝：以 Material 蓝色调色板（Google Blue 种子）构造的深色方案。 */
private val BlueColorScheme = ColorScheme(
    primary = ColorBluePrimary,
    primaryDim = ColorBluePrimaryDim,
    onPrimary = ColorBlueOnPrimary,
    primaryContainer = ColorBluePrimaryContainer,
    onPrimaryContainer = ColorBlueOnPrimaryContainer,
    secondary = ColorBlueSecondary,
    secondaryDim = ColorBlueSecondaryDim,
    secondaryContainer = ColorBlueSecondaryContainer,
    onSecondary = ColorBlueOnSecondary,
    onSecondaryContainer = ColorBlueOnSecondaryContainer,
    tertiary = ColorBlueTertiary,
    tertiaryDim = ColorBlueTertiaryDim,
    tertiaryContainer = ColorBlueTertiaryContainer,
    onTertiary = ColorBlueOnTertiary,
    onTertiaryContainer = ColorBlueOnTertiaryContainer,
    surfaceContainerLow = ColorSurfaceLow,
    surfaceContainer = ColorSurface,
    surfaceContainerHigh = ColorSurfaceHigh,
    onSurface = ColorOnSurface,
    onSurfaceVariant = ColorOnSurfaceVariant,
    outline = ColorOutline,
    outlineVariant = ColorOutlineVariant,
    background = ColorBackground,
    onBackground = ColorOnBackground,
    error = ColorError,
    errorDim = ColorErrorDim,
    errorContainer = ColorErrorContainer,
    onError = ColorOnError,
    onErrorContainer = ColorOnErrorContainer
)

private val GreenColorScheme = BlueColorScheme.copy(
    primary = ColorGreenPrimary,
    primaryDim = ColorGreenPrimaryDim,
    onPrimary = ColorGreenOnPrimary,
    primaryContainer = ColorGreenPrimaryContainer,
    onPrimaryContainer = ColorGreenOnPrimaryContainer,
    secondary = ColorGreenSecondary,
    secondaryDim = ColorGreenSecondaryDim,
    secondaryContainer = ColorGreenSecondaryContainer,
    onSecondary = ColorGreenOnSecondary,
    onSecondaryContainer = ColorGreenOnSecondaryContainer,
    tertiary = ColorGreenTertiary,
    tertiaryDim = ColorGreenTertiaryDim,
    tertiaryContainer = ColorGreenTertiaryContainer,
    onTertiary = ColorGreenOnTertiary,
    onTertiaryContainer = ColorGreenOnTertiaryContainer
)

private val PurpleColorScheme = BlueColorScheme.copy(
    primary = ColorPurplePrimary,
    primaryDim = ColorPurplePrimaryDim,
    onPrimary = ColorPurpleOnPrimary,
    primaryContainer = ColorPurplePrimaryContainer,
    onPrimaryContainer = ColorPurpleOnPrimaryContainer,
    secondary = ColorPurpleSecondary,
    secondaryDim = ColorPurpleSecondaryDim,
    secondaryContainer = ColorPurpleSecondaryContainer,
    onSecondary = ColorPurpleOnSecondary,
    onSecondaryContainer = ColorPurpleOnSecondaryContainer,
    tertiary = ColorPurpleTertiary,
    tertiaryDim = ColorPurpleTertiaryDim,
    tertiaryContainer = ColorPurpleTertiaryContainer,
    onTertiary = ColorPurpleOnTertiary,
    onTertiaryContainer = ColorPurpleOnTertiaryContainer
)

private val AmberColorScheme = BlueColorScheme.copy(
    primary = ColorAmberPrimary,
    primaryDim = ColorAmberPrimaryDim,
    onPrimary = ColorAmberOnPrimary,
    primaryContainer = ColorAmberPrimaryContainer,
    onPrimaryContainer = ColorAmberOnPrimaryContainer,
    secondary = ColorAmberSecondary,
    secondaryDim = ColorAmberSecondaryDim,
    secondaryContainer = ColorAmberSecondaryContainer,
    onSecondary = ColorAmberOnSecondary,
    onSecondaryContainer = ColorAmberOnSecondaryContainer,
    tertiary = ColorAmberTertiary,
    tertiaryDim = ColorAmberTertiaryDim,
    tertiaryContainer = ColorAmberTertiaryContainer,
    onTertiary = ColorAmberOnTertiary,
    onTertiaryContainer = ColorAmberOnTertiaryContainer
)

fun colorSchemeOf(themeColor: String): ColorScheme = when (themeColor) {
    CloudSettings.THEME_GREEN -> GreenColorScheme
    CloudSettings.THEME_PURPLE -> PurpleColorScheme
    CloudSettings.THEME_AMBER -> AmberColorScheme
    else -> BlueColorScheme
}

@Composable
fun NevBuddyTheme(
    themeColor: String = CloudSettings.THEME_BLUE,
    displayScale: Float = 1f,
    content: @Composable () -> Unit
) {
    val baseDensity = LocalDensity.current
    // 等比缩放 density（dp 与 sp 一起缩放），保留系统字体缩放偏好（与 Neva 一致）。
    val scaledDensity = Density(
        baseDensity.density * displayScale,
        baseDensity.fontScale,
    )
    val colorScheme = colorSchemeOf(themeColor)
    CompositionLocalProvider(
        LocalDensity provides scaledDensity,
        LocalNevBuddyDensity provides scaledDensity,
        LocalNevBuddyColorScheme provides colorScheme,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}

/** 当前 Wear 取色方案，供标准 M3 主题映射复用（同 Neva 的 LocalNevaColorScheme）。 */
private val LocalNevBuddyColorScheme = staticCompositionLocalOf<ColorScheme> { BlueColorScheme }

/**
 * 标准 Material3 控件（如 Slider）的主题：从 Wear 取色方案映射出标准 M3 ColorScheme，
 * 使滑块颜色跟随当前主题色（蓝/绿/紫/琥珀）。
 */
@Composable
fun NevBuddyM3Theme(content: @Composable () -> Unit) {
    val wear = LocalNevBuddyColorScheme.current
    val m3 = androidx.compose.material3.darkColorScheme().copy(
        primary = wear.primary,
        onPrimary = wear.onPrimary,
        primaryContainer = wear.primaryContainer,
        onPrimaryContainer = wear.onPrimaryContainer,
        inversePrimary = wear.primary,
        secondary = wear.secondary,
        onSecondary = wear.onSecondary,
        secondaryContainer = wear.secondaryContainer,
        onSecondaryContainer = wear.onSecondaryContainer,
        tertiary = wear.tertiary,
        onTertiary = wear.onTertiary,
        tertiaryContainer = wear.tertiaryContainer,
        onTertiaryContainer = wear.onTertiaryContainer,
        background = wear.background,
        onBackground = wear.onBackground,
        surface = wear.surfaceContainerLow,
        onSurface = wear.onSurface,
        surfaceVariant = wear.surfaceContainer,
        onSurfaceVariant = wear.onSurfaceVariant,
        surfaceTint = wear.primary,
        error = wear.error,
        onError = wear.onError,
        errorContainer = wear.errorContainer,
        onErrorContainer = wear.onErrorContainer,
        outline = wear.outline,
        outlineVariant = wear.outlineVariant,
    )
    androidx.compose.material3.MaterialTheme(colorScheme = m3) {
        content()
    }
}
