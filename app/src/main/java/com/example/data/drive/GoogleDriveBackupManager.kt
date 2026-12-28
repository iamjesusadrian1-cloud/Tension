package com.example.data.drive

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.repository.AudioLibraryRepository
import com.example.model.AudioTrack
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

import androidx.core.content.FileProvider
import java.io.BufferedOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class DriveBackupResult(
    val email: String?,
    val backedUpCount: Int,
    val newlyUploadedCount: Int,
    val totalDriveBytes: Long,
    val bytesSaved: Long,
)

data class DriveRestoreResult(
    val restoredSongsCount: Int,
    val restoredPlaylistsCount: Int,
    val restoredLyricsCount: Int,
)

data class PortableBackupResult(
    val archiveFile: File?,
    val shareUri: Uri?,
    val backedUpCount: Int,
    val totalArchiveBytes: Long,
    val bytesSaved: Long,
)

class GoogleDriveBackupManager(
    private val context: Context,
    private val repository: AudioLibraryRepository,
) {
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val backupFolderName = "SoundDeck Backup"
    private val legacyBackupFolderName = "Axiom Player Backup"
    private val manifestFileName = "axiom_library_manifest.json.gz"
    private val portableManifestFileName = "sounddeck_manifest.json"

    suspend fun fetchAccountEmail(accessToken: String): String? = withContext(Dispatchers.IO) {
        val fromDriveAbout = runCatching {
            val req = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string() ?: return@runCatching null
                JSONObject(body).optJSONObject("user")?.optString("emailAddress")?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
        if (!fromDriveAbout.isNullOrBlank()) return@withContext fromDriveAbout

        runCatching {
            val req = Request.Builder()
                .url("https://www.googleapis.com/oauth2/v3/userinfo")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string() ?: return@runCatching null
                JSONObject(body).optString("email").takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }

    suspend fun backupLibraryToDrive(
        accessToken: String,
        tracks: List<AudioTrack>,
        favoriteUris: Set<String>,
        compressionEnabled: Boolean,
        onProgress: (current: Int, total: Int, trackTitle: String) -> Unit,
    ): DriveBackupResult = withContext(Dispatchers.IO) {
        val email = fetchAccountEmail(accessToken)
        val folderId = findOrCreateBackupFolder(accessToken)
        val existingManifest = downloadManifestJson(accessToken, folderId)

        val existingItemsByHash = mutableMapOf<String, JSONObject>()
        val existingSongsArray = existingManifest?.optJSONArray("songs") ?: JSONArray()
        for (i in 0 until existingSongsArray.length()) {
            val obj = existingSongsArray.optJSONObject(i) ?: continue
            val hash = obj.optString("sha256")
            val driveFileId = obj.optString("driveFileId")
            if (hash.isNotBlank() && driveFileId.isNotBlank()) {
                existingItemsByHash[hash] = obj
            }
        }

        val realTracks = tracks
        if (realTracks.isEmpty()) {
            onProgress(0, 0, "Subiendo índice de respaldo a Google Drive…")
        }
        val updatedSongsArray = JSONArray()
        var newlyUploaded = 0
        var totalOriginalBytes = 0L
        var totalDriveBytes = 0L

        val workDir = File(context.cacheDir, "drive_backup_tmp").apply { mkdirs() }
        try {
            realTracks.forEachIndexed { index, track ->
                onProgress(index + 1, realTracks.size, track.title)
                val sourceFile = copyTrackUriToTempFile(track, workDir, index) ?: return@forEachIndexed
                val rawBytes = sourceFile.length().coerceAtLeast(1L)
                totalOriginalBytes += rawBytes

                val sha256 = computeSha256(sourceFile)
                val reused = existingItemsByHash[sha256]
                if (reused != null && verifyDriveFileExists(accessToken, reused.optString("driveFileId"))) {
                    totalDriveBytes += reused.optLong("uploadedBytes", rawBytes)
                    updatedSongsArray.put(reused)
                    sourceFile.delete()
                    return@forEachIndexed
                }

                val prepared = prepareCompactUploadFile(
                    sourceFile = sourceFile,
                    track = track,
                    compressionEnabled = compressionEnabled,
                    workDir = workDir,
                )

                val uploadedId = uploadBinaryFileToFolder(
                    accessToken = accessToken,
                    folderId = folderId,
                    fileName = prepared.uploadFileName,
                    mimeType = prepared.mimeType,
                    file = prepared.file,
                )

                val uploadedBytes = prepared.file.length().coerceAtLeast(1L)
                totalDriveBytes += uploadedBytes
                newlyUploaded++

                val songJson = JSONObject().apply {
                    put("sha256", sha256)
                    put("driveFileId", uploadedId)
                    put("fileName", prepared.uploadFileName)
                    put("isZipWrapped", prepared.isZipWrapped)
                    put("title", track.title)
                    put("artist", track.artist)
                    put("album", track.album)
                    put("durationMs", track.durationMs)
                    put("originalBytes", rawBytes)
                    put("uploadedBytes", uploadedBytes)
                }
                updatedSongsArray.put(songJson)

                if (prepared.file != sourceFile) {
                    prepared.file.delete()
                }
                sourceFile.delete()
            }

            val manifestJson = buildLibraryManifestJson(
                tracks = realTracks,
                favoriteUris = favoriteUris,
                songsArray = updatedSongsArray,
            )

            val gzipBytes = gzipString(manifestJson.toString())
            totalDriveBytes += gzipBytes.size
            uploadOrUpdateManifest(accessToken, folderId, gzipBytes)

            val savedBytes = (totalOriginalBytes - totalDriveBytes).coerceAtLeast(0L)
            DriveBackupResult(
                email = email,
                backedUpCount = updatedSongsArray.length(),
                newlyUploadedCount = newlyUploaded,
                totalDriveBytes = totalDriveBytes,
                bytesSaved = savedBytes,
            )
        } finally {
            workDir.deleteRecursively()
        }
    }

    suspend fun createShareableBackupZip(
        tracks: List<AudioTrack>,
        favoriteUris: Set<String>,
        compressionEnabled: Boolean,
        onProgress: (current: Int, total: Int, trackTitle: String) -> Unit,
    ): PortableBackupResult = withContext(Dispatchers.IO) {
        val shareDir = File(context.cacheDir, "shared_backups").apply { mkdirs() }
        // Keep only the latest archive to prevent cache bloat
        shareDir.listFiles()?.forEach { old -> runCatching { old.delete() } }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val zipFile = File(shareDir, "SoundDeck_Backup_$timestamp.zip")
        val stats = writePortableBackupZip(
            tracks = tracks,
            favoriteUris = favoriteUris,
            compressionEnabled = compressionEnabled,
            targetZipFile = zipFile,
            onProgress = onProgress,
        )
        val authority = "${context.packageName}.fileprovider"
        val shareUri = FileProvider.getUriForFile(context, authority, zipFile)
        stats.copy(archiveFile = zipFile, shareUri = shareUri)
    }

    suspend fun exportPortableBackupToUri(
        destinationUri: Uri,
        tracks: List<AudioTrack>,
        favoriteUris: Set<String>,
        compressionEnabled: Boolean,
        onProgress: (current: Int, total: Int, trackTitle: String) -> Unit,
    ): PortableBackupResult = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "portable_export_tmp").apply { mkdirs() }
        val tempZip = File(workDir, "sounddeck_export.zip")
        try {
            val stats = writePortableBackupZip(
                tracks = tracks,
                favoriteUris = favoriteUris,
                compressionEnabled = compressionEnabled,
                targetZipFile = tempZip,
                onProgress = onProgress,
            )
            onProgress(tracks.size, tracks.size, "Guardando archivo de respaldo…")
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                FileInputStream(tempZip).use { input ->
                    input.copyTo(out, 32_768)
                }
            } ?: throw IllegalStateException("No se pudo escribir en la ubicación seleccionada.")
            stats.copy(archiveFile = null, shareUri = destinationUri)
        } finally {
            workDir.deleteRecursively()
        }
    }

    suspend fun restoreLibraryFromBackupUri(
        sourceUri: Uri,
        existingTracks: List<AudioTrack>,
        onProgress: (current: Int, total: Int, trackTitle: String) -> Unit,
    ): DriveRestoreResult = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "portable_restore_tmp_${System.currentTimeMillis()}").apply { mkdirs() }
        val extractDir = File(workDir, "extracted").apply { mkdirs() }
        val extractCanonicalRoot = extractDir.canonicalPath + File.separator
        try {
            onProgress(0, 0, "Leyendo archivo de respaldo…")
            var extractedAny = false
            context.contentResolver.openInputStream(sourceUri)?.use { rawInput ->
                ZipInputStream(rawInput).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val cleanName = entry.name.replace('\\', '/').trimStart('/')
                            val outFile = File(extractDir, cleanName)
                            if (outFile.canonicalPath.startsWith(extractCanonicalRoot)) {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos ->
                                    zis.copyTo(fos, 32_768)
                                }
                                extractedAny = true
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } ?: throw IllegalStateException("No se pudo abrir el archivo de respaldo seleccionado.")

            if (!extractedAny) {
                throw IllegalStateException("El archivo seleccionado no es un respaldo válido de SoundDeck.")
            }

            val manifestJson = run {
                val plainFile = File(extractDir, portableManifestFileName)
                val gzipFile = File(extractDir, manifestFileName)
                when {
                    plainFile.exists() -> JSONObject(plainFile.readText(Charsets.UTF_8))
                    gzipFile.exists() -> JSONObject(gunzipBytes(gzipFile.readBytes()))
                    else -> throw IllegalStateException("El respaldo no contiene el índice de SoundDeck.")
                }
            }

            val songsArray = manifestJson.optJSONArray("songs") ?: JSONArray()
            val restoredDir = File(context.filesDir, "drive_restored").apply { mkdirs() }
            val existingKeys = existingTracks
                .map { "${it.title.lowercase()}|${it.artist.lowercase()}" }
                .toMutableSet()
            val restoredByTitleArtist = mutableMapOf<String, AudioTrack>()
            existingTracks.forEach { tr ->
                restoredByTitleArtist["${tr.title.lowercase()}|${tr.artist.lowercase()}"] = tr
            }

            var restoredSongs = 0
            for (i in 0 until songsArray.length()) {
                val obj = songsArray.optJSONObject(i) ?: continue
                val title = obj.optString("title", "Audio")
                val artist = obj.optString("artist", "Artista desconocido")
                val album = obj.optString("album", "Respaldo SoundDeck")
                val durationMs = obj.optLong("durationMs", 0L)
                val zipEntryName = obj.optString("zipEntry").ifBlank { obj.optString("fileName") }
                onProgress(i + 1, songsArray.length(), title)

                val key = "${title.lowercase()}|${artist.lowercase()}"
                if (key in existingKeys || zipEntryName.isBlank()) {
                    continue
                }

                val extractedFile = File(extractDir, zipEntryName.replace('\\', '/').trimStart('/'))
                if (!extractedFile.canonicalPath.startsWith(extractCanonicalRoot) ||
                    !extractedFile.exists() ||
                    extractedFile.length() == 0L
                ) {
                    continue
                }

                val safeExt = extractedFile.extension.ifBlank { "m4a" }
                val persistentFile = File(
                    restoredDir,
                    "restored_${System.currentTimeMillis()}_$i.$safeExt",
                )
                extractedFile.copyTo(persistentFile, overwrite = true)

                val registered = repository.registerRestoredAudioFile(
                    file = persistentFile,
                    fallbackTitle = title,
                    fallbackArtist = artist,
                    fallbackAlbum = album,
                    fallbackDurationMs = durationMs,
                )
                existingKeys.add(key)
                restoredByTitleArtist[key] = registered
                restoredSongs++
            }

            restoreMetadataFromManifest(
                manifest = manifestJson,
                restoredSongs = restoredSongs,
                restoredByTitleArtist = restoredByTitleArtist,
            )
        } finally {
            workDir.deleteRecursively()
        }
    }

    private suspend fun writePortableBackupZip(
        tracks: List<AudioTrack>,
        favoriteUris: Set<String>,
        compressionEnabled: Boolean,
        targetZipFile: File,
        onProgress: (current: Int, total: Int, trackTitle: String) -> Unit,
    ): PortableBackupResult {
        val workDir = File(context.cacheDir, "portable_pack_tmp_${System.currentTimeMillis()}").apply { mkdirs() }
        val songsArray = JSONArray()
        val seenHashes = mutableMapOf<String, String>()
        var totalOriginalBytes = 0L

        try {
            if (tracks.isEmpty()) {
                onProgress(0, 0, "Empaquetando listas y letras…")
            }
            ZipOutputStream(BufferedOutputStream(FileOutputStream(targetZipFile))).use { zos ->
                zos.setLevel(if (compressionEnabled) 9 else 1)

                tracks.forEachIndexed { index, track ->
                    onProgress(index + 1, tracks.size, track.title)
                    val sourceFile = copyTrackUriToTempFile(track, workDir, index) ?: return@forEachIndexed
                    val rawBytes = sourceFile.length().coerceAtLeast(1L)
                    totalOriginalBytes += rawBytes

                    val sha256 = computeSha256(sourceFile)
                    val existingEntry = seenHashes[sha256]
                    val entryName: String
                    val packedBytes: Long

                    if (existingEntry != null) {
                        entryName = existingEntry
                        packedBytes = 0L
                    } else {
                        val prepared = preparePortableAudioEntry(
                            sourceFile = sourceFile,
                            track = track,
                            compressionEnabled = compressionEnabled,
                            workDir = workDir,
                            index = index,
                        )
                        entryName = "audio/${prepared.uploadFileName}"
                        packedBytes = prepared.file.length().coerceAtLeast(1L)
                        seenHashes[sha256] = entryName

                        zos.putNextEntry(ZipEntry(entryName))
                        FileInputStream(prepared.file).use { fis ->
                            fis.copyTo(zos, 32_768)
                        }
                        zos.closeEntry()

                        if (prepared.file != sourceFile) {
                            prepared.file.delete()
                        }
                    }
                    sourceFile.delete()

                    songsArray.put(
                        JSONObject().apply {
                            put("sha256", sha256)
                            put("zipEntry", entryName)
                            put("title", track.title)
                            put("artist", track.artist)
                            put("album", track.album)
                            put("durationMs", track.durationMs)
                            put("originalBytes", rawBytes)
                            put("compressedBytes", packedBytes)
                        },
                    )
                }

                val manifestJson = buildLibraryManifestJson(
                    tracks = tracks,
                    favoriteUris = favoriteUris,
                    songsArray = songsArray,
                )
                val manifestBytes = manifestJson.toString().toByteArray(Charsets.UTF_8)
                zos.putNextEntry(ZipEntry(portableManifestFileName))
                zos.write(manifestBytes)
                zos.closeEntry()
            }

            val archiveBytes = targetZipFile.length().coerceAtLeast(0L)
            val savedBytes = (totalOriginalBytes - archiveBytes).coerceAtLeast(0L)
            return PortableBackupResult(
                archiveFile = targetZipFile,
                shareUri = null,
                backedUpCount = songsArray.length(),
                totalArchiveBytes = archiveBytes,
                bytesSaved = savedBytes,
            )
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun preparePortableAudioEntry(
        sourceFile: File,
        track: AudioTrack,
        compressionEnabled: Boolean,
        workDir: File,
        index: Int,
    ): PreparedUpload {
        val baseSafe = track.title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(32).ifBlank { "audio" }
        val ext = sourceFile.extension.lowercase().ifBlank { "mp3" }
        if (compressionEnabled && sourceFile.length() > 1_200_000L) {
            val aacCandidate = File(workDir, "${index}_${baseSafe}_compact.m4a")
            val aacOk = transcodeToCompactAac(sourceFile, aacCandidate)
            if (aacOk && aacCandidate.exists() && aacCandidate.length() in 10_000L until (sourceFile.length() * 92L / 100L)) {
                return PreparedUpload(
                    file = aacCandidate,
                    uploadFileName = "${index}_${baseSafe}.m4a",
                    mimeType = "audio/mp4",
                    isZipWrapped = false,
                )
            } else {
                aacCandidate.delete()
            }
        }
        return PreparedUpload(
            file = sourceFile,
            uploadFileName = "${index}_${baseSafe}.$ext",
            mimeType = "audio/mpeg",
            isZipWrapped = false,
        )
    }

    private suspend fun buildLibraryManifestJson(
        tracks: List<AudioTrack>,
        favoriteUris: Set<String>,
        songsArray: JSONArray,
    ): JSONObject {
        val playlistsSnapshot = repository.getAllPlaylistsSnapshot()
        val playlistsJson = JSONArray()
        playlistsSnapshot.forEach { (summary, plTracks) ->
            val pObj = JSONObject().apply {
                put("name", summary.name)
                val trackTitles = JSONArray()
                plTracks.forEach { t ->
                    trackTitles.put(
                        JSONObject().apply {
                            put("title", t.title)
                            put("artist", t.artist)
                        },
                    )
                }
                put("tracks", trackTitles)
            }
            playlistsJson.put(pObj)
        }

        val favoriteTitlesJson = JSONArray()
        tracks.filter { it.contentUri in favoriteUris }.forEach { fav ->
            favoriteTitlesJson.put(
                JSONObject().apply {
                    put("title", fav.title)
                    put("artist", fav.artist)
                },
            )
        }

        val lyricsSnapshot = repository.getAllSavedLyricsSnapshot()
        val trackByUri = tracks.associateBy { it.contentUri }
        val lyricsJson = JSONArray()
        lyricsSnapshot.forEach { lyr ->
            val tr = trackByUri[lyr.contentUri] ?: return@forEach
            if (lyr.rawLyrics.isNotBlank()) {
                lyricsJson.put(
                    JSONObject().apply {
                        put("title", tr.title)
                        put("artist", tr.artist)
                        put("rawLyrics", lyr.rawLyrics)
                    },
                )
            }
        }

        return JSONObject().apply {
            put("app", "SoundDeck")
            put("version", 2)
            put("updatedAtMs", System.currentTimeMillis())
            put("songs", songsArray)
            put("playlists", playlistsJson)
            put("favorites", favoriteTitlesJson)
            put("lyrics", lyricsJson)
        }
    }

    private suspend fun restoreMetadataFromManifest(
        manifest: JSONObject,
        restoredSongs: Int,
        restoredByTitleArtist: MutableMap<String, AudioTrack>,
    ): DriveRestoreResult {
        val favsArray = manifest.optJSONArray("favorites") ?: JSONArray()
        for (i in 0 until favsArray.length()) {
            val obj = favsArray.optJSONObject(i) ?: continue
            val key = "${obj.optString("title").lowercase()}|${obj.optString("artist").lowercase()}"
            val matched = restoredByTitleArtist[key] ?: continue
            repository.setFavorite(matched.contentUri, true)
        }

        var restoredLyrics = 0
        val lyricsArray = manifest.optJSONArray("lyrics") ?: JSONArray()
        for (i in 0 until lyricsArray.length()) {
            val obj = lyricsArray.optJSONObject(i) ?: continue
            val key = "${obj.optString("title").lowercase()}|${obj.optString("artist").lowercase()}"
            val raw = obj.optString("rawLyrics")
            val matched = restoredByTitleArtist[key] ?: continue
            if (raw.isNotBlank()) {
                repository.saveTrackLyrics(matched.contentUri, raw)
                restoredLyrics++
            }
        }

        var restoredPlaylists = 0
        val existingPlaylistNames = repository.getAllPlaylistsSnapshot().map { it.first.name.lowercase() }.toSet()
        val playlistsArray = manifest.optJSONArray("playlists") ?: JSONArray()
        for (i in 0 until playlistsArray.length()) {
            val pObj = playlistsArray.optJSONObject(i) ?: continue
            val name = pObj.optString("name").trim()
            if (name.isEmpty() || name.lowercase() in existingPlaylistNames) continue
            val newId = repository.createPlaylist(name)
            if (newId > 0L) {
                restoredPlaylists++
                val plTracks = pObj.optJSONArray("tracks") ?: JSONArray()
                for (j in 0 until plTracks.length()) {
                    val tObj = plTracks.optJSONObject(j) ?: continue
                    val key = "${tObj.optString("title").lowercase()}|${tObj.optString("artist").lowercase()}"
                    val matched = restoredByTitleArtist[key] ?: continue
                    repository.addTrackToPlaylist(newId, matched)
                }
            }
        }

        return DriveRestoreResult(
            restoredSongsCount = restoredSongs,
            restoredPlaylistsCount = restoredPlaylists,
            restoredLyricsCount = restoredLyrics,
        )
    }

    suspend fun restoreLibraryFromDrive(
        accessToken: String,
        existingTracks: List<AudioTrack>,
        onProgress: (current: Int, total: Int, trackTitle: String) -> Unit,
    ): DriveRestoreResult = withContext(Dispatchers.IO) {
        val folderId = findBackupFolder(accessToken)
            ?: throw IllegalStateException("No se encontró ninguna copia de seguridad de SoundDeck en Google Drive.")
        val manifest = downloadManifestJson(accessToken, folderId)
            ?: throw IllegalStateException("No se encontró el archivo de respaldo en Google Drive.")

        val songsArray = manifest.optJSONArray("songs") ?: JSONArray()
        val restoredDir = File(context.filesDir, "drive_restored").apply { mkdirs() }
        val existingKeys = existingTracks
            .map { "${it.title.lowercase()}|${it.artist.lowercase()}" }
            .toMutableSet()
        val restoredByTitleArtist = mutableMapOf<String, AudioTrack>()
        existingTracks.forEach { tr ->
            restoredByTitleArtist["${tr.title.lowercase()}|${tr.artist.lowercase()}"] = tr
        }

        var restoredSongs = 0
        for (i in 0 until songsArray.length()) {
            val obj = songsArray.optJSONObject(i) ?: continue
            val title = obj.optString("title", "Audio")
            val artist = obj.optString("artist", "Artista desconocido")
            val album = obj.optString("album", "Respaldo Drive")
            val durationMs = obj.optLong("durationMs", 0L)
            val driveFileId = obj.optString("driveFileId")
            val fileName = obj.optString("fileName", "track_$i.m4a")
            val isZip = obj.optBoolean("isZipWrapped", false)

            onProgress(i + 1, songsArray.length(), title)
            val key = "${title.lowercase()}|${artist.lowercase()}"
            if (key in existingKeys || driveFileId.isBlank()) {
                continue
            }

            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val downloadedFile = File(restoredDir, "dl_${i}_$safeName")
            val ok = downloadDriveFile(accessToken, driveFileId, downloadedFile)
            if (!ok || !downloadedFile.exists() || downloadedFile.length() == 0L) {
                downloadedFile.delete()
                continue
            }

            val finalAudioFile = if (isZip || safeName.endsWith(".zip", ignoreCase = true)) {
                unzipSingleAudioFile(downloadedFile, restoredDir, "restored_${System.currentTimeMillis()}_$i")
                    ?.also { downloadedFile.delete() }
                    ?: continue
            } else {
                downloadedFile
            }

            val registered = repository.registerRestoredAudioFile(
                file = finalAudioFile,
                fallbackTitle = title,
                fallbackArtist = artist,
                fallbackAlbum = album,
                fallbackDurationMs = durationMs,
            )
            existingKeys.add(key)
            restoredByTitleArtist[key] = registered
            restoredSongs++
        }

        restoreMetadataFromManifest(
            manifest = manifest,
            restoredSongs = restoredSongs,
            restoredByTitleArtist = restoredByTitleArtist,
        )
    }

    private data class PreparedUpload(
        val file: File,
        val uploadFileName: String,
        val mimeType: String,
        val isZipWrapped: Boolean,
    )

    private fun prepareCompactUploadFile(
        sourceFile: File,
        track: AudioTrack,
        compressionEnabled: Boolean,
        workDir: File,
    ): PreparedUpload {
        val baseSafe = track.title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(36).ifBlank { "audio" }
        val ext = sourceFile.extension.lowercase().ifBlank { "mp3" }
        if (!compressionEnabled) {
            return PreparedUpload(
                file = sourceFile,
                uploadFileName = "${baseSafe}.$ext",
                mimeType = "audio/mpeg",
                isZipWrapped = false,
            )
        }

        // 1) Try compact AAC-LC 96kbps .m4a re-encode if source > 1.2 MB
        val aacCandidate = File(workDir, "${baseSafe}_compact.m4a")
        val aacOk = if (sourceFile.length() > 1_200_000L) {
            transcodeToCompactAac(sourceFile, aacCandidate)
        } else {
            false
        }
        if (aacOk && aacCandidate.exists() && aacCandidate.length() in 10_000L until (sourceFile.length() * 92L / 100L)) {
            return PreparedUpload(
                file = aacCandidate,
                uploadFileName = "${baseSafe}.m4a",
                mimeType = "audio/mp4",
                isZipWrapped = false,
            )
        } else {
            aacCandidate.delete()
        }

        // 2) Try DEFLATE level-9 zip archive (great for WAV/FLAC/uncompressed streams)
        val zipCandidate = File(workDir, "${baseSafe}.zip")
        val zipOk = runCatching {
            ZipOutputStream(FileOutputStream(zipCandidate)).use { zos ->
                zos.setLevel(9)
                zos.putNextEntry(ZipEntry("${baseSafe}.$ext"))
                FileInputStream(sourceFile).use { fis -> fis.copyTo(zos, 16_384) }
                zos.closeEntry()
            }
            true
        }.getOrDefault(false)

        if (zipOk && zipCandidate.exists() && zipCandidate.length() in 1024L until (sourceFile.length() * 95L / 100L)) {
            return PreparedUpload(
                file = zipCandidate,
                uploadFileName = "${baseSafe}.zip",
                mimeType = "application/zip",
                isZipWrapped = true,
            )
        } else {
            zipCandidate.delete()
        }

        return PreparedUpload(
            file = sourceFile,
            uploadFileName = "${baseSafe}.$ext",
            mimeType = "audio/mpeg",
            isZipWrapped = false,
        )
    }

    private fun transcodeToCompactAac(inputFile: File, outputFile: File): Boolean {
        var extractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        return runCatching {
            extractor = MediaExtractor().apply { setDataSource(inputFile.absolutePath) }
            val ext = extractor!!
            var audioTrackIdx = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until ext.trackCount) {
                val fmt = ext.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || inputFormat == null) return false

            ext.selectTrack(audioTrackIdx)
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return false
            val sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)

            decoder = MediaCodec.createDecoderByType(inputMime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            val outputFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRate,
                channelCount,
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65_536)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(outputFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val dec = decoder!!
            val enc = encoder!!
            val mx = muxer!!
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var decodeDone = false
            var encodeDone = false
            var muxerStarted = false
            var muxTrackIdx = -1
            val startedAtMs = System.currentTimeMillis()
            var idleIterations = 0

            while (!encodeDone) {
                if (System.currentTimeMillis() - startedAtMs > 45_000L || idleIterations > 2_000) {
                    return false
                }
                var progressed = false
                if (!inputDone) {
                    val inIdx = dec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        progressed = true
                        val buf = dec.getInputBuffer(inIdx) ?: continue
                        val sampleSize = ext.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            dec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            dec.queueInputBuffer(inIdx, 0, sampleSize, ext.sampleTime, 0)
                            ext.advance()
                        }
                    }
                }

                if (!decodeDone) {
                    val outIdx = dec.dequeueOutputBuffer(decInfo, 5_000L)
                    if (outIdx >= 0) {
                        progressed = true
                        val decodedBuf = dec.getOutputBuffer(outIdx)
                        val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        val encInIdx = enc.dequeueInputBuffer(10_000L)
                        if (encInIdx >= 0) {
                            val encInBuf = enc.getInputBuffer(encInIdx)
                            if (decodedBuf != null && encInBuf != null && decInfo.size > 0) {
                                decodedBuf.position(decInfo.offset)
                                decodedBuf.limit(decInfo.offset + decInfo.size)
                                encInBuf.clear()
                                val toCopy = minOf(decodedBuf.remaining(), encInBuf.remaining())
                                val slice = decodedBuf.slice().apply { limit(toCopy) }
                                encInBuf.put(slice)
                                enc.queueInputBuffer(
                                    encInIdx,
                                    0,
                                    toCopy,
                                    decInfo.presentationTimeUs,
                                    if (isEos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0,
                                )
                            } else {
                                enc.queueInputBuffer(
                                    encInIdx,
                                    0,
                                    0,
                                    decInfo.presentationTimeUs,
                                    if (isEos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0,
                                )
                            }
                        }
                        dec.releaseOutputBuffer(outIdx, false)
                        if (isEos) {
                            decodeDone = true
                        }
                    }
                }

                val encOutIdx = enc.dequeueOutputBuffer(encInfo, 5_000L)
                when {
                    encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        progressed = true
                        if (!muxerStarted) {
                            muxTrackIdx = mx.addTrack(enc.outputFormat)
                            mx.start()
                            muxerStarted = true
                        }
                    }
                    encOutIdx >= 0 -> {
                        progressed = true
                        val encBuf = enc.getOutputBuffer(encOutIdx)
                        val isConfig = (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isConfig && encInfo.size > 0 && muxerStarted && encBuf != null) {
                            encBuf.position(encInfo.offset)
                            encBuf.limit(encInfo.offset + encInfo.size)
                            mx.writeSampleData(muxTrackIdx, encBuf, encInfo)
                        }
                        val isEos = (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        enc.releaseOutputBuffer(encOutIdx, false)
                        if (isEos) {
                            encodeDone = true
                        }
                    }
                }
                if (progressed) {
                    idleIterations = 0
                } else {
                    idleIterations++
                }
            }
            muxerStarted
        }.getOrDefault(false).also {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor?.release() }
        }
    }

    private fun driveHttpErrorMessage(
        code: Int,
        defaultMessage: String,
        errorBody: String? = null,
    ): String {
        val parsed = runCatching {
            val errObj = JSONObject(errorBody.orEmpty()).optJSONObject("error") ?: return@runCatching null
            val reason = errObj.optJSONArray("errors")?.optJSONObject(0)?.optString("reason").orEmpty()
            val message = errObj.optString("message").orEmpty()
            reason to message
        }.getOrNull()
        val reason = parsed?.first.orEmpty()
        val apiMessage = parsed?.second.orEmpty().take(120)

        return when {
            reason.equals("accessNotConfigured", ignoreCase = true) ||
                apiMessage.contains("has not been used in project", ignoreCase = true) ||
                apiMessage.contains("Google Drive API", ignoreCase = true) ->
                "La API de Google Drive no está habilitada en el proyecto de la app ($code)."
            reason.equals("storageQuotaExceeded", ignoreCase = true) ->
                "No tienes espacio suficiente en Google Drive para completar la copia ($code)."
            reason.equals("rateLimitExceeded", ignoreCase = true) ||
                reason.equals("userRateLimitExceeded", ignoreCase = true) ->
                "Google Drive limitó temporalmente las solicitudes ($code). Intenta en unos segundos."
            code == 401 ->
                "Tu sesión de Google Drive expiró (401). Vuelve a conectar tu cuenta."
            reason.equals("access_denied", ignoreCase = true) ||
                apiMessage.contains("org_internal", ignoreCase = true) ||
                apiMessage.contains("testing", ignoreCase = true) ->
                "Esta cuenta no tiene acceso porque la app está en modo prueba en Google Cloud ($code). Publícala en producción o usa \"Enviar a Drive u otra app\"."
            code == 403 ->
                if (reason.isNotBlank()) {
                    "Permisos insuficientes en Google Drive (403: $reason). Reconecta tu cuenta y acepta el acceso."
                } else {
                    "Permisos insuficientes en Google Drive (403). Reconecta tu cuenta y acepta el acceso."
                }
            apiMessage.isNotBlank() ->
                "$defaultMessage ($code: $apiMessage)"
            else ->
                "$defaultMessage ($code)"
        }
    }

    private fun findBackupFolderByName(accessToken: String, folderName: String): String? {
        val query = "name='$folderName' and mimeType='application/vnd.google-apps.folder' and trashed=false"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?q=$encodedQ&fields=files(id,name)")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(
                    driveHttpErrorMessage(resp.code, "Error de Google Drive", resp.body?.string()),
                )
            }
            val json = JSONObject(resp.body?.string().orEmpty())
            val files = json.optJSONArray("files") ?: return null
            return files.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
        }
    }

    private fun findBackupFolder(accessToken: String): String? {
        return findBackupFolderByName(accessToken, backupFolderName)
            ?: findBackupFolderByName(accessToken, legacyBackupFolderName)
    }

    private fun findOrCreateBackupFolder(accessToken: String): String {
        findBackupFolder(accessToken)?.let { return it }
        val meta = JSONObject().apply {
            put("name", backupFolderName)
            put("mimeType", "application/vnd.google-apps.folder")
        }
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?fields=id")
            .header("Authorization", "Bearer $accessToken")
            .post(meta.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(
                    driveHttpErrorMessage(
                        resp.code,
                        "No se pudo crear la carpeta en Google Drive",
                        resp.body?.string(),
                    ),
                )
            }
            val json = JSONObject(resp.body?.string().orEmpty())
            return json.getString("id")
        }
    }

    private fun findFileInFolder(accessToken: String, folderId: String, fileName: String): String? {
        val query = "name='$fileName' and '$folderId' in parents and trashed=false"
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?q=$encodedQ&fields=files(id,name)")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) {
                throw IllegalStateException(
                    driveHttpErrorMessage(resp.code, "Error consultando Google Drive", resp.body?.string()),
                )
            }
            if (!resp.isSuccessful) return null
            val files = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files") ?: return null
            return files.optJSONObject(0)?.optString("id")?.takeIf { it.isNotBlank() }
        }
    }

    private fun verifyDriveFileExists(accessToken: String, fileId: String): Boolean {
        if (fileId.isBlank()) return false
        return runCatching {
            val req = Request.Builder()
                .url("https://www.googleapis.com/drive/v3/files/$fileId?fields=id,trashed")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching false
                val obj = JSONObject(resp.body?.string().orEmpty())
                !obj.optBoolean("trashed", false)
            }
        }.getOrDefault(false)
    }

    private fun downloadManifestJson(accessToken: String, folderId: String): JSONObject? {
        val manifestId = findFileInFolder(accessToken, folderId, manifestFileName) ?: return null
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$manifestId?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) {
                throw IllegalStateException(
                    driveHttpErrorMessage(resp.code, "Error descargando el índice de Google Drive", resp.body?.string()),
                )
            }
            if (!resp.isSuccessful) return@use null
            val bytes = resp.body?.bytes() ?: return@use null
            val jsonStr = runCatching { gunzipBytes(bytes) }.getOrNull() ?: return@use null
            runCatching { JSONObject(jsonStr) }.getOrNull()
        }
    }

    private fun uploadOrUpdateManifest(accessToken: String, folderId: String, gzipBytes: ByteArray) {
        val existingId = findFileInFolder(accessToken, folderId, manifestFileName)
        val metadataJson = JSONObject().apply {
            put("name", manifestFileName)
            if (existingId == null) {
                put("parents", JSONArray().put(folderId))
            }
        }
        val body = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadataJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addPart(gzipBytes.toRequestBody("application/gzip".toMediaType()))
            .build()

        val req = Request.Builder()
            .url(
                if (existingId != null) {
                    "https://www.googleapis.com/upload/drive/v3/files/$existingId?uploadType=multipart&fields=id"
                } else {
                    "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id"
                },
            )
            .header("Authorization", "Bearer $accessToken")
            .apply {
                if (existingId != null) patch(body) else post(body)
            }
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(
                    driveHttpErrorMessage(
                        resp.code,
                        "No se pudo guardar el índice en Drive",
                        resp.body?.string(),
                    ),
                )
            }
        }
    }

    private fun uploadBinaryFileToFolder(
        accessToken: String,
        folderId: String,
        fileName: String,
        mimeType: String,
        file: File,
    ): String {
        val metadataJson = JSONObject().apply {
            put("name", fileName)
            put("parents", JSONArray().put(folderId))
        }
        val body = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadataJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addPart(file.asRequestBody(mimeType.toMediaType()))
            .build()

        val req = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id")
            .header("Authorization", "Bearer $accessToken")
            .post(body)
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(
                    driveHttpErrorMessage(
                        resp.code,
                        "Error subiendo pista a Drive",
                        resp.body?.string(),
                    ),
                )
            }
            val json = JSONObject(resp.body?.string().orEmpty())
            return json.getString("id")
        }
    }

    private fun downloadDriveFile(accessToken: String, fileId: String, targetFile: File): Boolean {
        val req = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files/$fileId?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use false
            val stream = resp.body?.byteStream() ?: return@use false
            FileOutputStream(targetFile).use { fos ->
                stream.copyTo(fos, 16_384)
            }
            true
        }
    }

    private fun unzipSingleAudioFile(zipFile: File, outputDir: File, baseName: String): File? {
        return runCatching {
            ZipInputStream(FileInputStream(zipFile)).use { zis ->
                val entry = zis.nextEntry ?: return null
                val ext = entry.name.substringAfterLast('.', "mp3")
                val outFile = File(outputDir, "$baseName.$ext")
                FileOutputStream(outFile).use { fos ->
                    zis.copyTo(fos, 16_384)
                }
                zis.closeEntry()
                outFile
            }
        }.getOrNull()
    }

    private fun copyTrackUriToTempFile(track: AudioTrack, dir: File, index: Int): File? {
        return runCatching {
            val uri = Uri.parse(track.contentUri)
            val displayExt = queryExtension(uri) ?: "mp3"
            val out = File(dir, "src_${index}.$displayExt")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(out).use { output ->
                    input.copyTo(output, 16_384)
                }
            } ?: return null
            out.takeIf { it.exists() && it.length() > 0L }
        }.getOrNull()
    }

    private fun queryExtension(uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.path?.substringAfterLast('.', "")?.takeIf { it.isNotBlank() }
        }
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            cursor.getString(idx)?.substringAfterLast('.', "")?.takeIf { it.isNotBlank() }
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                }
        }.getOrNull()
    }

    private fun computeSha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16_384)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun gzipString(text: String): ByteArray {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gzip ->
            gzip.write(text.toByteArray(Charsets.UTF_8))
        }
        return baos.toByteArray()
    }

    private fun gunzipBytes(bytes: ByteArray): String {
        return GZIPInputStream(ByteArrayInputStream(bytes)).use { gis ->
            gis.readBytes().toString(Charsets.UTF_8)
        }
    }
}
