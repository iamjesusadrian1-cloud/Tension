package com.example.model

import com.example.data.local.TrackAnalysisEntity
import com.example.data.local.TransitionConfigEntity
import org.json.JSONArray
import kotlin.math.roundToLong

enum class TransitionVolumeMode(val label: String) {
    CENTER_CUT("Corte central"),
    CROSSFADE("Crossfade"),
    FADE_IN_OUT("Fade in / salida rápida"),
    CUT_FADE_IN_1BAR("Corte + fade in 1 compás"),
    CUT("Corte"),
    ;

    companion object {
        fun fromStored(value: String?): TransitionVolumeMode =
            entries.firstOrNull { it.name == value } ?: FADE_IN_OUT
    }
}

enum class TransitionEqMode(val label: String) {
    NONE("Ninguno"),
    INITIAL_BASS_SWAP("Cambio graves inicial"),
    CENTER_BASS_SWAP("Cambio graves central"),
    END_BASS_SWAP("Cambio graves final"),
    THREE_BAND_FADE("Desvanec. 3 bandas"),
    QUICK_BASS_CUT("Corte bajo rápido"),
    LONG_BASS_CUT("Corte bajo largo"),
    BASS_FADE_OUT("Fade out del bajo"),
    LOW_CUT("Corte de bajo"),
    ;

    companion object {
        fun fromStored(value: String?): TransitionEqMode =
            entries.firstOrNull { it.name == value } ?: END_BASS_SWAP
    }
}

enum class TransitionFilterMode(val label: String) {
    NONE("Ninguno"),
    LOWPASS_OUT("Paso bajo salida"),
    LOWPASS_IN("Paso bajo ingreso"),
    LOWPASS_BOTH("Paso bajo ambos"),
    HIGHPASS_OUT("Paso alto salida"),
    HIGHPASS_IN("Paso alto ingreso"),
    ;

    companion object {
        fun fromStored(value: String?): TransitionFilterMode =
            entries.firstOrNull { it.name == value } ?: NONE
    }
}

enum class TransitionEffectMode(val label: String) {
    NONE("Ninguno"),
    REVERB_CENTER("Reverb central"),
    REVERB_CUT_END("Corte con reverb"),
    REVERB_FADE_END("Salida con reverb"),
    ECHO_CUT_HALF("Corte eco ½ beat"),
    ECHO_OUT_HALF("Salida eco ½ beat"),
    ECHO_CUT_THREE_QUARTER("Corte eco ¾ beat"),
    ECHO_OUT_THREE_QUARTER("Salida eco ¾ beat"),
    ECHO_OUT_ONE("Salida eco 1 beat"),
    LOWPASS_SWEEP("Barrido paso bajo"),
    ECHO_OUT("Eco de salida"),
    ;

    companion object {
        fun fromStored(value: String?): TransitionEffectMode =
            entries.firstOrNull { it.name == value } ?: NONE
    }
}

val TRANSITION_LOOP_OPTIONS: List<Int> = listOf(0, 1, 2, 4, 8, 16)
val TRANSITION_BAR_OPTIONS: List<Int> = listOf(2, 4, 8, 16)

fun formatLoopBeatsLabel(loopBeats: Int): String =
    if (loopBeats <= 0) "Sin bucle" else "Bucle $loopBeats beat${if (loopBeats == 1) "" else "s"}"

enum class TransitionPreset(val label: String) {
    CUSTOM("Personalizada"),
    AUTO("Auto"),
    SIMPLE_FADE("Simple Fade"),
    FADE_AND_SWAP("Fade & Swap"),
    WAVE("Wave"),
    MELT("Melt"),
    CRESCENDO("Crescendo"),
    FUSION("Fusión"),
    DEEP_WAVE("Onda grave"),
    GRADUAL_FADE("Fundido gradual"),
    CUT("Corte"),
    DISSOLVE("Disolución"),
    IMPULSE("Impulso"),
    WARM_ECHO("Eco cálido"),
    NO_TRANSITION("Sin transición"),
    ;

