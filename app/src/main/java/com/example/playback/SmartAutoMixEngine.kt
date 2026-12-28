package com.example.playback

import com.example.model.AudioTrack
import com.example.model.CamelotWheel
import com.example.model.SmartMixRecommendation
import com.example.model.TrackAnalysis
import com.example.model.TransitionConfig
import com.example.model.TransitionEffectMode
import com.example.model.TransitionEqMode
import com.example.model.TransitionFilterMode
import com.example.model.TransitionPreset
import com.example.model.TransitionVolumeMode
import com.example.model.calculateTransitionDurationMs
import com.example.model.formatTransitionTime
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

data class TempoSyncPlan(
    val isSynced: Boolean,
    val effectiveBpmDiff: Float,
    /** Normalized multiplier for Deck B relative to its native BPM to lock onto meeting BPM. */
    val targetSpeedB: Float,
    /** Gentle meeting-point multiplier for Deck A (stays close to 1.0f for natural feel). */
    val targetSpeedA: Float,
    val effectiveBpmB: Float,
    val isHalfOrDoubleTime: Boolean,
    val syncLabel: String,
)

/**
 * High-IQ 100% offline DJ Intelligence Engine.
 * Evaluates full-song structural candidates (NOT just outro->intro) using:
 * 1) Real-time pitch-preserving beatmatch feasibility (direct, half-time, double-time)
 * 2) Camelot Wheel harmonic compatibility
 * 3) Anti-vocal-clash penalty (mid-band vocal energy overlap)
 * 4) Anti-bass-mud scoring (low-band overlap -> picks best Bass Swap / Low Cut)
 * 5) 3-band spectral cosine similarity (matching drum/texture balance between A and B)
 * 6) Energy-curve continuity (bridges, breakdowns, drops, post-chorus exits & energetic entries)
 * 7) Constant-power loudness contour (avoids dead dips or clipping spikes)
 *
 * Also provides harmonic + energy-arc 2-opt playlist ordering ("Ordenar como DJ").
 */
object SmartAutoMixEngine {

    private const val MAX_DECK_B_STRETCH_UP = 1.16f
    private const val MIN_DECK_B_STRETCH_DOWN = 0.86f
    private const val MAX_DECK_A_NUDGE = 0.05f

    private data class CandidateEval(
        val mixOutStartMs: Long,
        val mixInStartMs: Long,
        val bars: Int,
        val score: Float,
        val avgVocalClash: Float,
        val avgBassClash: Float,
        val spectralSimilarity: Float,
        val outroEnergy: Float,
        val introEnergy: Float,
        val sectionTag: String,
        val strategyName: String,
        val isDropEntry: Boolean,
        val isBreakdownExit: Boolean,
    )

    /**
     * Computes a safe real-time beatmatching / tempo-sync plan between Track A and Track B.
     * Supports direct matching as well as half-time (e.g. 70<->140) and double-time matching.
     */
    fun resolveTempoSyncPlan(bpmA: Float, bpmB: Float): TempoSyncPlan {
        val safeA = bpmA.coerceIn(65f, 190f)
        val safeB = bpmB.coerceIn(65f, 190f)

        val candidates = listOf(
            safeB to false,
            (safeB * 2f) to true,
            (safeB * 0.5f) to true,
        )
        val (matchedEffectiveB, isHalfDouble) = candidates.minByOrNull { abs(safeA - it.first) }
            ?: (safeB to false)

        val effectiveDiff = abs(safeA - matchedEffectiveB)
        val fullRatio = safeA / matchedEffectiveB

        if (effectiveDiff <= 1.2f) {
            return TempoSyncPlan(
                isSynced = true,
                effectiveBpmDiff = effectiveDiff,
                targetSpeedB = 1f,
                targetSpeedA = 1f,
                effectiveBpmB = matchedEffectiveB,
                isHalfOrDoubleTime = isHalfDouble,
                syncLabel = if (isHalfDouble) "Sync ½x · ${safeA.roundToInt()} BPM" else "Beatmatch ${safeA.roundToInt()} BPM",
            )
        }

        // Meet halfway (A nudges up to 25% capped ±5%, B absorbs the rest capped ±16%)
        if (fullRatio in MIN_DECK_B_STRETCH_DOWN..MAX_DECK_B_STRETCH_UP) {
            val meetingBpm = safeA + (matchedEffectiveB - safeA) * 0.20f
            val speedA = (meetingBpm / safeA).coerceIn(1f - MAX_DECK_A_NUDGE, 1f + MAX_DECK_A_NUDGE)
            val speedB = (meetingBpm / matchedEffectiveB).coerceIn(MIN_DECK_B_STRETCH_DOWN, MAX_DECK_B_STRETCH_UP)
            val pct = ((speedB - 1f) * 100f).roundToInt()
            val sign = if (pct >= 0) "+" else ""
            val label = if (isHalfDouble) {
                "Sync ½x ${meetingBpm.roundToInt()} BPM ($sign$pct%)"
            } else {
                "Beatmatch ${meetingBpm.roundToInt()} BPM ($sign$pct%)"
            }
            return TempoSyncPlan(
                isSynced = true,
                effectiveBpmDiff = effectiveDiff,
                targetSpeedB = speedB,
                targetSpeedA = speedA,
                effectiveBpmB = matchedEffectiveB,
                isHalfOrDoubleTime = isHalfDouble,
                syncLabel = label,
            )
        }

        return TempoSyncPlan(
            isSynced = false,
            effectiveBpmDiff = effectiveDiff,
            targetSpeedB = 1f,
            targetSpeedA = 1f,
            effectiveBpmB = matchedEffectiveB,
            isHalfOrDoubleTime = isHalfDouble,
            syncLabel = "Δ${effectiveDiff.roundToInt()} BPM · corte/eco",
        )
    }

