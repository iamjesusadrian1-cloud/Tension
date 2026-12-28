package com.example.data.lyrics

import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import com.example.model.AudioTrack
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface AudioMetadataWriteResult {
    data object EmbeddedInMp3 : AudioMetadataWriteResult
    data object UnsupportedFormat : AudioMetadataWriteResult
    data object SavedAppOnly : AudioMetadataWriteResult
    data class NeedsWritePermission(val intentSender: IntentSender) : AudioMetadataWriteResult
    data class Error(val message: String) : AudioMetadataWriteResult
}

/**
 * Updates embedded ID3v2 (v2.3/v2.4) TIT2/TPE1 frames — and any existing ID3v1 tail —
 * in MP3 files while preserving all other frames (cover art, lyrics, album, comments, etc.).
 * Reuses the scoped-storage write/permission pipeline from [AudioTagLyricsWriter].
 */
object AudioTagMetadataWriter {

    private const val MAX_ID3V2_TAG_BYTES = 16 * 1024 * 1024
    private const val ID3V1_TAG_SIZE = 128
    private const val ID3V1_FIELD_SIZE = 30

    suspend fun writeTitleAndArtist(
        context: Context,
        track: AudioTrack,
        newTitle: String,
        newArtist: String?,
    ): AudioMetadataWriteResult = withContext(Dispatchers.IO) {
        val cleanTitle = newTitle.trim()
        if (cleanTitle.isEmpty()) return@withContext AudioMetadataWriteResult.SavedAppOnly
        val cleanArtist = newArtist?.trim()?.takeIf { it.isNotEmpty() }

        val uri = runCatching { Uri.parse(track.contentUri) }.getOrNull()
            ?: return@withContext AudioMetadataWriteResult.SavedAppOnly

        if (uri.scheme != "file" && uri.scheme != "content") {
            return@withContext AudioMetadataWriteResult.SavedAppOnly
        }

        val probeBytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buf = ByteArray(16)
                val read = stream.read(buf)
                if (read > 0) buf.copyOf(read) else ByteArray(0)
            }
        }.getOrNull() ?: return@withContext AudioMetadataWriteResult.SavedAppOnly

        val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
        if (!AudioTagLyricsWriter.isMp3Audio(probeBytes, mimeType, uri)) {
            return@withContext AudioMetadataWriteResult.UnsupportedFormat
        }

        val tempOutFile = File(context.cacheDir, "mp3_meta_${System.currentTimeMillis()}.tmp")
        try {
            val built = buildUpdatedMp3File(
                context = context,
                uri = uri,
                newTitle = cleanTitle,
                newArtist = cleanArtist,
                outFile = tempOutFile,
            )
            if (!built) {
                return@withContext AudioMetadataWriteResult.SavedAppOnly
            }

            updateId3v1TailIfPresent(
                file = tempOutFile,
                newTitle = cleanTitle,
                newArtist = cleanArtist,
            )

            return@withContext when (val commit = AudioTagLyricsWriter.commitTempFileToUri(context, uri, tempOutFile)) {
                AudioLyricsWriteResult.EmbeddedInMp3 -> {
                    syncMediaStoreColumns(context, uri, cleanTitle, cleanArtist)
                    AudioMetadataWriteResult.EmbeddedInMp3
                }
                AudioLyricsWriteResult.SavedAppOnly -> AudioMetadataWriteResult.SavedAppOnly
                is AudioLyricsWriteResult.NeedsWritePermission ->
                    AudioMetadataWriteResult.NeedsWritePermission(commit.intentSender)
                is AudioLyricsWriteResult.Error -> AudioMetadataWriteResult.Error(commit.message)
            }
        } catch (securityException: SecurityException) {
            val sender = AudioTagLyricsWriter.extractPermissionSender(context, uri, securityException)
            if (sender != null) {
                AudioMetadataWriteResult.NeedsWritePermission(sender)
            } else {
                AudioMetadataWriteResult.SavedAppOnly
            }
        } catch (t: Throwable) {
            AudioMetadataWriteResult.Error(t.message ?: "No se pudo actualizar la metadata del archivo MP3")
        } finally {
            runCatching { tempOutFile.delete() }
        }
    }

    private fun buildUpdatedMp3File(
        context: Context,
        uri: Uri,
        newTitle: String,
        newArtist: String?,
        outFile: File,
    ): Boolean {
        val headerProbe = context.contentResolver.openInputStream(uri)?.use { stream ->
            val hdr = ByteArray(10)
            val n = stream.read(hdr)
            if (n == 10) hdr else null
        }

        var originalTagTotalSize = 0
        var originalPayloadSize = 0
        var hasFooter = false
        var targetMajorVersion = 3
        val preservedFrames = ByteArrayOutputStream()
        val replacedFrameIds = buildSet {
            add("TIT2")
            if (newArtist != null) add("TPE1")
        }

        if (headerProbe != null &&
            headerProbe[0] == 'I'.code.toByte() &&
            headerProbe[1] == 'D'.code.toByte() &&
            headerProbe[2] == '3'.code.toByte()
        ) {
            val major = headerProbe[3].toInt() and 0xFF
            val flags = headerProbe[5].toInt() and 0xFF
            val payloadSize = AudioTagLyricsWriter.syncSafeToInt(headerProbe, 6)
            if (payloadSize < 0 || payloadSize > MAX_ID3V2_TAG_BYTES) {
                return false
            }
            // Bail out cleanly if global unsynchronisation is set so binary frames (e.g. APIC) stay intact.
            if ((flags and 0x80) != 0) {
                return false
            }

            hasFooter = major == 4 && (flags and 0x10) != 0
            originalPayloadSize = payloadSize
            originalTagTotalSize = 10 + payloadSize + if (hasFooter) 10 else 0

            if (major == 3 || major == 4) {
                targetMajorVersion = major
                val tagBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                    AudioTagLyricsWriter.readExactBytes(stream, 10 + payloadSize)
                }
                if (tagBytes != null && tagBytes.size >= 10) {
                    collectPreservedFrames(
                        tagBytes = tagBytes,
                        majorVersion = major,
                        flags = flags,
                        excludedIds = replacedFrameIds,
                        output = preservedFrames,
                    )
                }
            } else {
                // Upgrade older ID3v2.2 header to ID3v2.3 while leaving the audio stream intact.
                targetMajorVersion = 3
            }
        }

        val tit2Frame = encodeTextFrame(frameId = "TIT2", text = newTitle, majorVersion = targetMajorVersion)
        val tpe1Frame = if (newArtist != null) {
            encodeTextFrame(frameId = "TPE1", text = newArtist, majorVersion = targetMajorVersion)
        } else {
            ByteArray(0)
        }

        val framesBytes = ByteArrayOutputStream().apply {
            write(preservedFrames.toByteArray())
            write(tit2Frame)
            write(tpe1Frame)
        }.toByteArray()

        // Preserve existing audio offset when the updated frames fit inside the original tag space.
        val paddingSize = if (originalTagTotalSize > 0 && !hasFooter && framesBytes.size <= originalPayloadSize) {
            originalPayloadSize - framesBytes.size
        } else {
            512
        }

        val totalTagPayloadSize = framesBytes.size + paddingSize
        val tagHeader = ByteArray(10).apply {
            this[0] = 'I'.code.toByte()
            this[1] = 'D'.code.toByte()
            this[2] = '3'.code.toByte()
            this[3] = targetMajorVersion.toByte()
            this[4] = 0
            this[5] = 0
            AudioTagLyricsWriter.writeSyncSafeInt(this, 6, totalTagPayloadSize)
        }

        context.contentResolver.openInputStream(uri)?.use { input ->
            AudioTagLyricsWriter.skipFully(input, originalTagTotalSize.toLong())
            FileOutputStream(outFile, false).use { output ->
                output.write(tagHeader)
                output.write(framesBytes)
                if (paddingSize > 0) {
                    output.write(ByteArray(paddingSize))
                }
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                }
                output.fd.sync()
            }
        } ?: return false

        return true
    }

    private fun collectPreservedFrames(
        tagBytes: ByteArray,
        majorVersion: Int,
        flags: Int,
        excludedIds: Set<String>,
        output: ByteArrayOutputStream,
    ) {
        val tagEnd = tagBytes.size
        var pos = 10
        if ((flags and 0x40) != 0 && pos + 4 <= tagEnd) {
            val extSize = if (majorVersion >= 4) {
                AudioTagLyricsWriter.syncSafeToInt(tagBytes, pos)
            } else {
                // ID3v2.3 extended header size excludes the 4-byte size field itself.
                4 + AudioTagLyricsWriter.bigEndianToInt(tagBytes, pos)
            }
            pos += extSize.coerceAtLeast(4)
        }

        while (pos + 10 <= tagEnd) {
            val frameIdBytes = tagBytes.copyOfRange(pos, pos + 4)
            if (frameIdBytes.all { it == 0.toByte() }) break
            val frameId = String(frameIdBytes, Charsets.US_ASCII)
            if (!frameId.all { it in 'A'..'Z' || it in '0'..'9' }) break

            val frameSize = if (majorVersion >= 4) {
                AudioTagLyricsWriter.syncSafeToInt(tagBytes, pos + 4)
            } else {
                AudioTagLyricsWriter.bigEndianToInt(tagBytes, pos + 4)
            }
            if (frameSize <= 0 || pos + 10 + frameSize > tagEnd) break

            if (frameId !in excludedIds) {
                output.write(tagBytes, pos, 10 + frameSize)
            }
            pos += 10 + frameSize
        }
    }

    private fun encodeTextFrame(
        frameId: String,
        text: String,
        majorVersion: Int,
    ): ByteArray {
        val payload = ByteArrayOutputStream()
        if (majorVersion >= 4) {
            payload.write(0x03) // UTF-8
            payload.write(text.toByteArray(Charsets.UTF_8))
        } else {
            payload.write(0x01) // UTF-16 with BOM
            payload.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
            payload.write(text.toByteArray(Charsets.UTF_16LE))
        }
        return AudioTagLyricsWriter.wrapFrame(
            frameId = frameId,
            payload = payload.toByteArray(),
            majorVersion = majorVersion,
        )
    }

    private fun updateId3v1TailIfPresent(
        file: File,
        newTitle: String,
        newArtist: String?,
    ) {
        if (file.length() < ID3V1_TAG_SIZE) return
        runCatching {
            RandomAccessFile(file, "rw").use { raf ->
                val tagStart = raf.length() - ID3V1_TAG_SIZE
                raf.seek(tagStart)
                val header = ByteArray(3)
                raf.readFully(header)
                if (header[0] == 'T'.code.toByte() &&
                    header[1] == 'A'.code.toByte() &&
                    header[2] == 'G'.code.toByte()
                ) {
                    raf.seek(tagStart + 3)
                    raf.write(toFixedLatin1Field(newTitle))
                    if (newArtist != null) {
                        raf.seek(tagStart + 3 + ID3V1_FIELD_SIZE)
                        raf.write(toFixedLatin1Field(newArtist))
                    }
                    raf.fd.sync()
                }
            }
        }
    }

    private fun toFixedLatin1Field(text: String): ByteArray {
        val out = ByteArray(ID3V1_FIELD_SIZE)
        val encoded = text.toByteArray(Charsets.ISO_8859_1)
        System.arraycopy(encoded, 0, out, 0, encoded.size.coerceAtMost(ID3V1_FIELD_SIZE))
        return out
    }

    private fun syncMediaStoreColumns(
        context: Context,
        uri: Uri,
        newTitle: String,
        newArtist: String?,
    ) {
        if (uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.TITLE, newTitle)
                    if (newArtist != null) {
                        put(MediaStore.Audio.Media.ARTIST, newArtist)
                    }
                }
                context.contentResolver.update(uri, values, null, null)
            }
            runCatching {
                AudioTagLyricsWriter.queryLegacyFilePath(context, uri)?.let { path ->
                    MediaScannerConnection.scanFile(context, arrayOf(path), null, null)
                }
            }
        }
    }
}
