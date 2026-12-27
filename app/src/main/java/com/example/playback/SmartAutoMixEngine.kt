package com.example.playback

import com.example.model.AudioTrack
import com.example.model.SmartMixRecommendation
import com.example.model.TrackAnalysis
import com.example.model.TransitionConfig
import com.example.model.TransitionEffectMode
import com.example.model.TransitionEqMode
import com.example.model.TransitionPreset
import com.example.model.TransitionVolumeMode
import com.example.model.calculateTransitionDurationMs
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 100% offline DSP heuristic engine that inspects tempo compatibility, outro/intro
 * energy envelopes, transient density, and cue points to synthesize the best
 * AutoMix transition parameters without any internet connection.
 */
object SmartAutoMixEngine {

    private data class SegmentProfile(
        val meanEnergy: Float,
        val slope: Float,
        val transientScore: Float,
        val peakEnergy: Float,
    )

    fun recommend(
        trackA: AudioTrack,
        trackB: AudioTrack,
        analysisA: TrackAnalysis,
        analysisB: TrackAnalysis,
    ): SmartMixRecommendation {
        val bpmA = analysisA.bpm.coerceIn(65f, 190f)
        val bpmB = analysisB.bpm.coerceIn(65f, 190f)

        // Check direct, half-time, and double-time harmonic BPM compatibility
        val directDiff = abs(bpmA - bpmB)
        val halfDiff = abs(bpmA - (bpmB * 2f))
        val doubleDiff = abs((bpmA * 2f) - bpmB)
        val effectiveBpmDiff = min(directDiff, min(halfDiff, doubleDiff))
        val bpmDeltaInt = effectiveBpmDiff.roundToInt()

        val peaksA = analysisA.waveformPeaks
        val peaksB = analysisB.waveformPeaks
        val durationA = trackA.durationMs.coerceAtLeast(10_000L)
        val durationB = trackB.durationMs.coerceAtLeast(10_000L)

        val cueOutFractionA = (analysisA.cueOutMs.toFloat() / durationA.toFloat()).coerceIn(0.60f, 1f)
        val cueInFractionB = (analysisB.cueInMs.toFloat() / durationB.toFloat()).coerceIn(0f, 0.35f)

        val outroProfile = analyzeSegment(
            peaks = peaksA,
            startFraction = max(0.55f, cueOutFractionA - 0.24f),
            endFraction = cueOutFractionA,
        )
        val introProfile = analyzeSegment(
            peaks = peaksB,
            startFraction = cueInFractionB,
            endFraction = min(0.45f, cueInFractionB + 0.24f),
        )

        val isTempoTight = effectiveBpmDiff <= 5f
        val isTempoCompatible = effectiveBpmDiff <= 12f
        val isTempoClash = effectiveBpmDiff > 18f

        val isSmoothOutro = outroProfile.slope < -0.10f || outroProfile.meanEnergy < 0.42f
        val isAbruptOutro = outroProfile.meanEnergy >= 0.62f && outroProfile.slope >= -0.05f
        val isGradualIntro = introProfile.slope > 0.08f || introProfile.meanEnergy < 0.42f
        val isDropIntro = introProfile.meanEnergy >= 0.60f && introProfile.slope <= 0.06f

        val isBothRhythmic = outroProfile.transientScore >= 0.09f && introProfile.transientScore >= 0.09f
        val isAmbientPair = outroProfile.transientScore < 0.07f && introProfile.transientScore < 0.07f
        val energyDrop = outroProfile.meanEnergy - introProfile.meanEnergy

        // 1. Choose optimal musical bar count
        val bars = when {
            isTempoClash && (isAbruptOutro || isDropIntro) -> 2
            isTempoClash -> 2
            isTempoTight && isAmbientPair && durationA > 210_000L && durationB > 210_000L -> 16
            isTempoCompatible && (isSmoothOutro || isGradualIntro) -> 8
            isTempoTight && isBothRhythmic -> 8
            else -> 4
        }

        // 2. Choose optimal volume curve
        val volumeMode = when {
            isTempoClash && isDropIntro -> TransitionVolumeMode.CUT
            isSmoothOutro && isGradualIntro && !isBothRhythmic -> TransitionVolumeMode.CROSSFADE
            else -> TransitionVolumeMode.FADE_IN_OUT
        }

        // 3. Choose optimal EQ mode
        val eqMode = when {
            volumeMode == TransitionVolumeMode.CUT -> TransitionEqMode.LOW_CUT
            isBothRhythmic && isTempoCompatible && outroProfile.meanEnergy > 0.45f && introProfile.meanEnergy > 0.45f ->
                TransitionEqMode.END_BASS_SWAP
            energyDrop > 0.14f -> TransitionEqMode.LOW_CUT
            isAmbientPair -> TransitionEqMode.NONE
            isTempoCompatible -> TransitionEqMode.END_BASS_SWAP
            else -> TransitionEqMode.LOW_CUT
        }

        // 4. Choose optimal effect mode
        val effectMode = when {
            isTempoClash && outroProfile.meanEnergy > 0.48f -> TransitionEffectMode.LOWPASS_SWEEP
            energyDrop > 0.18f && outroProfile.meanEnergy > 0.52f -> TransitionEffectMode.ECHO_OUT
            isAbruptOutro && !isTempoTight -> TransitionEffectMode.LOWPASS_SWEEP
            else -> TransitionEffectMode.NONE
        }

        // 5. Find optimal beat-aligned offsetMs that maximizes complementary energy balance
        val transitionDurationMs = calculateTransitionDurationMs(bpmA, bpmB, bars)
        val optimalOffsetMs = findOptimalOffsetMs(
            peaksA = peaksA,
            peaksB = peaksB,
            durationA = durationA,
            durationB = durationB,
            cueOutMsA = analysisA.cueOutMs.takeIf { it > transitionDurationMs } ?: (durationA - 2_000L),
            cueInMsB = analysisB.cueInMs,
            transitionDurationMs = transitionDurationMs,
            bpmA = bpmA,
        )

        // 6. Compute honest confidence score (55..98)
        var score = 74
        score += when {
            isTempoTight -> 14
            isTempoCompatible -> 8
            isTempoClash -> -10
            else -> 2
        }
        if (isSmoothOutro || isGradualIntro) score += 5
        if (abs(energyDrop) < 0.18f) score += 5 else if (abs(energyDrop) > 0.30f) score -= 4
        if (volumeMode == TransitionVolumeMode.FADE_IN_OUT && eqMode == TransitionEqMode.END_BASS_SWAP) {
            score += 3
        }
        val confidence = score.coerceIn(55, 98)

        val reason = buildReasonLabel(
            bpmDelta = bpmDeltaInt,
            isTempoTight = isTempoTight,
            isTempoClash = isTempoClash,
            isSmoothOutro = isSmoothOutro,
            isAbruptOutro = isAbruptOutro,
            bars = bars,
            volumeMode = volumeMode,
            eqMode = eqMode,
            effectMode = effectMode,
        )

        return SmartMixRecommendation(
            config = TransitionConfig(
                trackAId = trackA.contentUri,
                trackBId = trackB.contentUri,
                bars = bars,
                offsetMs = optimalOffsetMs,
                volumeMode = volumeMode,
                eqMode = eqMode,
                effectMode = effectMode,
                preset = TransitionPreset.AUTO,
            ),
            confidenceScore = confidence,
            reasonLabel = reason,
            bpmDelta = bpmDeltaInt,
            isTempoMatched = isTempoCompatible,
            outroEnergy = outroProfile.meanEnergy,
            introEnergy = introProfile.meanEnergy,
        )
    }