    companion object {
        fun fromStored(value: String?): TransitionPreset =
            entries.firstOrNull { it.name == value } ?: AUTO
    }
}

data class TransitionConfig(
    val trackAId: String,
    val trackBId: String,
    val bars: Int = 4,
    val offsetMs: Long = 0L,
    /** Explicit start timestamp in Track A (-1L = automatic phrase/cue-out anchor). */
    val mixOutStartMs: Long = -1L,
    /** Explicit start timestamp in Track B (-1L = automatic phrase/cue-in anchor). */
    val mixInStartMs: Long = -1L,
    val volumeMode: TransitionVolumeMode = TransitionVolumeMode.FADE_IN_OUT,
    val eqMode: TransitionEqMode = TransitionEqMode.END_BASS_SWAP,
    val filterMode: TransitionFilterMode = TransitionFilterMode.NONE,
    val effectMode: TransitionEffectMode = TransitionEffectMode.NONE,
    val loopBeats: Int = 0,
    val preset: TransitionPreset = TransitionPreset.AUTO,
) {
    fun applyPreset(targetPreset: TransitionPreset): TransitionConfig = when (targetPreset) {
        TransitionPreset.AUTO -> copy(
            bars = 4,
            offsetMs = 0L,
            volumeMode = TransitionVolumeMode.FADE_IN_OUT,
            eqMode = TransitionEqMode.END_BASS_SWAP,
            filterMode = TransitionFilterMode.NONE,
            effectMode = TransitionEffectMode.NONE,
            loopBeats = 0,
            preset = TransitionPreset.AUTO,
        )
        TransitionPreset.SIMPLE_FADE -> copy(
            bars = 4,
            volumeMode = TransitionVolumeMode.CROSSFADE,
            eqMode = TransitionEqMode.NONE,
            filterMode = TransitionFilterMode.NONE,
            effectMode = TransitionEffectMode.NONE,
            loopBeats = 0,
            preset = TransitionPreset.SIMPLE_FADE,
        )
        TransitionPreset.FADE_AND_SWAP -> copy(
            bars = 8,
            volumeMode = TransitionVolumeMode.FADE_IN_OUT,
            eqMode = TransitionEqMode.CENTER_BASS_SWAP,
            filterMode = TransitionFilterMode.LOWPASS_IN,
            effectMode = TransitionEffectMode.NONE,
            loopBeats = 0,
            preset = TransitionPreset.FADE_AND_SWAP,
        )
        TransitionPreset.WAVE -> copy(
            bars = 4,
            volumeMode = TransitionVolumeMode.CENTER_CUT,
            eqMode = TransitionEqMode.THREE_BAND_FADE,
            filterMode = TransitionFilterMode.LOWPASS_BOTH,
            effectMode = TransitionEffectMode.ECHO_OUT_HALF,
            loopBeats = 0,
            preset = TransitionPreset.WAVE,
        )
        TransitionPreset.MELT -> copy(
            bars = 8,
            volumeMode = TransitionVolumeMode.FADE_IN_OUT,
            eqMode = TransitionEqMode.THREE_BAND_FADE,
            filterMode = TransitionFilterMode.LOWPASS_OUT,
            effectMode = TransitionEffectMode.REVERB_FADE_END,
            loopBeats = 4,
            preset = TransitionPreset.MELT,
        )
        TransitionPreset.CRESCENDO -> copy(
            bars = 8,
            volumeMode = TransitionVolumeMode.CUT_FADE_IN_1BAR,
            eqMode = TransitionEqMode.INITIAL_BASS_SWAP,
            filterMode = TransitionFilterMode.HIGHPASS_OUT,
            effectMode = TransitionEffectMode.REVERB_CENTER,
            loopBeats = 0,
            preset = TransitionPreset.CRESCENDO,
        )
        TransitionPreset.FUSION -> copy(
            bars = 8,
            volumeMode = TransitionVolumeMode.CROSSFADE,
            eqMode = TransitionEqMode.CENTER_BASS_SWAP,
            filterMode = TransitionFilterMode.LOWPASS_BOTH,
            effectMode = TransitionEffectMode.NONE,
            loopBeats = 0,
            preset = TransitionPreset.FUSION,
        )
        TransitionPreset.DEEP_WAVE -> copy(
            bars = 4,
            volumeMode = TransitionVolumeMode.FADE_IN_OUT,
            eqMode = TransitionEqMode.BASS_FADE_OUT,
            filterMode = TransitionFilterMode.LOWPASS_OUT,
            effectMode = TransitionEffectMode.REVERB_CENTER,
            loopBeats = 2,
            preset = TransitionPreset.DEEP_WAVE,
        )
        TransitionPreset.GRADUAL_FADE -> copy(
            bars = 16,
            volumeMode = TransitionVolumeMode.CROSSFADE,
            eqMode = TransitionEqMode.THREE_BAND_FADE,
            filterMode = TransitionFilterMode.NONE,
            effectMode = TransitionEffectMode.NONE,
            loopBeats = 0,
            preset = TransitionPreset.GRADUAL_FADE,
        )
        TransitionPreset.CUT -> copy(
            bars = 2,
            volumeMode = TransitionVolumeMode.CUT,
            eqMode = TransitionEqMode.QUICK_BASS_CUT,
            filterMode = TransitionFilterMode.NONE,
            effectMode = TransitionEffectMode.NONE,
            loopBeats = 0,
            preset = TransitionPreset.CUT,
        )
        TransitionPreset.DISSOLVE -> copy(
            bars = 8,
            volumeMode = TransitionVolumeMode.CROSSFADE,
            eqMode = TransitionEqMode.LONG_BASS_CUT,
            filterMode = TransitionFilterMode.HIGHPASS_OUT,
            effectMode = TransitionEffectMode.REVERB_FADE_END,
            loopBeats = 0,
            preset = TransitionPreset.DISSOLVE,
        )
        TransitionPreset.IMPULSE -> copy(
            bars = 2,
            volumeMode = TransitionVolumeMode.CUT_FADE_IN_1BAR,
            eqMode = TransitionEqMode.QUICK_BASS_CUT,
            filterMode = TransitionFilterMode.HIGHPASS_IN,
            effectMode = TransitionEffectMode.ECHO_CUT_HALF,
            loopBeats = 1,
            preset = TransitionPreset.IMPULSE,
        )
        TransitionPreset.WARM_ECHO -> copy(
            bars = 4,
            volumeMode = TransitionVolumeMode.FADE_IN_OUT,
            eqMode = TransitionEqMode.BASS_FADE_OUT,
            filterMode = TransitionFilterMode.LOWPASS_OUT,
            effectMode = TransitionEffectMode.ECHO_OUT_THREE_QUARTER,
            loopBeats = 0,
            preset = TransitionPreset.WARM_ECHO,
        )
        TransitionPreset.NO_TRANSITION -> copy(
            bars = 2,
            volumeMode = TransitionVolumeMode.CUT,
            eqMode = TransitionEqMode.NONE,
            filterMode = TransitionFilterMode.NONE,
            effectMode = TransitionEffectMode.NONE,
            loopBeats = 0,
            preset = TransitionPreset.NO_TRANSITION,
        )
        TransitionPreset.CUSTOM -> copy(preset = TransitionPreset.CUSTOM)
    }

    fun toEntity(): TransitionConfigEntity = TransitionConfigEntity(
        trackAId = trackAId,
        trackBId = trackBId,
        bars = bars,
        offsetMs = offsetMs,
        mixOutStartMs = mixOutStartMs,
        mixInStartMs = mixInStartMs,
        volumeMode = volumeMode.name,
        eqMode = eqMode.name,
        filterMode = filterMode.name,
        effectMode = effectMode.name,
        loopBeats = loopBeats,
        preset = preset.name,
        updatedAtMs = System.currentTimeMillis(),
    )

    companion object {
        fun fromEntity(entity: TransitionConfigEntity): TransitionConfig = TransitionConfig(
            trackAId = entity.trackAId,
            trackBId = entity.trackBId,
            bars = entity.bars.takeIf { it in TRANSITION_BAR_OPTIONS } ?: 4,
            offsetMs = entity.offsetMs,
            mixOutStartMs = entity.mixOutStartMs,
            mixInStartMs = entity.mixInStartMs,
            volumeMode = TransitionVolumeMode.fromStored(entity.volumeMode),
            eqMode = TransitionEqMode.fromStored(entity.eqMode),
            filterMode = TransitionFilterMode.fromStored(entity.filterMode),
            effectMode = TransitionEffectMode.fromStored(entity.effectMode),
            loopBeats = entity.loopBeats.takeIf { it in TRANSITION_LOOP_OPTIONS } ?: 0,
            preset = TransitionPreset.fromStored(entity.preset),
        )

        fun defaultFor(trackAId: String, trackBId: String): TransitionConfig = TransitionConfig(
            trackAId = trackAId,
            trackBId = trackBId,
            bars = 4,
            offsetMs = 0L,
            mixOutStartMs = -1L,
            mixInStartMs = -1L,
            volumeMode = TransitionVolumeMode.FADE_IN_OUT,
            eqMode = TransitionEqMode.END_BASS_SWAP,
            filterMode = TransitionFilterMode.NONE,
            effectMode = TransitionEffectMode.NONE,
            loopBeats = 0,
            preset = TransitionPreset.AUTO,
        )
    }
}

