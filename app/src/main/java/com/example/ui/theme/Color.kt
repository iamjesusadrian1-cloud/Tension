package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.core.graphics.ColorUtils

enum class AxiomThemePalette(
    val displayName: String,
    val backgroundHex: Color,
    val surfaceHex: Color,
    val accentHex: Color,
    val secondaryColor: Color,
    val tertiaryColor: Color,
) {
    NEON_VICE(
        displayName = "Neón Vice",
        backgroundHex = Color(0xFF0B0914),
        surfaceHex = Color(0xFF18132B),
        accentHex = Color(0xFFFF007F),
        secondaryColor = Color(0xFFA855F7),
        tertiaryColor = Color(0xFF00E5FF),
    ),
    AXIOM_TECH(
        displayName = "Axiom Tech",
        backgroundHex = Color(0xFF08090C),
        surfaceHex = Color(0xFF12151E),
        accentHex = Color(0xFF007AFF),
        secondaryColor = Color(0xFF38BDF8),
        tertiaryColor = Color(0xFF6366F1),
    ),
    SUNSET_AXIOM(
        displayName = "Sunset Axiom",
        backgroundHex = Color(0xFF140D14),
        surfaceHex = Color(0xFF241824),
        accentHex = Color(0xFFFF5E00),
        secondaryColor = Color(0xFFFF9E00),
        tertiaryColor = Color(0xFFFF2E63),
    ),
    ;

    fun gradientColors(): List<Color> = listOf(accentHex, secondaryColor, tertiaryColor)
}

// Neón Vice (Default)
val NeonViceBackground = Color(0xFF0B0914)
val NeonViceSurface = Color(0xFF18132B)
val NeonViceSurfaceLow = Color(0xFF120E21)
val NeonViceSurfaceHigh = Color(0xFF211A3B)
val NeonViceSurfaceVariant = Color(0xFF292147)
val NeonViceAccent = Color(0xFFFF007F)
val NeonViceSecondary = Color(0xFFA855F7)

// Axiom Tech
val AxiomTechBackground = Color(0xFF08090C)
val AxiomTechSurface = Color(0xFF12151E)
val AxiomTechSurfaceLow = Color(0xFF0D1017)
val AxiomTechSurfaceHigh = Color(0xFF1A1F2C)
val AxiomTechSurfaceVariant = Color(0xFF222838)
val AxiomTechAccent = Color(0xFF007AFF)
val AxiomTechSecondary = Color(0xFF38BDF8)

// Sunset Axiom
val SunsetAxiomBackground = Color(0xFF140D14)
val SunsetAxiomSurface = Color(0xFF241824)
val SunsetAxiomSurfaceLow = Color(0xFF1C121C)
val SunsetAxiomSurfaceHigh = Color(0xFF2F202F)
val SunsetAxiomSurfaceVariant = Color(0xFF3A283A)
val SunsetAxiomAccent = Color(0xFFFF5E00)
val SunsetAxiomSecondary = Color(0xFFFF9E00)

val NeonViceColorScheme = darkColorScheme(
    primary = NeonViceAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4D0027),
    onPrimaryContainer = Color(0xFFFFD9E6),
    secondary = NeonViceSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF321C4D),
    onSecondaryContainer = Color(0xFFEDD9FF),
    tertiary = Color(0xFF00E5FF),
    onTertiary = Color(0xFF002024),
    background = NeonViceBackground,
    onBackground = Color(0xFFF4F1FA),
    surface = NeonViceSurface,
    onSurface = Color(0xFFF4F1FA),
    surfaceVariant = NeonViceSurfaceVariant,
    onSurfaceVariant = Color(0xFFB3A9CC),
    surfaceContainerLowest = NeonViceBackground,
    surfaceContainerLow = NeonViceSurfaceLow,
    surfaceContainer = NeonViceSurface,
    surfaceContainerHigh = NeonViceSurfaceHigh,
    surfaceContainerHighest = NeonViceSurfaceVariant,
    outline = Color(0xFF3E3366),
    outlineVariant = Color(0xFF292147),
)

val AxiomTechColorScheme = darkColorScheme(
    primary = AxiomTechAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF002B5C),
    onPrimaryContainer = Color(0xFFD6E7FF),
    secondary = AxiomTechSecondary,
    onSecondary = Color(0xFF001F2E),
    secondaryContainer = Color(0xFF0F2D42),
    onSecondaryContainer = Color(0xFFC7ECFF),
    tertiary = Color(0xFF6366F1),
    onTertiary = Color.White,
    background = AxiomTechBackground,
    onBackground = Color(0xFFF0F4FA),
    surface = AxiomTechSurface,
    onSurface = Color(0xFFF0F4FA),
    surfaceVariant = AxiomTechSurfaceVariant,
    onSurfaceVariant = Color(0xFF9AA5B8),
    surfaceContainerLowest = AxiomTechBackground,
    surfaceContainerLow = AxiomTechSurfaceLow,
    surfaceContainer = AxiomTechSurface,
    surfaceContainerHigh = AxiomTechSurfaceHigh,
    surfaceContainerHighest = AxiomTechSurfaceVariant,
    outline = Color(0xFF2C344A),
    outlineVariant = Color(0xFF1D2231),
)

