package com.example.data.demo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import com.example.model.AudioTrack
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class DemoTrackSpec(
    val id: String,
    val fileName: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationSec: Int,
    val chordFrequenciesHz: List<Double>,
    val topColor: Int,
    val bottomColor: Int,
    val glowColor: Int,
    val dateAddedOffsetMs: Long,
    val lyrics: String,
)

object DemoLibraryProvider {
    private val specs = listOf(
        DemoTrackSpec(
            id = "demo_1",
            fileName = "ordinary_echoes",
            title = "Midnight Horizon",
            artist = "Axiom Waves",
            album = "Lunar Sessions",
            durationSec = 26,
            chordFrequenciesHz = listOf(220.0, 261.63, 329.63, 392.0),
            topColor = Color.rgb(18, 22, 56),
            bottomColor = Color.rgb(6, 9, 24),
            glowColor = Color.rgb(255, 210, 175),
            dateAddedOffsetMs = 5_000L,
            lyrics = """
                [00:02] Bajo la luna llena empieza la señal
                [00:08] Cada frecuencia vibra en la oscuridad
                [00:14] Sin conexión, el sonido sigue igual
                [00:20] Axiom Player en modo espacial
            """.trimIndent(),
        ),
        DemoTrackSpec(
            id = "demo_2",
            fileName = "neon_velvet",
            title = "Neón Vice",
            artist = "Luna Sintética",
            album = "Afterglow 1989",
            durationSec = 24,
            chordFrequenciesHz = listOf(196.0, 246.94, 293.66, 369.99),
            topColor = Color.rgb(52, 10, 56),
            bottomColor = Color.rgb(11, 9, 20),
            glowColor = Color.rgb(255, 0, 127),
            dateAddedOffsetMs = 4_000L,
            lyrics = """
                [00:02] Luces magenta cruzan el cristal
                [00:08] El pulso analógico vuelve a respirar
                [00:15] Sube la velocidad o cambia el pitch
                [00:20] Deja que el bajo marque el compás
            """.trimIndent(),
        ),
        DemoTrackSpec(
            id = "demo_3",
            fileName = "cobalt_drift",
            title = "Cobalto & Silencio",
            artist = "Kairo Solís",
            album = "Horizonte Azul",
            durationSec = 28,
            chordFrequenciesHz = listOf(174.61, 220.0, 261.63, 349.23),
            topColor = Color.rgb(10, 32, 72),
            bottomColor = Color.rgb(8, 9, 12),
            glowColor = Color.rgb(0, 122, 255),
            dateAddedOffsetMs = 3_000L,
            lyrics = """
                [00:03] Cielo profundo sobre la ciudad
                [00:09] Notas flotando sin mirar atrás
                [00:16] Cada acorde dibuja claridad
                [00:22] Todo en calma al despertar
            """.trimIndent(),
        ),
        DemoTrackSpec(
            id = "demo_4",
            fileName = "sunset_axiom",
            title = "Atardecer en Órbita",
            artist = "Solaris Trio",
            album = "Dunas de Ámbar",
            durationSec = 25,
            chordFrequenciesHz = listOf(246.94, 293.66, 369.99, 440.0),
            topColor = Color.rgb(74, 26, 20),
            bottomColor = Color.rgb(20, 13, 20),
            glowColor = Color.rgb(255, 94, 0),
            dateAddedOffsetMs = 2_000L,
            lyrics = """
                [00:02] Destellos naranjas sobre el mar
                [00:09] La tarde lenta vuelve a sonar
                [00:16] Un eco suave en el reproductor
                [00:21] Hasta que caiga el último sol
            """.trimIndent(),
        ),
        DemoTrackSpec(
            id = "demo_5",
            fileName = "velvet_starlight",
            title = "Estelas de Cristal",
            artist = "Axiom Waves",
            album = "Lunar Sessions",
            durationSec = 22,
            chordFrequenciesHz = listOf(261.63, 329.63, 392.0, 493.88),
            topColor = Color.rgb(24, 42, 68),
            bottomColor = Color.rgb(10, 12, 26),
            glowColor = Color.rgb(148, 226, 255),
            dateAddedOffsetMs = 1_000L,
            lyrics = """
                [00:02] Polvo de estrellas en la habitación
                [00:08] Suena constante la vibración
                [00:14] Prueba los controles y el ecualizador
                [00:19] Todo listo para tu colección
            """.trimIndent(),
        ),
    )

    suspend fun getOrCreateDemoTracks(context: Context): List<AudioTrack> = withContext(Dispatchers.IO) {
        val demoDir = File(context.cacheDir, "demo_library").apply { mkdirs() }
        val baseTime = 1_733_500_000_000L

        specs.mapIndexed { index, spec ->
            val audioFile = File(demoDir, "${spec.fileName}.wav")
            if (!audioFile.exists() || audioFile.length() < 1024L) {
                writeAmbientWav(audioFile, spec.durationSec, spec.chordFrequenciesHz)
            }

            val artFile = File(demoDir, "${spec.fileName}.png")
            if (!artFile.exists() || artFile.length() < 256L) {
                writeCoverBitmap(artFile, spec, seed = index + 1)
            }

            AudioTrack(
                id = spec.id,
                contentUri = Uri.fromFile(audioFile).toString(),
                title = spec.title,
                artist = spec.artist,
                album = spec.album,
                durationMs = spec.durationSec * 1000L,
                albumArtUri = Uri.fromFile(artFile).toString(),
                dateAddedMs = baseTime + spec.dateAddedOffsetMs,
                isDemo = true,
            )
        }
    }

