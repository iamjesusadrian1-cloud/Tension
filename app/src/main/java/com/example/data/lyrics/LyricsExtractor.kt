package com.example.data.lyrics

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.example.data.demo.DemoLibraryProvider
import com.example.model.AudioTrack
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LyricLine(
    val timestampMs: Long?,
    val text: String,
)

data class TrackLyricsData(
    val rawText: String = "",
    val lines: List<LyricLine> = emptyList(),
    val isSynced: Boolean = false,
    val isUserSaved: Boolean = false,
)

object LyricsExtractor {
    private val lrcTagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val metadataTagRegex = Regex("""^\[(ti|ar|al|au|by|offset|length|re|ve):.*]$""", RegexOption.IGNORE_CASE)

    fun parseLyrics(rawText: String, isUserSaved: Boolean = false): TrackLyricsData {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return TrackLyricsData(isUserSaved = isUserSaved)
        }

        val syncedLines = mutableListOf<LyricLine>()
        val plainLines = mutableListOf<LyricLine>()

        trimmed.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || metadataTagRegex.matches(line)) return@forEach

            val matches = lrcTagRegex.findAll(line).toList()
            if (matches.isNotEmpty()) {
                val lyricContent = line.replace(lrcTagRegex, "").trim()
                if (lyricContent.isNotEmpty()) {
                    matches.forEach { match ->
                        val min = match.groupValues[1].toLongOrNull() ?: 0L
                        val sec = match.groupValues[2].toLongOrNull() ?: 0L
                        val fracStr = match.groupValues[3]
                        val fracMs = when (fracStr.length) {
                            0 -> 0L
                            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                            else -> (fracStr.take(3).toLongOrNull() ?: 0L)
                        }
                        val totalMs = min * 60_000L + sec * 1000L + fracMs
                        syncedLines.add(LyricLine(timestampMs = totalMs, text = lyricContent))
                    }
                }
            } else {
                plainLines.add(LyricLine(timestampMs = null, text = line))
            }
        }

        return if (syncedLines.isNotEmpty()) {
            TrackLyricsData(
                rawText = trimmed,
                lines = syncedLines.sortedBy { it.timestampMs ?: 0L },
                isSynced = true,
                isUserSaved = isUserSaved,
            )
        } else {
            TrackLyricsData(
                rawText = trimmed,
                lines = plainLines,
                isSynced = false,
                isUserSaved = isUserSaved,
            )
        }
    }

    suspend fun extractSilently(
        context: Context,
        track: AudioTrack,
    ): String? = withContext(Dispatchers.IO) {
        // 1. Demo tracks
        DemoLibraryProvider.getLyricsForTrack(track)?.let { return@withContext it }

        val uri = runCatching { Uri.parse(track.contentUri) }.getOrNull() ?: return@withContext null

        // 2. Companion .lrc file beside local audio file if reachable
        findCompanionLrc(context, uri)?.let { return@withContext it }

        // 3. Internal audio container tag scan (ID3v2 SYLT/USLT, FLAC Vorbis, M4A ©lyr)
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                extractFromAudioStream(stream)
            }
        }.getOrNull()
    }

    private fun findCompanionLrc(context: Context, uri: Uri): String? {
        val filePath = when (uri.scheme) {
            "file" -> uri.path
            "content" -> queryLegacyFilePath(context, uri)
            else -> null
        } ?: return null

        val audioFile = File(filePath)
        val parent = audioFile.parentFile ?: return null
        val lrcFile = File(parent, "${audioFile.nameWithoutExtension}.lrc")
        if (!lrcFile.exists() || !lrcFile.canRead() || lrcFile.length() > 512_000L) {
            return null
        }
        return runCatching {
            lrcFile.readText(Charsets.UTF_8).takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun queryLegacyFilePath(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Audio.Media.DATA),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun extractFromAudioStream(stream: InputStream): String? {
        // Read up to 600 KB header chunk safely in memory
        val maxReadBytes = 600 * 1024
        val buffer = ByteArray(maxReadBytes)
        var totalRead = 0
        while (totalRead < maxReadBytes) {
            val read = stream.read(buffer, totalRead, maxReadBytes - totalRead)
            if (read <= 0) break
            totalRead += read
        }
        if (totalRead < 12) return null

        // Check MP3 ID3v2
        if (buffer[0] == 'I'.code.toByte() && buffer[1] == 'D'.code.toByte() && buffer[2] == '3'.code.toByte()) {
            parseId3v2Lyrics(buffer, totalRead)?.let { return it }
        }

        // Check FLAC Vorbis Comment
        if (buffer[0] == 'f'.code.toByte() && buffer[1] == 'L'.code.toByte() &&
            buffer[2] == 'a'.code.toByte() && buffer[3] == 'C'.code.toByte()
        ) {
            parseFlacLyrics(buffer, totalRead)?.let { return it }
        }

        // Check MP4/M4A ©lyr atom or Vorbis LYRICS= inside header bytes
        parseMp4LyricsAtom(buffer, totalRead)?.let { return it }
        parseVorbisCommentPattern(buffer, totalRead)?.let { return it }

        return null
    }

    private fun parseId3v2Lyrics(bytes: ByteArray, length: Int): String? {
        if (length < 10) return null
        val majorVersion = bytes[3].toInt() and 0xFF
        val flags = bytes[5].toInt() and 0xFF
        val tagSize = syncSafeToInt(bytes, 6)
        val tagEnd = minOf(length, 10 + tagSize)
        var pos = 10

        // Skip extended header if present
        if ((flags and 0x40) != 0 && pos + 4 <= tagEnd) {
            val extSize = if (majorVersion >= 4) syncSafeToInt(bytes, pos) else bigEndianToInt(bytes, pos)
            pos += extSize
        }

        var fallbackUslt: String? = null
        while (pos + 10 <= tagEnd) {
            val frameId = String(bytes, pos, 4, Charsets.US_ASCII)
            if (frameId.all { it == '\u0000' }) break

            val frameSize = if (majorVersion >= 4) {
                syncSafeToInt(bytes, pos + 4)
            } else {
                bigEndianToInt(bytes, pos + 4)
            }
            pos += 10
            if (frameSize <= 0 || pos + frameSize > tagEnd) break

            if (frameId == "SYLT") {
                decodeSyltFrame(bytes, pos, pos + frameSize)?.let { return it }
            } else if (frameId == "USLT" && fallbackUslt == null) {
                fallbackUslt = decodeUsltFrame(bytes, pos, pos + frameSize)
            }

            pos += frameSize
        }

        return fallbackUslt
    }

    private fun decodeSyltFrame(bytes: ByteArray, start: Int, end: Int): String? {
        if (end - start < 7) return null
        val encoding = bytes[start].toInt() and 0xFF
        val timeFormat = bytes[start + 4].toInt() and 0xFF
        if (timeFormat != 2) return null // 2 = milliseconds

        var cursor = start + 6 // skip encoding(1), lang(3), timeFormat(1), contentType(1)
        val charset = id3Charset(encoding)
        val isUtf16 = encoding == 1 || encoding == 2

        // Skip content descriptor terminated by null
        cursor = skipNullTerminated(bytes, cursor, end, isUtf16)
        if (cursor >= end) return null

        val builder = StringBuilder()
        while (cursor < end) {
            val textStart = cursor
            val nextNull = findNullTerminator(bytes, cursor, end, isUtf16)
            if (nextNull < 0) break
            val lineText = String(bytes, textStart, nextNull - textStart, charset)
                .replace("\uFEFF", "")
                .trim()
            val afterNull = nextNull + if (isUtf16) 2 else 1
            if (afterNull + 4 > end) break
            val timestampMs = bigEndianToInt(bytes, afterNull).toLong() and 0xFFFFFFFFL
            cursor = afterNull + 4

            if (lineText.isNotEmpty()) {
                val mins = timestampMs / 60_000L
                val secs = (timestampMs % 60_000L) / 1000L
                val hundredths = (timestampMs % 1000L) / 10L
                builder.append(
                    String.format(Locale.US, "[%02d:%02d.%02d]%s\n", mins, secs, hundredths, lineText),
                )
            }
        }
        return builder.toString().trim().takeIf { it.isNotEmpty() }
    }

    private fun decodeUsltFrame(bytes: ByteArray, start: Int, end: Int): String? {
        if (end - start < 5) return null
        val encoding = bytes[start].toInt() and 0xFF
        val charset = id3Charset(encoding)
        val isUtf16 = encoding == 1 || encoding == 2
        val textStart = skipNullTerminated(bytes, start + 4, end, isUtf16)
        if (textStart >= end) return null
        return String(bytes, textStart, end - textStart, charset)
            .replace("\uFEFF", "")
            .trimEnd('\u0000')
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    private fun parseFlacLyrics(bytes: ByteArray, length: Int): String? {
        var pos = 4
        while (pos + 4 <= length) {
            val header = bytes[pos].toInt() and 0xFF
            val isLast = (header and 0x80) != 0
            val blockType = header and 0x7F
            val blockLen = ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos + 3].toInt() and 0xFF)
            pos += 4
            if (blockLen < 0 || pos + blockLen > length) break

            if (blockType == 4) { // VORBIS_COMMENT
                var p = pos
                if (p + 4 > pos + blockLen) break
                val vendorLen = ByteBuffer.wrap(bytes, p, 4).order(ByteOrder.LITTLE_ENDIAN).int
                p += 4 + vendorLen.coerceAtLeast(0)
                if (p + 4 > pos + blockLen) break
                val commentCount = ByteBuffer.wrap(bytes, p, 4).order(ByteOrder.LITTLE_ENDIAN).int
                p += 4
                for (i in 0 until commentCount.coerceAtMost(256)) {
                    if (p + 4 > pos + blockLen) break
                    val len = ByteBuffer.wrap(bytes, p, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    p += 4
                    if (len < 0 || p + len > pos + blockLen) break
                    val comment = String(bytes, p, len, Charsets.UTF_8)
                    p += len
                    val eqIdx = comment.indexOf('=')
                    if (eqIdx > 0) {
                        val key = comment.substring(0, eqIdx).uppercase(Locale.US)
                        if (key == "LYRICS" || key == "UNSYNCEDLYRICS") {
                            return comment.substring(eqIdx + 1).trim().takeIf { it.isNotEmpty() }
                        }
                    }
                }
            }
            pos += blockLen
            if (isLast) break
        }
        return null
    }

    private fun parseMp4LyricsAtom(bytes: ByteArray, length: Int): String? {
        // Look for ©lyr (0xA9, 'l', 'y', 'r') followed shortly by 'data' atom
        val target = byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte())
        for (i in 4 until length - 20) {
            if (bytes[i] == target[0] && bytes[i + 1] == target[1] &&
                bytes[i + 2] == target[2] && bytes[i + 3] == target[3]
            ) {
                // Check for 'data' sub-atom at i+8
                if (i + 20 <= length &&
                    bytes[i + 8] == 'd'.code.toByte() &&
                    bytes[i + 9] == 'a'.code.toByte() &&
                    bytes[i + 10] == 't'.code.toByte() &&
                    bytes[i + 11] == 'a'.code.toByte()
                ) {
                    val dataSize = bigEndianToInt(bytes, i + 4)
                    val textStart = i + 20
                    val textEnd = minOf(length, i + 4 + dataSize)
                    if (textEnd > textStart) {
                        return String(bytes, textStart, textEnd - textStart, Charsets.UTF_8)
                            .trim()
                            .takeIf { it.isNotEmpty() }
                    }
                }
            }
        }
        return null
    }

    private fun parseVorbisCommentPattern(bytes: ByteArray, length: Int): String? {
        val needle = "LYRICS=".toByteArray(Charsets.US_ASCII)
        for (i in 4 until length - needle.size) {
            var match = true
            for (j in needle.indices) {
                if (bytes[i + j] != needle[j]) {
                    match = false
                    break
                }
            }
            if (match && i >= 4) {
                val commentLen = ByteBuffer.wrap(bytes, i - 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                if (commentLen in 8..100_000 && i - 4 + 4 + commentLen <= length) {
                    val raw = String(bytes, i + needle.size, commentLen - needle.size, Charsets.UTF_8)
                    return raw.trim().takeIf { it.isNotEmpty() }
                }
            }
        }
        return null
    }

    private fun id3Charset(encoding: Int): Charset = when (encoding) {
        0 -> Charsets.ISO_8859_1
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        else -> Charsets.UTF_8
    }

    private fun skipNullTerminated(bytes: ByteArray, start: Int, end: Int, isUtf16: Boolean): Int {
        val idx = findNullTerminator(bytes, start, end, isUtf16)
        return if (idx < 0) end else idx + if (isUtf16) 2 else 1
    }

    private fun findNullTerminator(bytes: ByteArray, start: Int, end: Int, isUtf16: Boolean): Int {
        var i = start
        if (isUtf16) {
            while (i + 1 < end) {
                if (bytes[i] == 0.toByte() && bytes[i + 1] == 0.toByte()) return i
                i += 2
            }
        } else {
            while (i < end) {
                if (bytes[i] == 0.toByte()) return i
                i++
            }
        }
        return -1
    }

    private fun syncSafeToInt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)
    }

    private fun bigEndianToInt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }
}
