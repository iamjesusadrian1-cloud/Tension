package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

enum class AxiomThemePalette(
    val displayName: String,
    val backgroundHex: Color,
    val surfaceHex: Color,
    val accentHex: Color,
) {
    NEON_VICE(
        displayName = "Neón Vice",
        backgroundHex = Color(0xFF0B0914),
        surfaceHex = Color(0xFF18132B),
        accentHex = Color(0xFFFF007F),
    ),
    AXIOM_TECH(
        displayName = "Axiom Tech",
        backgroundHex = Color(0xFF08090C),
        surfaceHex = Color(0xFF12151E),
        accentHex = Color(0xFF007AFF),
    ),
    SUNSET_AXIOM(
        displayName = "Sunset Axiom",
        backgroundHex = Color(0xFF140D14),
        surfaceHex = Color(0xFF241824),
        accentHex = Color(0xFFFF5E00),
    ),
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

fun AxiomThemePalette.toColorScheme(customAccent: Color? = null): ColorScheme {
    val base = when (this) {
        AxiomThemePalette.NEON_VICE -> NeonViceColorScheme
        AxiomThemePalette.AXIOM_TECH -> AxiomTechColorScheme
        AxiomThemePalette.SUNSET_AXIOM -> SunsetAxiomColorScheme
    }
    return if (customAccent != null) {
        base.copy(
            primary = customAccent,
            primaryContainer = customAccent.copy(alpha = 0.22f),
            onPrimaryContainer = Color.White,
        )
    } else {
        base
    }
}
