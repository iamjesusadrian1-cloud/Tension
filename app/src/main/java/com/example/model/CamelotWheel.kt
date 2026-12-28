package com.example.model

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.min

data class CamelotEntry(
    val code: String,
    val number: Int,
    val letter: Char, // 'A' = minor, 'B' = major
    val musicalKey: String,
    val color: Color,
)

data class HarmonicCompatibility(
    val score: Int, // 0..100
    val isCompatible: Boolean,
    val label: String,
    val isEnergyBoost: Boolean = false,
)

object CamelotWheel {
    val entries: List<CamelotEntry> = listOf(
        CamelotEntry("1A", 1, 'A', "Abm", Color(0xFF45D9A8)),
        CamelotEntry("2A", 2, 'A', "Ebm", Color(0xFF66E080)),
        CamelotEntry("3A", 3, 'A', "Bbm", Color(0xFF9DE058)),
        CamelotEntry("4A", 4, 'A', "Fm", Color(0xFFD9C64B)),
        CamelotEntry("5A", 5, 'A', "Cm", Color(0xFFEBA04C)),
        CamelotEntry("6A", 6, 'A', "Gm", Color(0xFFEB7556)),
        CamelotEntry("7A", 7, 'A', "Dm", Color(0xFFEB597D)),
        CamelotEntry("8A", 8, 'A', "Am", Color(0xFFD463B3)),
        CamelotEntry("9A", 9, 'A', "Em", Color(0xFF9D72EB)),
        CamelotEntry("10A", 10, 'A', "Bm", Color(0xFF6B8DEB)),
        CamelotEntry("11A", 11, 'A', "F#m", Color(0xFF4DB8EB)),
        CamelotEntry("12A", 12, 'A', "Dbm", Color(0xFF3FD6CC)),
        CamelotEntry("1B", 1, 'B', "B", Color(0xFF28B88C)),
        CamelotEntry("2B", 2, 'B', "F#", Color(0xFF42BF5E)),
        CamelotEntry("3B", 3, 'B', "Db", Color(0xFF79BF34)),
        CamelotEntry("4B", 4, 'B', "Ab", Color(0xFFB8A328)),
        CamelotEntry("5B", 5, 'B', "Eb", Color(0xFFCC7F2B)),
        CamelotEntry("6B", 6, 'B', "Bb", Color(0xFFCC5537)),
        CamelotEntry("7B", 7, 'B', "F", Color(0xFFCC3B5E)),
        CamelotEntry("8B", 8, 'B', "C", Color(0xFFB34492)),
        CamelotEntry("9B", 9, 'B', "G", Color(0xFF7B50CC)),
        CamelotEntry("10B", 10, 'B', "D", Color(0xFF4B6CCC)),
        CamelotEntry("11B", 11, 'B', "A", Color(0xFF2E95CC)),
        CamelotEntry("12B", 12, 'B', "E", Color(0xFF22B3A8)),
    )

    private val byCode: Map<String, CamelotEntry> = entries.associateBy { it.code }

    // Standard Camelot mapping from pitch class (0=C, 1=C#, ..., 11=B)
    private val majorCamelotByPitchClass = arrayOf(
        "8B", "3B", "10B", "5B", "12B", "7B", "2B", "9B", "4B", "11B", "6B", "1B",
    )
    private val minorCamelotByPitchClass = arrayOf(
        "5A", "12A", "7A", "2A", "9A", "4A", "11A", "6A", "1A", "8A", "3A", "10A",
    )

    fun fromPitchClass(pitchClass: Int, isMajor: Boolean): String {
        val pc = ((pitchClass % 12) + 12) % 12
        return if (isMajor) majorCamelotByPitchClass[pc] else minorCamelotByPitchClass[pc]
    }

    fun getEntry(code: String?): CamelotEntry {
        val normalized = code?.trim()?.uppercase().orEmpty()
        return byCode[normalized] ?: byCode.getValue("8A")
    }

    fun colorForKey(code: String?): Color = getEntry(code).color

    fun compatibleNeighbors(code: String): List<String> {
        val entry = getEntry(code)
        val prevNum = if (entry.number == 1) 12 else entry.number - 1
        val nextNum = if (entry.number == 12) 1 else entry.number + 1
        val oppLetter = if (entry.letter == 'A') 'B' else 'A'
        return listOf(
            "${prevNum}${entry.letter}",
            "${nextNum}${entry.letter}",
            "${entry.number}$oppLetter",
        )
    }

    fun circularDistance(numA: Int, numB: Int): Int {
        val raw = abs(numA - numB)
        return min(raw, 12 - raw)
    }

    fun evaluateCompatibility(keyA: String?, keyB: String?): HarmonicCompatibility {
        val a = getEntry(keyA)
        val b = getEntry(keyB)
        val dist = circularDistance(a.number, b.number)
        val sameLetter = a.letter == b.letter

        return when {
            dist == 0 && sameLetter -> HarmonicCompatibility(
                score = 100,
                isCompatible = true,
                label = "Misma clave (${a.code})",
            )
            dist == 0 && !sameLetter -> HarmonicCompatibility(
                score = 92,
                isCompatible = true,
                label = "Relativa (${a.code}↔${b.code})",
            )
            dist == 1 && sameLetter -> HarmonicCompatibility(
                score = 94,
                isCompatible = true,
                label = "Vecina armónica (${a.code}→${b.code})",
            )
            dist == 2 && sameLetter -> {
                val isBoost = ((b.number - a.number + 12) % 12) == 2
                HarmonicCompatibility(
                    score = if (isBoost) 80 else 74,
                    isCompatible = true,
                    label = if (isBoost) "Subida de energía (+2)" else "Transición tonal (-2)",
                    isEnergyBoost = isBoost,
                )
            }
            dist == 1 && !sameLetter -> HarmonicCompatibility(
                score = 68,
                isCompatible = true,
                label = "Cruce diagonal (${a.code}→${b.code})",
            )
            dist == 5 && sameLetter -> HarmonicCompatibility(
                score = 62,
                isCompatible = false,
                label = "Salto de 5ª (${a.code}→${b.code})",
            )
            else -> HarmonicCompatibility(
                score = (48 - dist * 6).coerceAtLeast(18),
                isCompatible = false,
                label = "Clave lejana (${a.code}→${b.code})",
            )
        }
    }

    fun isBpmCompatible(bpmA: Float, bpmB: Float): Boolean {
        val direct = abs(bpmA - bpmB)
        val half = abs(bpmA - bpmB * 2f)
        val double = abs(bpmA * 2f - bpmB)
        return min(direct, min(half, double)) <= 6f
    }

    fun effectiveBpmDelta(bpmA: Float, bpmB: Float): Float {
        val direct = abs(bpmA - bpmB)
        val half = abs(bpmA - bpmB * 2f)
        val double = abs(bpmA * 2f - bpmB)
        return min(direct, min(half, double))
    }
}
