package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val AxiomShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun AxiomPlayerTheme(
    palette: AxiomThemePalette = AxiomThemePalette.NEON_VICE,
    customAccent: Color? = null,
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    // Dark mode is forced by default for Axiom Player across all three palettes
    val colorScheme = if (darkTheme) {
        palette.toColorScheme(customAccent = customAccent)
    } else {
        palette.toColorScheme(customAccent = customAccent)
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AxiomTypography,
        shapes = AxiomShapes,
        content = content,
    )
}
