package com.example.data.lyrics

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.model.AudioTrack
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class EditableLyricLine(
    val id: Long,
    val text: String,
    val timestampMs: Long? = null,
)

sealed interface AudioLyricsWriteResult {
    data object EmbeddedInMp3 : AudioLyricsWriteResult
    data object SavedAppOnly : AudioLyricsWriteResult
    data class NeedsWritePermission(val intentSender: IntentSender) : AudioLyricsWriteResult
    data class Error(val message: String) : AudioLyricsWriteResult
}

object AudioTagLyricsWriter {

    suspend fun writeLyricsToAudioFile(
        context: Context,
        track: AudioTrack,
        plainLyrics: String,
        syncedLines: List<Pair<Long, String>>,
        rawLrcText: String,
    ): AudioLyricsWriteResult = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(track.contentUri) }.getOrNull()
            ?: return@withContext AudioLyricsWriteResult.SavedAppOnly

        // Inspect header to verify MP3 / ID3v2 compatibility
        val probeBytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buf = ByteArray(16)
                val read = stream.read(buf)
                if (read > 0) buf.copyOf(read) else ByteArray(0)
            }
        }.getOrNull() ?: return@withContext AudioLyricsWriteResult.SavedAppOnly

        val mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
        val isMp3 = isMp3Audio(probeBytes, mimeType, uri)
        if (!isMp3) {
            // Try companion .lrc if file path is directly writable; otherwise keep in app DB
            writeCompanionLrcIfPossible(context, uri, rawLrcText)
            return@withContext AudioLyricsWriteResult.SavedAppOnly
        }

        val tempOutFile = File(context.cacheDir, "mp3_lyrics_${System.currentTimeMillis()}.tmp")
        try {
            val built = buildUpdatedMp3File(
                context = context,
                uri = uri,
                plainLyrics = plainLyrics,
                syncedLines = syncedLines,
                outFile = tempOutFile,
            )
            if (!built) {
                return@withContext AudioLyricsWriteResult.SavedAppOnly
            }

            return@withContext commitTempFileToUri(context, uri, tempOutFile)
        } catch (securityException: SecurityException) {
            val sender = extractPermissionSender(context, uri, securityException)
            if (sender != null) {
                AudioLyricsWriteResult.NeedsWritePermission(sender)
            } else {
                AudioLyricsWriteResult.SavedAppOnly
            }
        } catch (t: Throwable) {
            AudioLyricsWriteResult.Error(t.message ?: "No se pudo actualizar el archivo MP3")
        } finally {
            runCatching { tempOutFile.delete() }
        }
    }

    internal fun commitTempFileToUri(
        context: Context,
        uri: Uri,
        stagedFile: File,
    ): AudioLyricsWriteResult {
        val totalSize = stagedFile.length()
        if (totalSize <= 0L) {
            return AudioLyricsWriteResult.Error("El archivo temporal generado está vacío")
        }

        if (uri.scheme == "file") {
            val path = uri.path ?: return AudioLyricsWriteResult.SavedAppOnly
            val target = File(path)
            if (!target.exists()) {
                return AudioLyricsWriteResult.SavedAppOnly
            }
            if (target.canWrite()) {
                val copied = writeStagedToFile(stagedFile, target)
                if (copied != totalSize) {
                    return AudioLyricsWriteResult.Error("No se pudieron escribir todos los bytes del archivo")
                }
                MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf("audio/mpeg"), null)
                return AudioLyricsWriteResult.EmbeddedInMp3
            }
            // Scoped storage fallback: resolve file:// path to its MediaStore URI so we can request write access.
            val mediaUri = resolveMediaStoreUriFromPath(context, target.absolutePath)
                ?: return AudioLyricsWriteResult.SavedAppOnly
            return commitTempFileToUri(context, mediaUri, stagedFile)
        }

        val pfd = try {
            context.contentResolver.openFileDescriptor(uri, "rw")
        } catch (sec: SecurityException) {
            val sender = extractPermissionSender(context, uri, sec)
            return if (sender != null) {
                AudioLyricsWriteResult.NeedsWritePermission(sender)
            } else {
                AudioLyricsWriteResult.SavedAppOnly
            }
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: java.io.IOException) {
            null
        }

        var wroteFully = false
        if (pfd != null) {
            try {
                pfd.use { descriptor ->
                    FileOutputStream(descriptor.fileDescriptor).use { out ->
                        val outChannel = out.channel
                        outChannel.position(0L)
                        var written = 0L
                        FileInputStream(stagedFile).use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                written += read.toLong()
                            }
                        }
                        out.flush()
                        runCatching { outChannel.truncate(written) }
                        runCatching { out.fd.sync() }
                        wroteFully = (written == totalSize)
                    }
                }
            } catch (sec: SecurityException) {
                val sender = extractPermissionSender(context, uri, sec)
                return if (sender != null) {
                    AudioLyricsWriteResult.NeedsWritePermission(sender)
                } else {
                    AudioLyricsWriteResult.SavedAppOnly
                }
            } catch (_: java.io.IOException) {
                wroteFully = false
            }
        }

        if (!wroteFully) {
            // Fallback to openOutputStream("wt") on providers/FUSE implementations that reject "rw" fd writes.
            try {
                context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    var written = 0L
                    FileInputStream(stagedFile).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            written += read.toLong()
                        }
                    }
                    out.flush()
                    wroteFully = (written == totalSize)
                }
            } catch (sec: SecurityException) {
                val sender = extractPermissionSender(context, uri, sec)
                return if (sender != null) {
                    AudioLyricsWriteResult.NeedsWritePermission(sender)
                } else {
                    AudioLyricsWriteResult.SavedAppOnly
                }
            } catch (t: Throwable) {
                return AudioLyricsWriteResult.Error(t.message ?: "No se pudo escribir en el archivo de audio")
            }
        }

        if (!wroteFully) {
            return AudioLyricsWriteResult.Error("No se pudo guardar el cambio completo en el archivo MP3")
        }

        runCatching {
            context.contentResolver.notifyChange(uri, null)
            resolveFilesystemPath(context, uri)?.let { path ->
                MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf("audio/mpeg"), null)
            }
        }
        return AudioLyricsWriteResult.EmbeddedInMp3
    }

    private fun writeStagedToFile(stagedFile: File, target: File): Long {
        var written = 0L
        FileInputStream(stagedFile).use { input ->
            FileOutputStream(target, false).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    written += read.toLong()
                }
                output.flush()
                runCatching { output.channel.truncate(written) }
                runCatching { output.fd.sync() }
            }
        }
        return written
    }

    @Suppress("DEPRECATION")
    internal fun resolveMediaStoreUriFromPath(context: Context, absolutePath: String): Uri? {
        return runCatching {
            val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.Audio.Media._ID),
                "${MediaStore.Audio.Media.DATA} = ?",
                arrayOf(absolutePath),
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID))
                    android.content.ContentUris.withAppendedId(collection, id)
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    internal fun resolveFilesystemPath(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") return uri.path
        val direct = queryLegacyFilePath(context, uri)
        if (!direct.isNullOrBlank()) return direct
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.query(
                    uri,
                    arrayOf(
                        MediaStore.Audio.Media.RELATIVE_PATH,
                        MediaStore.Audio.Media.DISPLAY_NAME,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val relIdx = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                        val nameIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                        val rel = if (relIdx >= 0) cursor.getString(relIdx).orEmpty() else ""
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                        if (name.isNotBlank()) {
                            val root = android.os.Environment.getExternalStorageDirectory()
                            val candidate = File(root, if (rel.isNotBlank()) "$rel$name" else name)
                            if (candidate.exists()) candidate.absolutePath else null
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                }
            } else {
                null
            }
        }.getOrNull()
    }

    internal fun extractPermissionSender(
        context: Context,
        uri: Uri,
        securityException: SecurityException,
    ): IntentSender? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && uri.authority == MediaStore.AUTHORITY) {
            return runCatching {
                MediaStore.createWriteRequest(context.contentResolver, listOf(uri)).intentSender
            }.getOrNull()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && securityException is RecoverableSecurityException) {
            return securityException.userAction.actionIntent.intentSender
        }
        return null
    }

    internal fun isMp3Audio(probe: ByteArray, mimeType: String, uri: Uri): Boolean {
        if (mimeType.equals("audio/mpeg", ignoreCase = true) ||
            mimeType.equals("audio/mp3", ignoreCase = true)
        ) {
            return true
        }
        val path = uri.toString().lowercase()
        if (path.endsWith(".mp3")) return true
        if (probe.size >= 3 &&
            probe[0] == 'I'.code.toByte() &&
            probe[1] == 'D'.code.toByte() &&
            probe[2] == '3'.code.toByte()
        ) {
            return true
        }
        if (probe.size >= 2 &&
            probe[0] == 0xFF.toByte() &&
            (probe[1].toInt() and 0xE0) == 0xE0
        ) {
            return true
        }
        return false
    }

    private fun buildUpdatedMp3File(
        context: Context,
        uri: Uri,
        plainLyrics: String,
        syncedLines: List<Pair<Long, String>>,
        outFile: File,
    ): Boolean {
        val headerProbe = context.contentResolver.openInputStream(uri)?.use { stream ->
            val hdr = ByteArray(10)
            val n = stream.read(hdr)
            if (n == 10) hdr else null
        }

        var originalTagTotalSize = 0
        var targetMajorVersion = 3
        val preservedFrames = ByteArrayOutputStream()

        if (headerProbe != null &&
            headerProbe[0] == 'I'.code.toByte() &&
            headerProbe[1] == 'D'.code.toByte() &&
            headerProbe[2] == '3'.code.toByte()
        ) {
            val major = headerProbe[3].toInt() and 0xFF
            val flags = headerProbe[5].toInt() and 0xFF
            val payloadSize = syncSafeToInt(headerProbe, 6)
            val hasFooter = major == 4 && (flags and 0x10) != 0
            originalTagTotalSize = 10 + payloadSize + if (hasFooter) 10 else 0

            if (major == 3 || major == 4) {
                targetMajorVersion = major
                val tagBytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                    readExactBytes(stream, 10 + payloadSize)
                }
                if (tagBytes != null && tagBytes.size >= 10) {
                    collectNonLyricFrames(
                        tagBytes = tagBytes,
                        majorVersion = major,
                        flags = flags,
                        output = preservedFrames,
                    )
                }
            } else {
                // Unsupported ancient ID3v2.2 header — keep audio stream untouched after it, upgrade to v2.3
                targetMajorVersion = 3
            }
        }

        val cleanedPlain = plainLyrics.trim()
        val usltFrame = if (cleanedPlain.isNotEmpty()) {
            encodeUsltFrame(text = cleanedPlain, majorVersion = targetMajorVersion)
        } else {
            ByteArray(0)
        }
        val syltFrame = if (syncedLines.isNotEmpty()) {
            encodeSyltFrame(lines = syncedLines, majorVersion = targetMajorVersion)
        } else {
            ByteArray(0)
        }

        val framesBytes = ByteArrayOutputStream().apply {
            write(preservedFrames.toByteArray())
            write(usltFrame)
            write(syltFrame)
        }.toByteArray()

        val paddingSize = 512
        val totalTagPayloadSize = framesBytes.size + paddingSize
        val tagHeader = ByteArray(10).apply {
            this[0] = 'I'.code.toByte()
            this[1] = 'D'.code.toByte()
            this[2] = '3'.code.toByte()
            this[3] = targetMajorVersion.toByte()
            this[4] = 0
            this[5] = 0
            writeSyncSafeInt(this, 6, totalTagPayloadSize)
        }

        context.contentResolver.openInputStream(uri)?.use { input ->
            skipFully(input, originalTagTotalSize.toLong())
            FileOutputStream(outFile, false).use { output ->
                output.write(tagHeader)
                output.write(framesBytes)
                output.write(ByteArray(paddingSize))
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

    private fun collectNonLyricFrames(
        tagBytes: ByteArray,
        majorVersion: Int,
        flags: Int,
        output: ByteArrayOutputStream,
    ) {
        val tagEnd = tagBytes.size
        var pos = 10
        if ((flags and 0x40) != 0 && pos + 4 <= tagEnd) {
            val extSize = if (majorVersion >= 4) syncSafeToInt(tagBytes, pos) else bigEndianToInt(tagBytes, pos)
            pos += extSize.coerceAtLeast(0)
        }

        while (pos + 10 <= tagEnd) {
            val frameIdBytes = tagBytes.copyOfRange(pos, pos + 4)
            if (frameIdBytes.all { it == 0.toByte() }) break
            val frameId = String(frameIdBytes, Charsets.US_ASCII)
            if (!frameId.all { it in 'A'..'Z' || it in '0'..'9' }) break

            val frameSize = if (majorVersion >= 4) {
                syncSafeToInt(tagBytes, pos + 4)
            } else {
                bigEndianToInt(tagBytes, pos + 4)
            }
            if (frameSize <= 0 || pos + 10 + frameSize > tagEnd) break

            if (frameId != "USLT" && frameId != "SYLT") {
                output.write(tagBytes, pos, 10 + frameSize)
            }
            pos += 10 + frameSize
        }
    }

    private fun encodeUsltFrame(text: String, majorVersion: Int): ByteArray {
        val payload = ByteArrayOutputStream()
        if (majorVersion >= 4) {
            payload.write(0x03) // UTF-8
            payload.write("xxx".toByteArray(Charsets.US_ASCII))
            payload.write(0x00) // empty descriptor
            payload.write(text.toByteArray(Charsets.UTF_8))
        } else {
            payload.write(0x01) // UTF-16 with BOM
            payload.write("xxx".toByteArray(Charsets.US_ASCII))
            // Empty UTF-16LE descriptor + null terminator
            payload.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x00))
            payload.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
            payload.write(text.toByteArray(Charsets.UTF_16LE))
        }
        return wrapFrame(frameId = "USLT", payload = payload.toByteArray(), majorVersion = majorVersion)
    }

    private fun encodeSyltFrame(lines: List<Pair<Long, String>>, majorVersion: Int): ByteArray {
        val payload = ByteArrayOutputStream()
        if (majorVersion >= 4) {
            payload.write(0x03) // UTF-8
            payload.write("xxx".toByteArray(Charsets.US_ASCII))
            payload.write(0x02) // timeStampFormat = milliseconds
            payload.write(0x01) // contentType = lyrics
            payload.write(0x00) // empty descriptor
            lines.forEach { (timestampMs, lineText) ->
                val cleanLine = lineText.trim()
                if (cleanLine.isNotEmpty()) {
                    payload.write(cleanLine.toByteArray(Charsets.UTF_8))
                    payload.write(0x00)
                    payload.write(intToBigEndian(timestampMs.coerceAtLeast(0L).toInt()))
                }
            }
        } else {
            payload.write(0x01) // UTF-16 with BOM
            payload.write("xxx".toByteArray(Charsets.US_ASCII))
            payload.write(0x02) // timeStampFormat = milliseconds
            payload.write(0x01) // contentType = lyrics
            payload.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x00))
            lines.forEach { (timestampMs, lineText) ->
                val cleanLine = lineText.trim()
                if (cleanLine.isNotEmpty()) {
                    payload.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
                    payload.write(cleanLine.toByteArray(Charsets.UTF_16LE))
                    payload.write(byteArrayOf(0x00, 0x00))
                    payload.write(intToBigEndian(timestampMs.coerceAtLeast(0L).toInt()))
                }
            }
        }
        return wrapFrame(frameId = "SYLT", payload = payload.toByteArray(), majorVersion = majorVersion)
    }

    internal fun wrapFrame(frameId: String, payload: ByteArray, majorVersion: Int): ByteArray {
        val frame = ByteArray(10 + payload.size)
        val idBytes = frameId.toByteArray(Charsets.US_ASCII)
        System.arraycopy(idBytes, 0, frame, 0, 4)
        if (majorVersion >= 4) {
            writeSyncSafeInt(frame, 4, payload.size)
        } else {
            writeBigEndianInt(frame, 4, payload.size)
        }
        frame[8] = 0
        frame[9] = 0
        System.arraycopy(payload, 0, frame, 10, payload.size)
        return frame
    }

    private fun writeCompanionLrcIfPossible(context: Context, uri: Uri, rawText: String) {
        val filePath = when (uri.scheme) {
            "file" -> uri.path
            "content" -> queryLegacyFilePath(context, uri)
            else -> null
        } ?: return
        val audioFile = File(filePath)
        val parent = audioFile.parentFile ?: return
        if (!parent.canWrite()) return
        val lrcFile = File(parent, "${audioFile.nameWithoutExtension}.lrc")
        runCatching {
            if (rawText.isBlank()) {
                if (lrcFile.exists()) lrcFile.delete()
            } else {
                lrcFile.writeText(rawText, Charsets.UTF_8)
            }
        }
    }

    @Suppress("DEPRECATION")
    internal fun queryLegacyFilePath(context: Context, uri: Uri): String? {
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

    internal fun readExactBytes(input: java.io.InputStream, size: Int): ByteArray? {
        val buffer = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val read = input.read(buffer, offset, size - offset)
            if (read <= 0) break
            offset += read
        }
        return if (offset == size) buffer else buffer.copyOf(offset)
    }

    internal fun skipFully(input: java.io.InputStream, bytesToSkip: Long) {
        var remaining = bytesToSkip
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (input.read() < 0) break
                remaining--
            }
        }
    }

    internal fun syncSafeToInt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)
    }

    internal fun writeSyncSafeInt(target: ByteArray, offset: Int, value: Int) {
        target[offset] = ((value ushr 21) and 0x7F).toByte()
        target[offset + 1] = ((value ushr 14) and 0x7F).toByte()
        target[offset + 2] = ((value ushr 7) and 0x7F).toByte()
        target[offset + 3] = (value and 0x7F).toByte()
    }

    internal fun bigEndianToInt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }

    private fun writeBigEndianInt(target: ByteArray, offset: Int, value: Int) {
        target[offset] = ((value ushr 24) and 0xFF).toByte()
        target[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        target[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        target[offset + 3] = (value and 0xFF).toByte()
    }

    private fun intToBigEndian(value: Int): ByteArray = byteArrayOf(
        ((value ushr 24) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )
}
