package com.limelight.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class LunarAppearance(val label: String) {
    Dark("Graphite Dark"),
    Oled("OLED Black"),
    Light("Lunar Silver"),
}

@Immutable
data class LunarPalette(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceGlass: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val silverHighlight: Color,
    val lunarAccent: Color,
    val lunarAccentSoft: Color,
    val statusConnected: Color,
    val statusWarning: Color,
    val statusOffline: Color,
)

@Immutable
data class LunarAccessibilityConfig(
    val reducedMotion: Boolean = false,
    val reducedTransparency: Boolean = false,
    val adaptiveShadersEnabled: Boolean = true,
    val hapticStrength: Float = 0.8f,
    val leftHandedLayout: Boolean = false,
    val touchTargetScale: Float = 1.0f,
)

val LocalLunarPalette = staticCompositionLocalOf { GraphiteDarkPalette }
val LocalLunarAccessibility = staticCompositionLocalOf { LunarAccessibilityConfig() }

val GraphiteDarkPalette = LunarPalette(
    background = Color(0xFF0C0E13),
    surface = Color(0xFF131720),
    surfaceElevated = Color(0xFF1B202C),
    surfaceGlass = Color(0xB8191E29),
    hairline = Color(0x24E6EAF2),
    textPrimary = Color(0xFFF1F4FA),
    textSecondary = Color(0xFF9AA3B5),
    silverHighlight = Color(0xFFDCE2EE),
    lunarAccent = Color(0xFF7AA2F7),
    lunarAccentSoft = Color(0x2E7AA2F7),
    statusConnected = Color(0xFF6BCB9E),
    statusWarning = Color(0xFFE5B869),
    statusOffline = Color(0xFF6E7687),
)

val OledBlackPalette = GraphiteDarkPalette.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF080A0E),
    surfaceElevated = Color(0xFF11151E),
    surfaceGlass = Color(0xCC0B0E14),
)

val LunarLightPalette = LunarPalette(
    background = Color(0xFFF4F6FA),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFE9EDF5),
    surfaceGlass = Color(0xCCFFFFFF),
    hairline = Color(0x1F131720),
    textPrimary = Color(0xFF121620),
    textSecondary = Color(0xFF596275),
    silverHighlight = Color(0xFF2B3242),
    lunarAccent = Color(0xFF3E6AE1),
    lunarAccentSoft = Color(0x1F3E6AE1),
    statusConnected = Color(0xFF229A66),
    statusWarning = Color(0xFFC5851F),
    statusOffline = Color(0xFF8A93A6),
)

private val LunarTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Medium,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp,
    ),
)

private val LunarShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MoonlightLunarTheme(
    appearance: LunarAppearance = LunarAppearance.Dark,
    accessibility: LunarAccessibilityConfig = LunarAccessibilityConfig(),
    content: @Composable () -> Unit,
) {
    val palette = when (appearance) {
        LunarAppearance.Dark -> GraphiteDarkPalette
        LunarAppearance.Oled -> OledBlackPalette
        LunarAppearance.Light -> LunarLightPalette
    }

    val colorScheme = if (appearance == LunarAppearance.Light) {
        lightColorScheme(
            primary = palette.lunarAccent,
            background = palette.background,
            surface = palette.surface,
            surfaceVariant = palette.surfaceElevated,
            onPrimary = Color.White,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.hairline,
        )
    } else {
        darkColorScheme(
            primary = palette.lunarAccent,
            background = palette.background,
            surface = palette.surface,
            surfaceVariant = palette.surfaceElevated,
            onPrimary = Color(0xFF0A0D14),
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.hairline,
        )
    }

    CompositionLocalProvider(
        LocalLunarPalette provides palette,
        LocalLunarAccessibility provides accessibility,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = LunarTypography,
            shapes = LunarShapes,
            content = content,
        )
    }
}