    fun recommend(
        trackA: AudioTrack,
        trackB: AudioTrack,
        analysisA: TrackAnalysis,
        analysisB: TrackAnalysis,
    ): SmartMixRecommendation {
        val durationA = trackA.durationMs.coerceAtLeast(12_000L)
        val durationB = trackB.durationMs.coerceAtLeast(12_000L)
        val bpmA = analysisA.bpm.coerceIn(65f, 190f)
        val bpmB = analysisB.bpm.coerceIn(65f, 190f)

        val tempoPlan = resolveTempoSyncPlan(bpmA, bpmB)
        val effectiveBpmDiff = tempoPlan.effectiveBpmDiff
        val bpmDeltaInt = effectiveBpmDiff.roundToInt()
        val isTempoTight = effectiveBpmDiff <= 4f
        val isTempoSyncable = tempoPlan.isSynced
        val isTempoClash = !isTempoSyncable && effectiveBpmDiff > 16f

        val harmonic = CamelotWheel.evaluateCompatibility(analysisA.camelotKey, analysisB.camelotKey)

        // Full-song structural candidates (NOT restricted to end -> start!)
        val outCandidates = buildOutCandidates(analysisA, durationA)
        val inCandidates = buildInCandidates(analysisB, durationB)
        val barOptions = when {
            isTempoClash -> listOf(2, 4)
            isTempoTight && harmonic.isCompatible -> listOf(4, 8, 16)
            else -> listOf(2, 4, 8)
        }

        var bestEval: CandidateEval? = null
        for (bars in barOptions) {
            val mixDurMs = calculateTransitionDurationMs(bpmA, tempoPlan.effectiveBpmB, bars)
            if (mixDurMs >= durationA * 0.55f || mixDurMs >= durationB * 0.55f) continue

            for (outStart in outCandidates) {
                val safeOut = outStart.coerceIn(0L, (durationA - mixDurMs).coerceAtLeast(0L))
                for (inStart in inCandidates) {
                    val safeIn = inStart.coerceIn(0L, (durationB - mixDurMs).coerceAtLeast(0L))
                    val eval = scoreCandidate(
                        analysisA = analysisA,
                        analysisB = analysisB,
                        durationA = durationA,
                        durationB = durationB,
                        mixOutStartMs = safeOut,
                        mixInStartMs = safeIn,
                        mixDurMs = mixDurMs,
                        bars = bars,
                        harmonicScore = harmonic.score,
                        tempoPlan = tempoPlan,
                    )
                    if (bestEval == null || eval.score > bestEval.score) {
                        bestEval = eval
                    }
                }
            }
        }

        val winner = bestEval ?: CandidateEval(
            mixOutStartMs = (analysisA.cueOutMs - calculateTransitionDurationMs(bpmA, bpmB, 4)).coerceAtLeast(0L),
            mixInStartMs = analysisB.cueInMs.coerceIn(0L, (durationB - 8_000L).coerceAtLeast(0L)),
            bars = 4,
            score = 72f,
            avgVocalClash = 0.2f,
            avgBassClash = 0.3f,
            spectralSimilarity = 0.7f,
            outroEnergy = 0.5f,
            introEnergy = 0.5f,
            sectionTag = "frase→inicio",
            strategyName = "Estándar",
            isDropEntry = false,
            isBreakdownExit = false,
        )

        val energyDrop = winner.outroEnergy - winner.introEnergy
        val avoidedVocalClash = winner.avgVocalClash < 0.26f

        // Decide optimal 5-layer DJ controls mathematically from spectral clash, drop structure & tempo sync
        val volumeMode = when {
            isTempoClash && !harmonic.isCompatible -> TransitionVolumeMode.CUT_FADE_IN_1BAR
            isTempoClash && winner.isDropEntry -> TransitionVolumeMode.CUT
            winner.isDropEntry && winner.avgBassClash > 0.32f -> TransitionVolumeMode.CENTER_CUT
            winner.avgVocalClash > 0.40f -> TransitionVolumeMode.CENTER_CUT
            winner.outroEnergy < 0.46f && winner.introEnergy < 0.48f -> TransitionVolumeMode.CROSSFADE
            else -> TransitionVolumeMode.FADE_IN_OUT
        }

        val eqMode = when {
            volumeMode == TransitionVolumeMode.CUT -> TransitionEqMode.QUICK_BASS_CUT
            winner.isDropEntry && isTempoSyncable -> TransitionEqMode.CENTER_BASS_SWAP
            winner.avgBassClash > 0.34f && isTempoSyncable -> TransitionEqMode.CENTER_BASS_SWAP
            winner.avgBassClash > 0.25f -> TransitionEqMode.END_BASS_SWAP
            !harmonic.isCompatible -> TransitionEqMode.THREE_BAND_FADE
            energyDrop > 0.16f -> TransitionEqMode.BASS_FADE_OUT
            winner.outroEnergy < 0.38f && winner.introEnergy < 0.38f -> TransitionEqMode.NONE
            else -> TransitionEqMode.END_BASS_SWAP
        }

        val filterMode = when {
            !harmonic.isCompatible && winner.avgVocalClash > 0.28f -> TransitionFilterMode.LOWPASS_BOTH
            isTempoClash -> TransitionFilterMode.LOWPASS_OUT
            winner.isDropEntry && energyDrop <= 0.08f -> TransitionFilterMode.HIGHPASS_OUT
            energyDrop < -0.16f -> TransitionFilterMode.HIGHPASS_OUT
            winner.avgBassClash > 0.40f -> TransitionFilterMode.LOWPASS_IN
            else -> TransitionFilterMode.NONE
        }

        val effectMode = when {
            isTempoClash && winner.outroEnergy > 0.48f -> TransitionEffectMode.ECHO_OUT_HALF
            !harmonic.isCompatible && energyDrop > 0.10f -> TransitionEffectMode.REVERB_FADE_END
            winner.isBreakdownExit && energyDrop > 0.12f -> TransitionEffectMode.REVERB_CENTER
            winner.avgVocalClash > 0.36f -> TransitionEffectMode.ECHO_CUT_THREE_QUARTER
            else -> TransitionEffectMode.NONE
        }

        val loopBeats = when {
            isTempoTight && harmonic.isCompatible && winner.avgVocalClash < 0.20f && winner.bars >= 8 -> 4
            winner.isBreakdownExit && isTempoSyncable && winner.bars >= 8 -> 4
            winner.mixOutStartMs > durationA * 0.85f && winner.outroEnergy > 0.54f && !isTempoClash -> 4
            else -> 0
        }

        val finalScore = computeFinalIqScore(
            harmonicScore = harmonic.score,
            tempoPlan = tempoPlan,
            avgVocalClash = winner.avgVocalClash,
            avgBassClash = winner.avgBassClash,
            spectralSimilarity = winner.spectralSimilarity,
            energyDrop = energyDrop,
            eqMode = eqMode,
            filterMode = filterMode,
            isDropEntry = winner.isDropEntry,
            isBreakdownExit = winner.isBreakdownExit,
        )

        val reason = buildRichReason(
            mixOutStartMs = winner.mixOutStartMs,
            mixInStartMs = winner.mixInStartMs,
            sectionTag = winner.sectionTag,
            keyA = analysisA.camelotKey,
            keyB = analysisB.camelotKey,
            isHarmonic = harmonic.isCompatible,
            avoidedVocal = avoidedVocalClash,
            eqMode = eqMode,
            effectMode = effectMode,
            bars = winner.bars,
            tempoSyncLabel = tempoPlan.syncLabel,
        )

        return SmartMixRecommendation(
            config = TransitionConfig(
                trackAId = trackA.contentUri,
                trackBId = trackB.contentUri,
                bars = winner.bars,
                offsetMs = 0L,
                mixOutStartMs = winner.mixOutStartMs,
                mixInStartMs = winner.mixInStartMs,
                volumeMode = volumeMode,
                eqMode = eqMode,
                filterMode = filterMode,
                effectMode = effectMode,
                loopBeats = loopBeats,
                preset = TransitionPreset.AUTO,
            ),
            confidenceScore = finalScore,
            reasonLabel = reason,
            bpmDelta = bpmDeltaInt,
            harmonicLabel = harmonic.label,
            isTempoMatched = isTempoSyncable,
            isHarmonicMatched = harmonic.isCompatible,
            avoidedVocalClash = avoidedVocalClash,
            outroEnergy = winner.outroEnergy,
            introEnergy = winner.introEnergy,
            isOnlineAi = false,
            tempoSyncLabel = tempoPlan.syncLabel,
            strategyLabel = winner.strategyName,
        )
    }

