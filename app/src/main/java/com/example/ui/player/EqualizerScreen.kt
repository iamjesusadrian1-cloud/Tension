package com.example.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.EQ_BAND_LABELS
import com.example.model.EQ_MAX_DB
import com.example.model.EQ_MIN_DB
import com.example.model.EqualizerPreset
import com.example.model.EqualizerState
import com.example.playback.DspEngineType
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerScreen(
    state: EqualizerState,
    dspEngineType: DspEngineType,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (EqualizerPreset) -> Unit,
    onBandGainChange: (bandIndex: Int, gainDb: Float) -> Unit,
    onBassBoostChange: (Float) -> Unit,
    onVirtualizerChange: (Float) -> Unit,
    onPreAmpChange: (Float) -> Unit,
    onToggleLimiter: (Boolean) -> Unit,
    onToggleSlowedReverb: (Boolean) -> Unit,
    onSlowedSpeedChange: (Float) -> Unit,
    onReverbLevelChange: (Float) -> Unit,
    onResetFlat: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val engineSubtitle = when (dspEngineType) {
        DspEngineType.DYNAMICS_10_BAND -> stringResource(R.string.eq_engine_dynamics)
        DspEngineType.LEGACY_EQUALIZER -> stringResource(R.string.eq_engine_legacy)
        DspEngineType.STANDBY -> stringResource(R.string.eq_engine_standby)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("eq_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.eq_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = engineSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = onResetFlat,
                        modifier = Modifier.testTag("eq_reset_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.eq_reset))
                    }
                    Switch(
                        checked = state.enabled,
                        onCheckedChange = onToggleEnabled,
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .testTag("eq_master_switch"),
                    )
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Interactive Frequency Response Curve Graph
                item {
                    FrequencyResponseCard(
                        bandGainsDb = state.bandGainsDb,
                        enabled = state.enabled,
                        bassBoost = state.bassBoost,
                    )
                }

                // Pro Presets Strip
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.eq_presets_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(EqualizerPreset.entries, key = { it.name }) { preset ->
                                val selected = state.preset == preset
                                val bgColor by animateColorAsState(
                                    targetValue = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    label = "eq_preset_bg",
                                )
                                val fgColor by animateColorAsState(
                                    targetValue = if (selected) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    label = "eq_preset_fg",
                                )
                                Surface(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 42.dp)
                                        .clip(CircleShape)
                                        .clickable { onSelectPreset(preset) }
                                        .testTag("eq_preset_${preset.name}"),
                                    shape = CircleShape,
                                    color = bgColor,
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                    ),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = stringResource(preset.labelRes),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = fgColor,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Slowed + Reverb Mode Card (independent atmospheric DSP + tempo/pitch shift)
                item {
                    SlowedReverbCard(
                        enabled = state.slowedReverbEnabled,
                        slowedSpeed = state.slowedSpeed,
                        reverbLevel = state.reverbLevel,
                        onToggleEnabled = onToggleSlowedReverb,
                        onSlowedSpeedChange = onSlowedSpeedChange,
                        onReverbLevelChange = onReverbLevelChange,
                    )
                }

                // 10-Band Vertical Graphic Equalizer Faders
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(if (state.enabled) 1f else 0.58f),
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.eq_bands_label),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (state.enabled) {
                                        stringResource(R.string.eq_master_on)
                                    } else {
                                        stringResource(R.string.eq_master_off)
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (state.enabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }

                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                val fitAll = maxWidth >= 500.dp
                                val rowModifier = if (fitAll) {
                                    Modifier.fillMaxWidth()
                                } else {
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                }
                                Row(
                                    modifier = rowModifier,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    EQ_BAND_LABELS.forEachIndexed { index, label ->
                                        val gain = state.bandGainsDb.getOrElse(index) { 0f }
                                        VerticalBandFader(
                                            frequencyLabel = label,
                                            gainDb = gain,
                                            enabled = state.enabled,
                                            onGainChange = { newGain ->
                                                onBandGainChange(index, newGain)
                                            },
                                            modifier = if (fitAll) {
                                                Modifier.weight(1f)
                                            } else {
                                                Modifier.width(48.dp)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Spatial, Bass Boost, Pre-Amp & Limiter Controls
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .alpha(if (state.enabled) 1f else 0.62f),
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.eq_effects_label),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )

                            DspEffectSlider(
                                icon = Icons.Rounded.Speaker,
                                label = stringResource(R.string.eq_bass_boost_label),
                                valueText = "${(state.bassBoost * 100f).roundToInt()}%",
                                value = state.bassBoost,
                                valueRange = 0f..1f,
                                onValueChange = onBassBoostChange,
                                testTag = "eq_bass_slider",
                            )

                            DspEffectSlider(
                                icon = Icons.Rounded.SurroundSound,
                                label = stringResource(R.string.eq_virtualizer_label),
                                valueText = "${(state.virtualizer * 100f).roundToInt()}%",
                                value = state.virtualizer,
                                valueRange = 0f..1f,
                                onValueChange = onVirtualizerChange,
                                testTag = "eq_virtualizer_slider",
                            )

                            DspEffectSlider(
                                icon = Icons.Rounded.VolumeUp,
                                label = stringResource(R.string.eq_preamp_label),
                                valueText = String.format(Locale.US, "%+.1f dB", state.preAmpDb),
                                value = state.preAmpDb,
                                valueRange = -10f..12f,
                                onValueChange = { raw ->
                                    val snapped = ((raw * 2f).roundToInt() / 2f).coerceIn(-10f, 12f)
                                    onPreAmpChange(snapped)
                                },
                                testTag = "eq_preamp_slider",
                            )

                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onToggleLimiter(!state.limiterEnabled) }
                                    .testTag("eq_limiter_row"),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shield,
                                        contentDescription = null,
                                        tint = if (state.limiterEnabled) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.eq_limiter_label),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = stringResource(R.string.eq_limiter_subtitle),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = state.limiterEnabled,
                                        onCheckedChange = onToggleLimiter,
                                        modifier = Modifier.testTag("eq_limiter_switch"),
                                    )
                                }
                            }
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun FrequencyResponseCard(
    bandGainsDb: List<Float>,
    enabled: Boolean,
    bassBoost: Float,
) {
    val accentColor = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val zeroLineColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val bgTop = MaterialTheme.colorScheme.surfaceContainerHigh
    val bgBottom = MaterialTheme.colorScheme.surface

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("eq_response_graph"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) accentColor.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.eq_subtitle_10band),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "+15 / -15 dB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(128.dp),
            ) {
                val width = size.width
                val height = size.height
                val padX = 10.dp.toPx()
                val padY = 14.dp.toPx()
                val usableW = (width - padX * 2f).coerceAtLeast(1f)
                val usableH = (height - padY * 2f).coerceAtLeast(1f)
                val midY = padY + usableH / 2f

                // Horizontal grid lines (+15, +7.5, 0, -7.5, -15)
                listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { fraction ->
                    val y = padY + usableH * fraction
                    drawLine(
                        color = if (fraction == 0.5f) zeroLineColor else gridColor,
                        start = Offset(padX, y),
                        end = Offset(width - padX, y),
                        strokeWidth = if (fraction == 0.5f) 1.5.dp.toPx() else 0.8.dp.toPx(),
                    )
                }

                val points = (0 until 10).map { i ->
                    val base = bandGainsDb.getOrElse(i) { 0f }
                    val bassExtra = when (i) {
                        0 -> bassBoost * 3.5f
                        1 -> bassBoost * 2.5f
                        2 -> bassBoost * 1.2f
                        else -> 0f
                    }
                    val total = (base + bassExtra).coerceIn(EQ_MIN_DB, EQ_MAX_DB)
                    val normalized = 1f - ((total - EQ_MIN_DB) / (EQ_MAX_DB - EQ_MIN_DB))
                    val x = padX + (i / 9f) * usableW
                    val y = padY + normalized * usableH
                    Offset(x, y)
                }

                if (points.size >= 2) {
                    val linePath = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 0 until points.size - 1) {
                            val p0 = points[i]
                            val p1 = points[i + 1]
                            val cx = (p0.x + p1.x) / 2f
                            cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                        }
                    }

                    val fillPath = Path().apply {
                        addPath(linePath)
                        lineTo(points.last().x, midY)
                        lineTo(points.first().x, midY)
                        close()
                    }

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                accentColor.copy(alpha = if (enabled) 0.34f else 0.14f),
                                accentColor.copy(alpha = 0.03f),
                            ),
                        ),
                    )

                    drawPath(
                        path = linePath,
                        color = accentColor,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                    )
                }

                points.forEach { pt ->
                    drawCircle(
                        color = accentColor.copy(alpha = 0.3f),
                        radius = 6.dp.toPx(),
                        center = pt,
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 3.dp.toPx(),
                        center = pt,
                    )
                }
            }
        }
    }
}