    fun getLyricsForTrack(track: AudioTrack?): String? {
        if (track == null) return null
        val fileName = Uri.parse(track.contentUri).lastPathSegment?.substringBeforeLast('.')
        return specs.firstOrNull {
            it.id == track.id || (fileName != null && it.fileName == fileName)
        }?.lyrics
    }

    private fun writeAmbientWav(
        targetFile: File,
        durationSec: Int,
        frequencies: List<Double>,
    ) {
        val sampleRate = 16_000
        val totalSamples = sampleRate * durationSec
        val dataByteCount = totalSamples * 2
        val byteStream = ByteArrayOutputStream(44 + dataByteCount)

        // Standard 16-bit Mono PCM WAV header
        fun writeAscii(text: String) {
            byteStream.write(text.toByteArray(Charsets.US_ASCII))
        }

        fun writeIntLE(value: Int) {
            byteStream.write(value and 0xFF)
            byteStream.write((value shr 8) and 0xFF)
            byteStream.write((value shr 16) and 0xFF)
            byteStream.write((value shr 24) and 0xFF)
        }

        fun writeShortLE(value: Int) {
            byteStream.write(value and 0xFF)
            byteStream.write((value shr 8) and 0xFF)
        }

        writeAscii("RIFF")
        writeIntLE(36 + dataByteCount)
        writeAscii("WAVE")
        writeAscii("fmt ")
        writeIntLE(16) // PCM chunk size
        writeShortLE(1) // AudioFormat = PCM
        writeShortLE(1) // NumChannels = Mono
        writeIntLE(sampleRate)
        writeIntLE(sampleRate * 2) // ByteRate
        writeShortLE(2) // BlockAlign
        writeShortLE(16) // BitsPerSample
        writeAscii("data")
        writeIntLE(dataByteCount)

        val fadeSamples = sampleRate * 2
        val twoPi = 2.0 * PI
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / sampleRate.toDouble()
            // Gentle slow breathing LFO
            val lfo = 0.72 + 0.28 * sin(twoPi * 0.22 * t)
            var sum = 0.0
            frequencies.forEachIndexed { idx, freq ->
                val phaseMod = 1.0 + 0.002 * sin(twoPi * 0.35 * t + idx)
                sum += sin(twoPi * freq * phaseMod * t) / (idx + 1.0)
            }
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples
                i > totalSamples - fadeSamples -> (totalSamples - i).toDouble() / fadeSamples
                else -> 1.0
            }
            val sampleValue = (sum * 0.24 * lfo * env * 32767.0)
                .toInt()
                .coerceIn(-32767, 32767)
            writeShortLE(sampleValue)
        }

        FileOutputStream(targetFile).use { out ->
            out.write(byteStream.toByteArray())
        }
    }

    private fun writeCoverBitmap(
        targetFile: File,
        spec: DemoTrackSpec,
        seed: Int,
    ) {
        val size = 512
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                size.toFloat(),
                size.toFloat(),
                spec.topColor,
                spec.bottomColor,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)

        // Glowing celestial orb
        val orbX = size * (0.45f + (seed % 3) * 0.06f)
        val orbY = size * 0.42f
        val orbRadius = size * 0.26f
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                orbX,
                orbY,
                orbRadius * 1.45f,
                intArrayOf(
                    Color.argb(175, Color.red(spec.glowColor), Color.green(spec.glowColor), Color.blue(spec.glowColor)),
                    Color.argb(0, Color.red(spec.glowColor), Color.green(spec.glowColor), Color.blue(spec.glowColor)),
                ),
                floatArrayOf(0.35f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(orbX, orbY, orbRadius * 1.45f, glowPaint)

        val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = spec.glowColor
            alpha = 225
        }
        canvas.drawCircle(orbX, orbY, orbRadius * 0.72f, corePaint)

        // Subtle stars
        val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        }
        for (i in 0 until 45) {
            val sx = ((i * 97 + seed * 53) % 480 + 16).toFloat()
            val sy = ((i * 61 + seed * 89) % 380 + 16).toFloat()
            starPaint.alpha = 80 + (i * 37) % 165
            canvas.drawCircle(sx, sy, if (i % 5 == 0) 2.6f else 1.5f, starPaint)
        }

        // Foreground dark horizon silhouette
        val horizonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 8, 8, 16)
        }
        canvas.drawRect(0f, size * 0.78f, size.toFloat(), size.toFloat(), horizonPaint)

        FileOutputStream(targetFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 92, out)
        }
        bitmap.recycle()
    }
}
