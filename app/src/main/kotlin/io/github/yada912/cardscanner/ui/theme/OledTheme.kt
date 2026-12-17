package io.github.yada912.cardscanner.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.yada912.cardscanner.ui.config.UiConfig

@Immutable
data class OledPalette(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val error: Color,
    val warning: Color,
)

@Immutable
data class OledMetrics(
    val cornerRadius: Dp,
    val outlineWidth: Dp,
    val containerPadding: Dp,
    val itemSpacing: Dp,
    val sectionSpacing: Dp,
    val buttonHeight: Dp,
    val monoDumpSize: TextUnit,
    val monoTextStyle: TextStyle,
)

val LocalUiConfig = staticCompositionLocalOf { UiConfig.default() }
val LocalOledPalette = staticCompositionLocalOf { paletteFromConfig(UiConfig.default()) }
val LocalOledMetrics = staticCompositionLocalOf { metricsFromConfig(UiConfig.default()) }

fun parseHexColorOrDefault(hex: String, fallback: Color): Color {
    val clean = hex.trim().removePrefix("#")
    val parsed = clean.toLongOrNull(16) ?: return fallback
    return when (clean.length) {
        6 -> Color((0xFF000000L or parsed))
        8 -> Color(parsed)
        else -> fallback
    }
}

fun paletteFromConfig(config: UiConfig): OledPalette {
    val t = config.theme
    val bg = parseHexColorOrDefault(t.background, Color(0xFF000000))
    val surf = parseHexColorOrDefault(t.surface, Color(0xFF0E0E0E))
    val accent = parseHexColorOrDefault(t.accent, Color(0xFF00E676))
    val onAccent = if (accent.luminance() > 0.45f) Color.Black else Color.White
    val elevated = Color(
        red = (surf.red + 0.03f).coerceAtMost(1f),
        green = (surf.green + 0.03f).coerceAtMost(1f),
        blue = (surf.blue + 0.03f).coerceAtMost(1f),
        alpha = 1f,
    )
    return OledPalette(
        background = bg,
        surface = surf,
        surfaceElevated = elevated,
        outline = parseHexColorOrDefault(t.outline, Color(0xFF262626)),
        textPrimary = parseHexColorOrDefault(t.textPrimary, Color(0xFFFFFFFF)),
        textSecondary = parseHexColorOrDefault(t.textSecondary, Color(0xFF8E8E93)),
        accent = accent,
        onAccent = onAccent,
        error = parseHexColorOrDefault(t.error, Color(0xFFFF453A)),
        warning = parseHexColorOrDefault(t.warning, Color(0xFFFFB300)),
    )
}

fun metricsFromConfig(config: UiConfig): OledMetrics {
    val g = config.geometry
    val densityMultiplier = when (g.contentDensity) {
        "compact" -> 0.85f
        "spacious" -> 1.25f
        else -> 1.0f
    }
    val padding = (g.containerPaddingDp * densityMultiplier).coerceIn(6f, 28f).dp
    val itemSpace = (10f * densityMultiplier).coerceIn(6f, 18f).dp
    val sectionSpace = (16f * densityMultiplier).coerceIn(10f, 28f).dp
    val buttonH = (44f * g.buttonScale).coerceIn(34f, 62f).dp
    val dumpSize = (config.typography.monoDumpFontSizeSp * config.typography.monoScale).coerceIn(8.5f, 22f).sp
    val monoFamily = resolveMonoFont(config.typography.monoFont)

    return OledMetrics(
        cornerRadius = g.cornerRadiusDp.dp,
        outlineWidth = g.outlineWidthDp.dp,
        containerPadding = padding,
        itemSpacing = itemSpace,
        sectionSpacing = sectionSpace,
        buttonHeight = buttonH,
        monoDumpSize = dumpSize,
        monoTextStyle = TextStyle(
            fontFamily = monoFamily,
            fontSize = dumpSize,
            lineHeight = dumpSize * 1.35f,
            letterSpacing = config.typography.letterSpacingSp.sp,
        ),
    )
}

