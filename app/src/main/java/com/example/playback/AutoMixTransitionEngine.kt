package com.example.playback

import android.content.Context
import android.media.audiofx.Equalizer
import android.media.audiofx.PresetReverb
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.model.AudioTrack
import com.example.model.LiveTransitionUiState
import com.example.model.TrackAnalysis
import com.example.model.TransitionConfig
import com.example.model.TransitionEffectMode
import com.example.model.TransitionEqMode
import com.example.model.TransitionFilterMode
import com.example.model.TransitionVolumeMode
import com.example.model.calculateTransitionDurationMs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

data class TransitionPreviewState(
    val isPlaying: Boolean = false,
    /** 0f..1f across the visible preview window (preRoll + mix + postRoll). */
    val playheadFraction: Float = 0.2f,
    /** 0f..1f progress strictly inside the overlap mix zone. */
    val mixProgress: Float = 0f,
    val transitionDurationMs: Long = 8_000L,
    val deckAPositionMs: Long = 0L,
    val deckBPositionMs: Long = 0L,
    val volumeA: Float = 1f,
    val volumeB: Float = 0f,
    val errorMessage: String? = null,
)

/**
 * Dual-deck Media3 ExoPlayer engine that executes 5-layer AutoMix transitions:
 * 1) Volume curves (5 modes)
 * 2) EQ bass swap / low cut / 3-band fade (9 modes)
 * 3) Filter sweeps via EQ tilt (6 modes)
 * 4) Effects: reverb tail & BPM-synced echo pulses (11 modes)
 * 5) Beat-synced outgoing Deck A looping (0, 1, 2, 4, 8, 16 beats)
 *
 * Supports explicit free-section selection (mixOutStartMs / mixInStartMs) for both
 * modal previewing and real live mixed-playlist transitions.
 */
