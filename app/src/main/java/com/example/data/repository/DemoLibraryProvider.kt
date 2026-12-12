package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import com.example.data.local.PlaylistSummary
import com.example.model.AudioTrack
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object DemoLibraryProvider {

    private data class DemoSpec(
        val id: String,
        val fileName: String,
        val title: String,
        val artist: String,
        val album: String,
        val durationSec: Int,
        val rootFreqHz: Double,
        val fifthFreqHz: Double,
        val colorTop: Int,
        val colorBottom: Int,
        val dateAddedOffsetSec: Long,
    )

    private val specs = listOf(
        DemoSpec(
            id = "demo_kevin_paris",
            fileName = "demo_paris_texas.wav",
            title = "Paris Texas (Demo)",
            artist = "Kevin Kaarl",
            album = "Paris Texas",
            durationSec = 22,
            rootFreqHz = 220.0,
            fifthFreqHz = 329.63,
            colorTop = 0xFF3A4E7A.toInt(),
            colorBottom = 0xFF141829.toInt(),
            dateAddedOffsetSec = 700L,
        ),
        DemoSpec(
            id = "demo_kevin_sanlucas",
            fileName = "demo_san_lucas.wav",
            title = "San Lucas (Demo)",
            artist = "Kevin Kaarl",
            album = "Hasta el Fin del Mundo",
            durationSec = 20,
            rootFreqHz = 246.94,
            fifthFreqHz = 369.99,
            colorTop = 0xFF6B3E52.toInt(),
            colorBottom = 0xFF1C131D.toInt(),
            dateAddedOffsetSec = 600L,
        ),
        DemoSpec(
            id = "demo_ed_fuentes",
            fileName = "demo_fuentes_de_ortiz.wav",
            title = "Fuentes de Ortiz (Demo)",
            artist = "Ed Maverick",
            album = "Mix pa Llorar en tu Cuarto",
            durationSec = 24,
            rootFreqHz = 196.0,
            fifthFreqHz = 293.66,
            colorTop = 0xFF7A5638.toInt(),
            colorBottom = 0xFF1D1612.toInt(),
            dateAddedOffsetSec = 500L,
        ),
        DemoSpec(
            id = "demo_ed_acurrucar",
            fileName = "demo_acurrucar.wav",
            title = "Acurrucar (Demo)",
            artist = "Ed Maverick",
            album = "Mix pa Llorar en tu Cuarto",
            durationSec = 19,
            rootFreqHz = 261.63,
            fifthFreqHz = 392.0,
            colorTop = 0xFF4F6457.toInt(),
            colorBottom = 0xFF141C18.toInt(),
            dateAddedOffsetSec = 400L,
        ),
        DemoSpec(
            id = "demo_zoe_sone",
            fileName = "demo_sone.wav",
            title = "Soñé (Demo)",
            artist = "Zoé",
            album = "MTV Unplugged",
            durationSec = 21,
            rootFreqHz = 293.66,
            fifthFreqHz = 440.0,
            colorTop = 0xFF5D3A82.toInt(),
            colorBottom = 0xFF181124.toInt(),
            dateAddedOffsetSec = 300L,
        ),
        DemoSpec(
            id = "demo_natalia_raiz",
            fileName = "demo_hasta_la_raiz.wav",
            title = "Hasta la Raíz (Demo)",
            artist = "Natalia Lafourcade",
            album = "Hasta la Raíz",
            durationSec = 23,
            rootFreqHz = 233.08,
            fifthFreqHz = 349.23,
            colorTop = 0xFF7D3B4C.toInt(),
            colorBottom = 0xFF1E1216.toInt(),
            dateAddedOffsetSec = 200L,
        ),
    )

    const val DEMO_PLAYLIST_INDIE_ID = -101L
    const val DEMO_PLAYLIST_ACOUSTIC_ID = -102L

    suspend fun loadDemoTracks(context: Context): List<AudioTrack> = withContext(Dispatchers.IO) {
        val audioDir = File(context.filesDir, "demo_audio").apply { mkdirs() }
        val artDir = File(context.filesDir, "demo_art").apply { mkdirs() }
        val baseTime = 1_730_000_000_000L

        specs.map { spec ->
            val audioFile = File(audioDir, spec.fileName)
            if (!audioFile.exists() || audioFile.length() < 1024L) {
                writeAmbientToneWav(
                    target = audioFile,
                    durationSec = spec.durationSec,
                    rootHz = spec.rootFreqHz,
                    fifthHz = spec.fifthFreqHz,
                )
            }
            val artFile = File(artDir, "${spec.id}.png")
            if (!artFile.exists() || artFile.length() < 512L) {
                writeDemoArtwork(
                    target = artFile,
                    topColor = spec.colorTop,
                    bottomColor = spec.colorBottom,
                    initial = spec.artist.firstOrNull()?.uppercaseChar()?.toString() ?: "A",
                )
            }
            AudioTrack(
                id = spec.id,
                contentUri = Uri.fromFile(audioFile).toString(),
                title = spec.title,
                artist = spec.artist,
                album = spec.album,
                durationMs = spec.durationSec * 1000L,
                albumArtUri = Uri.fromFile(artFile).toString(),
                dateAddedMs = baseTime + spec.dateAddedOffsetSec * 1000L,
            )
        }
    }

    fun getDemoPlaylistSummaries(): List<PlaylistSummary> {
        val now = 1_730_000_000_000L
        return listOf(
            PlaylistSummary(
                id = DEMO_PLAYLIST_INDIE_ID,
                name = "Demo: Indie Folk",
                createdAt = now,
                trackCount = 4,
            ),
            PlaylistSummary(
                id = DEMO_PLAYLIST_ACOUSTIC_ID,
                name = "Demo: Noche Acústica",
                createdAt = now - 60_000L,
                trackCount = 3,
            ),
        )
    }

    fun getDemoTracksForPlaylist(playlistId: Long, demoTracks: List<AudioTrack>): List<AudioTrack> {
        return when (playlistId) {
            DEMO_PLAYLIST_INDIE_ID -> demoTracks.take(4)
            DEMO_PLAYLIST_ACOUSTIC_ID -> demoTracks.drop(3).ifEmpty { demoTracks.take(3) }
            else -> emptyList()
        }
    }

    private fun writeAmbientToneWav(
        target: File,
        durationSec: Int,
        rootHz: Double,
        fifthHz: Double,
    ) {
        val sampleRate = 22_050
        val numSamples = sampleRate * durationSec
        val dataSize = numSamples * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataSize)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // mono
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(dataSize)
        }.array()

        val pcmBuffer = ByteArray(dataSize)
        for (i in 0 until numSamples) {
            val t = i.toDouble() / sampleRate
            // Gentle fade in/out + warm ambient modulation
            val fadeIn = (t / 1.2).coerceIn(0.0, 1.0)
            val fadeOut = ((durationSec - t) / 1.5).coerceIn(0.0, 1.0)
            val pulse = 0.65 + 0.35 * sin(2.0 * PI * 0.35 * t)
            val wave = 0.55 * sin(2.0 * PI * rootHz * t) + 0.30 * sin(2.0 * PI * fifthHz * t)
            val sample = (wave * pulse * fadeIn * fadeOut * 6500.0).toInt().coerceIn(-32767, 32767)
            val idx = i * 2
            pcmBuffer[idx] = (sample and 0xFF).toByte()
            pcmBuffer[idx + 1] = ((sample shr 8) and 0xFF).toByte()
        }

        FileOutputStream(target).use { fos ->
            fos.write(header)
            fos.write(pcmBuffer)
        }
    }

    private fun writeDemoArtwork(
        target: File,
        topColor: Int,
        bottomColor: Int,
        initial: String,
    ) {
        val size = 320
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                size.toFloat(),
                size.toFloat(),
                topColor,
                bottomColor,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            color = Color.argb(70, 255, 255, 255)
        }
        canvas.drawCircle(size / 2f, size / 2f, size * 0.30f, ringPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 255, 255, 255)
            textSize = 96f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val y = size / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(initial, size / 2f, y, textPaint)

        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 90, baos)
        bmp.recycle()
        target.writeBytes(baos.toByteArray())
    }
}