    /**
     * Reorders a playlist using nearest-neighbor + 2-opt harmonic DJ journey optimization
     * maximizing Camelot compatibility, beatmatchability, and smooth energy/bass texture continuity.
     */
    fun optimizePlaylistOrder(
        tracks: List<AudioTrack>,
        analysesByUri: Map<String, TrackAnalysis>,
    ): List<AudioTrack> {
        if (tracks.size <= 2) return tracks
        val remaining = tracks.toMutableList()

        // Start from a moderate-energy warm-up track around ~112-122 BPM
        val startIdx = remaining.indices.minByOrNull { idx ->
            val a = analysesByUri[remaining[idx].contentUri]
            val bpm = a?.bpm ?: 118f
            val energy = a?.waveformPeaks?.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0.5f
            abs(bpm - 116f) + abs(energy - 0.52f) * 18f
        } ?: 0

        val ordered = ArrayList<AudioTrack>(tracks.size)
        ordered.add(remaining.removeAt(startIdx))

        while (remaining.isNotEmpty()) {
            val prev = ordered.last()
            val prevA = analysesByUri[prev.contentUri]
            var bestIdx = 0
            var bestPairScore = Float.NEGATIVE_INFINITY
            for (i in remaining.indices) {
                val candA = analysesByUri[remaining[i].contentUri]
                val pairScore = pairFlowScore(prevA, candA)
                if (pairScore > bestPairScore) {
                    bestPairScore = pairScore
                    bestIdx = i
                }
            }
            ordered.add(remaining.removeAt(bestIdx))
        }

        // 2-opt local refinement to eliminate awkward harmonic/BPM/energy jumps
        var improved = true
        var passes = 0
        while (improved && passes < 5) {
            improved = false
            passes++
            for (i in 0 until ordered.size - 2) {
                for (j in i + 2 until ordered.size) {
                    val cur = pairFlowScore(analysesByUri[ordered[i].contentUri], analysesByUri[ordered[i + 1].contentUri]) +
                        if (j + 1 < ordered.size) {
                            pairFlowScore(analysesByUri[ordered[j].contentUri], analysesByUri[ordered[j + 1].contentUri])
                        } else 0f
                    val swapped = pairFlowScore(analysesByUri[ordered[i].contentUri], analysesByUri[ordered[j].contentUri]) +
                        if (j + 1 < ordered.size) {
                            pairFlowScore(analysesByUri[ordered[i + 1].contentUri], analysesByUri[ordered[j + 1].contentUri])
                        } else 0f
                    if (swapped > cur + 1.8f) {
                        ordered.subList(i + 1, j + 1).reverse()
                        improved = true
                    }
                }
            }
        }
        return ordered
    }