    private fun analyzeSegment(
        peaks: List<Float>,
        startFraction: Float,
        endFraction: Float,
    ): SegmentProfile {
        if (peaks.size < 4) {
            return SegmentProfile(meanEnergy = 0.5f, slope = 0f, transientScore = 0.08f, peakEnergy = 0.7f)
        }
        val startIdx = (startFraction * (peaks.size - 1)).roundToInt().coerceIn(0, peaks.size - 2)
        val endIdx = (endFraction * (peaks.size - 1)).roundToInt().coerceIn(startIdx + 1, peaks.size - 1)
        val segment = peaks.subList(startIdx, endIdx + 1)

        val mean = segment.average().toFloat().coerceIn(0f, 1f)
        val peak = (segment.maxOrNull() ?: 0.5f).coerceIn(0f, 1f)

        val half = max(1, segment.size / 2)
        val firstHalf = segment.subList(0, half).average().toFloat()
        val secondHalf = segment.subList(half, segment.size).average().toFloat()
        val slope = secondHalf - firstHalf

        var diffSum = 0f
        for (i in 1 until segment.size) {
            diffSum += abs(segment[i] - segment[i - 1])
        }
        val transientScore = diffSum / max(1, segment.size - 1)

        return SegmentProfile(
            meanEnergy = mean,
            slope = slope,
            transientScore = transientScore,
            peakEnergy = peak,
        )
    }

