package com.example.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils

val AxiomShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Immutable
data class AxiomGradientSpec(
    val rawColors: List<Color>,
    val topColor: Color,
    val midColor: Color,
    val bottomColor: Color,
)

val LocalAxiomGradientSpec = staticCompositionLocalOf {
    buildAxiomMainGradientSpec(AxiomThemePalette.NEON_VICE.gradientColors())
}

fun buildAxiomMainGradientSpec(colors: List<Color>): AxiomGradientSpec {
    val cleanColors = colors.take(3).ifEmpty { AxiomThemePalette.NEON_VICE.gradientColors() }
    return if (cleanColors.size == 1) {
        val c = cleanColors[0]
        if (c.isVeryDark()) {
            AxiomGradientSpec(
                rawColors = cleanColors,
                topColor = c,
                midColor = c,
                bottomColor = c,
            )
        } else {
            val stop = tuneMainUiStop(c, minL = 0.16f, maxL = 0.30f)
            AxiomGradientSpec(
                rawColors = cleanColors,
                topColor = stop,
                midColor = stop,
                bottomColor = stop,
            )
        }
    } else if (cleanColors.size == 2) {
        val top = tuneMainUiStop(cleanColors[0], minL = 0.19f, maxL = 0.36f)
        val bot = tuneMainUiStop(cleanColors[1], minL = 0.14f, maxL = 0.28f)
        val mid = lerp(top, bot, 0.50f)
        AxiomGradientSpec(
            rawColors = cleanColors,
            topColor = top,
            midColor = mid,
            bottomColor = bot,
        )
    } else {
        val top = tuneMainUiStop(cleanColors[0], minL = 0.19f, maxL = 0.36f)
        val mid = tuneMainUiStop(cleanColors[1], minL = 0.16f, maxL = 0.31f)
        val bot = tuneMainUiStop(cleanColors[2], minL = 0.13f, maxL = 0.26f)
        AxiomGradientSpec(
            rawColors = cleanColors,
            topColor = top,
            midColor = mid,
            bottomColor = bot,
        )
    }
}

private fun tuneMainUiStop(
    color: Color,
    minL: Float,
    maxL: Float,
): Color {
    if (color.isVeryDark()) return color
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color.toArgb(), hsl)
    if (hsl[1] > 0.05f) {
        hsl[1] = (hsl[1] + 0.06f).coerceIn(0f, 0.90f)
    }
    hsl[2] = hsl[2].coerceIn(minL, maxL)
    return Color(ColorUtils.HSLToColor(hsl))
}

fun Modifier.axiomMainGradientBackground(): Modifier = composed {
    val spec = LocalAxiomGradientSpec.current
    val isSingleSolidBlack = spec.rawColors.size == 1 && spec.rawColors[0].isVeryDark()
    val gradTop by animateColorAsState(
        targetValue = spec.topColor,
        animationSpec = tween(durationMillis = 450),
        label = "axiom_main_grad_top",
    )
    val gradMid by animateColorAsState(
        targetValue = spec.midColor,
        animationSpec = tween(durationMillis = 450),
        label = "axiom_main_grad_mid",
    )
    val gradBot by animateColorAsState(
        targetValue = spec.bottomColor,
        animationSpec = tween(durationMillis = 450),
        label = "axiom_main_grad_bot",
    )

    if (isSingleSolidBlack) {
        this.background(gradTop)
    } else {
        this
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(gradTop, gradMid, gradBot),
                ),
            )
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        gradMid.copy(alpha = 0.34f),
                        Color.Transparent,
                        gradTop.copy(alpha = 0.24f),
                    ),
                ),
            )
            .background(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.00f to Color.Black.copy(alpha = 0.12f),
                        0.55f to Color.Black.copy(alpha = 0.18f),
                        1.00f to Color.Black.copy(alpha = 0.32f),
                    ),
                ),
            )
    }
}

@Composable
fun AxiomPlayerTheme(
    palette: AxiomThemePalette = AxiomThemePalette.NEON_VICE,
    customAccent: Color? = null,
    customGradientColors: List<Color>? = null,
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val activeCustomGradient = when {
        !customGradientColors.isNullOrEmpty() -> customGradientColors
        customAccent != null -> listOf(customAccent)
        else -> null
    }
    // Dark mode is forced by default for Axiom Player across all three palettes
    val colorScheme = if (darkTheme) {
        palette.toColorScheme(
            customAccent = customAccent,
            customGradientColors = activeCustomGradient,
        )
    } else {
        palette.toColorScheme(
            customAccent = customAccent,
            customGradientColors = activeCustomGradient,
        )
    }

    val rawGradientColors = activeCustomGradient ?: palette.gradientColors()
    val gradientSpec = remember(rawGradientColors) {
        buildAxiomMainGradientSpec(rawGradientColors)
    }

    CompositionLocalProvider(LocalAxiomGradientSpec provides gradientSpec) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AxiomTypography,
            shapes = AxiomShapes,
            content = content,
        )
    }
}
