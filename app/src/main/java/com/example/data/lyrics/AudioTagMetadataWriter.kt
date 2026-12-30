package com.example.data.lyrics

import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import com.example.model.AudioTrack
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

sealed interface AudioMetadataWriteResult {
    data class EmbeddedInMp3(
        val updatedArtworkUri: String? = null,
    ) : AudioMetadataWriteResult

    data class UnsupportedFormat(
        val updatedArtworkUri: String? = null,
    ) : AudioMetadataWriteResult

    data class SavedAppOnly(
        val updatedArtworkUri: String? = null,
    ) : AudioMetadataWriteResult

    data class NeedsWritePermission(
        val intentSender: IntentSender,
        val updatedArtworkUri: String? = null,
    ) : AudioMetadataWriteResult

    data class Error(
        val message: String,
        val updatedArtworkUri: String? = null,
    ) : AudioMetadataWriteResult
}

/**
 * Updates embedded ID3v2 (v2.2/v2.3/v2.4) TIT2, TPE1, and APIC (Front Cover JPEG) frames —
 * plus any existing ID3v1 tail — in MP3 files while preserving other frames (album, lyrics,
 * genre, comments, etc.). Reuses the FUSE-safe scoped-storage write/permission pipeline from
 * [AudioTagLyricsWriter].
 */
object AudioTagMetadataWriter {

    private const val MAX_ID3V2_TAG_BYTES = 24 * 1024 * 1024
    private const val ID3V1_TAG_SIZE = 128
    private const val ID3V1_FIELD_SIZE = 30
    private const val MAX_ARTWORK_DIMENSION = 1000
    private const val MAX_ARTWORK_BYTES = 600 * 1024
    private const val MEDIA_SCAN_TIMEOUT_MS = 2500L

    /**
     * Decodes, resizes, and compresses a picked image [imageUri] to JPEG bytes suitable for both
     * local app display and embedding inside an ID3v2 `APIC` frame.
     */
    suspend fun prepareCoverArtJpeg(
        context: Context,
        imageUri: Uri,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            context.contentResolver.openInputStream(imageUri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            }
        }
        val rawWidth = bounds.outWidth
        val rawHeight = bounds.outHeight
        if (rawWidth <= 0 || rawHeight <= 0) return@withContext null

        val maxSide = max(rawWidth, rawHeight)
        var sampleSize = 1
        while (maxSide / (sampleSize * 2) >= MAX_ARTWORK_DIMENSION) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = runCatching {
            context.contentResolver.openInputStream(imageUri)?.use { input ->
                BitmapFactory.decodeStream(input, null, decodeOptions)
            }
        }.getOrNull() ?: return@withContext null

        val scaled = try {
            val longest = max(decoded.width, decoded.height)
            if (longest > MAX_ARTWORK_DIMENSION) {
                val scale = MAX_ARTWORK_DIMENSION.toFloat() / longest.toFloat()
                val targetW = (decoded.width * scale).roundToInt().coerceAtLeast(1)
                val targetH = (decoded.height * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }
        } catch (_: Throwable) {
            decoded
        }

        try {
            var quality = 90
            var result: ByteArray
            do {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                result = out.toByteArray()
                quality -= 10
            } while (result.size > MAX_ARTWORK_BYTES && quality >= 50)
            result.takeIf { it.isNotEmpty() }
        } finally {
            runCatching { scaled.recycle() }
        }
    }

