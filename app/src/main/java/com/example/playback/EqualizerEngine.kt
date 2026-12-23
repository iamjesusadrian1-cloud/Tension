package com.example.playback

import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.media.audiofx.Virtualizer
import android.os.Build
import java.util.UUID
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.util.UnstableApi
import com.example.model.EQ_BAND_FREQUENCIES_HZ
import com.example.model.EQ_MAX_DB
import com.example.model.EQ_MIN_DB
import com.example.model.EqualizerState
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DspEngineType {
    STANDBY,
    DYNAMICS_10_BAND,
    LEGACY_EQUALIZER,
}

class EqualizerEngine {
    private val _engineType = MutableStateFlow(DspEngineType.STANDBY)
    val engineType: StateFlow<DspEngineType> = _engineType.asStateFlow()

    private var attachedSessionId: Int = 0
    private var latestState: EqualizerState = EqualizerState()

    private var dynamicsProcessing: Any? = null
    private var legacyEqualizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var presetReverb: PresetReverb? = null
    private var presetReverbUnavailable: Boolean = false
    @Suppress("DEPRECATION")
    private var virtualizer: Virtualizer? = null

    private val supportedEffectDescriptors: List<AudioEffect.Descriptor> by lazy {
        runCatching {
            AudioEffect.queryEffects()?.toList().orEmpty()
        }.getOrDefault(emptyList())
    }

    private val supportedEffectTypes: Set<UUID> by lazy {
        supportedEffectDescriptors.mapNotNull { it.type }.toSet()
    }

    fun attachToSession(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        if (audioSessionId == attachedSessionId && (dynamicsProcessing != null || legacyEqualizer != null)) {
            applySettings(latestState)
            return
        }

        releaseEffects(releaseAuxReverb = false)
        attachedSessionId = audioSessionId

        var initializedDynamics = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING in supportedEffectTypes
        ) {
            initializedDynamics = initDynamicsProcessing(audioSessionId)
        }

        if (!initializedDynamics) {
            initLegacyEqualizer(audioSessionId)
        }

