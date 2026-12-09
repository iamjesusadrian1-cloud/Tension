package com.example.platform

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.R
import com.example.model.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

object TrackSystemActions {

    fun canWriteSystemSettings(context: Context): Boolean {
        return Settings.System.canWrite(context)
    }

    fun buildWriteSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun shareAudioTrack(context: Context, track: AudioTrack): Result<Unit> {
        return runCatching {
            val sourceUri = Uri.parse(track.contentUri)
            val authority = "${context.packageName}.fileprovider"

            val shareUri: Uri = withContext(Dispatchers.IO) {
                when (sourceUri.scheme) {
                    "content" -> {
                        if (sourceUri.authority == MediaStore.AUTHORITY) {
                            sourceUri
                        } else {
                            copyTrackToShareCache(context, track, sourceUri, authority)
                        }
                    }
                    "file" -> {
                        val file = File(sourceUri.path.orEmpty())
                        if (file.exists()) {
                            runCatching {
                                FileProvider.getUriForFile(context, authority, file)
                            }.getOrElse {
                                copyTrackToShareCache(context, track, sourceUri, authority)
                            }
                        } else {
                            error("Audio file not found")
                        }
                    }
                    else -> copyTrackToShareCache(context, track, sourceUri, authority)
                }
            }

            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "audio/*"
                putExtra(Intent.EXTRA_STREAM, shareUri)
                putExtra(Intent.EXTRA_SUBJECT, "${track.title} - ${track.artist}")
                putExtra(Intent.EXTRA_TEXT, "${track.title} — ${track.artist}")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(
                sendIntent,
                context.getString(R.string.msg_share_chooser_title),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    suspend fun setTrackAsRingtone(context: Context, track: AudioTrack): Result<Unit> {
        return withContext(Dispatchers.IO) {
            runCatching {
                if (!Settings.System.canWrite(context)) {
                    error("Missing WRITE_SETTINGS permission")
                }

                val sourceUri = Uri.parse(track.contentUri)
                val (extension, mimeType) = resolveAudioExtensionAndMime(context, sourceUri, track.title)
                val sanitizedTitle = track.title
                    .replace(Regex("[^a-zA-Z0-9._\\- ]"), "")
                    .trim()
                    .ifBlank { "Axiom_Ringtone" }
                    .take(40)
                val fileName = "${sanitizedTitle}_${System.currentTimeMillis()}.$extension"

                val ringtoneUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.TITLE, track.title)
                        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_RINGTONES)
                        put(MediaStore.Audio.Media.IS_RINGTONE, 1)
                        put(MediaStore.Audio.Media.IS_NOTIFICATION, 0)
                        put(MediaStore.Audio.Media.IS_ALARM, 0)
                        put(MediaStore.Audio.Media.IS_MUSIC, 0)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val inserted = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("Could not create ringtone MediaStore entry")

                    try {
                        openTrackInputStream(context, sourceUri).use { input ->
                            resolver.openOutputStream(inserted)?.use { output ->
                                input.copyTo(output)
                            } ?: error("Could not open output stream for ringtone")
                        }
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        resolver.update(inserted, values, null, null)
                        inserted
                    } catch (t: Throwable) {
                        runCatching { resolver.delete(inserted, null, null) }
                        throw t
                    }
                } else {
                    if (sourceUri.scheme == "content" && sourceUri.authority == MediaStore.AUTHORITY) {
                        val values = ContentValues().apply {
                            put(MediaStore.Audio.Media.IS_RINGTONE, 1)
                        }
                        runCatching { context.contentResolver.update(sourceUri, values, null, null) }
                        sourceUri
                    } else {
                        @Suppress("DEPRECATION")
                        val ringtonesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_RINGTONES)
                        if (!ringtonesDir.exists()) ringtonesDir.mkdirs()
                        val destFile = File(ringtonesDir, fileName)
                        openTrackInputStream(context, sourceUri).use { input ->
                            destFile.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                        val values = ContentValues().apply {
                            @Suppress("DEPRECATION")
                            put(MediaStore.MediaColumns.DATA, destFile.absolutePath)
                            put(MediaStore.MediaColumns.TITLE, track.title)
                            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                            put(MediaStore.MediaColumns.SIZE, destFile.length())
                            put(MediaStore.Audio.Media.IS_RINGTONE, 1)
                            put(MediaStore.Audio.Media.IS_MUSIC, 0)
                        }
                        context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                            ?: Uri.fromFile(destFile)
                    }
                }

                RingtoneManager.setActualDefaultRingtoneUri(
                    context,
                    RingtoneManager.TYPE_RINGTONE,
                    ringtoneUri,
                )
            }
        }
    }

    private fun copyTrackToShareCache(
        context: Context,
        track: AudioTrack,
        sourceUri: Uri,
        authority: String,
    ): Uri {
        val cacheFolder = File(context.cacheDir, "shared_audio").apply {
            if (!exists()) mkdirs()
        }
        cacheFolder.listFiles()?.forEach { oldFile ->
            if (System.currentTimeMillis() - oldFile.lastModified() > 30 * 60_000L) {
                oldFile.delete()
            }
        }
        val (ext, _) = resolveAudioExtensionAndMime(context, sourceUri, track.title)
        val safeName = track.title
            .replace(Regex("[^a-zA-Z0-9._\\- ]"), "")
            .trim()
            .ifBlank { "audio" }
            .take(40)
        val destFile = File(cacheFolder, "$safeName.$ext")
        openTrackInputStream(context, sourceUri).use { input ->
            destFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        return FileProvider.getUriForFile(context, authority, destFile)
    }

    private fun openTrackInputStream(context: Context, uri: Uri): InputStream {
        return when (uri.scheme) {
            "file" -> FileInputStream(File(uri.path.orEmpty()))
            else -> context.contentResolver.openInputStream(uri)
                ?: error("Cannot open audio stream")
        }
    }

    private fun resolveAudioExtensionAndMime(
        context: Context,
        uri: Uri,
        fallbackTitle: String,
    ): Pair<String, String> {
        val resolverMime = if (uri.scheme == "content") {
            runCatching { context.contentResolver.getType(uri) }.getOrNull()
        } else {
            null
        }
        var displayName = fallbackTitle
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            displayName = cursor.getString(idx) ?: fallbackTitle
                        }
                    }
                }
            }
        } else if (uri.scheme == "file") {
            displayName = File(uri.path.orEmpty()).name.ifBlank { fallbackTitle }
        }

        val lowerName = displayName.lowercase()
        return when {
            resolverMime == "audio/wav" || resolverMime == "audio/x-wav" || lowerName.endsWith(".wav") ->
                "wav" to "audio/wav"
            resolverMime == "audio/mp4" || resolverMime == "audio/aac" || lowerName.endsWith(".m4a") ->
                "m4a" to "audio/mp4"
            resolverMime == "audio/ogg" || lowerName.endsWith(".ogg") ->
                "ogg" to "audio/ogg"
            resolverMime == "audio/flac" || lowerName.endsWith(".flac") ->
                "flac" to "audio/flac"
            else -> "mp3" to "audio/mpeg"
        }
    }
}
