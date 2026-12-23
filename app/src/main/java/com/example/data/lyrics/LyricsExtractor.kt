package com.example.data.lyrics

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.example.model.AudioTrack
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LyricLine(
    val timestampMs: Long?,
    val text: String,
) {
    val timeSeconds: Double?
        get() = timestampMs?.let { it / 1000.0 }
}

data class TrackLyricsData(
    val rawText: String = "",
    val lines: List<LyricLine> = emptyList(),
    val isSynced: Boolean = false,
    val isUserSaved: Boolean = false,
    val isLoading: Boolean = false,
)

object LyricsExtractor {
    private val lrcTagRegex = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val metadataTagRegex = Regex("""^\[(ti|ar|al|au|by|offset|length|re|ve):.*]$""", RegexOption.IGNORE_CASE)

    fun parseLyrics(
        rawText: String,
        isUserSaved: Boolean = false,
        isLoading: Boolean = false,
    ): TrackLyricsData {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return TrackLyricsData(isUserSaved = isUserSaved, isLoading = isLoading)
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
                isLoading = isLoading,
            )
        } else {
            TrackLyricsData(
                rawText = trimmed,
                lines = plainLines,
                isSynced = false,
                isUserSaved = isUserSaved,
                isLoading = isLoading,
            )
        }
    }

    suspend fun extractSilently(
        context: Context,
        track: AudioTrack,
    ): String? = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(track.contentUri) }.getOrNull() ?: return@withContext null

        // 1. Companion .lrc file beside local audio file if reachable
        findCompanionLrc(context, uri)?.let { return@withContext it }

        // 2. Seekable scan via FileChannel (handles MP3/ID3v2 > 600KB, M4A trailing moov, WAV trailing id3, FLAC, OGG)
        val fromDescriptor = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    extractFromSeekableChannel(fis.channel)
                }
            }
        }.getOrNull()
        if (!fromDescriptor.isNullOrBlank()) {
            return@withContext fromDescriptor
        }

        // 3. Fallback sequential stream scan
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

    private fun extractFromSeekableChannel(channel: FileChannel): String? {
        val fileSize = channel.size()
        if (fileSize < 12L) return null

        val head = readChannelBytes(channel, 0L, minOf(fileSize, 64L * 1024L).toInt())
        if (head.size < 12) return null

        // 1. ID3v2 header (MP3 / AAC-ADTS / AIFF) — read full ID3 tag up to 8 MB
        if (head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
            val tagSize = syncSafeToInt(head, 6)
            val readLen = minOf(fileSize, (10L + tagSize).coerceIn(10L, 8L * 1024L * 1024L)).toInt()
            val fullTag = readChannelBytes(channel, 0L, readLen)
            parseId3v2Lyrics(fullTag, fullTag.size)?.let { return it }
        }

        // 2. FLAC metadata blocks (skip large PICTURE blocks by seeking block-by-block)
        if (head[0] == 'f'.code.toByte() && head[1] == 'L'.code.toByte() &&
            head[2] == 'a'.code.toByte() && head[3] == 'C'.code.toByte()
        ) {
            extractFlacLyricsFromChannel(channel, fileSize)?.let { return it }
        }

        // 3. RIFF / WAV container — walk chunks (skip huge audio 'data' chunk to inspect trailing 'id3 ')
        if (head[0] == 'R'.code.toByte() && head[1] == 'I'.code.toByte() &&
            head[2] == 'F'.code.toByte() && head[3] == 'F'.code.toByte() &&
            head[8] == 'W'.code.toByte() && head[9] == 'A'.code.toByte() &&
            head[10] == 'V'.code.toByte() && head[11] == 'E'.code.toByte()
        ) {
            extractWavLyricsFromChannel(channel, fileSize)?.let { return it }
        }

        // 4. MP4 / M4A container — walk top-level boxes so 'moov' at end of file is always read
        if (head[4] == 'f'.code.toByte() && head[5] == 't'.code.toByte() &&
            head[6] == 'y'.code.toByte() && head[7] == 'p'.code.toByte()
        ) {
            extractMp4LyricsFromChannel(channel, fileSize)?.let { return it }
        }

        // 5. OGG / Opus / header Vorbis comment fallback
        val oggHead = readChannelBytes(channel, 0L, minOf(fileSize, 600L * 1024L).toInt())
        parseVorbisCommentPattern(oggHead, oggHead.size)?.let { return it }
        parseMp4LyricsAtom(oggHead, oggHead.size)?.let { return it }

        return null
    }

    private fun extractFlacLyricsFromChannel(channel: FileChannel, fileSize: Long): String? {
        var pos = 4L
        var blocksSeen = 0
        while (pos + 4L <= fileSize && blocksSeen < 64) {
            blocksSeen++
            val hdr = readChannelBytes(channel, pos, 4)
            if (hdr.size < 4) break
            val headerByte = hdr[0].toInt() and 0xFF
            val isLast = (headerByte and 0x80) != 0
            val blockType = headerByte and 0x7F
            val blockLen = ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            pos += 4L
            if (blockLen < 0 || pos + blockLen > fileSize) break

            if (blockType == 4 && blockLen <= 2 * 1024 * 1024) {
                val blockBytes = readChannelBytes(channel, pos, blockLen)
                parseVorbisCommentBlock(blockBytes, 0, blockBytes.size)?.let { return it }
            }
            pos += blockLen.toLong()
            if (isLast) break
        }
        return null
    }

    private fun extractWavLyricsFromChannel(channel: FileChannel, fileSize: Long): String? {
        var pos = 12L
        var chunksSeen = 0
        while (pos + 8L <= fileSize && chunksSeen < 128) {
            chunksSeen++
            val hdr = readChannelBytes(channel, pos, 8)
            if (hdr.size < 8) break
            val chunkId = String(hdr, 0, 4, Charsets.US_ASCII)
            val chunkSize = ByteBuffer.wrap(hdr, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            pos += 8L
            if (chunkSize < 0L || pos + chunkSize > fileSize) break

            if ((chunkId.equals("id3 ", ignoreCase = true) || chunkId.equals("ID3 ", ignoreCase = true)) &&
                chunkSize in 10L..(4L * 1024L * 1024L)
            ) {
                val id3Bytes = readChannelBytes(channel, pos, chunkSize.toInt())
                if (id3Bytes.size >= 10 &&
                    id3Bytes[0] == 'I'.code.toByte() &&
                    id3Bytes[1] == 'D'.code.toByte() &&
                    id3Bytes[2] == '3'.code.toByte()
                ) {
                    parseId3v2Lyrics(id3Bytes, id3Bytes.size)?.let { return it }
                }
            } else if (chunkId == "LIST" && chunkSize in 8L..(512L * 1024L)) {
                val listBytes = readChannelBytes(channel, pos, chunkSize.toInt())
                parseVorbisCommentPattern(listBytes, listBytes.size)?.let { return it }
            }

            // RIFF chunks are word-aligned (padded to even byte boundary)
            pos += chunkSize + (chunkSize and 1L)
        }
        return null
    }

    private fun extractMp4LyricsFromChannel(channel: FileChannel, fileSize: Long): String? {
        var pos = 0L
        var boxesSeen = 0
        while (pos + 8L <= fileSize && boxesSeen < 128) {
            boxesSeen++
            val hdr = readChannelBytes(channel, pos, 16)
            if (hdr.size < 8) break
            var boxSize = bigEndianToInt(hdr, 0).toLong() and 0xFFFFFFFFL
            val boxType = String(hdr, 4, 4, Charsets.US_ASCII)
            var headerBytes = 8L
            if (boxSize == 1L && hdr.size >= 16) {
                boxSize = ByteBuffer.wrap(hdr, 8, 8).order(ByteOrder.BIG_ENDIAN).long
                headerBytes = 16L
            } else if (boxSize == 0L) {
                boxSize = fileSize - pos
            }
            if (boxSize < headerBytes || pos + boxSize > fileSize) break

            if (boxType == "moov" && boxSize <= 8L * 1024L * 1024L) {
                val moovBytes = readChannelBytes(channel, pos, boxSize.toInt())
                parseMp4LyricsAtom(moovBytes, moovBytes.size)?.let { return it }
            }
            pos += boxSize
        }
        return null
    }

    private fun readChannelBytes(channel: FileChannel, offset: Long, length: Int): ByteArray {
        if (length <= 0) return ByteArray(0)
        val buffer = ByteBuffer.allocate(length)
        var pos = offset
        while (buffer.hasRemaining()) {
            val read = channel.read(buffer, pos)
            if (read <= 0) break
            pos += read.toLong()
        }
        val actual = buffer.position()
        return if (actual == length) buffer.array() else buffer.array().copyOf(actual)
    }

    private fun extractFromAudioStream(stream: InputStream): String? {
        // Read up to 1.2 MB header chunk safely in memory
        val maxReadBytes = 1200 * 1024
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
        var fallbackTxxx: String? = null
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
            } else if (frameId == "TXXX" && fallbackTxxx == null) {
                fallbackTxxx = decodeTxxxLyricsFrame(bytes, pos, pos + frameSize)
            }

            pos += frameSize
        }

        return fallbackUslt ?: fallbackTxxx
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

    private fun decodeTxxxLyricsFrame(bytes: ByteArray, start: Int, end: Int): String? {
        if (end - start < 4) return null
        val encoding = bytes[start].toInt() and 0xFF
        val charset = id3Charset(encoding)
        val isUtf16 = encoding == 1 || encoding == 2
        val descEnd = findNullTerminator(bytes, start + 1, end, isUtf16)
        if (descEnd < 0) return null
        val desc = String(bytes, start + 1, descEnd - (start + 1), charset)
            .replace("\uFEFF", "")
            .trim()
            .uppercase(Locale.US)
        if (desc != "LYRICS" && desc != "UNSYNCEDLYRICS" && desc != "SYNCEDLYRICS") {
            return null
        }
        val valueStart = descEnd + if (isUtf16) 2 else 1
        if (valueStart >= end) return null
        return String(bytes, valueStart, end - valueStart, charset)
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
                parseVorbisCommentBlock(bytes, pos, pos + blockLen)?.let { return it }
            }
            pos += blockLen
            if (isLast) break
        }
        return null
    }

    private fun parseVorbisCommentBlock(bytes: ByteArray, start: Int, end: Int): String? {
        var p = start
        if (p + 4 > end) return null
        val vendorLen = ByteBuffer.wrap(bytes, p, 4).order(ByteOrder.LITTLE_ENDIAN).int
        p += 4 + vendorLen.coerceAtLeast(0)
        if (p + 4 > end) return null
        val commentCount = ByteBuffer.wrap(bytes, p, 4).order(ByteOrder.LITTLE_ENDIAN).int
        p += 4

        var unsyncedFallback: String? = null
        for (i in 0 until commentCount.coerceAtMost(256)) {
            if (p + 4 > end) break
            val len = ByteBuffer.wrap(bytes, p, 4).order(ByteOrder.LITTLE_ENDIAN).int
            p += 4
            if (len < 0 || p + len > end) break
            val comment = String(bytes, p, len, Charsets.UTF_8)
            p += len
            val eqIdx = comment.indexOf('=')
            if (eqIdx > 0) {
                val key = comment.substring(0, eqIdx).uppercase(Locale.US)
                val value = comment.substring(eqIdx + 1).trim().takeIf { it.isNotEmpty() }
                if (value != null) {
                    if (key == "SYNCEDLYRICS" || key == "LYRICS") {
                        return value
                    } else if (key == "UNSYNCEDLYRICS" && unsyncedFallback == null) {
                        unsyncedFallback = value
                    }
                }
            }
        }
        return unsyncedFallback
    }

    private fun parseMp4LyricsAtom(bytes: ByteArray, length: Int): String? {
        // Look for ©lyr (0xA9, 'l', 'y', 'r') followed shortly by 'data' atom
        val target = byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte())
        for (i in 4 until length - 20) {
            if (bytes[i] == target[0] && bytes[i + 1] == target[1] &&
                bytes[i + 2] == target[2] && bytes[i + 3] == target[3]
            ) {
                if (i + 20 <= length &&
                    bytes[i + 8] == 'd'.code.toByte() &&
                    bytes[i + 9] == 'a'.code.toByte() &&
                    bytes[i + 10] == 't'.code.toByte() &&
                    bytes[i + 11] == 'a'.code.toByte()
                ) {
                    val dataSize = bigEndianToInt(bytes, i + 4)
                    val typeFlag = bigEndianToInt(bytes, i + 12)
                    val charset = if (typeFlag == 2) Charsets.UTF_16BE else Charsets.UTF_8
                    val textStart = i + 20
                    val textEnd = minOf(length, i + 4 + dataSize)
                    if (textEnd > textStart) {
                        return String(bytes, textStart, textEnd - textStart, charset)
                            .trim()
                            .takeIf { it.isNotEmpty() }
                    }
                }
            }
        }
        return null
    }

    private fun parseVorbisCommentPattern(bytes: ByteArray, length: Int): String? {
        val prefixes = listOf("SYNCEDLYRICS=", "LYRICS=", "UNSYNCEDLYRICS=")
        for (needleStr in prefixes) {
            val needle = needleStr.toByteArray(Charsets.US_ASCII)
            for (i in 4 until length - needle.size) {
                var match = true
                for (j in needle.indices) {
                    val b = bytes[i + j].toInt() and 0xFF
                    val upperByte = if (b in 'a'.code..'z'.code) b - 32 else b
                    if (upperByte != (needle[j].toInt() and 0xFF)) {
                        match = false
                        break
                    }
                }
                if (match && i >= 4) {
                    val commentLen = ByteBuffer.wrap(bytes, i - 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
                    if (commentLen in (needle.size + 1)..100_000 && i - 4 + 4 + commentLen <= length) {
                        val raw = String(bytes, i + needle.size, commentLen - needle.size, Charsets.UTF_8)
                        raw.trim().takeIf { it.isNotEmpty() }?.let { return it }
                    }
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