class AutoMixTransitionEngine(
    private val context: Context,
    private val onBeforePreviewStart: (() -> Unit)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var deckA: ExoPlayer? = null
    private var deckB: ExoPlayer? = null
    private var eqA: Equalizer? = null
    private var eqB: Equalizer? = null
    private var reverbA: PresetReverb? = null
    private var eqSessionA: Int = C.AUDIO_SESSION_ID_UNSET
    private var eqSessionB: Int = C.AUDIO_SESSION_ID_UNSET

    private var playbackJob: Job? = null
    private var activeConfig: TransitionConfig? = null

    private val _previewState = MutableStateFlow(TransitionPreviewState())
    val previewState: StateFlow<TransitionPreviewState> = _previewState.asStateFlow()

    private val _liveTransitionState = MutableStateFlow(LiveTransitionUiState())
    val liveTransitionState: StateFlow<LiveTransitionUiState> = _liveTransitionState.asStateFlow()

    private fun ensureDecks(): Pair<ExoPlayer, ExoPlayer> {
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val playerA = deckA ?: ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttrs, false)
            .build()
            .also { deckA = it }

        val playerB = deckB ?: ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttrs, false)
            .build()
            .also { deckB = it }

        return playerA to playerB
    }

    private fun attachEqualizerIfNeeded(player: ExoPlayer, isDeckA: Boolean): Equalizer? {
        return runCatching {
            val sessionId = player.audioSessionId
            if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return null
            if (isDeckA) {
                if (eqA == null || eqSessionA != sessionId) {
                    runCatching { eqA?.release() }
                    runCatching { reverbA?.release() }
                    eqA = Equalizer(0, sessionId).apply { enabled = true }
                    reverbA = runCatching {
                        PresetReverb(0, sessionId).apply {
                            preset = PresetReverb.PRESET_LARGEHALL
                            enabled = false
                        }
                    }.getOrNull()
                    eqSessionA = sessionId
                }
                eqA
            } else {
                if (eqB == null || eqSessionB != sessionId) {
                    runCatching { eqB?.release() }
                    eqB = Equalizer(0, sessionId).apply { enabled = true }
                    eqSessionB = sessionId
                }
                eqB
            }
        }.getOrNull()
    }

    fun updateLiveConfig(config: TransitionConfig) {
        activeConfig = config
    }

    fun resolveMixAnchors(
        trackA: AudioTrack,
        trackB: AudioTrack,
        config: TransitionConfig,
        analysisA: TrackAnalysis?,
        analysisB: TrackAnalysis?,
    ): Triple<Long, Long, Long> {
        val bpmA = analysisA?.bpm ?: 120f
        val bpmB = analysisB?.bpm ?: 120f
        val durationMs = calculateTransitionDurationMs(bpmA, bpmB, config.bars)
        val maxStartA = (trackA.durationMs - durationMs).coerceAtLeast(0L)
        val maxStartB = (trackB.durationMs - durationMs).coerceAtLeast(0L)

        val mixOutStartMs = if (config.mixOutStartMs >= 0L) {
            (config.mixOutStartMs + config.offsetMs).coerceIn(0L, maxStartA)
        } else {
            val cueOutBase = analysisA?.cueOutMs?.takeIf { it > durationMs }
                ?: (trackA.durationMs - 2_000L).coerceAtLeast(durationMs)
            (cueOutBase - durationMs + config.offsetMs).coerceIn(0L, maxStartA)
        }

        val mixInStartMs = if (config.mixInStartMs >= 0L) {
            config.mixInStartMs.coerceIn(0L, maxStartB)
        } else {
            (analysisB?.cueInMs ?: 0L).coerceIn(0L, maxStartB)
        }

        return Triple(mixOutStartMs, mixInStartMs, durationMs)
    }

    fun previewTransition(
        trackA: AudioTrack,
        trackB: AudioTrack,
        config: TransitionConfig,
        analysisA: TrackAnalysis? = null,
        analysisB: TrackAnalysis? = null,
        initialFraction: Float = 0.14f,
    ) {
        startTransitionPlayback(
            trackA = trackA,
            trackB = trackB,
            config = config,
            analysisA = analysisA,
            analysisB = analysisB,
            initialFraction = initialFraction,
            isLiveMode = false,
            onLiveFinished = null,
        )
    }

    fun executeLiveTransition(
        trackA: AudioTrack,
        trackB: AudioTrack,
        config: TransitionConfig,
        analysisA: TrackAnalysis? = null,
        analysisB: TrackAnalysis? = null,
        onFinished: (nextTrackResumePositionMs: Long) -> Unit,
    ) {
        startTransitionPlayback(
            trackA = trackA,
            trackB = trackB,
            config = config,
            analysisA = analysisA,
            analysisB = analysisB,
            initialFraction = 0.12f,
            isLiveMode = true,
            onLiveFinished = onFinished,
        )
    }

    private fun startTransitionPlayback(
        trackA: AudioTrack,
        trackB: AudioTrack,
        config: TransitionConfig,
        analysisA: TrackAnalysis?,
        analysisB: TrackAnalysis?,
        initialFraction: Float,
        isLiveMode: Boolean,
        onLiveFinished: ((nextTrackResumePositionMs: Long) -> Unit)?,
    ) {
        stopPreview(resetPlayhead = false)
        onBeforePreviewStart?.invoke()
        activeConfig = config

        val bpmA = (analysisA?.bpm ?: 120f).coerceIn(65f, 190f)
        val bpmB = (analysisB?.bpm ?: bpmA).coerceIn(65f, 190f)
        val tempoPlan = SmartAutoMixEngine.resolveTempoSyncPlan(bpmA, bpmB)
        val allowBeatmatch = tempoPlan.isSynced &&
            config.volumeMode != TransitionVolumeMode.CUT &&
            config.preset != com.example.model.TransitionPreset.NO_TRANSITION
        val (mixStartA, mixInB, durationMs) = resolveMixAnchors(
            trackA = trackA,
            trackB = trackB,
            config = config,
            analysisA = analysisA,
            analysisB = analysisB,
        )
        val preRollMs = if (isLiveMode) 400L else 2_000L
        val postRollMs = if (isLiveMode) 900L else 2_200L
        val totalWindowMs = preRollMs + durationMs + postRollMs
        val startPosA = (mixStartA - preRollMs).coerceAtLeast(0L)

        val (playerA, playerB) = ensureDecks()

        runCatching {
            playerA.stop()
            playerB.stop()
            playerA.setMediaItem(MediaItem.fromUri(Uri.parse(trackA.contentUri)))
            playerB.setMediaItem(MediaItem.fromUri(Uri.parse(trackB.contentUri)))
            playerA.volume = 1f
            playerB.volume = 0f
            playerA.playbackParameters = PlaybackParameters.DEFAULT
            playerB.playbackParameters = if (allowBeatmatch) {
                PlaybackParameters(tempoPlan.targetSpeedB, 1.0f)
            } else {
                PlaybackParameters.DEFAULT
            }
            playerA.prepare()
            playerB.prepare()
        }.onFailure { error ->
            _previewState.update {
                it.copy(
                    isPlaying = false,
                    errorMessage = error.localizedMessage ?: "Preview error",
                )
            }
            _liveTransitionState.value = LiveTransitionUiState()
            if (isLiveMode) {
                onLiveFinished?.invoke(mixInB)
            }
            return
        }

        val clampedStart = if (isLiveMode) 0f else initialFraction.coerceIn(0f, 0.92f)
        val startElapsedMs = (clampedStart * totalWindowMs).toLong()
        val initialDeckAPos = (startPosA + startElapsedMs).coerceIn(0L, trackA.durationMs.coerceAtLeast(1L))
        var deckBStarted = false

        playerA.seekTo(initialDeckAPos)
        playerA.playWhenReady = true

        if (startElapsedMs >= preRollMs) {
            val bOffset = (startElapsedMs - preRollMs).coerceAtLeast(0L)
            playerB.seekTo((mixInB + bOffset).coerceIn(0L, trackB.durationMs.coerceAtLeast(1L)))
            playerB.playWhenReady = true
            deckBStarted = true
        } else {
            playerB.seekTo(mixInB)
            playerB.playWhenReady = false
        }

        _previewState.value = TransitionPreviewState(
            isPlaying = true,
            playheadFraction = clampedStart,
            mixProgress = ((startElapsedMs - preRollMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
            transitionDurationMs = durationMs,
            deckAPositionMs = initialDeckAPos,
            deckBPositionMs = if (deckBStarted) playerB.currentPosition else mixInB,
        )

        if (isLiveMode) {
            _liveTransitionState.value = LiveTransitionUiState(
                isActive = true,
                trackA = trackA,
                trackB = trackB,
                progress = 0f,
                presetLabel = config.preset.label,
            )
        }

        playbackJob = scope.launch {
            val startedWallMs = System.currentTimeMillis() - startElapsedMs
            val beatMs = (60_000f / bpmA).roundToLong().coerceIn(280L, 1_100L)
            var lastLoopSeekWallMs = 0L

            while (true) {
                val cfg = activeConfig ?: config
                val elapsedMs = System.currentTimeMillis() - startedWallMs
                if (elapsedMs >= totalWindowMs) {
                    val resumePosB = playerB.currentPosition.coerceAtLeast(mixInB + durationMs)
                    stopPreview(resetPlayhead = true)
                    if (isLiveMode) {
                        onLiveFinished?.invoke(resumePosB)
                    }
                    break
                }

                if (!deckBStarted && elapsedMs >= preRollMs) {
                    playerB.seekTo(mixInB)
                    playerB.playWhenReady = true
                    deckBStarted = true
                }

                val inMixZone = elapsedMs in preRollMs..(preRollMs + durationMs)
                val afterMixZone = elapsedMs > preRollMs + durationMs
                val mixProgress = ((elapsedMs - preRollMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

                // Real-time pitch-preserving tempo sync / beatmatching (Sonic time-stretcher)
                if (allowBeatmatch) {
                    val speedA = if (inMixZone) {
                        1f + (tempoPlan.targetSpeedA - 1f) * (mixProgress / 0.25f).coerceIn(0f, 1f)
                    } else if (afterMixZone) {
                        tempoPlan.targetSpeedA
                    } else {
                        1f
                    }
                    val speedB = when {
                        !inMixZone && !afterMixZone -> tempoPlan.targetSpeedB
                        inMixZone && mixProgress <= 0.65f -> tempoPlan.targetSpeedB
                        inMixZone -> {
                            // Smoothly ramp Deck B back toward its native 1.0x tempo near the end of the mix
                            val ramp = ((mixProgress - 0.65f) / 0.35f).coerceIn(0f, 1f) * 0.65f
                            tempoPlan.targetSpeedB + (1f - tempoPlan.targetSpeedB) * ramp
                        }
                        else -> {
                            val postProgress = ((elapsedMs - (preRollMs + durationMs)).toFloat() / postRollMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                            val startPostSpeed = tempoPlan.targetSpeedB + (1f - tempoPlan.targetSpeedB) * 0.65f
                            startPostSpeed + (1f - startPostSpeed) * postProgress
                        }
                    }
                    runCatching {
                        playerA.playbackParameters = PlaybackParameters(speedA.coerceIn(0.85f, 1.18f), 1.0f)
                        playerB.playbackParameters = PlaybackParameters(speedB.coerceIn(0.85f, 1.18f), 1.0f)
                    }
                }

                // Layer 5: BPM-synced outgoing Deck A loop
                if (inMixZone && cfg.loopBeats > 0 && mixProgress < 0.88f) {
                    val effectiveBeatMs = if (allowBeatmatch) {
                        (beatMs / tempoPlan.targetSpeedA).roundToLong().coerceAtLeast(250L)
                    } else beatMs
                    val loopLenMs = (effectiveBeatMs * cfg.loopBeats).coerceAtLeast(effectiveBeatMs)
                    val now = System.currentTimeMillis()
                    if (lastLoopSeekWallMs == 0L) {
                        lastLoopSeekWallMs = now
                    } else if (now - lastLoopSeekWallMs >= loopLenMs) {
                        val loopAnchor = mixStartA.coerceIn(0L, (trackA.durationMs - loopLenMs).coerceAtLeast(0L))
                        runCatching { playerA.seekTo(loopAnchor) }
                        lastLoopSeekWallMs = now
                    }
                }

                // Layer 1: Volume curve
                val (volA, volB) = computeVolumeGains(
                    mode = cfg.volumeMode,
                    bars = cfg.bars,
                    mixProgress = mixProgress,
                    inMixZone = inMixZone,
                    afterMixZone = afterMixZone,
                )

                // Layer 4: Effects gain modulation (BPM-synced echo pulses)
                val effectGainFactor = computeEffectVolumeFactor(
                    effectMode = cfg.effectMode,
                    mixProgress = mixProgress,
                    inMixZone = inMixZone,
                    elapsedMixMs = (elapsedMs - preRollMs).coerceAtLeast(0L),
                    beatMs = beatMs,
                )
                playerA.volume = (volA * effectGainFactor).coerceIn(0f, 1f)
                playerB.volume = volB.coerceIn(0f, 1f)

                // Layers 2, 3, 4: EQ + Filter tilt + Reverb
                applyEqFilterAndReverb(
                    playerA = playerA,
                    playerB = playerB,
                    eqMode = cfg.eqMode,
                    filterMode = cfg.filterMode,
                    effectMode = cfg.effectMode,
                    mixProgress = mixProgress,
                    inMixZone = inMixZone,
                )

                val fraction = (elapsedMs.toFloat() / totalWindowMs.toFloat()).coerceIn(0f, 1f)
                _previewState.update {
                    it.copy(
                        isPlaying = true,
                        playheadFraction = fraction,
                        mixProgress = mixProgress,
                        transitionDurationMs = durationMs,
                        deckAPositionMs = playerA.currentPosition.coerceAtLeast(0L),
                        deckBPositionMs = if (deckBStarted) playerB.currentPosition.coerceAtLeast(0L) else mixInB,
                        volumeA = playerA.volume,
                        volumeB = playerB.volume,
                    )
                }

                if (isLiveMode) {
                    _liveTransitionState.update {
                        it.copy(
                            isActive = true,
                            progress = mixProgress,
                        )
                    }
                }

                if (afterMixZone && playerB.playbackState == Player.STATE_ENDED) {
                    val resumePosB = playerB.currentPosition.coerceAtLeast(mixInB)
                    stopPreview(resetPlayhead = true)
                    if (isLiveMode) {
                        onLiveFinished?.invoke(resumePosB)
                    }
                    break
                }

                delay(45L)
            }
        }
    }

    fun scrubPlayhead(fraction: Float) {
        _previewState.update {
            it.copy(playheadFraction = fraction.coerceIn(0f, 1f))
        }
    }

    fun stopPreview(resetPlayhead: Boolean = false) {
        playbackJob?.cancel()
        playbackJob = null
        runCatching {
            deckA?.playWhenReady = false
            deckA?.pause()
            deckA?.volume = 1f
            deckA?.playbackParameters = PlaybackParameters.DEFAULT
            deckB?.playWhenReady = false
            deckB?.pause()
            deckB?.volume = 0f
            deckB?.playbackParameters = PlaybackParameters.DEFAULT
            resetEqualizer(eqA)
            resetEqualizer(eqB)
            reverbA?.enabled = false
        }
        _previewState.update { current ->
            current.copy(
                isPlaying = false,
                playheadFraction = if (resetPlayhead) 0.14f else current.playheadFraction,
                mixProgress = if (resetPlayhead) 0f else current.mixProgress,
                errorMessage = null,
            )
        }
        _liveTransitionState.value = LiveTransitionUiState()
    }

    fun release() {
        stopPreview(resetPlayhead = true)
        runCatching { reverbA?.release() }
        runCatching { eqA?.release() }
        runCatching { eqB?.release() }
        reverbA = null
        eqA = null
        eqB = null
        runCatching { deckA?.release() }
        runCatching { deckB?.release() }
        deckA = null
        deckB = null
        scope.cancel()
    }

    private fun computeEffectVolumeFactor(
        effectMode: TransitionEffectMode,
        mixProgress: Float,
        inMixZone: Boolean,
        elapsedMixMs: Long,
        beatMs: Long,
    ): Float {
        if (!inMixZone) return 1f
        val safeBeat = beatMs.coerceAtLeast(250L).toFloat()
        return when (effectMode) {
            TransitionEffectMode.ECHO_CUT_HALF,
            TransitionEffectMode.ECHO_OUT_HALF -> {
                if (mixProgress < 0.45f) 1f else {
                    val period = safeBeat * 0.5f
                    val phase = (elapsedMixMs % period.toLong()).toFloat() / period
                    val pulse = 0.25f + 0.75f * (1f - phase)
                    val decay = (1f - (mixProgress - 0.45f) * 1.15f).coerceIn(0.18f, 1f)
                    pulse * decay
                }
            }
            TransitionEffectMode.ECHO_CUT_THREE_QUARTER,
            TransitionEffectMode.ECHO_OUT_THREE_QUARTER -> {
                if (mixProgress < 0.42f) 1f else {
                    val period = safeBeat * 0.75f
                    val phase = (elapsedMixMs % period.toLong()).toFloat() / period
                    val pulse = 0.28f + 0.72f * (1f - phase)
                    val decay = (1f - (mixProgress - 0.42f) * 1.05f).coerceIn(0.18f, 1f)
                    pulse * decay
                }
            }
            TransitionEffectMode.ECHO_OUT_ONE,
            TransitionEffectMode.ECHO_OUT -> {
                if (mixProgress < 0.48f) 1f else {
                    val phase = (elapsedMixMs % safeBeat.toLong()).toFloat() / safeBeat
                    val pulse = 0.35f + 0.65f * (1f - phase)
                    val decay = (1f - (mixProgress - 0.48f) * 1.1f).coerceIn(0.2f, 1f)
                    pulse * decay
                }
            }
            TransitionEffectMode.REVERB_CUT_END -> {
                if (mixProgress > 0.78f) {
                    (1f - (mixProgress - 0.78f) * 3.5f).coerceIn(0.15f, 1f)
                } else 1f
            }
            else -> 1f
        }
    }

    private fun applyEqFilterAndReverb(
        playerA: ExoPlayer,
        playerB: ExoPlayer,
        eqMode: TransitionEqMode,
        filterMode: TransitionFilterMode,
        effectMode: TransitionEffectMode,
        mixProgress: Float,
        inMixZone: Boolean,
    ) {
        val localEqA = attachEqualizerIfNeeded(playerA, isDeckA = true)
        val localEqB = attachEqualizerIfNeeded(playerB, isDeckA = false)
        if (!inMixZone) {
            resetEqualizer(localEqA)
            resetEqualizer(localEqB)
            runCatching { reverbA?.enabled = false }
            return
        }

        val t = mixProgress.coerceIn(0f, 1f)
        val enableReverbA = effectMode == TransitionEffectMode.REVERB_CENTER ||
            effectMode == TransitionEffectMode.REVERB_CUT_END ||
            effectMode == TransitionEffectMode.REVERB_FADE_END
        runCatching {
            if (reverbA != null) {
                reverbA?.enabled = enableReverbA && t > 0.30f
            }
        }

        runCatching {
            if (localEqA != null) {
                val minLevel = localEqA.bandLevelRange[0].toFloat()
                val bandCount = localEqA.numberOfBands.toInt()
                for (band in 0 until bandCount) {
                    val isBass = band <= 1
                    val isHigh = band >= bandCount - 2
                    val isMid = !isBass && !isHigh

                    var cutFactor = 0f
                    if (isBass) {
                        cutFactor = maxOf(cutFactor, computeDeckAEqBassCut(eqMode, t))
                        if (filterMode == TransitionFilterMode.HIGHPASS_OUT) {
                            cutFactor = maxOf(cutFactor, t * 0.95f)
                        }
                    }
                    if (isMid && eqMode == TransitionEqMode.THREE_BAND_FADE) {
                        cutFactor = maxOf(cutFactor, ((t - 0.15f) / 0.85f).coerceIn(0f, 1f) * 0.8f)
                    }
                    if (isHigh) {
                        if (eqMode == TransitionEqMode.THREE_BAND_FADE) {
                            cutFactor = maxOf(cutFactor, (t * 0.9f).coerceIn(0f, 1f))
                        }
                        if (filterMode == TransitionFilterMode.LOWPASS_OUT ||
                            filterMode == TransitionFilterMode.LOWPASS_BOTH ||
                            effectMode == TransitionEffectMode.LOWPASS_SWEEP
                        ) {
                            cutFactor = maxOf(cutFactor, (t * 0.95f).coerceIn(0f, 1f))
                        }
                    }
                    localEqA.setBandLevel(band.toShort(), (minLevel * cutFactor.coerceIn(0f, 1f)).toInt().toShort())
                }
            }
        }

        runCatching {
            if (localEqB != null) {
                val minLevel = localEqB.bandLevelRange[0].toFloat()
                val bandCount = localEqB.numberOfBands.toInt()
                for (band in 0 until bandCount) {
                    val isBass = band <= 1
                    val isHigh = band >= bandCount - 2
                    val isMid = !isBass && !isHigh

                    var cutFactor = 0f
                    if (isBass) {
                        cutFactor = maxOf(cutFactor, computeDeckBEqBassCut(eqMode, t))
                        if (filterMode == TransitionFilterMode.HIGHPASS_IN) {
                            cutFactor = maxOf(cutFactor, (1f - t) * 0.95f)
                        }
                    }
                    if (isMid && eqMode == TransitionEqMode.THREE_BAND_FADE) {
                        cutFactor = maxOf(cutFactor, (1f - t).coerceIn(0f, 1f) * 0.72f)
                    }
                    if (isHigh) {
                        if (eqMode == TransitionEqMode.THREE_BAND_FADE) {
                            cutFactor = maxOf(cutFactor, (1f - t).coerceIn(0f, 1f) * 0.85f)
                        }
                        if (filterMode == TransitionFilterMode.LOWPASS_IN ||
                            filterMode == TransitionFilterMode.LOWPASS_BOTH
                        ) {
                            cutFactor = maxOf(cutFactor, ((1f - t) * 0.95f).coerceIn(0f, 1f))
                        }
                    }
                    localEqB.setBandLevel(band.toShort(), (minLevel * cutFactor.coerceIn(0f, 1f)).toInt().toShort())
                }
            }
        }
    }

    private fun computeDeckAEqBassCut(eqMode: TransitionEqMode, t: Float): Float = when (eqMode) {
        TransitionEqMode.NONE -> 0f
        TransitionEqMode.INITIAL_BASS_SWAP -> (t / 0.25f).coerceIn(0f, 1f)
        TransitionEqMode.CENTER_BASS_SWAP -> ((t - 0.35f) / 0.25f).coerceIn(0f, 1f)
        TransitionEqMode.END_BASS_SWAP -> ((t - 0.62f) / 0.25f).coerceIn(0f, 1f)
        TransitionEqMode.THREE_BAND_FADE -> t
        TransitionEqMode.QUICK_BASS_CUT -> if (t >= 0.45f) 1f else 0f
        TransitionEqMode.LONG_BASS_CUT -> ((t - 0.10f) / 0.50f).coerceIn(0f, 1f)
        TransitionEqMode.BASS_FADE_OUT -> (t * 1.15f).coerceIn(0f, 1f)
        TransitionEqMode.LOW_CUT -> t
    }

    private fun computeDeckBEqBassCut(eqMode: TransitionEqMode, t: Float): Float = when (eqMode) {
        TransitionEqMode.NONE -> 0f
        TransitionEqMode.INITIAL_BASS_SWAP -> (1f - t / 0.25f).coerceIn(0f, 1f)
        TransitionEqMode.CENTER_BASS_SWAP -> (1f - (t - 0.35f) / 0.25f).coerceIn(0f, 1f)
        TransitionEqMode.END_BASS_SWAP -> (1f - (t - 0.62f) / 0.25f).coerceIn(0f, 1f)
        TransitionEqMode.THREE_BAND_FADE -> (1f - t).coerceIn(0f, 1f)
        TransitionEqMode.QUICK_BASS_CUT -> if (t < 0.45f) 1f else 0f
        TransitionEqMode.LONG_BASS_CUT -> (1f - (t - 0.20f) / 0.55f).coerceIn(0f, 1f)
        TransitionEqMode.BASS_FADE_OUT -> (1f - t * 1.1f).coerceIn(0f, 1f)
        TransitionEqMode.LOW_CUT -> (1f - t).coerceIn(0f, 1f)
    }

    private fun resetEqualizer(equalizer: Equalizer?) {
        if (equalizer == null) return
        runCatching {
            val bands = equalizer.numberOfBands.toInt()
            for (b in 0 until bands) {
                equalizer.setBandLevel(b.toShort(), 0.toShort())
            }
        }
    }

    companion object {
        fun computeVolumeGains(
            mode: TransitionVolumeMode,
            bars: Int,
            mixProgress: Float,
            inMixZone: Boolean = true,
            afterMixZone: Boolean = false,
        ): Pair<Float, Float> {
            if (afterMixZone) return 0f to 1f
            if (!inMixZone) return 1f to 0f

            val t = mixProgress.coerceIn(0f, 1f)
            return when (mode) {
                TransitionVolumeMode.FADE_IN_OUT -> {
                    val angle = t * (PI / 2.0)
                    cos(angle).toFloat().coerceIn(0f, 1f) to sin(angle).toFloat().coerceIn(0f, 1f)
                }
                TransitionVolumeMode.CROSSFADE -> {
                    (1f - t) to t
                }
                TransitionVolumeMode.CENTER_CUT -> {
                    when {
                        t < 0.46f -> 1f to (t / 0.46f * 0.55f)
                        t < 0.54f -> 0.28f to 0.92f
                        else -> 0f to 1f
                    }
                }
                TransitionVolumeMode.CUT_FADE_IN_1BAR -> {
                    val fadeInSpan = (1f / bars.coerceAtLeast(2).toFloat()).coerceIn(0.15f, 0.55f)
                    val gA = if (t < 0.72f) 1f else (1f - (t - 0.72f) / 0.28f).coerceIn(0f, 1f)
                    val gB = (t / fadeInSpan).coerceIn(0f, 1f)
                    gA to gB
                }
                TransitionVolumeMode.CUT -> {
                    when {
                        t < 0.48f -> 1f to 0.08f
                        t < 0.52f -> 0.35f to 0.85f
                        else -> 0f to 1f
                    }
                }
            }
        }
    }
}
