package com.example.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AudioSettingsState
import com.example.ui.theme.AxiomThemePalette
import com.example.ui.theme.buildAxiomMainGradientSpec
import com.example.ui.theme.contrastingForeground
import com.example.ui.theme.isVeryDark
import java.util.Locale
import kotlin.math.roundToInt

private val QuickAccentSwatches = listOf(
    Color(0xFF000000),
    Color(0xFFFF007F),
    Color(0xFF007AFF),
    Color(0xFFFF5E00),
    Color(0xFF00E5FF),
    Color(0xFF10B981),
    Color(0xFFA855F7),
)

@Composable
fun ThemeSettingsSubScreen(
    activePalette: AxiomThemePalette,
    customAccent: Color?,
    savedCustomAccent: Color,
    customGradientColorCount: Int,
    savedCustomGradientColors: List<Color>,
    onSelectPalette: (AxiomThemePalette) -> Unit,
    onSelectCustomTheme: () -> Unit,
    onCustomAccentChange: (Color) -> Unit,
    onCustomGradientColorChange: (Int, Color) -> Unit,
    onCustomGradientCountChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCustomActive = customAccent != null
    val normalizedCount = customGradientColorCount.coerceIn(1, 3)
    val threeSlots = remember(savedCustomGradientColors, savedCustomAccent) {
        listOf(
            savedCustomGradientColors.getOrElse(0) { savedCustomAccent },
            savedCustomGradientColors.getOrElse(1) { Color(0xFFFF007F) },
            savedCustomGradientColors.getOrElse(2) { Color(0xFF00E5FF) },
        )
    }
    val activeCustomGradient = remember(threeSlots, normalizedCount) {
        threeSlots.take(normalizedCount)
    }

    LazyColumn(
        modifier = modifier
            .widthIn(max = 700.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.settings_palettes_section),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.settings_palettes_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 3 Preset Palettes + 4th Dedicated Custom Gradient Option
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AxiomThemePalette.entries.forEach { palette ->
                    PaletteSelectionCard(
                        palette = palette,
                        isSelected = !isCustomActive && palette == activePalette,
                        onClick = { onSelectPalette(palette) },
                    )
                }

                CustomThemeSelectionCard(
                    customColors = activeCustomGradient,
                    isSelected = isCustomActive,
                    onClick = onSelectCustomTheme,
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.settings_color_picker_section),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Text(
                    text = stringResource(R.string.settings_color_picker_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                CustomGradientColorPicker(
                    allThreeSlots = threeSlots,
                    colorCount = normalizedCount,
                    onColorCountChange = onCustomGradientCountChange,
                    onSlotColorChange = { index, color ->
                        if (index == 0) {
                            onCustomAccentChange(color)
                        }
                        onCustomGradientColorChange(index, color)
                    },
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
fun AudioSettingsSubScreen(
    audioSettings: AudioSettingsState,
    onCrossfadeChange: (Int) -> Unit,
    onGaplessChange: (Boolean) -> Unit,
    onVolumeNormalizationChange: (Boolean) -> Unit,
    onSkipSilenceChange: (Boolean) -> Unit,
    onFadeOnPauseChange: (Boolean) -> Unit,
    onFadeOnPauseDurationChange: (Int) -> Unit,
    onOpenEqualizer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier
            .widthIn(max = 700.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Crossfade card
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("audio_crossfade_card"),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.64f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = stringResource(R.string.audio_crossfade_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        ) {
                            Text(
                                text = if (audioSettings.crossfadeSeconds == 0) {
                                    stringResource(R.string.audio_crossfade_off)
                                } else {
                                    stringResource(R.string.audio_crossfade_seconds, audioSettings.crossfadeSeconds)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.audio_crossfade_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Slider(
                        value = audioSettings.crossfadeSeconds.toFloat(),
                        onValueChange = { onCrossfadeChange(it.roundToInt().coerceIn(0, 12)) },
                        valueRange = 0f..12f,
                        steps = 11,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("audio_crossfade_slider"),
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
                        ),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(0, 3, 6, 9, 12).forEach { sec ->
                            val selected = audioSettings.crossfadeSeconds == sec
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onCrossfadeChange(sec) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = if (sec == 0) "Off" else "${sec}s",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Audio quality & perfection switches
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.64f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    SettingsSwitchItem(
                        icon = Icons.Rounded.SkipNext,
                        title = stringResource(R.string.audio_gapless_title),
                        subtitle = stringResource(R.string.audio_gapless_desc),
                        checked = audioSettings.gaplessEnabled,
                        onCheckedChange = onGaplessChange,
                        testTag = "audio_gapless_switch",
                    )
                    SettingsSwitchItem(
                        icon = Icons.Rounded.VolumeUp,
                        title = stringResource(R.string.audio_normalize_title),
                        subtitle = stringResource(R.string.audio_normalize_desc),
                        checked = audioSettings.volumeNormalization,
                        onCheckedChange = onVolumeNormalizationChange,
                        testTag = "audio_normalize_switch",
                    )
                    SettingsSwitchItem(
                        icon = Icons.Rounded.AutoFixHigh,
                        title = stringResource(R.string.audio_skip_silence_title),
                        subtitle = stringResource(R.string.audio_skip_silence_desc),
                        checked = audioSettings.skipSilenceEnabled,
                        onCheckedChange = onSkipSilenceChange,
                        testTag = "audio_skip_silence_switch",
                    )
                    SettingsSwitchItem(
                        icon = Icons.Rounded.Tune,
                        title = stringResource(R.string.audio_fade_pause_title),
                        subtitle = stringResource(R.string.audio_fade_pause_desc),
                        checked = audioSettings.fadeOnPauseEnabled,
                        onCheckedChange = onFadeOnPauseChange,
                        testTag = "audio_fade_pause_switch",
                    )
                    AnimatedVisibility(visible = audioSettings.fadeOnPauseEnabled) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp, top = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.audio_fade_duration_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (audioSettings.fadeOnPauseDurationMs == 0) {
                                        stringResource(R.string.audio_fade_duration_instant)
                                    } else {
                                        stringResource(
                                            R.string.audio_fade_duration_ms,
                                            audioSettings.fadeOnPauseDurationMs,
                                        )
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }

                            Slider(
                                value = audioSettings.fadeOnPauseDurationMs.toFloat(),
                                onValueChange = { raw ->
                                    val snapped = ((raw / 20f).roundToInt() * 20).coerceIn(
                                        0,
                                        com.example.model.MAX_FADE_PAUSE_MS,
                                    )
                                    onFadeOnPauseDurationChange(snapped)
                                },
                                valueRange = 0f..com.example.model.MAX_FADE_PAUSE_MS.toFloat(),
                                steps = (com.example.model.MAX_FADE_PAUSE_MS / 20) - 1,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("audio_fade_duration_slider"),
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
                                ),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(0, 80, 200, 400, 800).forEach { ms ->
                                    val selected = audioSettings.fadeOnPauseDurationMs == ms
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onFadeOnPauseDurationChange(ms) }
                                            .testTag("audio_fade_preset_${ms}"),
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = if (ms == 0) "Off" else "${ms}ms",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (selected) {
                                                    MaterialTheme.colorScheme.onPrimary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Direct link to Equalizer & Slowed + Reverb
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 56.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onOpenEqualizer)
                    .testTag("audio_open_eq_button"),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.64f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Equalizer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.audio_open_eq_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = stringResource(R.string.audio_open_eq_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
fun SettingsSwitchItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun PaletteSelectionCard(
    palette: AxiomThemePalette,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val paletteColors = remember(palette) { palette.gradientColors() }
    val gradientSpec = remember(paletteColors) { buildAxiomMainGradientSpec(paletteColors) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("palette_card_${palette.name}"),
        shape = RoundedCornerShape(18.dp),
        color = palette.surfaceHex.copy(alpha = 0.78f),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            brush = if (isSelected) {
                Brush.horizontalGradient(paletteColors)
            } else {
                Brush.horizontalGradient(
                    listOf(
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    ),
                )
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    brush = Brush.horizontalGradient(
                        listOf(
                            gradientSpec.topColor.copy(alpha = 0.45f),
                            gradientSpec.midColor.copy(alpha = 0.35f),
                            gradientSpec.bottomColor.copy(alpha = 0.45f),
                        ),
                    ),
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy((-6).dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ColorDot(color = palette.accentHex)
                ColorDot(color = palette.secondaryColor)
                ColorDot(color = palette.tertiaryColor)
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = palette.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.65f)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(paletteColors)),
                )
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = palette.accentHex,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
private fun CustomThemeSelectionCard(
    customColors: List<Color>,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    val displayDots = customColors.ifEmpty { listOf(Color(0xFF000000)) }
    val allVeryDark = displayDots.all { it.isVeryDark() }
    val brushColors = if (displayDots.size >= 2) {
        displayDots
    } else {
        listOf(displayDots[0], displayDots[0])
    }
    val gradientSpec = remember(displayDots) { buildAxiomMainGradientSpec(displayDots) }
    val summaryText = when (displayDots.size) {
        1 -> stringResource(R.string.settings_custom_gradient_1_summary)
        2 -> stringResource(R.string.settings_custom_gradient_2_summary)
        else -> stringResource(R.string.settings_custom_gradient_3_summary)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("palette_card_CUSTOM"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            brush = if (isSelected) {
                if (allVeryDark) {
                    val whiteStroke = Color.White.copy(alpha = 0.55f)
                    Brush.horizontalGradient(listOf(whiteStroke, whiteStroke))
                } else {
                    Brush.horizontalGradient(brushColors)
                }
            } else {
                Brush.horizontalGradient(
                    listOf(
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    ),
                )
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (allVeryDark) {
                        Modifier.background(displayDots.first().copy(alpha = 0.85f))
                    } else {
                        Modifier.background(
                            brush = Brush.horizontalGradient(
                                listOf(
                                    gradientSpec.topColor.copy(alpha = 0.42f),
                                    gradientSpec.midColor.copy(alpha = 0.34f),
                                    gradientSpec.bottomColor.copy(alpha = 0.42f),
                                ),
                            ),
                        )
                    },
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy((-6).dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                displayDots.forEach { dotColor ->
                    ColorDot(color = dotColor)
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_custom_theme_name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = summaryText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.65f)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(brushColors))
                        .then(
                            if (allVeryDark) {
                                Modifier.border(0.8.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                            } else {
                                Modifier
                            },
                        ),
                )
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (allVeryDark) MaterialTheme.colorScheme.primary else displayDots.first(),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

@Composable
private fun ColorDot(color: Color) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(color)
            .border(1.5.dp, Color.White.copy(alpha = 0.42f), CircleShape),
    )
}

@Composable
private fun CustomGradientColorPicker(
    allThreeSlots: List<Color>,
    colorCount: Int,
    onColorCountChange: (Int) -> Unit,
    onSlotColorChange: (Int, Color) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedSlotIndex by remember { mutableIntStateOf(0) }
    val clampedSlot = selectedSlotIndex.coerceIn(0, (colorCount - 1).coerceAtLeast(0))
    LaunchedEffect(colorCount) {
        if (selectedSlotIndex >= colorCount) {
            selectedSlotIndex = (colorCount - 1).coerceAtLeast(0)
        }
    }

    val activeColors = allThreeSlots.take(colorCount.coerceIn(1, 3))
    val activeBrushColors = if (activeColors.size >= 2) {
        activeColors
    } else {
        listOf(activeColors[0], activeColors[0])
    }
    val allBlack = activeColors.all { it.isVeryDark() }
    val selectedColor = activeColors[clampedSlot]
    val previewSpec = remember(activeColors) { buildAxiomMainGradientSpec(activeColors) }

    val initialHsv = remember(selectedColor, clampedSlot) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(selectedColor.toArgb(), hsv)
        hsv
    }

    var hue by remember { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember { mutableFloatStateOf(initialHsv[1]) }
    var value by remember { mutableFloatStateOf(initialHsv[2]) }

    LaunchedEffect(selectedColor, clampedSlot) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(selectedColor.toArgb(), hsv)
        hue = hsv[0]
        saturation = hsv[1]
        value = hsv[2]
    }

    val latestSlotIndex by rememberUpdatedState(clampedSlot)
    val latestOnSlotColorChange by rememberUpdatedState(onSlotColorChange)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("accent_color_picker"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.68f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1, 2 or 3 Colors Toggle Section
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_gradient_count_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(1, 2, 3).forEach { countOption ->
                        val isOptionSelected = colorCount == countOption
                        val optionText = when (countOption) {
                            1 -> stringResource(R.string.settings_gradient_one_color)
                            2 -> stringResource(R.string.settings_gradient_two_colors)
                            else -> stringResource(R.string.settings_gradient_three_colors)
                        }
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onColorCountChange(countOption) }
                                .testTag("custom_gradient_${countOption}_colors_btn"),
                            shape = RoundedCornerShape(12.dp),
                            color = when {
                                isOptionSelected && allBlack -> Color(0xFF1E1E26)
                                isOptionSelected -> Color.Transparent
                                else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
                            },
                            border = when {
                                isOptionSelected && allBlack -> BorderStroke(1.5.dp, Color.White.copy(alpha = 0.72f))
                                isOptionSelected -> null
                                else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            },
                        ) {
                            Box(
                                modifier = Modifier
                                    .then(
                                        if (isOptionSelected && !allBlack) {
                                            Modifier.background(Brush.horizontalGradient(activeBrushColors))
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = optionText,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = when {
                                        isOptionSelected && allBlack -> Color.White
                                        isOptionSelected -> activeColors.first().contrastingForeground()
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Live Gradient Preview Banner
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .then(
                        if (allBlack) {
                            Modifier
                                .background(activeColors.first())
                                .border(
                                    width = 1.dp,
                                    color = Color.White.copy(alpha = 0.35f),
                                    shape = RoundedCornerShape(16.dp),
                                )
                        } else {
                            Modifier
                                .background(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(
                                            previewSpec.topColor,
                                            previewSpec.midColor,
                                            previewSpec.bottomColor,
                                        ),
                                    ),
                                )
                                .background(
                                    brush = Brush.horizontalGradient(
                                        colors = activeBrushColors.map { it.copy(alpha = 0.42f) },
                                    ),
                                )
                                .border(
                                    width = 1.dp,
                                    brush = Brush.horizontalGradient(activeBrushColors.map { it.copy(alpha = 0.7f) }),
                                    shape = RoundedCornerShape(16.dp),
                                )
                        },
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("custom_gradient_preview"),
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.settings_gradient_preview_label),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        activeColors.forEach { slotColor ->
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(slotColor)
                                    .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
                            )
                        }
                    }
                }
            }

            // Color 1 / (Color 2) / (Color 3) Selector Pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                activeColors.forEachIndexed { index, slotColor ->
                    val isSlotSelected = index == clampedSlot
                    val isSlotVeryDark = slotColor.isVeryDark()
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { selectedSlotIndex = index }
                            .testTag("custom_gradient_slot_$index"),
                        shape = RoundedCornerShape(14.dp),
                        color = when {
                            isSlotSelected && isSlotVeryDark -> Color.White.copy(alpha = 0.14f)
                            isSlotSelected -> slotColor.copy(alpha = 0.22f)
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.64f)
                        },
                        border = BorderStroke(
                            width = if (isSlotSelected) 2.dp else 1.dp,
                            color = when {
                                isSlotSelected && isSlotVeryDark -> Color.White.copy(alpha = 0.72f)
                                isSlotSelected -> slotColor
                                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.48f)
                            },
                        ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(slotColor)
                                    .border(
                                        width = 1.5.dp,
                                        color = Color.White.copy(alpha = if (isSlotSelected) 0.9f else 0.4f),
                                        shape = CircleShape,
                                    ),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_gradient_slot_label, index + 1),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = slotColor.toHexLabel(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // HSV Saturation / Value Box
            val huePureColor = Color.hsv(hue.coerceIn(0f, 360f), 1f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val newSat = (offset.x / size.width).coerceIn(0f, 1f)
                            val newVal = (1f - (offset.y / size.height)).coerceIn(0f, 1f)
                            saturation = newSat
                            value = newVal
                            latestOnSlotColorChange(latestSlotIndex, Color.hsv(hue, newSat, newVal))
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            val newSat = (change.position.x / size.width).coerceIn(0f, 1f)
                            val newVal = (1f - (change.position.y / size.height)).coerceIn(0f, 1f)
                            saturation = newSat
                            value = newVal
                            latestOnSlotColorChange(latestSlotIndex, Color.hsv(hue, newSat, newVal))
                        }
                    }
                    .testTag("color_picker_sv_box"),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(brush = Brush.horizontalGradient(colors = listOf(Color.White, huePureColor)))
                    drawRect(brush = Brush.verticalGradient(colors = listOf(Color.Transparent, Color.Black)))
                    val cx = saturation * size.width
                    val cy = (1f - value) * size.height
                    drawCircle(
                        color = Color.White,
                        radius = 11.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 3.dp.toPx()),
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.45f),
                        radius = 12.5.dp.toPx(),
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
            }

            // Hue Spectrum Slider
            val hueSpectrum = remember {
                listOf(
                    Color(0xFFFF0000),
                    Color(0xFFFFFF00),
                    Color(0xFF00FF00),
                    Color(0xFF00FFFF),
                    Color(0xFF0000FF),
                    Color(0xFFFF00FF),
                    Color(0xFFFF0000),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val newHue = ((offset.x / size.width) * 360f).coerceIn(0f, 360f)
                            hue = newHue
                            latestOnSlotColorChange(latestSlotIndex, Color.hsv(newHue, saturation, value))
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            val newHue = ((change.position.x / size.width) * 360f).coerceIn(0f, 360f)
                            hue = newHue
                            latestOnSlotColorChange(latestSlotIndex, Color.hsv(newHue, saturation, value))
                        }
                    }
                    .testTag("color_picker_hue_bar"),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(brush = Brush.horizontalGradient(hueSpectrum))
                    val hx = (hue / 360f) * size.width
                    drawCircle(
                        color = Color.White,
                        radius = 12.dp.toPx(),
                        center = Offset(hx, size.height / 2f),
                        style = Stroke(width = 3.dp.toPx()),
                    )
                }
            }

            // Quick Swatches + Selected Slot Hex Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuickAccentSwatches.forEach { swatch ->
                        val isCurrent = swatch.toArgb() == selectedColor.toArgb()
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(swatch)
                                .border(
                                    width = if (isCurrent) 2.5.dp else 1.dp,
                                    color = if (isCurrent) Color.White else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape,
                                )
                                .clickable { latestOnSlotColorChange(latestSlotIndex, swatch) },
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (selectedColor.isVeryDark()) {
                            Color.White.copy(alpha = 0.38f)
                        } else {
                            selectedColor.copy(alpha = 0.6f)
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(selectedColor)
                                .then(
                                    if (selectedColor.isVeryDark()) {
                                        Modifier.border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                        Text(
                            text = selectedColor.toHexLabel(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

private fun Color.toHexLabel(): String {
    val rgb = toArgb() and 0xFFFFFF
    return String.format(Locale.US, "#%06X", rgb)
}