    /**
     * Snaps an arbitrary timestamp to the nearest 2-beat boundary using the track's BPM.
     */
    fun snapToNearestBeatMs(analysis: TrackAnalysis?, targetMs: Long, durationMs: Long): Long {
        val bpm = (analysis?.bpm ?: 120f).coerceIn(65f, 190f)
        val gridMs = ((60_000f / bpm) * 2f).roundToLong().coerceAtLeast(500L)
        val snapped = ((targetMs + gridMs / 2L) / gridMs) * gridMs
        return snapped.coerceIn(0L, durationMs.coerceAtLeast(0L))
    }

    /**
     * Builds a compact 16-bucket structural summary of a track for online AI planning.
     */
    fun buildCompactTimelineSummary(analysis: TrackAnalysis, durationMs: Long, buckets: Int = 16): String {
        val sb = StringBuilder()
        for (i in 0 until buckets) {
            val frac = (i + 0.5f) / buckets
            val tSec = ((frac * durationMs) / 1000L).toInt()
            val e = (sampleAt(analysis.waveformPeaks, (frac * durationMs).toLong(), durationMs) * 100).roundToInt()
            val b = (sampleAt(analysis.bassPeaks.ifEmpty { analysis.waveformPeaks }, (frac * durationMs).toLong(), durationMs) * 100).roundToInt()
            val v = (sampleAt(analysis.vocalPeaks.ifEmpty { analysis.midPeaks }, (frac * durationMs).toLong(), durationMs) * 100).roundToInt()
            if (i > 0) sb.append("; ")
            sb.append("${tSec}s(E:$e,B:$b,V:$v)")
        }
        return sb.toString()
    }