val SunsetAxiomColorScheme = darkColorScheme(
    primary = SunsetAxiomAccent,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF521E00),
    onPrimaryContainer = Color(0xFFFFDBC9),
    secondary = SunsetAxiomSecondary,
    onSecondary = Color(0xFF291700),
    secondaryContainer = Color(0xFF472B00),
    onSecondaryContainer = Color(0xFFFFE1BA),
    tertiary = Color(0xFFFF2E63),
    onTertiary = Color.White,
    background = SunsetAxiomBackground,
    onBackground = Color(0xFFFAF1F4),
    surface = SunsetAxiomSurface,
    onSurface = Color(0xFFFAF1F4),
    surfaceVariant = SunsetAxiomSurfaceVariant,
    onSurfaceVariant = Color(0xFFC4AEBC),
    surfaceContainerLowest = SunsetAxiomBackground,
    surfaceContainerLow = SunsetAxiomSurfaceLow,
    surfaceContainer = SunsetAxiomSurface,
    surfaceContainerHigh = SunsetAxiomSurfaceHigh,
    surfaceContainerHighest = SunsetAxiomSurfaceVariant,
    outline = Color(0xFF4D354D),
    outlineVariant = Color(0xFF332233),
)

fun Color.isVeryDark(): Boolean {
    val luminance = ColorUtils.calculateLuminance(
        android.graphics.Color.rgb(
            (red * 255f).toInt().coerceIn(0, 255),
            (green * 255f).toInt().coerceIn(0, 255),
            (blue * 255f).toInt().coerceIn(0, 255),
        ),
    )
    return luminance < 0.045
}

fun Color.contrastingForeground(): Color {
    val luminance = ColorUtils.calculateLuminance(
        android.graphics.Color.rgb(
            (red * 255f).toInt().coerceIn(0, 255),
            (green * 255f).toInt().coerceIn(0, 255),
            (blue * 255f).toInt().coerceIn(0, 255),
        ),
    )
    return if (luminance > 0.56) Color(0xFF101018) else Color.White
}

fun AxiomThemePalette.toColorScheme(
    customAccent: Color? = null,
    customGradientColors: List<Color>? = null,
): ColorScheme {
    val base = when (this) {
        AxiomThemePalette.NEON_VICE -> NeonViceColorScheme
        AxiomThemePalette.AXIOM_TECH -> AxiomTechColorScheme
        AxiomThemePalette.SUNSET_AXIOM -> SunsetAxiomColorScheme
    }
    val customPalette = when {
        !customGradientColors.isNullOrEmpty() -> customGradientColors
        customAccent != null -> listOf(customAccent)
        else -> null
    } ?: return base

    val c1 = customPalette[0]
    val c2 = customPalette.getOrElse(1) { c1 }
    val c3 = customPalette.getOrElse(2) { c2 }

    val allVeryDark = customPalette.all { it.isVeryDark() }
    if (allVeryDark) {
        val surfaceLow = lerp(c1, Color(0xFF0C0C10), 0.65f)
        val surfaceMid = lerp(c1, Color(0xFF111116), 0.72f)
        val surfaceHigh = lerp(c1, Color(0xFF191920), 0.78f)
        val surfaceHighest = lerp(c1, Color(0xFF23232C), 0.82f)
        val crispSilver = Color(0xFFF4F4F7)
        val softSilver = Color(0xFFD4D4DC)
        val mutedSilver = Color(0xFFA1A1AA)
        return base.copy(
            primary = crispSilver,
            onPrimary = Color(0xFF09090B),
            primaryContainer = Color(0xFF1E1E24),
            onPrimaryContainer = Color.White,
            secondary = softSilver,
            onSecondary = Color(0xFF09090B),
            secondaryContainer = Color(0xFF18181E),
            onSecondaryContainer = Color.White,
            tertiary = mutedSilver,
            onTertiary = Color(0xFF09090B),
            background = c1,
            surface = surfaceMid,
            surfaceVariant = surfaceHighest,
            surfaceContainerLowest = c1,
            surfaceContainerLow = surfaceLow,
            surfaceContainer = surfaceMid,
            surfaceContainerHigh = surfaceHigh,
            surfaceContainerHighest = surfaceHighest,
            outline = Color(0xFF3A3A44),
            outlineVariant = Color(0xFF24242C),
        )
    }

    val uiPrimary = if (!c1.isVeryDark()) {
        c1
    } else {
        customPalette.firstOrNull { !it.isVeryDark() } ?: Color(0xFFF4F4F7)
    }
    val uiSecondary = if (!c2.isVeryDark()) c2 else uiPrimary
    val uiTertiary = if (!c3.isVeryDark()) c3 else uiSecondary

    val darkBase = Color(0xFF0B0A13)
    val surfaceLow = lerp(Color(0xFF12111D), c1, 0.08f)
    val surfaceMid = lerp(Color(0xFF171625), c2, 0.09f)
    val surfaceHigh = lerp(Color(0xFF201E33), c3, 0.11f)
    val surfaceHighest = lerp(Color(0xFF28263F), uiPrimary, 0.12f)

    return base.copy(
        primary = uiPrimary,
        onPrimary = uiPrimary.contrastingForeground(),
        primaryContainer = lerp(darkBase, uiPrimary, 0.30f),
        onPrimaryContainer = Color.White,
        secondary = uiSecondary,
        onSecondary = uiSecondary.contrastingForeground(),
        secondaryContainer = lerp(darkBase, uiSecondary, 0.28f),
        onSecondaryContainer = Color.White,
        tertiary = uiTertiary,
        onTertiary = uiTertiary.contrastingForeground(),
        background = if (c1.isVeryDark()) c1 else lerp(darkBase, c1, 0.06f),
        surface = surfaceMid,
        surfaceVariant = surfaceHighest,
        surfaceContainerLowest = if (c1.isVeryDark()) c1 else lerp(darkBase, c1, 0.05f),
        surfaceContainerLow = surfaceLow,
        surfaceContainer = surfaceMid,
        surfaceContainerHigh = surfaceHigh,
        surfaceContainerHighest = surfaceHighest,
        outline = lerp(Color(0xFF393652), uiSecondary, 0.24f),
        outlineVariant = lerp(Color(0xFF262338), uiPrimary, 0.20f),
    )
}