data class TrackAnalysis(
    val trackId: String,
    val bpm: Float = 120f,
    val camelotKey: String = "8A",
    val keyConfidence: Float = 0.5f,
    val waveformPeaks: List<Float> = emptyList(),
    val bassPeaks: List<Float> = emptyList(),
    val midPeaks: List<Float> = emptyList(),
    val highPeaks: List<Float> = emptyList(),
    val vocalPeaks: List<Float> = emptyList(),
    val phraseOffsetsMs: List<Long> = emptyList(),
    val cueInMs: Long = 0L,
    val cueOutMs: Long = 0L,
) {
    val hasRichSpectralData: Boolean
        get() = bassPeaks.size >= 32 && midPeaks.size >= 32 && highPeaks.size >= 32 && vocalPeaks.size >= 32

    fun toEntity(): TrackAnalysisEntity = TrackAnalysisEntity(
        trackId = trackId,
        bpm = bpm,
        camelotKey = camelotKey,
        keyConfidence = keyConfidence,
        waveformPeaksJson = encodePeaksJson(waveformPeaks),
        bassPeaksJson = encodePeaksJson(bassPeaks),
        midPeaksJson = encodePeaksJson(midPeaks),
        highPeaksJson = encodePeaksJson(highPeaks),
        vocalPeaksJson = encodePeaksJson(vocalPeaks),
        phraseOffsetsMsJson = encodeLongsJson(phraseOffsetsMs),
        cueInMs = cueInMs,
        cueOutMs = cueOutMs,
        analyzedAtMs = System.currentTimeMillis(),
    )

    companion object {
        fun fromEntity(entity: TrackAnalysisEntity): TrackAnalysis = TrackAnalysis(
            trackId = entity.trackId,
            bpm = entity.bpm.coerceIn(60f, 200f),
            camelotKey = entity.camelotKey.ifBlank { "8A" },
            keyConfidence = entity.keyConfidence.coerceIn(0f, 1f),
            waveformPeaks = decodePeaksJson(entity.waveformPeaksJson),
            bassPeaks = decodePeaksJson(entity.bassPeaksJson),
            midPeaks = decodePeaksJson(entity.midPeaksJson),
            highPeaks = decodePeaksJson(entity.highPeaksJson),
            vocalPeaks = decodePeaksJson(entity.vocalPeaksJson),
            phraseOffsetsMs = decodeLongsJson(entity.phraseOffsetsMsJson),
            cueInMs = entity.cueInMs.coerceAtLeast(0L),
            cueOutMs = entity.cueOutMs.coerceAtLeast(0L),
        )

        fun encodePeaksJson(peaks: List<Float>): String {
            val array = JSONArray()
            peaks.forEach { value ->
                val clamped = (value.coerceIn(0f, 1f) * 1000f).roundToLong() / 1000.0
                array.put(clamped)
            }
            return array.toString()
        }

        fun decodePeaksJson(json: String): List<Float> {
            return runCatching {
                val array = JSONArray(json)
                List(array.length()) { index ->
                    array.optDouble(index, 0.2).toFloat().coerceIn(0f, 1f)
                }
            }.getOrDefault(emptyList())
        }

        fun encodeLongsJson(values: List<Long>): String {
            val array = JSONArray()
            values.forEach { array.put(it) }
            return array.toString()
        }

        fun decodeLongsJson(json: String): List<Long> {
            return runCatching {
                val array = JSONArray(json)
                List(array.length()) { index ->
                    array.optLong(index, 0L).coerceAtLeast(0L)
                }
            }.getOrDefault(emptyList())
        }
    }
}