    private fun pairFlowScore(a: TrackAnalysis?, b: TrackAnalysis?): Float {
        if (a == null || b == null) return 50f
        val harmonic = CamelotWheel.evaluateCompatibility(a.camelotKey, b.camelotKey).score.toFloat()
        val plan = resolveTempoSyncPlan(a.bpm, b.bpm)
        val bpmScore = if (plan.isSynced) {
            (100f - plan.effectiveBpmDiff * 2.2f).coerceIn(60f, 100f)
        } else {
            (80f - plan.effectiveBpmDiff * 4.2f).coerceIn(0f, 80f)
        }
        val energyA = a.waveformPeaks.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0.5f
        val energyB = b.waveformPeaks.takeIf { it.isNotEmpty() }?.average()?.toFloat() ?: 0.5f
        val energyFlow = (100f - abs(energyB - energyA) * 110f).coerceIn(25f, 100f)
        return harmonic * 0.44f + bpmScore * 0.38f + energyFlow * 0.18f
    }

    /**
     * Collects diverse exit candidates across 28%..97% of Track A:
     * - Structural phrase/drop/vocal-exit boundaries
     * - Energy valleys (breakdowns / bridges) where DJs cleanly mix out
     * - Late outro phrases (as one option among many, NOT forced)
     */
    private fun buildOutCandidates(analysis: TrackAnalysis, durationMs: Long): List<Long> {
        val set = linkedSetOf<Long>()
        val minOut = (durationMs * 0.28f).toLong()
        val maxOut = (durationMs * 0.96f).toLong()

        // 1) All detected phrase/novelty boundaries across the body & outro of the track
        val bodyPhrases = analysis.phraseOffsetsMs.filter { it in minOut..maxOut }
        // Prioritize highest vocal-drop & energy-transition phrases
        val scoredPhrases = bodyPhrases.map { ts ->
            val beforeV = sampleWindowAvg(analysis.vocalPeaks.ifEmpty { analysis.midPeaks }, ts - 4_000L, ts, durationMs)
            val afterV = sampleWindowAvg(analysis.vocalPeaks.ifEmpty { analysis.midPeaks }, ts, ts + 5_000L, durationMs)
            val afterE = sampleWindowAvg(analysis.waveformPeaks, ts, ts + 5_000L, durationMs)
            val vocalExitBonus = (beforeV - afterV).coerceAtLeast(0f) * 2.0f
            val breakdownBonus = if (afterE < 0.52f) 0.55f else 0f
            ts to (vocalExitBonus + breakdownBonus)
        }.sortedByDescending { it.second }

        scoredPhrases.take(7).forEach { set.add(it.first) }

        // 2) Add evenly spaced mid-to-late song checks (bridge, post-chorus, outro)
        listOf(0.38f, 0.52f, 0.66f, 0.78f, 0.88f).forEach { frac ->
            val raw = (durationMs * frac).toLong()
            set.add(snapToNearestBeatMs(analysis, raw, durationMs).coerceIn(minOut, maxOut))
        }

        // 3) Include cue-out anchor if valid
        val cueOut = analysis.cueOutMs.takeIf { it > 14_000L } ?: (durationMs - 2_000L)
        set.add(snapToNearestBeatMs(analysis, (cueOut - 10_000L).coerceAtLeast(minOut), durationMs))

        return set.toList().take(14)
    }

