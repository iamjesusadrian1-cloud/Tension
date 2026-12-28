package com.example.ui.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.PathEffect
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
import com.example.model.CamelotWheel
import com.example.model.EditTransitionSession
import com.example.model.OnlineAutoMixUiState
import com.example.model.TRANSITION_BAR_OPTIONS
import com.example.model.TRANSITION_LOOP_OPTIONS
import com.example.model.TransitionConfig
import com.example.model.TransitionEffectMode
import com.example.model.TransitionEqMode
import com.example.model.TransitionFilterMode
import com.example.model.TransitionPreset
import com.example.model.TransitionVolumeMode
import com.example.model.calculateTransitionDurationMs
import com.example.model.formatLoopBeatsLabel
import com.example.model.formatTransitionTime
import com.example.playback.AutoMixTransitionEngine
import com.example.playback.SmartAutoMixEngine
import com.example.ui.components.TrackArtwork
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

private val ModalBgColor = Color(0xFF0A0A0D)
private val CanvasSurfaceColor = Color(0xFF131318)
private val RowSurfaceColor = Color(0xFF18181E)
private val AutoMixEmerald = Color(0xFF1ED760)
private val LayerVolumeYellow = Color(0xFFF5C518)
private val LayerEqCyan = Color(0xFF56C2FF)
private val LayerFilterGreen = Color(0xFF39E58C)
private val LayerEffectsViolet = Color(0xFFB388FF)
private val LayerLoopsAmber = Color(0xFFFFA726)
private val MutedTextColor = Color(0xFFA7A7AE)
private val ChipBgDark = Color(0xFF232329)