data class SmartMixRecommendation(
    val config: TransitionConfig,
    val confidenceScore: Int,
    val reasonLabel: String,
    val bpmDelta: Int,
    val harmonicLabel: String,
    val isTempoMatched: Boolean,
    val isHarmonicMatched: Boolean,
    val avoidedVocalClash: Boolean,
    val outroEnergy: Float,
    val introEnergy: Float,
    val isOnlineAi: Boolean = false,
    val tempoSyncLabel: String = "",
    val strategyLabel: String = "",
)

sealed interface OnlineAutoMixUiState {
    data object Idle : OnlineAutoMixUiState
    data object Loading : OnlineAutoMixUiState
    data class Success(val recommendation: SmartMixRecommendation) : OnlineAutoMixUiState
    data class Error(val message: String) : OnlineAutoMixUiState
}

data class EditTransitionSession(
    val trackA: AudioTrack,
    val trackB: AudioTrack,
    val analysisA: TrackAnalysis? = null,
    val analysisB: TrackAnalysis? = null,
    val config: TransitionConfig = TransitionConfig.defaultFor(trackA.contentUri, trackB.contentUri),
    val smartRecommendation: SmartMixRecommendation? = null,
    val onlineAiState: OnlineAutoMixUiState = OnlineAutoMixUiState.Idle,
    val isLoading: Boolean = true,
)

data class LiveTransitionUiState(
    val isActive: Boolean = false,
    val trackA: AudioTrack? = null,
    val trackB: AudioTrack? = null,
    val progress: Float = 0f,
    val presetLabel: String = "",
)

/**
 * Converts musical bars (4/4 time) to milliseconds based on outgoing/incoming BPM.
 */
fun calculateTransitionDurationMs(
    bpmA: Float,
    bpmB: Float = bpmA,
    bars: Int = 4,
): Long {
    val safeBars = bars.coerceIn(1, 32)
    val safeBpmA = bpmA.takeIf { it > 40f } ?: 120f
    val safeBpmB = bpmB.takeIf { it > 40f } ?: safeBpmA
    val avgBpm = ((safeBpmA + safeBpmB) / 2f).coerceIn(65f, 190f)
    val beats = safeBars * 4f
    val rawMs = (beats * 60_000f / avgBpm).roundToLong()
    return rawMs.coerceIn(2_000L, 45_000L)
}

fun formatTransitionTime(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%d:%02d".format(min, sec)
}
