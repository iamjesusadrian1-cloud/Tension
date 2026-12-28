package com.example.platform

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File

sealed interface DeviceDeleteResult {
    data class Completed(val deletedCount: Int) : DeviceDeleteResult
    data class NeedsUserConfirmation(
        val intentSender: IntentSender,
        val pendingUris: List<String>,
        val isMediaStoreBatchDelete: Boolean,
        val alreadyDeletedCount: Int = 0,
    ) : DeviceDeleteResult
}

/**
 * Deletes local app-owned audio files and shared MediaStore audio files using
 * Android scoped-storage APIs (no broad storage permissions required).
 * On Android 10+ deleting shared device files requires user confirmation via
 * [IntentSender] (`MediaStore.createDeleteRequest` on API 30+ or
 * `RecoverableSecurityException` on API 29).
 */
object DeviceFileDeleter {

    fun deleteAudioUris(
        context: Context,
        rawUris: List<String>,
        retryAfterPermission: Boolean = false,
    ): DeviceDeleteResult {
        if (rawUris.isEmpty()) return DeviceDeleteResult.Completed(0)

        var deletedCount = 0
        val existingMediaStoreUris = mutableListOf<Uri>()
        val restoredDirPath = runCatching {
            File(context.filesDir, "drive_restored").absolutePath
        }.getOrNull()

        rawUris.distinct().forEach { rawUri ->
            val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return@forEach
            when {
                uri.scheme == "file" -> {
                    val path = uri.path ?: return@forEach
                    val file = File(path)
                    if (restoredDirPath != null &&
                        file.absolutePath.startsWith(restoredDirPath) &&
                        file.exists()
                    ) {
                        if (runCatching { file.delete() }.getOrDefault(false)) {
                            deletedCount++
                        }
                    }
                }
                uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY -> {
                    if (mediaStoreUriExists(context, uri)) {
                        existingMediaStoreUris.add(uri)
                    }
                }
            }
        }

        if (existingMediaStoreUris.isEmpty()) {
            return DeviceDeleteResult.Completed(deletedCount)
        }

        // Android 11+ (API 30+): request a single system confirmation dialog for all files.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !retryAfterPermission) {
            val sender = runCatching {
                MediaStore.createDeleteRequest(
                    context.contentResolver,
                    existingMediaStoreUris,
                ).intentSender
            }.getOrNull()
            if (sender != null) {
                return DeviceDeleteResult.NeedsUserConfirmation(
                    intentSender = sender,
                    pendingUris = existingMediaStoreUris.map(Uri::toString),
                    isMediaStoreBatchDelete = true,
                    alreadyDeletedCount = deletedCount,
                )
            }
        }

        // Android 10 (API 29) and older, or retry after RecoverableSecurityException:
        for (index in existingMediaStoreUris.indices) {
            val uri = existingMediaStoreUris[index]
            try {
                val rows = context.contentResolver.delete(uri, null, null)
                if (rows > 0) deletedCount++
            } catch (sec: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    sec is RecoverableSecurityException &&
                    !retryAfterPermission
                ) {
                    val remaining = existingMediaStoreUris.subList(index, existingMediaStoreUris.size)
                        .map(Uri::toString)
                    return DeviceDeleteResult.NeedsUserConfirmation(
                        intentSender = sec.userAction.actionIntent.intentSender,
                        pendingUris = remaining,
                        isMediaStoreBatchDelete = false,
                        alreadyDeletedCount = deletedCount,
                    )
                }
            } catch (_: Throwable) {
                // Skip unreadable/stale URIs gracefully
            }
        }

        return DeviceDeleteResult.Completed(deletedCount)
    }

    private fun mediaStoreUriExists(context: Context, uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Audio.Media._ID),
                null,
                null,
                null,
            )?.use { cursor ->
                cursor.moveToFirst()
            } ?: false
        }.getOrDefault(false)
    }
}