        initSpatialEffects(audioSessionId, includeBassBoost = !initializedDynamics)
        applySettings(latestState)
    }

    fun applySettings(state: EqualizerState) {
        latestState = state
        if (attachedSessionId <= 0) return

        val enabled = state.enabled

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val dp = dynamicsProcessing as? DynamicsProcessing
            if (dp != null) {
                applyDynamicsSettings(dp, state)
            }
        }

        legacyEqualizer?.let { eq ->
            runCatching {
                eq.enabled = enabled
                if (enabled) {
                    val range = eq.bandLevelRange
                    val minMb = range.getOrElse(0) { (-1500).toShort() }.toInt()
                    val maxMb = range.getOrElse(1) { 1500.toShort() }.toInt()
                    val bandCount = eq.numberOfBands.toInt()
                    for (bandIdx in 0 until bandCount) {
                        val centerHz = (eq.getCenterFreq(bandIdx.toShort()) / 1000f).coerceAtLeast(20f)
                        val interpolatedDb = interpolateDbForFrequency(centerHz, state.bandGainsDb)
                        val mb = (interpolatedDb * 100f).roundToInt().coerceIn(minMb, maxMb)
                        eq.setBandLevel(bandIdx.toShort(), mb.toShort())
                    }
                }
            }
        }

        bassBoost?.let { bass ->
            runCatching {
                bass.enabled = enabled && state.bassBoost > 0.01f
                if (bass.strengthSupported && enabled) {
                    val strength = (state.bassBoost.coerceIn(0f, 1f) * 1000f).roundToInt().toShort()
                    bass.setStrength(strength)
                }
            }
        }

        loudnessEnhancer?.let { loudness ->
            runCatching {
                val gainMb = (state.preAmpDb.coerceAtLeast(0f) * 100f).roundToInt()
                loudness.enabled = enabled && gainMb > 0
                if (enabled) {
                    loudness.setTargetGain(gainMb)
                }
            }
        }

        virtualizer?.let { virt ->
            runCatching {
                val effectiveVirtualizer = if (state.slowedReverbEnabled) {
                    maxOf(state.virtualizer, state.reverbLevel * 0.65f)
                } else {
                    state.virtualizer
                }
                val virtActive = (enabled && state.virtualizer > 0.01f) ||
                    (state.slowedReverbEnabled && state.reverbLevel > 0.01f)
                @Suppress("DEPRECATION")
                val supported = virt.strengthSupported
                @Suppress("DEPRECATION")
                virt.enabled = virtActive
                if (supported && virtActive) {
                    val strength = (effectiveVirtualizer.coerceIn(0f, 1f) * 1000f).roundToInt().toShort()
                    @Suppress("DEPRECATION")
                    virt.setStrength(strength)
                }
            }
        }

        val reverbActive = state.slowedReverbEnabled && state.reverbLevel > 0.01f
        if (reverbActive) {
            ensurePresetReverb(attachedSessionId)
        }
        presetReverb?.let { reverb ->
            runCatching {
                if (reverbActive) {
                    reverb.preset = when {
                        state.reverbLevel < 0.25f -> PresetReverb.PRESET_SMALLROOM
                        state.reverbLevel < 0.50f -> PresetReverb.PRESET_MEDIUMROOM
                        state.reverbLevel < 0.75f -> PresetReverb.PRESET_MEDIUMHALL
                        else -> PresetReverb.PRESET_LARGEHALL
                    }
                }
                reverb.enabled = reverbActive
            }
        }
    }

    @OptIn(UnstableApi::class)
    fun getAuxEffectInfo(): AuxEffectInfo {
        val reverb = presetReverb
        val active = latestState.slowedReverbEnabled && latestState.reverbLevel > 0.01f && reverb != null
        return if (active && reverb != null) {
            val id = runCatching { reverb.id }.getOrDefault(AuxEffectInfo.NO_AUX_EFFECT_ID)
            if (id != AuxEffectInfo.NO_AUX_EFFECT_ID) {
                AuxEffectInfo(id, latestState.reverbLevel.coerceIn(0f, 1f))
            } else {
                AuxEffectInfo(AuxEffectInfo.NO_AUX_EFFECT_ID, 0f)
            }
        } else {
            AuxEffectInfo(AuxEffectInfo.NO_AUX_EFFECT_ID, 0f)
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun initDynamicsProcessing(sessionId: Int): Boolean {
        return runCatching {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                true,
                10,
                true,
                3,
                false,
                0,
                true,
            )
                .setPreferredFrameDuration(10f)
                .build()

            val dp = DynamicsProcessing(0, sessionId, config)
            dynamicsProcessing = dp
            _engineType.value = DspEngineType.DYNAMICS_10_BAND
            true
        }.getOrElse {
            dynamicsProcessing = null
            false
        }
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun applyDynamicsSettings(dp: DynamicsProcessing, state: EqualizerState) {
        runCatching {
            dp.enabled = state.enabled
            if (!state.enabled) return

            dp.setInputGainAllChannelsTo(state.preAmpDb.coerceIn(-10f, 12f))

            val cutoffs = floatArrayOf(45f, 90f, 180f, 355f, 710f, 1400f, 2800f, 5600f, 11200f, 20000f)
            val preEq = DynamicsProcessing.Eq(true, true, 10)
            for (i in 0 until 10) {
                val baseGain = state.bandGainsDb.getOrElse(i) { 0f }
                val bassShelfBonus = when (i) {
                    0 -> state.bassBoost * 6.0f
                    1 -> state.bassBoost * 4.5f
                    2 -> state.bassBoost * 2.2f
                    else -> 0f
                }
                val finalGain = (baseGain + bassShelfBonus).coerceIn(EQ_MIN_DB, EQ_MAX_DB)
                val band = DynamicsProcessing.EqBand(true, cutoffs[i], finalGain)
                preEq.setBand(i, band)
            }
            dp.setPreEqAllChannelsTo(preEq)

            // 3-band multiband compressor for punchy low-end & controlled highs
            val mbc = DynamicsProcessing.Mbc(true, state.limiterEnabled, 3)
            val mbcCutoffs = floatArrayOf(220f, 2800f, 20000f)
            for (i in 0 until 3) {
                val band = DynamicsProcessing.MbcBand(
                    true,
                    mbcCutoffs[i],
                    4.0f,
                    55.0f,
                    if (i == 0) 1.8f else 1.4f,
                    -16.0f,
                    3.0f,
                    -50.0f,
                    1.0f,
                    0.0f,
                    if (i == 0) state.bassBoost * 2.0f else 0.0f,
                )
                mbc.setBand(i, band)
            }
            dp.setMbcAllChannelsTo(mbc)

            val limiter = DynamicsProcessing.Limiter(
                true,
                state.limiterEnabled,
                0,
                1.0f,
                60.0f,
                6.0f,
                -1.0f,
                0.0f,
            )
            dp.setLimiterAllChannelsTo(limiter)
        }
    }

    private fun initLegacyEqualizer(sessionId: Int) {
        val eqReady = if (AudioEffect.EFFECT_TYPE_EQUALIZER in supportedEffectTypes) {
            runCatching {
                legacyEqualizer = Equalizer(0, sessionId)
                true
            }.getOrDefault(false)
        } else {
            false
        }

        if (!eqReady) {
            legacyEqualizer = null
        }

        if (AudioEffect.EFFECT_TYPE_LOUDNESS_ENHANCER in supportedEffectTypes) {
            runCatching {
                loudnessEnhancer = LoudnessEnhancer(sessionId)
            }
        }

        _engineType.value = if (eqReady) {
            DspEngineType.LEGACY_EQUALIZER
        } else {
            DspEngineType.STANDBY
        }
    }

    private fun initSpatialEffects(sessionId: Int, includeBassBoost: Boolean) {
        if (includeBassBoost && AudioEffect.EFFECT_TYPE_BASS_BOOST in supportedEffectTypes) {
            runCatching { bassBoost = BassBoost(0, sessionId) }
        }
        if (AudioEffect.EFFECT_TYPE_VIRTUALIZER in supportedEffectTypes) {
            runCatching {
                @Suppress("DEPRECATION")
                virtualizer = Virtualizer(0, sessionId)
            }
        }
        if (latestState.slowedReverbEnabled && latestState.reverbLevel > 0.01f) {
            ensurePresetReverb(sessionId)
        }
    }

    private fun ensurePresetReverb(sessionId: Int) {
        if (presetReverb != null || presetReverbUnavailable) return
        val descriptor = supportedEffectDescriptors.firstOrNull {
            it.type == AudioEffect.EFFECT_TYPE_PRESET_REVERB
        } ?: run {
            presetReverbUnavailable = true
            return
        }
        // PresetReverb is an auxiliary effect on Android and must be created on session 0;
        // ExoPlayer routes audio into it via setAuxEffectInfo(AuxEffectInfo(reverb.id, sendLevel)).
        val targetSessionId = if (descriptor.connectMode == AudioEffect.EFFECT_AUXILIARY) {
            0
        } else {
            sessionId
        }
        val created = runCatching { PresetReverb(0, targetSessionId) }.getOrNull()
        if (created == null) {
            presetReverbUnavailable = true
        } else {
            presetReverb = created
        }
    }

    private fun interpolateDbForFrequency(freqHz: Float, gains: List<Float>): Float {
        if (gains.isEmpty()) return 0f
        val freqs = EQ_BAND_FREQUENCIES_HZ
        if (freqHz <= freqs.first()) return gains.first()
        if (freqHz >= freqs.last()) return gains.last()

        val logTarget = ln(freqHz.toDouble())
        for (i in 0 until freqs.size - 1) {
            val f0 = freqs[i].toDouble()
            val f1 = freqs[i + 1].toDouble()
            if (freqHz >= f0 && freqHz <= f1) {
                val g0 = gains.getOrElse(i) { 0f }
                val g1 = gains.getOrElse(i + 1) { 0f }
                val t = ((logTarget - ln(f0)) / (ln(f1) - ln(f0))).toFloat().coerceIn(0f, 1f)
                return g0 + (g1 - g0) * t
            }
        }
        return 0f
    }

    fun release() {
        releaseEffects(releaseAuxReverb = true)
        attachedSessionId = 0
        _engineType.value = DspEngineType.STANDBY
    }

    private fun releaseEffects(releaseAuxReverb: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { (dynamicsProcessing as? DynamicsProcessing)?.release() }
        }
        dynamicsProcessing = null
        runCatching { legacyEqualizer?.release() }
        legacyEqualizer = null
        runCatching { bassBoost?.release() }
        bassBoost = null
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        if (releaseAuxReverb) {
            runCatching { presetReverb?.release() }
            presetReverb = null
        }
        runCatching {
            @Suppress("DEPRECATION")
            virtualizer?.release()
        }
        virtualizer = null
    }
}
