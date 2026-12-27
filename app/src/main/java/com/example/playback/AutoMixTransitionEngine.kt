package com.example.playback

import android.content.Context
import android.media.audiofx.Equalizer
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.model.AudioTrack
import com.example.model.TrackAnalysis
import com.example.model.TransitionConfig
import com.example.model.TransitionEffectMode
import com.example.model.TransitionEqMode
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
import kotlin.math.cos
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
 * Dual-deck Media3 ExoPlayer engine that executes real-time AutoMix transitions
 * with configurable BPM-synced bar duration, volume curves, EQ bass swap, and sweep effects.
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
    private var eqSessionA: Int = C.AUDIO_SESSION_ID_UNSET
    private var eqSessionB: Int = C.AUDIO_SESSION_ID_UNSET

    private var previewJob: Job? = null
    private var activeConfig: TransitionConfig? = null

    private val _previewState = MutableStateFlow(TransitionPreviewState())
    val previewState: StateFlow<TransitionPreviewState> = _previewState.asStateFlow()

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
                    eqA = Equalizer(0, sessionId).apply { enabled = true }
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

    fun previewTransition(
        trackA: AudioTrack,
        trackB: AudioTrack,
        config: TransitionConfig,
        analysisA: TrackAnalysis? = null,
        analysisB: TrackAnalysis? = null,
        initialFraction: Float = 0.14f,
    ) {
        stopPreview(resetPlayhead = false)
        onBeforePreviewStart?.invoke()
        activeConfig = config

        val bpmA = analysisA?.bpm ?: 120f
        val bpmB = analysisB?.bpm ?: 120f
        val durationMs = calculateTransitionDurationMs(bpmA, bpmB, config.bars)
        val preRollMs = 2_000L
        val postRollMs = 2_200L
        val totalWindowMs = preRollMs + durationMs + postRollMs

        val cueOutBase = analysisA?.cueOutMs?.takeIf { it > durationMs }
            ?: (trackA.durationMs - 2_000L).coerceAtLeast(durationMs)
        val maxMixStartA = (trackA.durationMs - durationMs).coerceAtLeast(0L)
        val mixStartA = (cueOutBase - durationMs + config.offsetMs).coerceIn(0L, maxMixStartA)
        val startPosA = (mixStartA - preRollMs).coerceAtLeast(0L)
        val cueInB = (analysisB?.cueInMs ?: 0L).coerceIn(0L, (trackB.durationMs - 5_000L).coerceAtLeast(0L))

        val (playerA, playerB) = ensureDecks()

        runCatching {
            playerA.stop()
            playerB.stop()
            playerA.setMediaItem(MediaItem.fromUri(Uri.parse(trackA.contentUri)))
            playerB.setMediaItem(MediaItem.fromUri(Uri.parse(trackB.contentUri)))
            playerA.volume = 1f
            playerB.volume = 0f
            playerA.prepare()
            playerB.prepare()
        }.onFailure { error ->
            _previewState.update {
                it.copy(
                    isPlaying = false,
                    errorMessage = error.localizedMessage ?: "Preview error",
                )
            }
            return
        }

        val clampedStart = initialFraction.coerceIn(0f, 0.92f)
        val startElapsedMs = (clampedStart * totalWindowMs).toLong()
        val initialDeckAPos = (startPosA + startElapsedMs).coerceIn(0L, trackA.durationMs.coerceAtLeast(1L))
        var deckBStarted = false

        playerA.seekTo(initialDeckAPos)
        playerA.playWhenReady = true

        if (startElapsedMs >= preRollMs) {
            val bOffset = (startElapsedMs - preRollMs).coerceAtLeast(0L)
            playerB.seekTo((cueInB + bOffset).coerceIn(0L, trackB.durationMs.coerceAtLeast(1L)))
            playerB.playWhenReady = true
            deckBStarted = true
        } else {
            playerB.seekTo(cueInB)
            playerB.playWhenReady = false
        }

        _previewState.value = TransitionPreviewState(
            isPlaying = true,
            playheadFraction = clampedStart,
            mixProgress = ((startElapsedMs - preRollMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
            transitionDurationMs = durationMs,
            deckAPositionMs = initialDeckAPos,
            deckBPositionMs = if (deckBStarted) playerB.currentPosition else cueInB,
        )

        previewJob = scope.launch {
            val startedWallMs = System.currentTimeMillis() - startElapsedMs
            while (true) {
                val cfg = activeConfig ?: config
                val elapsedMs = System.currentTimeMillis() - startedWallMs
                if (elapsedMs >= totalWindowMs) {
                    stopPreview(resetPlayhead = true)
                    break
                }

                if (!deckBStarted && elapsedMs >= preRollMs) {
                    playerB.seekTo(cueInB)
                    playerB.playWhenReady = true
                    deckBStarted = true
                }

                val mixProgress = ((elapsedMs - preRollMs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                val (volA, volB) = computeVolumeGains(
                    mode = cfg.volumeMode,
                    mixProgress = mixProgress,
                    inMixZone = elapsedMs in preRollMs..(preRollMs + durationMs),
                    afterMixZone = elapsedMs > preRollMs + durationMs,
                )

                val effectMultiplierA = computeEffectVolumeFactor(cfg.effectMode, mixProgress)
                playerA.volume = (volA * effectMultiplierA).coerceIn(0f, 1f)
                playerB.volume = volB.coerceIn(0f, 1f)

                applyEqAndFilter(
                    playerA = playerA,
                    playerB = playerB,
                    eqMode = cfg.eqMode,
                    effectMode = cfg.effectMode,
                    mixProgress = mixProgress,
                    inMixZone = elapsedMs in preRollMs..(preRollMs + durationMs),
                )

                val fraction = (elapsedMs.toFloat() / totalWindowMs.toFloat()).coerceIn(0f, 1f)
                _previewState.update {
                    it.copy(
                        isPlaying = true,
                        playheadFraction = fraction,
                        mixProgress = mixProgress,
                        transitionDurationMs = durationMs,
                        deckAPositionMs = playerA.currentPosition.coerceAtLeast(0L),
                        deckBPositionMs = if (deckBStarted) playerB.currentPosition.coerceAtLeast(0L) else cueInB,
                        volumeA = playerA.volume,
                        volumeB = playerB.volume,
                    )
                }

                if (elapsedMs > preRollMs + durationMs &&
                    playerB.playbackState == Player.STATE_ENDED
                ) {
                    stopPreview(resetPlayhead = true)
                    break
                }

                delay(50L)
            }
        }
    }

    fun scrubPlayhead(fraction: Float) {
        _previewState.update {
            it.copy(playheadFraction = fraction.coerceIn(0f, 1f))
        }
    }

    fun stopPreview(resetPlayhead: Boolean = false) {
        previewJob?.cancel()
        previewJob = null
        runCatching {
            deckA?.playWhenReady = false
            deckA?.pause()
            deckA?.volume = 1f
            deckB?.playWhenReady = false
            deckB?.pause()
            deckB?.volume = 0f
            resetEqualizer(eqA)
            resetEqualizer(eqB)
        }
        _previewState.update { current ->
            current.copy(
                isPlaying = false,
                playheadFraction = if (resetPlayhead) 0.14f else current.playheadFraction,
                mixProgress = if (resetPlayhead) 0f else current.mixProgress,
                errorMessage = null,
            )
        }
    }

    fun release() {
        stopPreview(resetPlayhead = true)
        runCatching { eqA?.release() }
        runCatching { eqB?.release() }
        eqA = null
        eqB = null
        runCatching { deckA?.release() }
        runCatching { deckB?.release() }
        deckA = null
        deckB = null
        scope.cancel()
    }

    private fun computeVolumeGains(
        mode: TransitionVolumeMode,
        mixProgress: Float,
        inMixZone: Boolean,
        afterMixZone: Boolean,
    ): Pair<Float, Float> {
        if (afterMixZone) return 0f to 1f
        if (!inMixZone) return 1f to 0f

        val t = mixProgress.coerceIn(0f, 1f)
        return when (mode) {
            TransitionVolumeMode.FADE_IN_OUT -> {
                // Smooth equal-power cosine/sine curve
                val angle = t * (PI / 2.0)
                cos(angle).toFloat().coerceIn(0f, 1f) to sin(angle).toFloat().coerceIn(0f, 1f)
            }
            TransitionVolumeMode.CROSSFADE -> {
                (1f - t) to t
            }
            TransitionVolumeMode.CUT -> {
                if (t < 0.48f) {
                    1f to (t / 0.48f * 0.25f)
                } else if (t < 0.52f) {
                    0.35f to 0.85f
                } else {
                    0f to 1f
                }
            }
        }
    }

    private fun computeEffectVolumeFactor(effectMode: TransitionEffectMode, mixProgress: Float): Float {
        return when (effectMode) {
            TransitionEffectMode.ECHO_OUT -> {
                if (mixProgress < 0.5f) {
                    1f
                } else {
                    val pulse = 0.65f + 0.35f * sin((mixProgress - 0.5f) * PI * 6.0).toFloat()
                    pulse * (1f - (mixProgress - 0.5f) * 1.1f).coerceIn(0.15f, 1f)
                }
            }
            else -> 1f
        }
    }

    private fun applyEqAndFilter(
        playerA: ExoPlayer,
        playerB: ExoPlayer,
        eqMode: TransitionEqMode,
        effectMode: TransitionEffectMode,
        mixProgress: Float,
        inMixZone: Boolean,
    ) {
        val localEqA = attachEqualizerIfNeeded(playerA, isDeckA = true)
        val localEqB = attachEqualizerIfNeeded(playerB, isDeckA = false)
        if (!inMixZone) {
            resetEqualizer(localEqA)
            resetEqualizer(localEqB)
            return
        }

        val t = mixProgress.coerceIn(0f, 1f)
        runCatching {
            if (localEqA != null) {
                val range = localEqA.bandLevelRange
                val minLevel = range[0].toFloat()
                val bandCount = localEqA.numberOfBands.toInt()
                for (band in 0 until bandCount) {
                    val targetLevel = when {
                        band <= 1 && eqMode == TransitionEqMode.END_BASS_SWAP -> {
                            val swap = ((t - 0.35f) / 0.35f).coerceIn(0f, 1f)
                            (minLevel * swap).toInt().toShort()
                        }
                        band <= 1 && eqMode == TransitionEqMode.LOW_CUT -> {
                            (minLevel * t).toInt().toShort()
                        }
                        band >= bandCount - 2 && effectMode == TransitionEffectMode.LOWPASS_SWEEP -> {
                            (minLevel * t * 0.9f).toInt().toShort()
                        }
                        else -> 0.toShort()
                    }
                    localEqA.setBandLevel(band.toShort(), targetLevel)
                }
            }
        }

        runCatching {
            if (localEqB != null) {
                val range = localEqB.bandLevelRange
                val minLevel = range[0].toFloat()
                val bandCount = localEqB.numberOfBands.toInt()
                for (band in 0 until bandCount) {
                    val targetLevel = when {
                        band <= 1 && eqMode == TransitionEqMode.END_BASS_SWAP -> {
                            val swapIn = (1f - ((t - 0.35f) / 0.35f)).coerceIn(0f, 1f)
                            (minLevel * swapIn).toInt().toShort()
                        }
                        band <= 1 && eqMode == TransitionEqMode.LOW_CUT -> {
                            (minLevel * (1f - t)).toInt().toShort()
                        }
                        else -> 0.toShort()
                    }
                    localEqB.setBandLevel(band.toShort(), targetLevel)
                }
            }
        }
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
}