    /**
     * Collects diverse entry candidates across 0%..58% of Track B:
     * - Clean rhythmic intro
     * - Bass drops / beat entries (where low-end energy jumps!)
     * - Vocal-free build-ups / instrumental pockets
     * - Energetic chorus / verse starts (Spotify DJ style!)
     */
    private fun buildInCandidates(analysis: TrackAnalysis, durationMs: Long): List<Long> {
        val set = linkedSetOf<Long>()
        val maxIn = (durationMs * 0.58f).toLong()

        // Always allow cue-in as one candidate
        set.add(snapToNearestBeatMs(analysis, analysis.cueInMs.coerceIn(0L, (durationMs * 0.12f).toLong()), durationMs))

        val earlyPhrases = analysis.phraseOffsetsMs.filter { it in 0L..maxIn }
        val scoredEntries = earlyPhrases.map { ts ->
            val beforeB = sampleWindowAvg(analysis.bassPeaks.ifEmpty { analysis.waveformPeaks }, ts - 4_000L, ts, durationMs)
            val afterB = sampleWindowAvg(analysis.bassPeaks.ifEmpty { analysis.waveformPeaks }, ts, ts + 5_000L, durationMs)
            val afterV = sampleWindowAvg(analysis.vocalPeaks.ifEmpty { analysis.midPeaks }, ts, ts + 5_000L, durationMs)
            val dropBonus = (afterB - beforeB).coerceAtLeast(0f) * 2.2f
            val pocketBonus = (1f - afterV) * 0.8f
            ts to (dropBonus + pocketBonus)
        }.sortedByDescending { it.second }

        scoredEntries.take(8).forEach { set.add(it.first) }

        // Ensure first beat/drop zones around 10%, 20%, 32%, 44% are always evaluated
        listOf(0.10f, 0.20f, 0.32f, 0.44f).forEach { frac ->
            val raw = (durationMs * frac).toLong()
            set.add(snapToNearestBeatMs(analysis, raw, durationMs).coerceIn(0L, maxIn))
        }

        return set.toList().take(12)
    }

