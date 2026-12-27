package com.example.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.model.AudioTrack
import com.example.model.EditTransitionSession
import com.example.model.TRANSITION_BAR_OPTIONS
import com.example.model.TransitionConfig
import com.example.model.TransitionEffectMode
import com.example.model.TransitionEqMode
import com.example.model.TransitionPreset
import com.example.model.TransitionVolumeMode
import com.example.model.calculateTransitionDurationMs
import com.example.model.formatTransitionTime
import com.example.playback.AutoMixTransitionEngine
import com.example.playback.SmartAutoMixEngine
import com.example.ui.components.TrackArtwork
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

private val ModalBgColor = Color(0xFF0B0B0D)
private val CanvasSurfaceColor = Color(0xFF141417)
private val AutoMixEmerald = Color(0xFF1ED760)
private val AutoMixAmber = Color(0xFFC8A064)
private val AutoMixAmberFill = Color(0x28C8A064)
private val AutoMixBassSwapCyan = Color(0xFF56C2FF)
private val MutedTextColor = Color(0xFFA7A7AE)
private val ChipBgDark = Color(0xFF232327)

@Composable
fun EditTransitionModal(
    session: EditTransitionSession,
    onPauseMainPlayback: () -> Unit,
    onSave: (TransitionConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val engine = remember(context) {
        AutoMixTransitionEngine(
            context = context,
            onBeforePreviewStart = onPauseMainPlayback,
        )
    }
    DisposableEffect(engine) {
        onDispose {
            engine.release()
        }
    }

    val previewState by engine.previewState.collectAsStateWithLifecycle()

    var draftConfig by remember(session.trackA.contentUri, session.trackB.contentUri, session.config) {
        mutableStateOf(session.config)
    }

    // Keep live engine parameters updated while previewing.
    LaunchedEffect(draftConfig) {
        engine.updateLiveConfig(draftConfig)
    }

    val bpmA = session.analysisA?.bpm ?: 120f
    val bpmB = session.analysisB?.bpm ?: 120f
    val transitionDurationMs = remember(bpmA, bpmB, draftConfig.bars) {
        calculateTransitionDurationMs(bpmA, bpmB, draftConfig.bars)
    }

    val peaksA = remember(session.analysisA?.waveformPeaks) {
        session.analysisA?.waveformPeaks?.takeIf { it.isNotEmpty() }
            ?: defaultWaveformPlaceholder(seed = session.trackA.title.hashCode())
    }
    val peaksB = remember(session.analysisB?.waveformPeaks) {
        session.analysisB?.waveformPeaks?.takeIf { it.isNotEmpty() }
            ?: defaultWaveformPlaceholder(seed = session.trackB.title.hashCode() + 31)
    }

    var showBarsMenu by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = {
            engine.stopPreview(resetPlayhead = true)
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(ModalBgColor)
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag("edit_transition_modal"),
            color = ModalBgColor,
            contentColor = Color.White,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    // Top bar: Cancel | Edit transition | Save
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(
                            onClick = {
                                engine.stopPreview(resetPlayhead = true)
                                onDismiss()
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("transition_cancel_button"),
                        ) {
                            Text(
                                text = stringResource(R.string.transition_cancel),
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }

                        Text(
                            text = stringResource(R.string.transition_edit_title),
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )

                        TextButton(
                            onClick = {
                                engine.stopPreview(resetPlayhead = true)
                                onSave(draftConfig)
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("transition_save_button"),
                        ) {
                            Text(
                                text = stringResource(R.string.transition_save),
                                color = AutoMixEmerald,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Outgoing Track A Header
                    TransitionTrackHeader(
                        track = session.trackA,
                        bpm = bpmA,
                        testTag = "transition_track_a_header",
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    // Interactive Dual Waveform Canvas + Floating Play + Bars Pill
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(290.dp)
                            .testTag("transition_waveform_canvas"),
                        shape = RoundedCornerShape(16.dp),
                        color = CanvasSurfaceColor,
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (session.isLoading) {
                                Column(
                                    modifier = Modifier.align(Alignment.Center),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CircularProgressIndicator(
                                        color = AutoMixEmerald,
                                        strokeWidth = 2.5.dp,
                                        modifier = Modifier.size(30.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.transition_analyzing),
                                        color = MutedTextColor,
                                        fontSize = 13.sp,
                                    )
                                }
                            } else {
                                InteractiveTransitionCanvas(
                                    peaksA = peaksA,
                                    peaksB = peaksB,
                                    config = draftConfig,
                                    playheadFraction = previewState.playheadFraction,
                                    onOffsetDeltaMs = { deltaMs ->
                                        val clampedOffset = (draftConfig.offsetMs + deltaMs)
                                            .coerceIn(-12_000L, 12_000L)
                                        draftConfig = draftConfig.copy(
                                            offsetMs = clampedOffset,
                                            preset = TransitionPreset.CUSTOM,
                                        )
                                    },
                                    onScrub = { fraction ->
                                        engine.scrubPlayhead(fraction)
                                        if (previewState.isPlaying) {
                                            engine.previewTransition(
                                                trackA = session.trackA,
                                                trackB = session.trackB,
                                                config = draftConfig,
                                                analysisA = session.analysisA,
                                                analysisB = session.analysisB,
                                                initialFraction = fraction,
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )

                                // Center floating circular Play/Stop preview button
                                Surface(
                                    onClick = {
                                        if (previewState.isPlaying) {
                                            engine.stopPreview(resetPlayhead = false)
                                        } else {
                                            engine.previewTransition(
                                                trackA = session.trackA,
                                                trackB = session.trackB,
                                                config = draftConfig,
                                                analysisA = session.analysisA,
                                                analysisB = session.analysisB,
                                                initialFraction = previewState.playheadFraction
                                                    .takeIf { it < 0.85f } ?: 0.14f,
                                            )
                                        }
                                    },
                                    shape = CircleShape,
                                    color = Color(0xCC0D0D10),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(48.dp)
                                        .testTag("transition_preview_button"),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (previewState.isPlaying) {
                                                Icons.Rounded.Stop
                                            } else {
                                                Icons.Rounded.PlayArrow
                                            },
                                            contentDescription = stringResource(
                                                if (previewState.isPlaying) {
                                                    R.string.cd_transition_preview_stop
                                                } else {
                                                    R.string.cd_transition_preview_play
                                                },
                                            ),
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }

                                // Bottom-center bars selector pill
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 8.dp),
                                ) {
                                    Surface(
                                        onClick = { showBarsMenu = true },
                                        shape = RoundedCornerShape(999.dp),
                                        color = Color(0xE6222226),
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("transition_bars_selector"),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = stringResource(R.string.transition_bars_label, draftConfig.bars),
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowDropDown,
                                                contentDescription = stringResource(R.string.cd_transition_bars_selector),
                                                tint = Color.White,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }

                                    DropdownMenu(
                                        expanded = showBarsMenu,
                                        onDismissRequest = { showBarsMenu = false },
                                        containerColor = Color(0xFF1E1E22),
                                    ) {
                                        TRANSITION_BAR_OPTIONS.forEach { barOption ->
                                            val optDurationSec =
                                                calculateTransitionDurationMs(bpmA, bpmB, barOption) / 1000f
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = "${stringResource(R.string.transition_bars_label, barOption)} · ${
                                                            String.format(Locale.US, "%.1fs", optDurationSec)
                                                        }",
                                                        color = if (draftConfig.bars == barOption) {
                                                            AutoMixEmerald
                                                        } else {
                                                            Color.White
                                                        },
                                                    )
                                                },
                                                onClick = {
                                                    showBarsMenu = false
                                                    draftConfig = draftConfig.copy(
                                                        bars = barOption,
                                                        preset = TransitionPreset.CUSTOM,
                                                    )
                                                },
                                                modifier = Modifier.testTag("transition_bar_option_$barOption"),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Smart offline recommendation badge + mix duration readout
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val smartRec = session.smartRecommendation
                        if (!session.isLoading && smartRec != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                                    .testTag("transition_smart_summary"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = AutoMixEmerald,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "${stringResource(R.string.transition_smart_badge, smartRec.confidenceScore)} · ${smartRec.reasonLabel}",
                                    color = AutoMixEmerald.copy(alpha = 0.92f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.1fs mix",
                                transitionDurationMs / 1000f,
                            ),
                            color = MutedTextColor,
                            fontSize = 11.sp,
                        )
                    }

                    // Incoming Track B Header
                    TransitionTrackHeader(
                        track = session.trackB,
                        bpm = bpmB,
                        testTag = "transition_track_b_header",
                    )

                    Spacer(modifier = Modifier.height(28.dp))

                    // 3 Dropdown Parameter Columns: Volume | EQ | Effects
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        TransitionParamDropdown(
                            label = stringResource(R.string.transition_param_volume),
                            selectedValue = draftConfig.volumeMode.label,
                            options = TransitionVolumeMode.entries,
                            optionLabel = { it.label },
                            onSelect = { mode ->
                                draftConfig = draftConfig.copy(
                                    volumeMode = mode,
                                    preset = TransitionPreset.CUSTOM,
                                )
                            },
                            testTag = "transition_volume_dropdown",
                            modifier = Modifier.weight(1f),
                        )

                        TransitionParamDropdown(
                            label = stringResource(R.string.transition_param_eq),
                            selectedValue = draftConfig.eqMode.label,
                            options = TransitionEqMode.entries,
                            optionLabel = { it.label },
                            onSelect = { mode ->
                                draftConfig = draftConfig.copy(
                                    eqMode = mode,
                                    preset = TransitionPreset.CUSTOM,
                                )
                            },
                            testTag = "transition_eq_dropdown",
                            modifier = Modifier.weight(1f),
                        )

                        TransitionParamDropdown(
                            label = stringResource(R.string.transition_param_effects),
                            selectedValue = draftConfig.effectMode.label,
                            options = TransitionEffectMode.entries,
                            optionLabel = { it.label },
                            onSelect = { mode ->
                                draftConfig = draftConfig.copy(
                                    effectMode = mode,
                                    preset = TransitionPreset.CUSTOM,
                                )
                            },
                            testTag = "transition_effects_dropdown",
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Spacer(modifier = Modifier.height(22.dp))

                    // Bottom Preset Chips Row: Custom | Auto | Simple fade | Fade and cut
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TransitionPreset.entries.forEach { preset ->
                            val isSelected = draftConfig.preset == preset
                            Surface(
                                onClick = {
                                    draftConfig = if (preset == TransitionPreset.AUTO) {
                                        val rec = session.smartRecommendation ?: run {
                                            val a = session.analysisA
                                            val b = session.analysisB
                                            if (a != null && b != null) {
                                                SmartAutoMixEngine.recommend(session.trackA, session.trackB, a, b)
                                            } else {
                                                null
                                            }
                                        }
                                        rec?.config ?: draftConfig.applyPreset(TransitionPreset.AUTO)
                                    } else {
                                        draftConfig.applyPreset(preset)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) Color.White else ChipBgDark,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("transition_preset_${preset.name.lowercase()}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    if (preset == TransitionPreset.AUTO) {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = if (isSelected) Color.Black else AutoMixEmerald,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                    Text(
                                        text = preset.label,
                                        color = if (isSelected) Color.Black else Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }
    }
}

@Composable
private fun TransitionTrackHeader(
    track: AudioTrack,
    bpm: Float,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TrackArtwork(
            albumArtUri = track.albumArtUri,
            title = track.title,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp)),
            cornerRadius = 8,
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artist,
                color = MutedTextColor,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = stringResource(R.string.transition_bpm_label, bpm.roundToInt()),
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = formatTransitionTime(track.durationMs),
                color = MutedTextColor,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun <T> TransitionParamDropdown(
    label: String,
    selectedValue: String,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { expanded = true }
                .padding(horizontal = 4.dp, vertical = 6.dp)
                .testTag(testTag),
        ) {
            Text(
                text = label,
                color = MutedTextColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = selectedValue,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = Color(0xFF1E1E22),
        ) {
            options.forEach { option ->
                val text = optionLabel(option)
                val isSelected = text == selectedValue
                DropdownMenuItem(
                    text = {
                        Text(
                            text = text,
                            color = if (isSelected) AutoMixEmerald else Color.White,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun InteractiveTransitionCanvas(
    peaksA: List<Float>,
    peaksB: List<Float>,
    config: TransitionConfig,
    playheadFraction: Float,
    onOffsetDeltaMs: (Long) -> Unit,
    onScrub: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var widthPx by remember { mutableFloatStateOf(1f) }

    val frameWidthFraction = when (config.bars) {
        2 -> 0.42f
        4 -> 0.58f
        8 -> 0.72f
        else -> 0.82f
    }
    val offsetFraction = (config.offsetMs / 12_000f) * 0.14f

    Canvas(
        modifier = modifier
            .onSizeChanged { size ->
                widthPx = size.width.toFloat().coerceAtLeast(1f)
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                    onScrub(frac)
                }
            }
            .pointerInput(config.bars) {
                detectHorizontalDragGestures { change, dragAmount ->
                    change.consume()
                    val deltaMs = ((dragAmount / widthPx) * 20_000f).roundToLong()
                    if (deltaMs != 0L) {
                        onOffsetDeltaMs(deltaMs)
                    }
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val padH = 12f
        val usableW = (w - padH * 2f).coerceAtLeast(1f)

        val frameW = (usableW * frameWidthFraction).coerceIn(usableW * 0.30f, usableW * 0.86f)
        val rawCenterX = w / 2f + offsetFraction * usableW
        val frameLeft = (rawCenterX - frameW / 2f).coerceIn(padH, w - padH - frameW)
        val frameRight = frameLeft + frameW
        val frameTop = 16f
        val frameBottom = h - 46f
        val frameH = (frameBottom - frameTop).coerceAtLeast(1f)

        val centerYA = frameTop + frameH * 0.31f
        val centerYB = frameTop + frameH * 0.72f
        val maxAmp = frameH * 0.22f

        // Draw overlap frame fill
        drawRoundRect(
            color = AutoMixAmberFill,
            topLeft = Offset(frameLeft, frameTop),
            size = Size(frameW, frameH),
            cornerRadius = CornerRadius(12f, 12f),
        )

        // Subtle beat grid lines inside frame
        val gridCols = (config.bars * 2).coerceIn(4, 16)
        for (c in 1 until gridCols) {
            val gx = frameLeft + (frameW * c / gridCols)
            drawLine(
                color = Color.White.copy(alpha = if (c % 2 == 0) 0.14f else 0.06f),
                start = Offset(gx, frameTop),
                end = Offset(gx, frameBottom),
                strokeWidth = 1f,
            )
        }

        // Draw Track A waveform (top band)
        val barCountA = peaksA.size
        val stepA = usableW / barCountA.coerceAtLeast(1)
        val barStrokeA = (stepA * 0.56f).coerceIn(1.8f, 4.5f)
        for (i in peaksA.indices) {
            val x = padH + i * stepA + stepA / 2f
            val inMix = x in frameLeft..frameRight
            val amp = peaksA[i].coerceIn(0.06f, 1f) * maxAmp
            drawLine(
                color = Color.White.copy(alpha = if (inMix) 0.92f else 0.32f),
                start = Offset(x, centerYA - amp),
                end = Offset(x, centerYA + amp),
                strokeWidth = barStrokeA,
                cap = StrokeCap.Round,
            )
        }

        // Draw Track B waveform (bottom band)
        val barCountB = peaksB.size
        val stepB = usableW / barCountB.coerceAtLeast(1)
        val barStrokeB = (stepB * 0.56f).coerceIn(1.8f, 4.5f)
        for (i in peaksB.indices) {
            val x = padH + i * stepB + stepB / 2f
            val inMix = x in frameLeft..frameRight
            val amp = peaksB[i].coerceIn(0.06f, 1f) * maxAmp * 0.85f
            drawLine(
                color = Color.White.copy(alpha = if (inMix) 0.92f else 0.32f),
                start = Offset(x, centerYB - amp),
                end = Offset(x, centerYB + amp),
                strokeWidth = barStrokeB,
                cap = StrokeCap.Round,
            )
        }

        // Draw volume automation curves inside the overlap box
        val curveSegments = 36
        val pathA = Path()
        val pathB = Path()
        for (s in 0..curveSegments) {
            val t = s.toFloat() / curveSegments
            val x = frameLeft + t * frameW
            val (gA, gB) = previewCurvePoints(config.volumeMode, t)
            val yA = (frameTop + frameH * 0.48f) - gA * (frameH * 0.36f)
            val yB = frameBottom - gB * (frameH * 0.34f)
            if (s == 0) {
                pathA.moveTo(x, yA)
                pathB.moveTo(x, yB)
            } else {
                pathA.lineTo(x, yA)
                pathB.lineTo(x, yB)
            }
        }
        drawPath(
            path = pathA,
            color = AutoMixAmber,
            style = Stroke(width = 2.6f, cap = StrokeCap.Round),
        )
        drawPath(
            path = pathB,
            color = AutoMixAmber,
            style = Stroke(width = 2.6f, cap = StrokeCap.Round),
        )

        // Subtle bass swap indicator curve if EQ = End bass swap
        if (config.eqMode == TransitionEqMode.END_BASS_SWAP) {
            val bassPath = Path()
            for (s in 0..curveSegments) {
                val t = s.toFloat() / curveSegments
                val x = frameLeft + t * frameW
                val swap = ((t - 0.35f) / 0.30f).coerceIn(0f, 1f)
                val y = frameTop + frameH * (0.56f + swap * 0.24f)
                if (s == 0) bassPath.moveTo(x, y) else bassPath.lineTo(x, y)
            }
            drawPath(
                path = bassPath,
                color = AutoMixBassSwapCyan.copy(alpha = 0.65f),
                style = Stroke(width = 1.8f, cap = StrokeCap.Round),
            )
        }

        // Amber border frame + vertical edge handles
        drawRoundRect(
            color = AutoMixAmber.copy(alpha = 0.85f),
            topLeft = Offset(frameLeft, frameTop),
            size = Size(frameW, frameH),
            cornerRadius = CornerRadius(12f, 12f),
            style = Stroke(width = 2f),
        )
        drawLine(
            color = AutoMixAmber,
            start = Offset(frameLeft, frameTop + 8f),
            end = Offset(frameLeft, frameBottom - 8f),
            strokeWidth = 5f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = AutoMixAmber,
            start = Offset(frameRight, frameTop + 8f),
            end = Offset(frameRight, frameBottom - 8f),
            strokeWidth = 5f,
            cap = StrokeCap.Round,
        )

        // Vivid green vertical playhead line
        val playX = (padH + playheadFraction.coerceIn(0f, 1f) * usableW)
            .coerceIn(padH, w - padH)
        drawLine(
            color = AutoMixEmerald,
            start = Offset(playX, frameTop - 6f),
            end = Offset(playX, frameBottom + 6f),
            strokeWidth = 3.5f,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = AutoMixEmerald,
            radius = 5.5f,
            center = Offset(playX, frameTop - 6f),
        )
    }
}

private fun previewCurvePoints(mode: TransitionVolumeMode, t: Float): Pair<Float, Float> {
    return when (mode) {
        TransitionVolumeMode.FADE_IN_OUT -> {
            val angle = t * (PI / 2.0)
            cos(angle).toFloat().coerceIn(0f, 1f) to sin(angle).toFloat().coerceIn(0f, 1f)
        }
        TransitionVolumeMode.CROSSFADE -> {
            (1f - t) to t
        }
        TransitionVolumeMode.CUT -> {
            if (t < 0.48f) 1f to 0.12f
            else if (t < 0.52f) 0.4f to 0.78f
            else 0f to 1f
        }
    }
}

private fun defaultWaveformPlaceholder(seed: Int): List<Float> {
    return List(96) { i ->
        val p = i / 95f
        val base = kotlin.math.abs(kotlin.math.sin(p * 14f + seed * 0.1f))
        val mod = kotlin.math.abs(kotlin.math.cos(p * 37f - seed * 0.05f))
        (0.22f + 0.72f * (0.6f * base + 0.4f * mod)).coerceIn(0.12f, 0.96f)
    }
}
