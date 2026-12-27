package com.example.model

import com.example.data.local.TrackAnalysisEntity
import com.example.data.local.TransitionConfigEntity
import org.json.JSONArray
import kotlin.math.roundToLong

enum class TransitionVolumeMode(val label: String) {
    FADE_IN_OUT("Fade in/fade-out"),
    CROSSFADE("Crossfade"),
    CUT("Cut"),
    ;

    companion object {
        fun fromStored(value: String?): TransitionVolumeMode =
            entries.firstOrNull { it.name == value } ?: FADE_IN_OUT
    }
}

enum class TransitionEqMode(val label: String) {
    NONE("None"),
    END_BASS_SWAP("End bass swap"),
    LOW_CUT("Low cut"),
    ;

    companion object {
        fun fromStored(value: String?): TransitionEqMode =
            entries.firstOrNull { it.name == value } ?: END_BASS_SWAP
    }
}

enum class TransitionEffectMode(val label: String) {
    NONE("None"),
    LOWPASS_SWEEP("Lowpass sweep"),
    ECHO_OUT("Echo out"),
    ;

    companion object {
        fun fromStored(value: String?): TransitionEffectMode =
            entries.firstOrNull { it.name == value } ?: NONE
    }
}

enum class TransitionPreset(val label: String) {
    CUSTOM("Custom"),
    AUTO("Auto"),
    SIMPLE_FADE("Simple fade"),
    FADE_AND_CUT("Fade and cut"),
    ;

    companion object {
        fun fromStored(value: String?): TransitionPreset =
            entries.firstOrNull { it.name == value } ?: AUTO
    }
}

val TRANSITION_BAR_OPTIONS: List<Int> = listOf(2, 4, 8, 16)

data class TransitionConfig(
    val trackAId: String,
    val trackBId: String,
    val bars: Int = 4,
    val offsetMs: Long = 0L,
    val volumeMode: TransitionVolumeMode = TransitionVolumeMode.FADE_IN_OUT,
    val eqMode: TransitionEqMode = TransitionEqMode.END_BASS_SWAP,
    val effectMode: TransitionEffectMode = TransitionEffectMode.NONE,
    val preset: TransitionPreset = TransitionPreset.AUTO,
) {
    fun applyPreset(targetPreset: TransitionPreset): TransitionConfig = when (targetPreset) {
        TransitionPreset.AUTO -> copy(
            bars = 4,
            offsetMs = 0L,
            volumeMode = TransitionVolumeMode.FADE_IN_OUT,
            eqMode = TransitionEqMode.END_BASS_SWAP,
            effectMode = TransitionEffectMode.NONE,
            preset = TransitionPreset.AUTO,
        )
        TransitionPreset.SIMPLE_FADE -> copy(
            bars = 4,
            offsetMs = 0L,
            volumeMode = TransitionVolumeMode.CROSSFADE,
            eqMode = TransitionEqMode.NONE,
            effectMode = TransitionEffectMode.NONE,
            preset = TransitionPreset.SIMPLE_FADE,
        )
        TransitionPreset.FADE_AND_CUT -> copy(
            bars = 2,
            offsetMs = 0L,
            volumeMode = TransitionVolumeMode.CUT,
            eqMode = TransitionEqMode.LOW_CUT,
            effectMode = TransitionEffectMode.LOWPASS_SWEEP,
            preset = TransitionPreset.FADE_AND_CUT,
        )
        TransitionPreset.CUSTOM -> copy(preset = TransitionPreset.CUSTOM)
    }

    fun toEntity(): TransitionConfigEntity = TransitionConfigEntity(
        trackAId = trackAId,
        trackBId = trackBId,
        bars = bars,
        offsetMs = offsetMs,
        volumeMode = volumeMode.name,
        eqMode = eqMode.name,
        effectMode = effectMode.name,
        preset = preset.name,
        updatedAtMs = System.currentTimeMillis(),
    )

    companion object {
        fun fromEntity(entity: TransitionConfigEntity): TransitionConfig = TransitionConfig(
            trackAId = entity.trackAId,
            trackBId = entity.trackBId,
            bars = entity.bars.takeIf { it in TRANSITION_BAR_OPTIONS } ?: 4,
            offsetMs = entity.offsetMs,
            volumeMode = TransitionVolumeMode.fromStored(entity.volumeMode),
            eqMode = TransitionEqMode.fromStored(entity.eqMode),
            effectMode = TransitionEffectMode.fromStored(entity.effectMode),
            preset = TransitionPreset.fromStored(entity.preset),
        )

        fun defaultFor(trackAId: String, trackBId: String): TransitionConfig = TransitionConfig(
            trackAId = trackAId,
            trackBId = trackBId,
            bars = 4,
            offsetMs = 0L,
            volumeMode = TransitionVolumeMode.FADE_IN_OUT,
            eqMode = TransitionEqMode.END_BASS_SWAP,
            effectMode = TransitionEffectMode.NONE,
            preset = TransitionPreset.AUTO,
        )
    }
}

data class TrackAnalysis(
    val trackId: String,
    val bpm: Float = 120f,
    val waveformPeaks: List<Float> = emptyList(),
    val cueInMs: Long = 0L,
    val cueOutMs: Long = 0L,
) {
    fun toEntity(): TrackAnalysisEntity = TrackAnalysisEntity(
        trackId = trackId,
        bpm = bpm,
        waveformPeaksJson = encodePeaksJson(waveformPeaks),
        cueInMs = cueInMs,
        cueOutMs = cueOutMs,
        analyzedAtMs = System.currentTimeMillis(),
    )

    companion object {
        fun fromEntity(entity: TrackAnalysisEntity): TrackAnalysis = TrackAnalysis(
            trackId = entity.trackId,
            bpm = entity.bpm.coerceIn(60f, 200f),
            waveformPeaks = decodePeaksJson(entity.waveformPeaksJson),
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
    }
}

data class SmartMixRecommendation(
    val config: TransitionConfig,
    val confidenceScore: Int,
    val reasonLabel: String,
    val bpmDelta: Int,
    val isTempoMatched: Boolean,
    val outroEnergy: Float,
    val introEnergy: Float,
)

data class EditTransitionSession(
    val trackA: AudioTrack,
    val trackB: AudioTrack,
    val analysisA: TrackAnalysis? = null,
    val analysisB: TrackAnalysis? = null,
    val config: TransitionConfig = TransitionConfig.defaultFor(trackA.contentUri, trackB.contentUri),
    val smartRecommendation: SmartMixRecommendation? = null,
    val isLoading: Boolean = true,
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