    /**
     * Searches candidate beat-aligned offsets to align A's fading tail with B's rising intro,
     * penalizing double-peak clutter and silence gaps while rewarding smooth total loudness.
     */
    private fun findOptimalOffsetMs(
        peaksA: List<Float>,
        peaksB: List<Float>,
        durationA: Long,
        durationB: Long,
        cueOutMsA: Long,
        cueInMsB: Long,
        transitionDurationMs: Long,
        bpmA: Float,
    ): Long {
        if (peaksA.size < 16 || peaksB.size < 16 || durationA < 15_000L || durationB < 15_000L) {
            return 0L
        }

        val beatMs = (60_000f / bpmA.coerceIn(65f, 190f)).roundToLong().coerceIn(300L, 1_000L)
        val steps = 12
        var bestOffsetMs = 0L
        var bestScore = Float.NEGATIVE_INFINITY

        for (beatShift in -8..8) {
            val candidateOffset = (beatShift * beatMs).coerceIn(-6_000L, 6_000L)
            val mixStartA = (cueOutMsA - transitionDurationMs + candidateOffset)
                .coerceIn(0L, (durationA - transitionDurationMs).coerceAtLeast(0L))

            var clashPenalty = 0f
            var balanceScore = 0f
            var silencePenalty = 0f

            for (s in 0..steps) {
                val t = s.toFloat() / steps
                val posA = mixStartA + (t * transitionDurationMs).toLong()
                val posB = (cueInMsB + (t * transitionDurationMs).toLong()).coerceAtMost(durationB)

                val eA = samplePeak(peaksA, posA, durationA)
                val eB = samplePeak(peaksB, posB, durationB)

                val weightedA = eA * (1f - t)
                val weightedB = eB * t
                val combined = weightedA + weightedB

                // Ideal combined energy hovers near 0.55–0.78 without dead dips or clipping spikes
                val targetDist = abs(combined - 0.65f)
                balanceScore += (1f - targetDist).coerceAtLeast(0f)

                if (eA > 0.72f && eB > 0.72f) {
                    clashPenalty += (eA + eB - 1.3f) * 0.45f
                }
                if (combined < 0.22f) {
                    silencePenalty += (0.22f - combined) * 0.8f
                }
            }

            // Slight preference for staying close to natural cue-out anchor (offset = 0)
            val driftPenalty = abs(candidateOffset) / 6_000f * 0.45f
            val total = balanceScore - clashPenalty - silencePenalty - driftPenalty

            if (total > bestScore) {
                bestScore = total
                bestOffsetMs = candidateOffset
            }
        }

        return bestOffsetMs
    }

    private fun samplePeak(peaks: List<Float>, positionMs: Long, durationMs: Long): Float {
        if (peaks.isEmpty() || durationMs <= 0L) return 0.5f
        val frac = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        val idx = (frac * (peaks.size - 1)).roundToInt().coerceIn(0, peaks.size - 1)
        return peaks[idx].coerceIn(0f, 1f)
    }

    private fun buildReasonLabel(
        bpmDelta: Int,
        isTempoTight: Boolean,
        isTempoClash: Boolean,
        isSmoothOutro: Boolean,
        isAbruptOutro: Boolean,
        bars: Int,
        volumeMode: TransitionVolumeMode,
        eqMode: TransitionEqMode,
        effectMode: TransitionEffectMode,
    ): String {
        val tempoPart = when {
            isTempoTight -> "BPM cercanos (Δ $bpmDelta)"
            isTempoClash -> "Salto de BPM (Δ $bpmDelta)"
            else -> "Tempo compatible (Δ $bpmDelta)"
        }
        val actionPart = when {
            volumeMode == TransitionVolumeMode.CUT -> "corte en $bars bars"
            effectMode == TransitionEffectMode.LOWPASS_SWEEP -> "$bars bars con filtro suave"
            effectMode == TransitionEffectMode.ECHO_OUT -> "$bars bars con eco de salida"
            eqMode == TransitionEqMode.END_BASS_SWAP -> "$bars bars + bass swap"
            isSmoothOutro -> "cierre suave ($bars bars)"
            isAbruptOutro -> "cruce rápido ($bars bars)"
            else -> "$bars bars balanceados"
        }
        return "$tempoPart · $actionPart"
    }
}