@Composable
fun EditTransitionModal(
    session: EditTransitionSession,
    onPauseMainPlayback: () -> Unit,
    onRequestOnlineAi: () -> Unit = {},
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

    val bpmA = session.analysisA?.bpm ?: 120f
    val bpmB = session.analysisB?.bpm ?: 120f
    val keyA = session.analysisA?.camelotKey ?: "8A"
    val keyB = session.analysisB?.camelotKey ?: "8A"

    var draftConfig by remember(session.trackA.contentUri, session.trackB.contentUri, session.config) {
        mutableStateOf(session.config)
    }
    var showCamelotSheet by remember { mutableStateOf(false) }
    var camelotFocusKey by remember { mutableStateOf(keyA) }
    var showBarsMenu by remember { mutableStateOf(false) }

    LaunchedEffect(draftConfig) {
        engine.updateLiveConfig(draftConfig)
    }

    val transitionDurationMs = remember(bpmA, bpmB, draftConfig.bars) {
        calculateTransitionDurationMs(bpmA, bpmB, draftConfig.bars)
    }

    val maxStartA = (session.trackA.durationMs - transitionDurationMs).coerceAtLeast(0L)
    val maxStartB = (session.trackB.durationMs - transitionDurationMs).coerceAtLeast(0L)

    val effectiveMixOutStartMs = remember(draftConfig.mixOutStartMs, draftConfig.offsetMs, session.analysisA, session.trackA.durationMs, transitionDurationMs) {
        if (draftConfig.mixOutStartMs >= 0L) {
            (draftConfig.mixOutStartMs + draftConfig.offsetMs).coerceIn(0L, maxStartA)
        } else {
            val cueOut = session.analysisA?.cueOutMs?.takeIf { it > transitionDurationMs }
                ?: (session.trackA.durationMs - 2_000L).coerceAtLeast(transitionDurationMs)
            (cueOut - transitionDurationMs + draftConfig.offsetMs).coerceIn(0L, maxStartA)
        }
    }
    val effectiveMixInStartMs = remember(draftConfig.mixInStartMs, session.analysisB, session.trackB.durationMs, transitionDurationMs) {
        if (draftConfig.mixInStartMs >= 0L) {
            draftConfig.mixInStartMs.coerceIn(0L, maxStartB)
        } else {
            (session.analysisB?.cueInMs ?: 0L).coerceIn(0L, maxStartB)
        }
    }

    val fullPeaksA = remember(session.analysisA?.waveformPeaks) {
        session.analysisA?.waveformPeaks?.takeIf { it.isNotEmpty() }
            ?: defaultWaveformPlaceholder(seed = session.trackA.title.hashCode())
    }
    val fullPeaksB = remember(session.analysisB?.waveformPeaks) {
        session.analysisB?.waveformPeaks?.takeIf { it.isNotEmpty() }
            ?: defaultWaveformPlaceholder(seed = session.trackB.title.hashCode() + 31)
    }

    // Slice zoomed waveforms around the user-chosen mix sections
    val zoomedPeaksA = remember(fullPeaksA, effectiveMixOutStartMs, transitionDurationMs, session.trackA.durationMs) {
        sliceWaveformWindow(
            peaks = fullPeaksA,
            durationMs = session.trackA.durationMs,
            windowStartMs = (effectiveMixOutStartMs - 2_000L).coerceAtLeast(0L),
            windowDurationMs = transitionDurationMs + 4_200L,
        )
    }
    val zoomedPeaksB = remember(fullPeaksB, effectiveMixInStartMs, transitionDurationMs, session.trackB.durationMs) {
        sliceWaveformWindow(
            peaks = fullPeaksB,
            durationMs = session.trackB.durationMs,
            windowStartMs = (effectiveMixInStartMs - 2_000L).coerceAtLeast(0L),
            windowDurationMs = transitionDurationMs + 4_200L,
        )
    }

    val canvasBorderColor by animateColorAsState(
        targetValue = if (previewState.isPlaying) AutoMixEmerald else Color.White.copy(alpha = 0.08f),
        animationSpec = tween(220),
        label = "transition_canvas_glow",
    )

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
                    // Top bar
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
                                onSave(
                                    draftConfig.copy(
                                        mixOutStartMs = effectiveMixOutStartMs,
                                        mixInStartMs = effectiveMixInStartMs,
                                        offsetMs = 0L,
                                    ),
                                )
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

                    // Track A header
                    TransitionTrackHeader(
                        track = session.trackA,
                        bpm = bpmA,
                        camelotKey = keyA,
                        onKeyClick = {
                            camelotFocusKey = keyA
                            showCamelotSheet = true
                        },
                        testTag = "transition_track_a_header",
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    // Full-song overview section scrubber for Track A
                    FullSongSectionScrubber(
                        label = stringResource(R.string.transition_section_out_label, formatTransitionTime(effectiveMixOutStartMs)),
                        peaks = fullPeaksA,
                        trackDurationMs = session.trackA.durationMs,
                        selectedStartMs = effectiveMixOutStartMs,
                        windowDurationMs = transitionDurationMs,
                        accentColor = LayerVolumeYellow,
                        onSelectStartMs = { newStart ->
                            draftConfig = draftConfig.copy(
                                mixOutStartMs = newStart.coerceIn(0L, maxStartA),
                                offsetMs = 0L,
                                preset = TransitionPreset.CUSTOM,
                            )
                        },
                        testTag = "transition_section_scrubber_a",
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Zoomed Dual-Waveform Canvas with 5 automation curves + beat grid
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(255.dp)
                            .testTag("transition_waveform_canvas"),
                        shape = RoundedCornerShape(16.dp),
                        color = CanvasSurfaceColor,
                        border = BorderStroke(
                            width = if (previewState.isPlaying) 2.dp else 1.dp,
                            color = canvasBorderColor,
                        ),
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
                                    peaksA = zoomedPeaksA,
                                    peaksB = zoomedPeaksB,
                                    config = draftConfig,
                                    playheadFraction = previewState.playheadFraction,
                                    isPlaying = previewState.isPlaying,
                                    onOffsetDeltaMs = { deltaMs ->
                                        val nextStart = (effectiveMixOutStartMs + deltaMs).coerceIn(0L, maxStartA)
                                        draftConfig = draftConfig.copy(
                                            mixOutStartMs = nextStart,
                                            offsetMs = 0L,
                                            preset = TransitionPreset.CUSTOM,
                                        )
                                    },
                                    onScrub = { fraction ->
                                        engine.scrubPlayhead(fraction)
                                        if (previewState.isPlaying) {
                                            engine.previewTransition(
                                                trackA = session.trackA,
                                                trackB = session.trackB,
                                                config = draftConfig.copy(
                                                    mixOutStartMs = effectiveMixOutStartMs,
                                                    mixInStartMs = effectiveMixInStartMs,
                                                    offsetMs = 0L,
                                                ),
                                                analysisA = session.analysisA,
                                                analysisB = session.analysisB,
                                                initialFraction = fraction,
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )

                                // Center floating circular Play/Stop button
                                Surface(
                                    onClick = {
                                        if (previewState.isPlaying) {
                                            engine.stopPreview(resetPlayhead = false)
                                        } else {
                                            engine.previewTransition(
                                                trackA = session.trackA,
                                                trackB = session.trackB,
                                                config = draftConfig.copy(
                                                    mixOutStartMs = effectiveMixOutStartMs,
                                                    mixInStartMs = effectiveMixInStartMs,
                                                    offsetMs = 0L,
                                                ),
                                                analysisA = session.analysisA,
                                                analysisB = session.analysisB,
                                                initialFraction = previewState.playheadFraction
                                                    .takeIf { it < 0.85f } ?: 0.14f,
                                            )
                                        }
                                    },
                                    shape = CircleShape,
                                    color = if (previewState.isPlaying) AutoMixEmerald else Color(0xCC0D0D10),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .size(48.dp)
                                        .testTag("transition_preview_button"),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (previewState.isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                            contentDescription = stringResource(
                                                if (previewState.isPlaying) {
                                                    R.string.cd_transition_preview_stop
                                                } else {
                                                    R.string.cd_transition_preview_play
                                                },
                                            ),
                                            tint = if (previewState.isPlaying) Color.Black else Color.White,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                }

                                // Bottom-center bars selector pill
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 4.dp),
                                ) {
                                    Surface(
                                        onClick = { showBarsMenu = true },
                                        shape = RoundedCornerShape(999.dp),
                                        color = Color(0xE8202026),
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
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
                                        containerColor = Color(0xFF1E1E24),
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
                                                        color = if (draftConfig.bars == barOption) AutoMixEmerald else Color.White,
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

                    Spacer(modifier = Modifier.height(8.dp))

                    // Full-song overview section scrubber for Track B
                    FullSongSectionScrubber(
                        label = stringResource(R.string.transition_section_in_label, formatTransitionTime(effectiveMixInStartMs)),
                        peaks = fullPeaksB,
                        trackDurationMs = session.trackB.durationMs,
                        selectedStartMs = effectiveMixInStartMs,
                        windowDurationMs = transitionDurationMs,
                        accentColor = AutoMixEmerald,
                        onSelectStartMs = { newStart ->
                            draftConfig = draftConfig.copy(
                                mixInStartMs = newStart.coerceIn(0L, maxStartB),
                                preset = TransitionPreset.CUSTOM,
                            )
                        },
                        testTag = "transition_section_scrubber_b",
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    // Track B header
                    TransitionTrackHeader(
                        track = session.trackB,
                        bpm = bpmB,
                        camelotKey = keyB,
                        onKeyClick = {
                            camelotFocusKey = keyB
                            showCamelotSheet = true
                        },
                        testTag = "transition_track_b_header",
                    )

                    // Smart AI DJ summary (Local Beatmatch DSP + Online Gemini AI trigger)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val smartRec = session.smartRecommendation
                            val isOnlineActive = smartRec?.isOnlineAi == true
                            val badgeAccent = if (isOnlineActive) LayerEqCyan else AutoMixEmerald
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
                                        imageVector = if (isOnlineActive) Icons.Rounded.CloudDone else Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = badgeAccent,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Text(
                                        text = buildString {
                                            append(
                                                if (isOnlineActive) {
                                                    stringResource(R.string.transition_online_ai_badge, smartRec.confidenceScore)
                                                } else {
                                                    stringResource(R.string.transition_smart_badge, smartRec.confidenceScore)
                                                },
                                            )
                                            if (smartRec.strategyLabel.isNotBlank()) {
                                                append(" · ")
                                                append(smartRec.strategyLabel)
                                            }
                                            append(" · ")
                                            append(smartRec.reasonLabel)
                                        },
                                        color = badgeAccent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }

                            val isOnlineLoading = session.onlineAiState is OnlineAutoMixUiState.Loading
                            Surface(
                                onClick = {
                                    if (!session.isLoading && !isOnlineLoading) {
                                        onRequestOnlineAi()
                                    }
                                },
                                enabled = !session.isLoading && !isOnlineLoading,
                                shape = RoundedCornerShape(999.dp),
                                color = if (isOnlineLoading) Color(0xFF1F2A33) else LayerEqCyan.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, LayerEqCyan.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("transition_online_ai_button"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (isOnlineLoading) {
                                        CircularProgressIndicator(
                                            color = LayerEqCyan,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = stringResource(R.string.cd_transition_online_ai),
                                            tint = LayerEqCyan,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                    Text(
                                        text = stringResource(
                                            if (isOnlineLoading) {
                                                R.string.transition_online_ai_loading
                                            } else {
                                                R.string.transition_online_ai_button
                                            },
                                        ),
                                        color = LayerEqCyan,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        // Compact tempo-sync & duration status line
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val syncText = session.smartRecommendation?.tempoSyncLabel
                                .takeUnless { it.isNullOrBlank() }
                                ?: SmartAutoMixEngine.resolveTempoSyncPlan(bpmA, bpmB).syncLabel
                            Text(
                                text = syncText,
                                color = MutedTextColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = String.format(Locale.US, "%.1fs mix", transitionDurationMs / 1000f),
                                color = MutedTextColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }

                        val onlineError = (session.onlineAiState as? OnlineAutoMixUiState.Error)?.message
                        if (!onlineError.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF33191D),
                                border = BorderStroke(1.dp, Color(0xFFE57373).copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("transition_online_ai_error"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = Color(0xFFFF8A80),
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = onlineError,
                                        color = Color(0xFFFFCDD2),
                                        fontSize = 11.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    // 15-preset horizontal carousel
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                                            } else null
                                        }
                                        rec?.config ?: draftConfig.applyPreset(TransitionPreset.AUTO)
                                    } else {
                                        draftConfig.applyPreset(preset).copy(
                                            mixOutStartMs = effectiveMixOutStartMs,
                                            mixInStartMs = effectiveMixInStartMs,
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) Color.White else ChipBgDark,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("transition_preset_${preset.name.lowercase()}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // 5 Color-Coded Dropdown Layer Rows matching reference video
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TransitionLayerRow(
                            label = stringResource(R.string.transition_param_volume),
                            selectedValue = draftConfig.volumeMode.label,
                            accentColor = LayerVolumeYellow,
                            options = TransitionVolumeMode.entries,
                            optionLabel = { it.label },
                            onSelect = { mode ->
                                draftConfig = draftConfig.copy(volumeMode = mode, preset = TransitionPreset.CUSTOM)
                            },
                            testTag = "transition_volume_dropdown",
                        )

                        TransitionLayerRow(
                            label = stringResource(R.string.transition_param_eq),
                            selectedValue = draftConfig.eqMode.label,
                            accentColor = LayerEqCyan,
                            options = TransitionEqMode.entries,
                            optionLabel = { it.label },
                            onSelect = { mode ->
                                draftConfig = draftConfig.copy(eqMode = mode, preset = TransitionPreset.CUSTOM)
                            },
                            testTag = "transition_eq_dropdown",
                        )

                        TransitionLayerRow(
                            label = stringResource(R.string.transition_param_filter),
                            selectedValue = draftConfig.filterMode.label,
                            accentColor = LayerFilterGreen,
                            options = TransitionFilterMode.entries,
                            optionLabel = { it.label },
                            onSelect = { mode ->
                                draftConfig = draftConfig.copy(filterMode = mode, preset = TransitionPreset.CUSTOM)
                            },
                            testTag = "transition_filter_dropdown",
                        )

                        TransitionLayerRow(
                            label = stringResource(R.string.transition_param_effects),
                            selectedValue = draftConfig.effectMode.label,
                            accentColor = LayerEffectsViolet,
                            options = TransitionEffectMode.entries,
                            optionLabel = { it.label },
                            onSelect = { mode ->
                                draftConfig = draftConfig.copy(effectMode = mode, preset = TransitionPreset.CUSTOM)
                            },
                            testTag = "transition_effects_dropdown",
                        )

                        TransitionLayerRow(
                            label = stringResource(R.string.transition_param_loops),
                            selectedValue = formatLoopBeatsLabel(draftConfig.loopBeats),
                            accentColor = LayerLoopsAmber,
                            options = TRANSITION_LOOP_OPTIONS,
                            optionLabel = ::formatLoopBeatsLabel,
                            onSelect = { beats ->
                                draftConfig = draftConfig.copy(loopBeats = beats, preset = TransitionPreset.CUSTOM)
                            },
                            testTag = "transition_loops_dropdown",
                        )
                    }

                    Spacer(modifier = Modifier.height(22.dp))
                }
            }
        }
    }

    if (showCamelotSheet) {
        CamelotWheelSheet(
            initialKey = camelotFocusKey,
            compareKey = if (camelotFocusKey == keyA) keyB else keyA,
            onDismiss = { showCamelotSheet = false },
        )
    }
}

@Composable
private fun FullSongSectionScrubber(
    label: String,
    peaks: List<Float>,
    trackDurationMs: Long,
    selectedStartMs: Long,
    windowDurationMs: Long,
    accentColor: Color,
    onSelectStartMs: (Long) -> Unit,
    testTag: String,
) {
    val safeDuration = trackDurationMs.coerceAtLeast(1_000L)
    var widthPx by remember { mutableFloatStateOf(1f) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = accentColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "${formatTransitionTime(selectedStartMs)} – ${formatTransitionTime((selectedStartMs + windowDurationMs).coerceAtMost(safeDuration))}",
                color = MutedTextColor,
                fontSize = 10.sp,
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF15151B))
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(safeDuration, windowDurationMs) {
                    detectTapGestures { offset ->
                        val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                        onSelectStartMs((frac * safeDuration).roundToLong())
                    }
                }
                .pointerInput(safeDuration, windowDurationMs) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val frac = (change.position.x / widthPx).coerceIn(0f, 1f)
                        onSelectStartMs((frac * safeDuration).roundToLong())
                    }
                },
        ) {
            val w = size.width
            val h = size.height
            val startFrac = (selectedStartMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
            val spanFrac = (windowDurationMs.toFloat() / safeDuration.toFloat()).coerceIn(0.04f, 1f)
            val highlightX = startFrac * w
            val highlightW = (spanFrac * w).coerceAtMost(w - highlightX)

            // Selected range band
            drawRoundRect(
                color = accentColor.copy(alpha = 0.24f),
                topLeft = Offset(highlightX, 0f),
                size = Size(highlightW, h),
                cornerRadius = CornerRadius(6f, 6f),
            )

            // Full-song waveform bars
            val count = peaks.size.coerceAtLeast(1)
            val step = w / count
            val stroke = (step * 0.62f).coerceIn(1.2f, 3.5f)
            val cy = h / 2f
            for (i in peaks.indices) {
                val x = i * step + step / 2f
                val active = x in highlightX..(highlightX + highlightW)
                val amp = peaks[i].coerceIn(0.08f, 1f) * (h * 0.42f)
                drawLine(
                    color = if (active) accentColor else Color.White.copy(alpha = 0.28f),
                    start = Offset(x, cy - amp),
                    end = Offset(x, cy + amp),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }

            // Start anchor marker line
            drawLine(
                color = accentColor,
                start = Offset(highlightX, 0f),
                end = Offset(highlightX, h),
                strokeWidth = 3f,
                cap = StrokeCap.Round,
            )
            drawRoundRect(
                color = accentColor.copy(alpha = 0.85f),
                topLeft = Offset(highlightX, 1f),
                size = Size(highlightW.coerceAtLeast(4f), h - 2f),
                cornerRadius = CornerRadius(6f, 6f),
                style = Stroke(width = 1.6f),
            )
        }
    }
}

@Composable
private fun TransitionTrackHeader(
    track: AudioTrack,
    bpm: Float,
    camelotKey: String,
    onKeyClick: () -> Unit,
    testTag: String,
) {
    val keyEntry = CamelotWheel.getEntry(camelotKey)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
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
                fontSize = 14.sp,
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

        // Colored Camelot key pill (tap to open Wheel)
        Surface(
            onClick = onKeyClick,
            shape = RoundedCornerShape(8.dp),
            color = keyEntry.color.copy(alpha = 0.22f),
            border = BorderStroke(1.dp, keyEntry.color.copy(alpha = 0.65f)),
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = keyEntry.code,
                    color = keyEntry.color,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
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
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun <T> TransitionLayerRow(
    label: String,
    selectedValue: String,
    accentColor: Color,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    testTag: String,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = RowSurfaceColor,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable { expanded = true }
                .testTag(testTag),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(accentColor, CircleShape),
                    )
                    Text(
                        text = label,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.widthIn(max = 200.dp),
                ) {
                    Text(
                        text = selectedValue,
                        color = accentColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = label,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = Color(0xFF1F1F26),
        ) {
            options.forEach { option ->
                val text = optionLabel(option)
                val isSelected = text == selectedValue
                DropdownMenuItem(
                    text = {
                        Text(
                            text = text,
                            color = if (isSelected) accentColor else Color.White,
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
    isPlaying: Boolean,
    onOffsetDeltaMs: (Long) -> Unit,
    onScrub: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    val frameWidthFraction = when (config.bars) {
        2 -> 0.44f
        4 -> 0.58f
        8 -> 0.72f
        else -> 0.84f
    }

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
                    val deltaMs = (-(dragAmount / widthPx) * 16_000f).roundToLong()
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

        val frameW = (usableW * frameWidthFraction).coerceIn(usableW * 0.34f, usableW * 0.88f)
        val frameLeft = (w - frameW) / 2f
        val frameRight = frameLeft + frameW
        val frameTop = 14f
        val frameBottom = h - 48f
        val frameH = (frameBottom - frameTop).coerceAtLeast(1f)

        val centerYA = frameTop + frameH * 0.30f
        val centerYB = frameTop + frameH * 0.72f
        val maxAmp = frameH * 0.22f

        // Subtle overlap tint
        drawRoundRect(
            color = AutoMixEmerald.copy(alpha = if (isPlaying) 0.14f else 0.08f),
            topLeft = Offset(frameLeft, frameTop),
            size = Size(frameW, frameH),
            cornerRadius = CornerRadius(12f, 12f),
        )

        // Green vertical beat-grid lines across the whole zoomed window
        val gridCols = (config.bars * 4).coerceIn(8, 32)
        for (c in 1 until gridCols) {
            val gx = frameLeft + (frameW * c / gridCols)
            val isBar = c % 4 == 0
            drawLine(
                color = AutoMixEmerald.copy(alpha = if (isBar) 0.30f else 0.10f),
                start = Offset(gx, frameTop),
                end = Offset(gx, frameBottom),
                strokeWidth = if (isBar) 1.6f else 1f,
            )
        }

        // Track A waveform (top)
        val stepA = usableW / peaksA.size.coerceAtLeast(1)
        val strokeA = (stepA * 0.56f).coerceIn(1.8f, 4.4f)
        for (i in peaksA.indices) {
            val x = padH + i * stepA + stepA / 2f
            val inMix = x in frameLeft..frameRight
            val amp = peaksA[i].coerceIn(0.06f, 1f) * maxAmp
            drawLine(
                color = Color.White.copy(alpha = if (inMix) 0.90f else 0.28f),
                start = Offset(x, centerYA - amp),
                end = Offset(x, centerYA + amp),
                strokeWidth = strokeA,
                cap = StrokeCap.Round,
            )
        }

        // Track B waveform (bottom)
        val stepB = usableW / peaksB.size.coerceAtLeast(1)
        val strokeB = (stepB * 0.56f).coerceIn(1.8f, 4.4f)
        for (i in peaksB.indices) {
            val x = padH + i * stepB + stepB / 2f
            val inMix = x in frameLeft..frameRight
            val amp = peaksB[i].coerceIn(0.06f, 1f) * maxAmp * 0.88f
            drawLine(
                color = Color.White.copy(alpha = if (inMix) 0.90f else 0.28f),
                start = Offset(x, centerYB - amp),
                end = Offset(x, centerYB + amp),
                strokeWidth = strokeB,
                cap = StrokeCap.Round,
            )
        }

        // Multicolor 5-layer automation curves inside overlap box
        val segments = 36

        // 1) Volume curve (Yellow)
        val volPathA = Path()
        val volPathB = Path()
        for (s in 0..segments) {
            val t = s.toFloat() / segments
            val x = frameLeft + t * frameW
            val (gA, gB) = AutoMixTransitionEngine.computeVolumeGains(config.volumeMode, config.bars, t)
            val yA = (frameTop + frameH * 0.48f) - gA * (frameH * 0.36f)
            val yB = frameBottom - gB * (frameH * 0.34f)
            if (s == 0) {
                volPathA.moveTo(x, yA)
                volPathB.moveTo(x, yB)
            } else {
                volPathA.lineTo(x, yA)
                volPathB.lineTo(x, yB)
            }
        }
        drawPath(volPathA, LayerVolumeYellow, style = Stroke(width = 2.8f, cap = StrokeCap.Round))
        drawPath(volPathB, LayerVolumeYellow, style = Stroke(width = 2.8f, cap = StrokeCap.Round))

        // 2) EQ curve (Cyan)
        if (config.eqMode != TransitionEqMode.NONE) {
            val eqPath = Path()
            for (s in 0..segments) {
                val t = s.toFloat() / segments
                val x = frameLeft + t * frameW
                val shift = when (config.eqMode) {
                    TransitionEqMode.INITIAL_BASS_SWAP -> (t / 0.3f).coerceIn(0f, 1f)
                    TransitionEqMode.CENTER_BASS_SWAP -> ((t - 0.35f) / 0.25f).coerceIn(0f, 1f)
                    TransitionEqMode.END_BASS_SWAP -> ((t - 0.6f) / 0.25f).coerceIn(0f, 1f)
                    TransitionEqMode.QUICK_BASS_CUT -> if (t > 0.48f) 1f else 0f
                    else -> t
                }
                val y = frameTop + frameH * (0.50f + shift * 0.28f)
                if (s == 0) eqPath.moveTo(x, y) else eqPath.lineTo(x, y)
            }
            drawPath(eqPath, LayerEqCyan.copy(alpha = 0.85f), style = Stroke(width = 2.2f, cap = StrokeCap.Round))
        }

        // 3) Filter curve (Emerald dashed)
        if (config.filterMode != TransitionFilterMode.NONE) {
            val filterPath = Path()
            for (s in 0..segments) {
                val t = s.toFloat() / segments
                val x = frameLeft + t * frameW
                val curve = if (config.filterMode.name.contains("OUT")) t else (1f - t)
                val y = frameTop + frameH * (0.20f + curve * 0.30f)
                if (s == 0) filterPath.moveTo(x, y) else filterPath.lineTo(x, y)
            }
            drawPath(
                filterPath,
                LayerFilterGreen.copy(alpha = 0.8f),
                style = Stroke(
                    width = 2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f)),
                ),
            )
        }

        // 4) Effects curve (Violet pulse)
        if (config.effectMode != TransitionEffectMode.NONE) {
            val fxPath = Path()
            for (s in 0..segments) {
                val t = s.toFloat() / segments
                val x = frameLeft + t * frameW
                val wave = if (config.effectMode.name.contains("ECHO")) {
                    abs(sin(t * PI * 6.0)).toFloat() * 0.14f
                } else {
                    t * 0.18f
                }
                val y = frameBottom - frameH * (0.08f + wave)
                if (s == 0) fxPath.moveTo(x, y) else fxPath.lineTo(x, y)
            }
            drawPath(fxPath, LayerEffectsViolet.copy(alpha = 0.85f), style = Stroke(width = 2f, cap = StrokeCap.Round))
        }

        // 5) Loop bracket (Amber)
        if (config.loopBeats > 0) {
            val loopW = (frameW * (config.loopBeats / (config.bars * 4f))).coerceIn(28f, frameW * 0.6f)
            drawRoundRect(
                color = LayerLoopsAmber.copy(alpha = 0.22f),
                topLeft = Offset(frameLeft, frameTop + 2f),
                size = Size(loopW, frameH * 0.42f),
                cornerRadius = CornerRadius(6f, 6f),
            )
            drawRoundRect(
                color = LayerLoopsAmber,
                topLeft = Offset(frameLeft, frameTop + 2f),
                size = Size(loopW, frameH * 0.42f),
                cornerRadius = CornerRadius(6f, 6f),
                style = Stroke(width = 2.2f),
            )
        }

        // Overlap border + edge handles
        drawRoundRect(
            color = AutoMixEmerald.copy(alpha = 0.72f),
            topLeft = Offset(frameLeft, frameTop),
            size = Size(frameW, frameH),
            cornerRadius = CornerRadius(12f, 12f),
            style = Stroke(width = 2f),
        )
        drawLine(AutoMixEmerald, Offset(frameLeft, frameTop + 8f), Offset(frameLeft, frameBottom - 8f), strokeWidth = 5f, cap = StrokeCap.Round)
        drawLine(AutoMixEmerald, Offset(frameRight, frameTop + 8f), Offset(frameRight, frameBottom - 8f), strokeWidth = 5f, cap = StrokeCap.Round)

        // Bright green vertical playhead line
        val playX = (padH + playheadFraction.coerceIn(0f, 1f) * usableW).coerceIn(padH, w - padH)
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

private fun sliceWaveformWindow(
    peaks: List<Float>,
    durationMs: Long,
    windowStartMs: Long,
    windowDurationMs: Long,
): List<Float> {
    if (peaks.isEmpty() || durationMs <= 0L) return peaks
    val startIdx = ((windowStartMs.toFloat() / durationMs) * (peaks.size - 1)).roundToInt().coerceIn(0, peaks.size - 1)
    val endIdx = (((windowStartMs + windowDurationMs).toFloat() / durationMs) * (peaks.size - 1)).roundToInt().coerceIn(startIdx + 1, peaks.size)
    val sub = peaks.subList(startIdx, endIdx)
    val targetBars = 72
    if (sub.isEmpty()) return defaultWaveformPlaceholder(42)
    return List(targetBars) { idx ->
        val srcFrac = idx.toFloat() / (targetBars - 1).coerceAtLeast(1)
        val srcIdx = (srcFrac * (sub.size - 1)).roundToInt().coerceIn(0, sub.size - 1)
        sub[srcIdx]
    }
}

private fun defaultWaveformPlaceholder(seed: Int): List<Float> {
    return List(96) { i ->
        val p = i / 95f
        val base = abs(sin(p * 14f + seed * 0.1f))
        val mod = abs(cos(p * 37f - seed * 0.05f))
        (0.22f + 0.72f * (0.6f * base + 0.4f * mod)).coerceIn(0.12f, 0.96f)
    }
}