    private fun scoreCandidate(
        analysisA: TrackAnalysis,
        analysisB: TrackAnalysis,
        durationA: Long,
        durationB: Long,
        mixOutStartMs: Long,
        mixInStartMs: Long,
        mixDurMs: Long,
        bars: Int,
        harmonicScore: Int,
        tempoPlan: TempoSyncPlan,
    ): CandidateEval {
        val steps = 12
        var loudnessScore = 0f
        var vocalClashSum = 0f
        var bassClashSum = 0f
        var sumEnergyA = 0f
        var sumEnergyB = 0f
        var sumBassA = 0f
        var sumMidA = 0f
        var sumHighA = 0f
        var sumBassB = 0f
        var sumMidB = 0f
        var sumHighB = 0f

        for (s in 0..steps) {
            val t = s.toFloat() / steps
            val posA = mixOutStartMs + (t * mixDurMs).toLong()
            val posB = mixInStartMs + (t * mixDurMs).toLong()

            val eA = sampleAt(analysisA.waveformPeaks, posA, durationA)
            val eB = sampleAt(analysisB.waveformPeaks, posB, durationB)
            val vA = sampleAt(analysisA.vocalPeaks.ifEmpty { analysisA.midPeaks }, posA, durationA)
            val vB = sampleAt(analysisB.vocalPeaks.ifEmpty { analysisB.midPeaks }, posB, durationB)
            val bA = sampleAt(analysisA.bassPeaks.ifEmpty { analysisA.waveformPeaks }, posA, durationA)
            val bB = sampleAt(analysisB.bassPeaks.ifEmpty { analysisB.waveformPeaks }, posB, durationB)
            val mA = sampleAt(analysisA.midPeaks.ifEmpty { analysisA.waveformPeaks }, posA, durationA)
            val mB = sampleAt(analysisB.midPeaks.ifEmpty { analysisB.waveformPeaks }, posB, durationB)
            val hA = sampleAt(analysisA.highPeaks.ifEmpty { analysisA.waveformPeaks }, posA, durationA)
            val hB = sampleAt(analysisB.highPeaks.ifEmpty { analysisB.waveformPeaks }, posB, durationB)

            sumEnergyA += eA
            sumEnergyB += eB
            sumBassA += bA
            sumMidA += mA
            sumHighA += hA
            sumBassB += bB
            sumMidB += mB
            sumHighB += hB

            // Constant-power combined loudness contour (targets ~0.64 smooth energy without dips)
            val combined = eA * (1f - t) + eB * t
            loudnessScore += (1f - abs(combined - 0.64f)).coerceAtLeast(0f)

            vocalClashSum += (vA * vB)
            bassClashSum += (bA * bB)
        }

        val count = (steps + 1).toFloat()
        val avgVocalClash = vocalClashSum / count
        val avgBassClash = bassClashSum / count
        val avgLoudness = loudnessScore / count
        val avgA = sumEnergyA / count
        val avgB = sumEnergyB / count

        // 3-band spectral cosine similarity (do both textures match?)
        val dot = sumBassA * sumBassB + sumMidA * sumMidB + sumHighA * sumHighB
        val normA = sqrt((sumBassA * sumBassA + sumMidA * sumMidA + sumHighA * sumHighA).toDouble()).toFloat()
        val normB = sqrt((sumBassB * sumBassB + sumMidB * sumMidB + sumHighB * sumHighB).toDouble()).toFloat()
        val spectralSim = if (normA > 1e-4f && normB > 1e-4f) (dot / (normA * normB)).coerceIn(0f, 1f) else 0.7f

        // Local structural cues (no forced end->start bias!)
        val prevEnergyA = sampleWindowAvg(analysisA.waveformPeaks, mixOutStartMs - 6_000L, mixOutStartMs, durationA)
        val prevBassB = sampleWindowAvg(analysisB.bassPeaks.ifEmpty { analysisB.waveformPeaks }, mixInStartMs - 5_000L, mixInStartMs, durationB)
        val earlyBassB = sampleWindowAvg(analysisB.bassPeaks.ifEmpty { analysisB.waveformPeaks }, mixInStartMs, mixInStartMs + 5_000L, durationB)
        val isBreakdownExit = (prevEnergyA - avgA) > 0.10f || avgA < 0.50f
        val isDropEntry = (earlyBassB - prevBassB) > 0.12f && earlyBassB > 0.55f

        val posFracA = mixOutStartMs.toFloat() / durationA.toFloat()
        val posFracB = mixInStartMs.toFloat() / durationB.toFloat()

        // Musical structure scoring: reward playing enough of Track A (35%..95%) WITHOUT forcing the outro
        val outStructureBonus = when {
            isBreakdownExit && posFracA in 0.35f..0.92f -> 11f // Great DJ bridge/breakdown exit!
            posFracA in 0.50f..0.88f -> 8f                    // Post-chorus / late verse sweet spot
            posFracA in 0.32f..0.50f -> 5f                    // Mid-track energetic quick-mix
            posFracA > 0.88f -> 4f                            // Classic outro (no longer dominates blindly!)
            else -> -10f
        }

        // Track B entry: reward clean drops, energetic entries & vocal-free build-ups across 0%..55%
        val inStructureBonus = when {
            isDropEntry && avgA > 0.50f -> 12f                // High-energy Drop Sync!
            posFracB in 0.08f..0.46f && avgVocalClash < 0.25f -> 9f // Vocal-free groove / build entry!
            posFracB <= 0.10f -> 5f                           // Classic intro (balanced, not dominating!)
            posFracB in 0.46f..0.58f -> 3f
            else -> -4f
        }

        // Reward energy continuity (avoiding huge jarring volume drops)
        val energyMatchBonus = (1f - abs(avgA - avgB).coerceIn(0f, 1f)) * 12f

        val barsBonus = when {
            tempoPlan.isSynced && tempoPlan.effectiveBpmDiff <= 4f && harmonicScore >= 85 && bars == 8 -> 9f
            tempoPlan.isSynced && bars == 8 -> 6f
            tempoPlan.isSynced && bars == 4 -> 5f
            !tempoPlan.isSynced && bars == 2 -> 9f
            else -> 2f
        }

        val totalScore = (avgLoudness * 30f) +
            (spectralSim * 16f) +
            energyMatchBonus +
            outStructureBonus +
            inStructureBonus +
            barsBonus -
            (avgVocalClash * 52f) -
            (avgBassClash * 20f)

        val outTag = when {
            posFracA > 0.82f -> "outro"
            isBreakdownExit -> "bajada"
            posFracA < 0.55f -> "puente"
            else -> "estribillo"
        }
        val inTag = when {
            isDropEntry -> "drop"
            posFracB <= 0.10f -> "intro"
            posFracB in 0.10f..0.34f -> "groove"
            else -> "coro"
        }
        val strategyName = when {
            isDropEntry -> "Drop Sync"
            isBreakdownExit -> "Puente limpio"
            avgVocalClash < 0.20f -> "Armónica fluida"
            !tempoPlan.isSynced -> "Corte rítmico"
            else -> "Blend DJ"
        }

        return CandidateEval(
            mixOutStartMs = mixOutStartMs,
            mixInStartMs = mixInStartMs,
            bars = bars,
            score = totalScore,
            avgVocalClash = avgVocalClash,
            avgBassClash = avgBassClash,
            spectralSimilarity = spectralSim,
            outroEnergy = avgA,
            introEnergy = avgB,
            sectionTag = "$outTag→$inTag",
            strategyName = strategyName,
            isDropEntry = isDropEntry,
            isBreakdownExit = isBreakdownExit,
        )
    }