    /**
     * Persists a timestamped JPEG copy of [jpegBytes] in app-private storage so Compose/Coil
     * immediately busts its cache and displays the updated cover art reliably.
     */
    suspend fun saveCustomArtworkLocally(
        context: Context,
        trackContentUri: String,
        jpegBytes: ByteArray,
    ): String? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, "custom_artwork").apply { mkdirs() }
            val keyHash = MessageDigest.getInstance("SHA-256")
                .digest(trackContentUri.toByteArray())
                .joinToString("") { "%02x".format(it) }
                .take(20)
            // Remove older custom artwork files for the same track to avoid disk accumulation.
            dir.listFiles()?.forEach { existing ->
                if (existing.name.startsWith("${keyHash}_")) {
                    runCatching { existing.delete() }
                }
            }
            val file = File(dir, "${keyHash}_${System.currentTimeMillis()}.jpg")
            FileOutputStream(file, false).use { out ->
                out.write(jpegBytes)
                out.flush()
                runCatching { out.fd.sync() }
            }
            Uri.fromFile(file).toString()
        }.getOrNull()
    }

    suspend fun writeTitleAndArtist(
        context: Context,
        track: AudioTrack,
        newTitle: String,
        newArtist: String?,
        newArtworkJpeg: ByteArray? = null,
        localArtworkUri: String? = null,
    ): AudioMetadataWriteResult = withContext(Dispatchers.IO) {
        val cleanTitle = newTitle.trim()
        val cleanArtist = newArtist?.trim()?.takeIf { it.isNotEmpty() }
        val hasArtworkUpdate = newArtworkJpeg != null && newArtworkJpeg.isNotEmpty()

        if (cleanTitle.isEmpty() && !hasArtworkUpdate) {
            return@withContext AudioMetadataWriteResult.SavedAppOnly(localArtworkUri)
        }

        val rawUri = runCatching { Uri.parse(track.contentUri) }.getOrNull()
            ?: return@withContext AudioMetadataWriteResult.SavedAppOnly(localArtworkUri)

        val uri = if (rawUri.scheme == "file" && !rawUri.path.isNullOrBlank()) {
            val f = File(rawUri.path!!)
            if (!f.canWrite()) {
                AudioTagLyricsWriter.resolveMediaStoreUriFromPath(context, f.absolutePath) ?: rawUri
            } else {
                rawUri
            }
        } else {
            rawUri
        }

        if (uri.scheme != "file" && uri.scheme != "content") {
            return@withContext AudioMetadataWriteResult.SavedAppOnly(localArtworkUri)
        }

        val probeBytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buf = ByteArray(16)
                val read = stream.read(buf)
                if (read > 0) buf.copyOf(read) else ByteArray(0)
            }
        }.getOrNull() ?: return@withContext AudioMetadataWriteResult.SavedAppOnly(localArtworkUri)

        val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
        if (!AudioTagLyricsWriter.isMp3Audio(probeBytes, mimeType, uri)) {
            return@withContext AudioMetadataWriteResult.UnsupportedFormat(localArtworkUri)
        }

        val tempOutFile = File(context.cacheDir, "mp3_meta_${System.currentTimeMillis()}.tmp")
        try {
            val effectiveTitle = cleanTitle.ifEmpty { track.title }
            val built = buildUpdatedMp3File(
                context = context,
                uri = uri,
                newTitle = effectiveTitle,
                newArtist = cleanArtist,
                newArtworkJpeg = if (hasArtworkUpdate) newArtworkJpeg else null,
                outFile = tempOutFile,
            )
            if (!built) {
                return@withContext AudioMetadataWriteResult.SavedAppOnly(localArtworkUri)
            }

            updateId3v1TailIfPresent(
                file = tempOutFile,
                newTitle = effectiveTitle,
                newArtist = cleanArtist,
            )

            return@withContext when (
                val commit = AudioTagLyricsWriter.commitTempFileToUri(context, uri, tempOutFile)
            ) {
                AudioLyricsWriteResult.EmbeddedInMp3 -> {
                    syncMediaStoreAndScan(context, uri, effectiveTitle, cleanArtist)
                    AudioMetadataWriteResult.EmbeddedInMp3(localArtworkUri)
                }
                AudioLyricsWriteResult.SavedAppOnly ->
                    AudioMetadataWriteResult.SavedAppOnly(localArtworkUri)
                is AudioLyricsWriteResult.NeedsWritePermission ->
                    AudioMetadataWriteResult.NeedsWritePermission(commit.intentSender, localArtworkUri)
                is AudioLyricsWriteResult.Error ->
                    AudioMetadataWriteResult.Error(commit.message, localArtworkUri)
            }
        } catch (securityException: SecurityException) {
            val sender = AudioTagLyricsWriter.extractPermissionSender(context, uri, securityException)
            if (sender != null) {
                AudioMetadataWriteResult.NeedsWritePermission(sender, localArtworkUri)
            } else {
                AudioMetadataWriteResult.SavedAppOnly(localArtworkUri)
            }
        } catch (t: Throwable) {
            AudioMetadataWriteResult.Error(
                message = t.message ?: "No se pudo actualizar la metadata del archivo MP3",
                updatedArtworkUri = localArtworkUri,
            )
        } finally {
            runCatching { tempOutFile.delete() }
        }
    }

    private fun buildUpdatedMp3File(
        context: Context,
        uri: Uri,
        newTitle: String,
        newArtist: String?,
        newArtworkJpeg: ByteArray?,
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
        // Write ID3v2.3 by default for maximum compatibility with Android MediaMetadataRetriever,
        // file managers, car stereos, Windows Explorer, and third-party music players.
        var targetMajorVersion = 3
        val preservedFrames = ByteArrayOutputStream()
        val replacedFrameIds = buildSet {
            add("TIT2")
            if (newArtist != null) add("TPE1")
            if (newArtworkJpeg != null) add("APIC")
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

            val isUnsync = (flags and 0x80) != 0
            hasFooter = major == 4 && (flags and 0x10) != 0
            originalPayloadSize = payloadSize
            originalTagTotalSize = 10 + payloadSize + if (hasFooter) 10 else 0

            val rawTagBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                AudioTagLyricsWriter.readExactBytes(stream, 10 + payloadSize)
            }

            if (rawTagBytes != null && rawTagBytes.size > 10) {
                val rawBody = rawTagBytes.copyOfRange(10, rawTagBytes.size)
                val bodyBytes = if (isUnsync) deunsynchronise(rawBody) else rawBody

                when (major) {
                    2 -> {
                        targetMajorVersion = 3
                        collectUpgradedV22Frames(
                            bodyBytes = bodyBytes,
                            excludedV23Ids = replacedFrameIds,
                            output = preservedFrames,
                        )
                    }
                    3, 4 -> {
                        // Preserve ID3v2.4 only when not globally unsynced; otherwise normalize to v2.3.
                        targetMajorVersion = if (major == 4 && !isUnsync) 4 else 3
                        collectPreservedFrames(
                            bodyBytes = bodyBytes,
                            sourceMajorVersion = major,
                            targetMajorVersion = targetMajorVersion,
                            flags = flags,
                            excludedIds = replacedFrameIds,
                            output = preservedFrames,
                        )
                    }
                    else -> {
                        targetMajorVersion = 3
                    }
                }
            }
        }

        val tit2Frame = encodeTextFrame(
            frameId = "TIT2",
            text = newTitle,
            majorVersion = targetMajorVersion,
        )
        val tpe1Frame = if (newArtist != null) {
            encodeTextFrame(
                frameId = "TPE1",
                text = newArtist,
                majorVersion = targetMajorVersion,
            )
        } else {
            ByteArray(0)
        }
        val apicFrame = if (newArtworkJpeg != null && newArtworkJpeg.isNotEmpty()) {
            encodeApicFrame(
                jpegBytes = newArtworkJpeg,
                majorVersion = targetMajorVersion,
            )
        } else {
            ByteArray(0)
        }

        val framesBytes = ByteArrayOutputStream().apply {
            write(tit2Frame)
            write(tpe1Frame)
            write(apicFrame)
            write(preservedFrames.toByteArray())
        }.toByteArray()

        val paddingSize = if (originalTagTotalSize > 0 && !hasFooter && framesBytes.size <= originalPayloadSize) {
            originalPayloadSize - framesBytes.size
        } else {
            1024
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
                output.flush()
                runCatching { output.fd.sync() }
            }
        } ?: return false

        return true
    }

    private fun collectPreservedFrames(
        bodyBytes: ByteArray,
        sourceMajorVersion: Int,
        targetMajorVersion: Int,
        flags: Int,
        excludedIds: Set<String>,
        output: ByteArrayOutputStream,
    ) {
        val tagEnd = bodyBytes.size
        var pos = 0
        if ((flags and 0x40) != 0 && pos + 4 <= tagEnd) {
            val extSize = if (sourceMajorVersion >= 4) {
                AudioTagLyricsWriter.syncSafeToInt(bodyBytes, pos)
            } else {
                4 + AudioTagLyricsWriter.bigEndianToInt(bodyBytes, pos)
            }
            pos += extSize.coerceAtLeast(4)
        }

        while (pos + 10 <= tagEnd) {
            val frameIdBytes = bodyBytes.copyOfRange(pos, pos + 4)
            if (frameIdBytes.all { it == 0.toByte() }) break
            val frameId = String(frameIdBytes, Charsets.US_ASCII)
            if (!frameId.all { it in 'A'..'Z' || it in '0'..'9' }) break

            val frameSize = readFrameSize(bodyBytes, pos + 4, sourceMajorVersion, tagEnd - (pos + 10))
            if (frameSize <= 0 || pos + 10 + frameSize > tagEnd) break

            val frameFlagHi = bodyBytes[pos + 8]
            val frameFlagLo = bodyBytes[pos + 9]

            if (frameId !in excludedIds) {
                val rawPayload = bodyBytes.copyOfRange(pos + 10, pos + 10 + frameSize)
                val needsFrameDeunsync = sourceMajorVersion >= 4 && (frameFlagLo.toInt() and 0x02) != 0
                val cleanPayload = if (needsFrameDeunsync) deunsynchronise(rawPayload) else rawPayload
                val hasDataLengthIndicator = sourceMajorVersion >= 4 && (frameFlagLo.toInt() and 0x01) != 0
                val finalPayload = if (hasDataLengthIndicator && cleanPayload.size > 4) {
                    cleanPayload.copyOfRange(4, cleanPayload.size)
                } else {
                    cleanPayload
                }

                // Re-wrap frame cleanly with target version's size encoding and clear unsync/length flags
                val outFrame = AudioTagLyricsWriter.wrapFrame(
                    frameId = frameId,
                    payload = finalPayload,
                    majorVersion = targetMajorVersion,
                )
                if (targetMajorVersion == sourceMajorVersion) {
                    outFrame[8] = frameFlagHi
                    outFrame[9] = (frameFlagLo.toInt() and 0xFC).toByte()
                }
                output.write(outFrame)
            }
            pos += 10 + frameSize
        }
    }

    /**
     * Converts common ID3v2.2 3-character frames into ID3v2.3 4-character frames so upgrading an
     * older MP3 file preserves album, cover art, genre, track number, and year.
     */
    private fun collectUpgradedV22Frames(
        bodyBytes: ByteArray,
        excludedV23Ids: Set<String>,
        output: ByteArrayOutputStream,
    ) {
        val tagEnd = bodyBytes.size
        var pos = 0
        while (pos + 6 <= tagEnd) {
            val idBytes = bodyBytes.copyOfRange(pos, pos + 3)
            if (idBytes.all { it == 0.toByte() }) break
            val id = String(idBytes, Charsets.US_ASCII)
            if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) break

            val frameSize = ((bodyBytes[pos + 3].toInt() and 0xFF) shl 16) or
                ((bodyBytes[pos + 4].toInt() and 0xFF) shl 8) or
                (bodyBytes[pos + 5].toInt() and 0xFF)
            if (frameSize <= 0 || pos + 6 + frameSize > tagEnd) break

            val payload = bodyBytes.copyOfRange(pos + 6, pos + 6 + frameSize)
            val mappedId = when (id) {
                "TT2" -> "TIT2"
                "TP1" -> "TPE1"
                "TP2" -> "TPE2"
                "TAL" -> "TALB"
                "TRK" -> "TRCK"
                "TYE" -> "TYER"
                "TCO" -> "TCON"
                "TCM" -> "TCOM"
                "ULT" -> "USLT"
                else -> null
            }

            if (mappedId != null && mappedId !in excludedV23Ids) {
                output.write(AudioTagLyricsWriter.wrapFrame(mappedId, payload, majorVersion = 3))
            } else if (id == "PIC" && "APIC" !in excludedV23Ids && payload.size > 5) {
                val upgradedApic = convertV22PicToApic(payload)
                if (upgradedApic != null) {
                    output.write(AudioTagLyricsWriter.wrapFrame("APIC", upgradedApic, majorVersion = 3))
                }
            }
            pos += 6 + frameSize
        }
    }

    private fun convertV22PicToApic(payload: ByteArray): ByteArray? {
        if (payload.size < 6) return null
        val encoding = payload[0]
        val imgFormat = String(payload, 1, 3, Charsets.US_ASCII).uppercase()
        val mime = when (imgFormat) {
            "JPG", "JPE" -> "image/jpeg"
            "PNG" -> "image/png"
            else -> return null
        }
        val picType = payload[4]
        val rest = payload.copyOfRange(5, payload.size)
        val out = ByteArrayOutputStream()
        out.write(encoding.toInt() and 0xFF)
        out.write(mime.toByteArray(Charsets.ISO_8859_1))
        out.write(0x00)
        out.write(picType.toInt() and 0xFF)
        out.write(rest)
        return out.toByteArray()
    }

    private fun readFrameSize(
        bytes: ByteArray,
        offset: Int,
        majorVersion: Int,
        maxRemaining: Int,
    ): Int {
        if (majorVersion < 4) {
            return AudioTagLyricsWriter.bigEndianToInt(bytes, offset)
        }
        val hasHighBit = (bytes[offset].toInt() and 0x80) != 0 ||
            (bytes[offset + 1].toInt() and 0x80) != 0 ||
            (bytes[offset + 2].toInt() and 0x80) != 0 ||
            (bytes[offset + 3].toInt() and 0x80) != 0
        if (hasHighBit) {
            // Non-compliant ID3v2.4 encoder wrote a standard big-endian integer instead of synchsafe.
            return AudioTagLyricsWriter.bigEndianToInt(bytes, offset)
        }
        val syncSafe = AudioTagLyricsWriter.syncSafeToInt(bytes, offset)
        val bigEndian = AudioTagLyricsWriter.bigEndianToInt(bytes, offset)
        return if (syncSafe <= maxRemaining) {
            syncSafe
        } else if (bigEndian in 1..maxRemaining) {
            bigEndian
        } else {
            syncSafe
        }
    }

    private fun deunsynchronise(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size)
        var i = 0
        while (i < data.size) {
            val b = data[i]
            out.write(b.toInt() and 0xFF)
            if (b == 0xFF.toByte() && i + 1 < data.size && data[i + 1] == 0x00.toByte()) {
                i += 2
            } else {
                i += 1
            }
        }
        return out.toByteArray()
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

    private fun encodeApicFrame(
        jpegBytes: ByteArray,
        majorVersion: Int,
    ): ByteArray {
        val payload = ByteArrayOutputStream(16 + jpegBytes.size)
        payload.write(0x00) // ISO-8859-1 encoding for MIME & empty description
        payload.write("image/jpeg".toByteArray(Charsets.ISO_8859_1))
        payload.write(0x00) // MIME null terminator
        payload.write(0x03) // Picture type: Cover (front)
        payload.write(0x00) // Empty description null terminator
        payload.write(jpegBytes)
        return AudioTagLyricsWriter.wrapFrame(
            frameId = "APIC",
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

    private suspend fun syncMediaStoreAndScan(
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
        }

        val path = AudioTagLyricsWriter.resolveFilesystemPath(context, uri)
        if (!path.isNullOrBlank()) {
            withTimeoutOrNull(MEDIA_SCAN_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        MediaScannerConnection.scanFile(
                            context,
                            arrayOf(path),
                            arrayOf("audio/mpeg"),
                        ) { _, _ ->
                            if (cont.isActive) cont.resume(Unit)
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
            }
        }
        runCatching { context.contentResolver.notifyChange(uri, null) }
    }
}