@Composable
private fun VerticalBandFader(
    frequencyLabel: String,
    gainDb: Float,
    enabled: Boolean,
    onGainChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val trackBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val formattedGain = String.format(Locale.US, "%+.0f", gainDb)

    Column(
        modifier = modifier.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = formattedGain,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = if (gainDb > 0.4f || gainDb < -0.4f) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )

        Box(
            modifier = Modifier
                .width(44.dp)
                .height(176.dp)
                .clip(RoundedCornerShape(12.dp))
                .pointerInput(enabled) {
                    detectTapGestures { offset ->
                        val frac = (1f - (offset.y / size.height)).coerceIn(0f, 1f)
                        val rawDb = EQ_MIN_DB + frac * (EQ_MAX_DB - EQ_MIN_DB)
                        val snapped = ((rawDb * 2f).roundToInt() / 2f).coerceIn(EQ_MIN_DB, EQ_MAX_DB)
                        onGainChange(snapped)
                    }
                }
                .pointerInput(enabled) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val frac = (1f - (change.position.y / size.height)).coerceIn(0f, 1f)
                        val rawDb = EQ_MIN_DB + frac * (EQ_MAX_DB - EQ_MIN_DB)
                        val snapped = ((rawDb * 2f).roundToInt() / 2f).coerceIn(EQ_MIN_DB, EQ_MAX_DB)
                        onGainChange(snapped)
                    }
                }
                .testTag("eq_band_$frequencyLabel"),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackW = 6.dp.toPx()
                val centerX = size.width / 2f
                val padY = 12.dp.toPx()
                val trackH = (size.height - padY * 2f).coerceAtLeast(1f)
                val zeroY = padY + trackH / 2f

                // Track background
                drawRoundRect(
                    color = trackBg,
                    topLeft = Offset(centerX - trackW / 2f, padY),
                    size = Size(trackW, trackH),
                    cornerRadius = CornerRadius(trackW / 2f, trackW / 2f),
                )

                val frac = ((gainDb - EQ_MIN_DB) / (EQ_MAX_DB - EQ_MIN_DB)).coerceIn(0f, 1f)
                val thumbY = padY + (1f - frac) * trackH

                // Active fill from 0 dB center to thumb
                val topY = minOf(zeroY, thumbY)
                val barH = kotlin.math.abs(thumbY - zeroY)
                if (barH > 1f) {
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(centerX - trackW / 2f, topY),
                        size = Size(trackW, barH),
                        cornerRadius = CornerRadius(trackW / 2f, trackW / 2f),
                    )
                }

                // Center 0 dB tick
                drawLine(
                    color = Color.White.copy(alpha = 0.28f),
                    start = Offset(centerX - 9.dp.toPx(), zeroY),
                    end = Offset(centerX + 9.dp.toPx(), zeroY),
                    strokeWidth = 1.dp.toPx(),
                )

                // Thumb
                drawCircle(
                    color = accent,
                    radius = 10.dp.toPx(),
                    center = Offset(centerX, thumbY),
                )
                drawCircle(
                    color = Color.White,
                    radius = 4.5.dp.toPx(),
                    center = Offset(centerX, thumbY),
                )
            }
        }

        Text(
            text = frequencyLabel,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun DspEffectSlider(
    icon: ImageVector,
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    testTag: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
            ) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
            ),
        )
    }
}