fun resolveSansFont(name: String): FontFamily = when (name.lowercase()) {
    "system", "roboto", "sans", "inter", "sf pro" -> FontFamily.SansSerif
    "serif" -> FontFamily.Serif
    "mono", "monospace" -> FontFamily.Monospace
    else -> FontFamily.SansSerif
}

fun resolveMonoFont(name: String): FontFamily = when (name.lowercase()) {
    "jetbrains mono", "sf mono", "monospace", "roboto mono" -> FontFamily.Monospace
    else -> FontFamily.Monospace
}

@Composable
fun CardScannerTheme(
    config: UiConfig,
    content: @Composable () -> Unit,
) {
    val palette = paletteFromConfig(config)
    val metrics = metricsFromConfig(config)
    val scale = config.typography.textScale.coerceIn(0.8f, 1.5f)
    val spacing = config.typography.letterSpacingSp.sp
    val sans = resolveSansFont(config.typography.sansFont)

    val colorScheme = darkColorScheme(
        primary = palette.accent,
        onPrimary = palette.onAccent,
        primaryContainer = palette.surfaceElevated,
        onPrimaryContainer = palette.accent,
        secondary = palette.textSecondary,
        onSecondary = palette.background,
        secondaryContainer = palette.surfaceElevated,
        onSecondaryContainer = palette.textPrimary,
        background = palette.background,
        onBackground = palette.textPrimary,
        surface = palette.surface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.surfaceElevated,
        onSurfaceVariant = palette.textSecondary,
        outline = palette.outline,
        outlineVariant = palette.outline,
        error = palette.error,
        onError = Color.Black,
        surfaceTint = Color.Transparent,
    )

    val typography = Typography(
        headlineMedium = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = (22f * scale).sp,
            lineHeight = (28f * scale).sp,
            letterSpacing = spacing,
            color = palette.textPrimary,
        ),
        titleLarge = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.SemiBold,
            fontSize = (18f * scale).sp,
            lineHeight = (24f * scale).sp,
            letterSpacing = spacing,
            color = palette.textPrimary,
        ),
        titleMedium = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Medium,
            fontSize = (15f * scale).sp,
            lineHeight = (20f * scale).sp,
            letterSpacing = spacing,
            color = palette.textPrimary,
        ),
        bodyLarge = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Normal,
            fontSize = (14f * scale).sp,
            lineHeight = (20f * scale).sp,
            letterSpacing = spacing,
            color = palette.textPrimary,
        ),
        bodyMedium = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Normal,
            fontSize = (13f * scale).sp,
            lineHeight = (18f * scale).sp,
            letterSpacing = spacing,
            color = palette.textPrimary,
        ),
        bodySmall = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Normal,
            fontSize = (11.5f * scale).sp,
            lineHeight = (16f * scale).sp,
            letterSpacing = spacing,
            color = palette.textSecondary,
        ),
        labelLarge = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Medium,
            fontSize = (13f * scale).sp,
            lineHeight = (16f * scale).sp,
            letterSpacing = spacing,
        ),
        labelMedium = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Medium,
            fontSize = (11.5f * scale).sp,
            lineHeight = (14f * scale).sp,
            letterSpacing = (0.3f + config.typography.letterSpacingSp).sp,
        ),
        labelSmall = TextStyle(
            fontFamily = sans,
            fontWeight = FontWeight.Medium,
            fontSize = (10.5f * scale).sp,
            lineHeight = (13f * scale).sp,
            letterSpacing = (0.4f + config.typography.letterSpacingSp).sp,
        ),
    )

    val shapes = Shapes(
        small = RoundedCornerShape((config.geometry.cornerRadiusDp * 0.7f).dp),
        medium = RoundedCornerShape(config.geometry.cornerRadiusDp.dp),
        large = RoundedCornerShape((config.geometry.cornerRadiusDp * 1.15f).dp),
    )

    CompositionLocalProvider(
        LocalUiConfig provides config,
        LocalOledPalette provides palette,
        LocalOledMetrics provides metrics,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = shapes,
            content = content,
        )
    }
}
