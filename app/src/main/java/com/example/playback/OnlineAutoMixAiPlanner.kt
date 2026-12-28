package com.example.playback

import android.util.Log
import com.example.model.AudioTrack
import com.example.model.CamelotWheel
import com.example.model.SmartMixRecommendation
import com.example.model.TRANSITION_BAR_OPTIONS
import com.example.model.TRANSITION_LOOP_OPTIONS
import com.example.model.TrackAnalysis
import com.example.model.TransitionConfig
import com.example.model.TransitionEffectMode
import com.example.model.TransitionEqMode
import com.example.model.TransitionFilterMode
import com.example.model.TransitionPreset
import com.example.model.TransitionVolumeMode
import com.example.model.calculateTransitionDurationMs
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Online AI DJ Transition Planner powered by Firebase AI Logic (Gemini).
 * Uses gemini-4-hydrogen (ThinkingLevel.LOW) with automatic failover to
 * gemini-3.5-flash-lite (ThinkingLevel.MINIMAL) for transient errors only.
 */
object OnlineAutoMixAiPlanner {
    private const val TAG = "OnlineAutoMixAi"
    private const val PRIMARY_TIMEOUT_MS = 25_000L
    private const val FALLBACK_TIMEOUT_MS = 35_000L

    private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
    private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
    private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
        "unavailable",
        "overloaded",
        "high demand",
        "resource exhausted",
        "resource_exhausted",
        "quota",
        "rate limit",
        "too many requests",
        "deadline exceeded",
    )

    private val mixPlanSchema = Schema.obj(
        properties = mapOf(
            "mixOutStartSec" to Schema.double(
                description = "Timestamp in seconds in Track A where the DJ mix starts. Can be a bridge, post-chorus, breakdown, vocal exit, or outro (do NOT blindly pick the very end).",
            ),
            "mixInStartSec" to Schema.double(
                description = "Timestamp in seconds in Track B where it enters the mix. Prefer a clean beat, drop, instrumental pocket, or chorus entry (do NOT blindly pick 0s).",
            ),
            "bars" to Schema.integer(description = "Transition length in musical bars: 2, 4, 8, or 16."),
            "volumeMode" to Schema.enumeration(
                values = TransitionVolumeMode.entries.map { it.name },
                description = "Volume automation curve.",
            ),
            "eqMode" to Schema.enumeration(
                values = TransitionEqMode.entries.map { it.name },
                description = "EQ bass-swap / cut mode.",
            ),
            "filterMode" to Schema.enumeration(
                values = TransitionFilterMode.entries.map { it.name },
                description = "Lowpass/highpass filter sweep mode.",
            ),
            "effectMode" to Schema.enumeration(
                values = TransitionEffectMode.entries.map { it.name },
                description = "Echo / reverb tail transition effect.",
            ),
            "loopBeats" to Schema.integer(description = "Beat loop length on outgoing Track A: 0, 1, 2, 4, 8, or 16."),
            "preset" to Schema.enumeration(
                values = TransitionPreset.entries.filter { it != TransitionPreset.CUSTOM }.map { it.name },
                description = "Closest named transition preset.",
            ),
            "confidenceScore" to Schema.integer(description = "Quality score from 65 to 99."),
            "strategyLabel" to Schema.string(description = "Short 2-3 word Spanish strategy name, e.g. 'Drop Sync', 'Puente limpio', 'Fade armónico'."),
            "reasonSpanish" to Schema.string(description = "Concise Spanish DJ explanation (max 140 chars) explaining why these exact sections and controls create a Spotify-grade transition."),
        ),
    )

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = mixPlanSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary AI model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary AI model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun planTransition(
        trackA: AudioTrack,
        trackB: AudioTrack,
        analysisA: TrackAnalysis,
        analysisB: TrackAnalysis,
        localSuggestion: SmartMixRecommendation?,
    ): SmartMixRecommendation {
        val durationASec = (trackA.durationMs / 1000L).coerceAtLeast(12L)
        val durationBSec = (trackB.durationMs / 1000L).coerceAtLeast(12L)
        val tempoPlan = SmartAutoMixEngine.resolveTempoSyncPlan(analysisA.bpm, analysisB.bpm)
        val harmonic = CamelotWheel.evaluateCompatibility(analysisA.camelotKey, analysisB.camelotKey)

        val phrasesASec = analysisA.phraseOffsetsMs.take(18).joinToString(",") { "${it / 1000L}s" }
        val phrasesBSec = analysisB.phraseOffsetsMs.take(18).joinToString(",") { "${it / 1000L}s" }
        val timelineA = SmartAutoMixEngine.buildCompactTimelineSummary(analysisA, trackA.durationMs, buckets = 16)
        val timelineB = SmartAutoMixEngine.buildCompactTimelineSummary(analysisB, trackB.durationMs, buckets = 16)

        val localLine = if (localSuggestion != null) {
            "Sugerencia local actual: salida=${localSuggestion.config.mixOutStartMs / 1000L}s, entrada=${localSuggestion.config.mixInStartMs / 1000L}s, bars=${localSuggestion.config.bars}, estrategia=${localSuggestion.strategyLabel}, score=${localSuggestion.confidenceScore}."
        } else {
            "Sin sugerencia local previa."
        }

        val prompt = """
Eres un DJ profesional y director de AutoMix estilo Spotify / Apple Music Mix.
Diseña la transición MÁS musical, fluida y creativa entre estas dos canciones.
REGLA CLAVE: NO elijas automáticamente el final de A y el segundo 0 de B.
Analiza la curva de energía (E), bajos (B) y voces (V) de cada canción (escala 0-100):
- Busca salir de A tras un estribillo, bajada, puente o sección donde baje la voz (V bajo).
- Busca entrar en B en un beat limpio, groove instrumental, drop (subida de B) o frase energética que continúe la atmósfera de A.
- Evita choques vocales (V alto en ambas simultáneamente) y barro de graves (usa CENTER_BASS_SWAP o END_BASS_SWAP cuando ambas tengan B alto).
- La app aplica beatmatch/tempo-sync automático en tiempo real si la diferencia de BPM es razonable (${tempoPlan.syncLabel}).

PISTA A (saliente): "${trackA.title}" — ${trackA.artist}
- Duración: ${durationASec}s | BPM: ${analysisA.bpm.roundToInt()} | Clave Camelot: ${analysisA.camelotKey}
- Frases detectadas: $phrasesASec
- Perfil E/B/V (0-100): $timelineA

PISTA B (entrante): "${trackB.title}" — ${trackB.artist}
- Duración: ${durationBSec}s | BPM: ${analysisB.bpm.roundToInt()} | Clave Camelot: ${analysisB.camelotKey}
- Frases detectadas: $phrasesBSec
- Perfil E/B/V (0-100): $timelineB

ARMONÍA: ${harmonic.label} (score ${harmonic.score}/100) | BEATMATCH: ${tempoPlan.syncLabel}
$localLine

Asegúrate de que mixOutStartSec esté entre ${(durationASec * 0.25).toInt()}s y ${(durationASec - 10).coerceAtLeast(1)}s, y mixInStartSec esté entre 0s y ${(durationBSec * 0.62).toInt()}s.
Responde únicamente con el JSON estructurado requerido.
        """.trimIndent()

        val jsonString = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("La IA devolvió una respuesta vacía.")
        }

        val json = JSONObject(jsonString)
        val bars = json.optInt("bars", 8).let { raw ->
            TRANSITION_BAR_OPTIONS.minByOrNull { kotlin.math.abs(it - raw) } ?: 8
        }
        val mixDurMs = calculateTransitionDurationMs(analysisA.bpm, tempoPlan.effectiveBpmB, bars)
        val maxStartA = (trackA.durationMs - mixDurMs).coerceAtLeast(0L)
        val maxStartB = (trackB.durationMs - mixDurMs).coerceAtLeast(0L)

        val rawOutMs = (json.optDouble("mixOutStartSec", (trackA.durationMs * 0.68) / 1000.0) * 1000.0).toLong()
        val rawInMs = (json.optDouble("mixInStartSec", (trackB.durationMs * 0.12) / 1000.0) * 1000.0).toLong()
        val snappedOutMs = SmartAutoMixEngine.snapToNearestBeatMs(analysisA, rawOutMs, trackA.durationMs).coerceIn(0L, maxStartA)
        val snappedInMs = SmartAutoMixEngine.snapToNearestBeatMs(analysisB, rawInMs, trackB.durationMs).coerceIn(0L, maxStartB)

        val loopBeats = json.optInt("loopBeats", 0).let { raw ->
            TRANSITION_LOOP_OPTIONS.minByOrNull { kotlin.math.abs(it - raw) } ?: 0
        }
        val volumeMode = TransitionVolumeMode.fromStored(json.optString("volumeMode"))
        val eqMode = TransitionEqMode.fromStored(json.optString("eqMode"))
        val filterMode = TransitionFilterMode.fromStored(json.optString("filterMode"))
        val effectMode = TransitionEffectMode.fromStored(json.optString("effectMode"))
        val preset = TransitionPreset.fromStored(json.optString("preset"))
        val confidence = json.optInt("confidenceScore", 90).coerceIn(65, 99)
        val strategy = json.optString("strategyLabel", "IA Spotify Mix").trim().ifBlank { "IA Spotify Mix" }
        val reason = json.optString("reasonSpanish", "Sección óptima seleccionada por IA online.").trim()
            .ifBlank { "Sección óptima seleccionada por IA online." }

        val config = TransitionConfig(
            trackAId = trackA.contentUri,
            trackBId = trackB.contentUri,
            bars = bars,
            offsetMs = 0L,
            mixOutStartMs = snappedOutMs,
            mixInStartMs = snappedInMs,
            volumeMode = volumeMode,
            eqMode = eqMode,
            filterMode = filterMode,
            effectMode = effectMode,
            loopBeats = loopBeats,
            preset = preset,
        )

        return SmartMixRecommendation(
            config = config,
            confidenceScore = confidence,
            reasonLabel = reason,
            bpmDelta = tempoPlan.effectiveBpmDiff.roundToInt(),
            harmonicLabel = harmonic.label,
            isTempoMatched = tempoPlan.isSynced,
            isHarmonicMatched = harmonic.isCompatible,
            avoidedVocalClash = true,
            outroEnergy = localSuggestion?.outroEnergy ?: 0.55f,
            introEnergy = localSuggestion?.introEnergy ?: 0.55f,
            isOnlineAi = true,
            tempoSyncLabel = tempoPlan.syncLabel,
            strategyLabel = strategy,
        )
    }
}