@Composable
private fun SlowedReverbCard(
    enabled: Boolean,
    slowedSpeed: Float,
    reverbLevel: Float,
    onToggleEnabled: (Boolean) -> Unit,
    onSlowedSpeedChange: (Float) -> Unit,
    onReverbLevelChange: (Float) -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val borderColor by animateColorAsState(
        targetValue = if (enabled) accent.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant,
        label = "slowed_reverb_border",
    )
    val containerBrush = if (enabled) {
        Brush.verticalGradient(
            listOf(
                accent.copy(alpha = 0.16f),
                MaterialTheme.colorScheme.surface,
            ),
        )
    } else {
        Brush.verticalGradient(
            listOf(
                MaterialTheme.colorScheme.surface,
                MaterialTheme.colorScheme.surface,
            ),
        )
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("eq_slowed_reverb_card"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(containerBrush)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onToggleEnabled(!enabled) }
                    .padding(vertical = 2.dp)
                    .testTag("eq_slowed_reverb_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (enabled) accent.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.NightsStay,
                            contentDescription = null,
                            tint = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.eq_slowed_reverb_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.eq_slowed_reverb_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("eq_slowed_reverb_switch"),
                )
            }

            AnimatedVisibility(visible = enabled) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DspEffectSlider(
                        icon = Icons.Rounded.Speed,
                        label = stringResource(R.string.eq_slowed_speed_label),
                        valueText = String.format(Locale.US, "%.2fx", slowedSpeed),
                        value = slowedSpeed,
                        valueRange = 0.65f..0.95f,
                        onValueChange = { raw ->
                            val snapped = ((raw * 100f).roundToInt() / 100f).coerceIn(0.65f, 0.95f)
                            onSlowedSpeedChange(snapped)
                        },
                        testTag = "eq_slowed_speed_slider",
                    )

                    DspEffectSlider(
                        icon = Icons.Rounded.Waves,
                        label = stringResource(R.string.eq_reverb_intensity_label),
                        valueText = "${(reverbLevel * 100f).roundToInt()}%",
                        value = reverbLevel,
                        valueRange = 0f..1f,
                        onValueChange = onReverbLevelChange,
                        testTag = "eq_reverb_intensity_slider",
                    )
                }
            }
        }
    }
}