    private fun computeFinalIqScore(
        harmonicScore: Int,
        tempoPlan: TempoSyncPlan,
        avgVocalClash: Float,
        avgBassClash: Float,
        spectralSimilarity: Float,
        energyDrop: Float,
        eqMode: TransitionEqMode,
        filterMode: TransitionFilterMode,
        isDropEntry: Boolean,
        isBreakdownExit: Boolean,
    ): Int {
        val bpmQuality = if (tempoPlan.isSynced) {
            (100f - tempoPlan.effectiveBpmDiff * 1.6f).coerceIn(76f, 100f)
        } else {
            (84f - tempoPlan.effectiveBpmDiff * 3.2f).coerceIn(30f, 84f)
        }
        val vocalQuality = (100f - avgVocalClash * 115f).coerceIn(25f, 100f)
        var bassQuality = (100f - avgBassClash * 80f).coerceIn(40f, 100f)
        if (eqMode != TransitionEqMode.NONE) bassQuality = min(100f, bassQuality + 12f)
        if (filterMode != TransitionFilterMode.NONE) bassQuality = min(100f, bassQuality + 5f)
        val spectralQuality = (spectralSimilarity * 100f).coerceIn(45f, 100f)
        val energyQuality = (100f - abs(energyDrop) * 58f).coerceIn(45f, 100f)
        val structureBonus = (if (isDropEntry) 3f else 0f) + (if (isBreakdownExit) 2.5f else 0f)

        val weighted = harmonicScore * 0.25f +
            bpmQuality * 0.28f +
            vocalQuality * 0.20f +
            bassQuality * 0.11f +
            spectralQuality * 0.10f +
            energyQuality * 0.06f +
            structureBonus
        return weighted.roundToInt().coerceIn(58, 99)
    }

    private fun sampleWindowAvg(peaks: List<Float>, startMs: Long, endMs: Long, durationMs: Long): Float {
        if (peaks.isEmpty() || durationMs <= 0L) return 0.5f
        val safeStart = startMs.coerceIn(0L, durationMs)
        val safeEnd = endMs.coerceIn(safeStart, durationMs)
        if (safeEnd == safeStart) return sampleAt(peaks, safeStart, durationMs)
        var sum = 0f
        val samples = 5
        for (i in 0 until samples) {
            val t = safeStart + ((safeEnd - safeStart) * i / (samples - 1).coerceAtLeast(1))
            sum += sampleAt(peaks, t, durationMs)
        }
        return sum / samples
    }

    private fun sampleAt(peaks: List<Float>, positionMs: Long, durationMs: Long): Float {
        if (peaks.isEmpty() || durationMs <= 0L) return 0.5f
        val frac = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        val idx = (frac * (peaks.size - 1)).roundToInt().coerceIn(0, peaks.size - 1)
        return peaks[idx].coerceIn(0f, 1f)
    }

    private fun buildRichReason(
        mixOutStartMs: Long,
        mixInStartMs: Long,
        sectionTag: String,
        keyA: String,
        keyB: String,
        isHarmonic: Boolean,
        avoidedVocal: Boolean,
        eqMode: TransitionEqMode,
        effectMode: TransitionEffectMode,
        bars: Int,
        tempoSyncLabel: String,
    ): String {
        val range = "${formatTransitionTime(mixOutStartMs)}→${formatTransitionTime(mixInStartMs)} ($sectionTag)"
        val keyPart = if (isHarmonic) "$keyA→$keyB armónica" else "$keyA→$keyB filtro"
        val smartTag = when {
            avoidedVocal -> "sin choque vocal"
            effectMode != TransitionEffectMode.NONE -> effectMode.label
            eqMode == TransitionEqMode.CENTER_BASS_SWAP -> "bass swap central"
            else -> "$bars bars"
        }
        return "$range · $tempoSyncLabel · $keyPart · $smartTag"
    }
}
