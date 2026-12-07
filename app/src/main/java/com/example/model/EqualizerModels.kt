package com.example.model

import androidx.annotation.StringRes
import com.example.R

val EQ_BAND_FREQUENCIES_HZ = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
val EQ_BAND_LABELS = listOf("31", "62", "125", "250", "500", "1K", "2K", "4K", "8K", "16K")

const val EQ_MIN_DB = -15.0f
const val EQ_MAX_DB = 15.0f

enum class EqualizerPreset(
    @StringRes val labelRes: Int,
    val bandsDb: List<Float>,
    val bassBoost: Float,
    val virtualizer: Float,
    val preAmpDb: Float,
) {
    FLAT(
        labelRes = R.string.eq_preset_flat,
        bandsDb = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
        bassBoost = 0f,
        virtualizer = 0f,
        preAmpDb = 0f,
    ),
    AXIOM_BASS(
        labelRes = R.string.eq_preset_bass,
        bandsDb = listOf(8.5f, 7.5f, 5.5f, 2.5f, 0.5f, 0f, 1.5f, 2.5f, 3.0f, 2.5f),
        bassBoost = 0.72f,
        virtualizer = 0.25f,
        preAmpDb = 1.5f,
    ),
    CLUB_EDM(
        labelRes = R.string.eq_preset_edm,
        bandsDb = listOf(6.5f, 5.5f, 3.0f, 0f, -1.5f, 1.5f, 4.0f, 5.5f, 6.5f, 5.0f),
        bassBoost = 0.55f,
        virtualizer = 0.45f,
        preAmpDb = 2.0f,
    ),
    HIP_HOP(
        labelRes = R.string.eq_preset_hiphop,
        bandsDb = listOf(7.0f, 6.0f, 3.5f, 1.0f, -1.0f, -0.5f, 1.5f, 3.0f, 4.0f, 3.0f),
        bassBoost = 0.65f,
        virtualizer = 0.20f,
        preAmpDb = 1.5f,
    ),
    POP(
        labelRes = R.string.eq_preset_pop,
        bandsDb = listOf(-1.5f, 1.5f, 4.0f, 5.0f, 3.5f, 0.5f, -1.0f, 1.5f, 3.5f, 4.0f),
        bassBoost = 0.25f,
        virtualizer = 0.30f,
        preAmpDb = 1.0f,
    ),
    ROCK(
        labelRes = R.string.eq_preset_rock,
        bandsDb = listOf(5.0f, 4.0f, 2.5f, -1.5f, -2.5f, 0.5f, 3.5f, 5.5f, 6.5f, 5.5f),
        bassBoost = 0.40f,
        virtualizer = 0.35f,
        preAmpDb = 1.5f,
    ),
    VOCAL(
        labelRes = R.string.eq_preset_vocal,
        bandsDb = listOf(-3.0f, -2.0f, -0.5f, 2.5f, 5.0f, 6.0f, 4.5f, 2.5f, 1.0f, 0f),
        bassBoost = 0f,
        virtualizer = 0.20f,
        preAmpDb = 1.5f,
    ),
    JAZZ(
        labelRes = R.string.eq_preset_jazz,
        bandsDb = listOf(3.5f, 2.5f, 1.0f, 2.0f, -1.5f, -1.5f, 1.0f, 2.5f, 4.0f, 4.5f),
        bassBoost = 0.20f,
        virtualizer = 0.40f,
        preAmpDb = 1.0f,
    ),
    CLASSICAL(
        labelRes = R.string.eq_preset_classical,
        bandsDb = listOf(4.5f, 3.5f, 2.0f, 1.0f, -1.5f, -1.0f, 1.5f, 3.5f, 4.5f, 5.5f),
        bassBoost = 0.10f,
        virtualizer = 0.50f,
        preAmpDb = 1.0f,
    ),
    NIGHT(
        labelRes = R.string.eq_preset_night,
        bandsDb = listOf(3.0f, 2.5f, 1.0f, 0.5f, 1.5f, 2.0f, 1.5f, 1.0f, 0.5f, 0f),
        bassBoost = 0.20f,
        virtualizer = 0.15f,
        preAmpDb = 3.0f,
    ),
    CUSTOM(
        labelRes = R.string.eq_preset_custom,
        bandsDb = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
        bassBoost = 0f,
        virtualizer = 0f,
        preAmpDb = 0f,
    ),
}

data class EqualizerState(
    val enabled: Boolean = false,
    val preset: EqualizerPreset = EqualizerPreset.FLAT,
    val bandGainsDb: List<Float> = List(10) { 0f },
    val bassBoost: Float = 0f,
    val virtualizer: Float = 0f,
    val preAmpDb: Float = 0f,
    val limiterEnabled: Boolean = true,
    val slowedReverbEnabled: Boolean = false,
    val slowedSpeed: Float = 0.84f,
    val reverbLevel: Float = 0.75f,
    val engineModeLabel: String = "",
)
