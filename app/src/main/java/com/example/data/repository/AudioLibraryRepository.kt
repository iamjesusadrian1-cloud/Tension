package com.example.data.repository

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.data.local.AxiomDatabase
import com.example.data.local.ImportedTrackEntity
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistSummary
import com.example.data.local.PlaylistTrackEntity
import com.example.data.local.TrackStatsEntity
import com.example.data.local.UserPreferencesEntity
import com.example.model.AudioTrack
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class AudioLibraryRepository(private val context: Context) {
    private val database = AxiomDatabase.getInstance(context)
    private val playlistDao = database.playlistDao()
    private val importedTrackDao = database.importedTrackDao()
    private val preferencesDao = database.userPreferencesDao()
    private val trackStatsDao = database.trackStatsDao()

    private val mediaStoreTracks = MutableStateFlow<List<AudioTrack>>(emptyList())

    val allTracks: Flow<List<AudioTrack>> = combine(
        mediaStoreTracks,
        importedTrackDao.observeImportedTracks(),
    ) { deviceTracks, imported ->
        val seenUris = LinkedHashMap<String, AudioTrack>()
        deviceTracks.forEach { track ->
            seenUris[track.contentUri] = track
        }
        imported.forEach { entity ->
            if (!seenUris.containsKey(entity.contentUri)) {
                seenUris[entity.contentUri] = AudioTrack(
                    id = "imported_${entity.contentUri.hashCode()}",
                    contentUri = entity.contentUri,
                    title = entity.title,
                    artist = entity.artist,
                    album = entity.album,
                    durationMs = entity.durationMs,
                    albumArtUri = entity.albumArtUri,
                    dateAddedMs = entity.importedAt,
                )
            }
        }
        seenUris.values.toList()
    }

    val playlists: Flow<List<PlaylistSummary>> = playlistDao.observePlaylists()

    val userPreferences: Flow<UserPreferencesEntity> = preferencesDao
        .observePreferences()
        .map { it ?: UserPreferencesEntity() }

    val trackStats: Flow<List<TrackStatsEntity>> = trackStatsDao.observeAllStats()

    suspend fun refreshMediaStore() {
        val loaded = withContext(Dispatchers.IO) {
            queryMediaStoreTracks()
        }
        mediaStoreTracks.value = loaded
    }

    suspend fun importAudioUris(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext 0
        val entities = uris.mapNotNull { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            extractTrackFromUri(uri)
        }
        if (entities.isNotEmpty()) {
            importedTrackDao.upsertTracks(entities)
        }
        entities.size
    }

    suspend fun recordTrackStarted(track: AudioTrack) {
        val existing = trackStatsDao.getStat(track.contentUri)
        trackStatsDao.upsertStat(
            TrackStatsEntity(
                contentUri = track.contentUri,
                title = track.title,
                artist = track.artist,
                album = track.album,
                playCount = (existing?.playCount ?: 0) + 1,
                listenedMs = existing?.listenedMs ?: 0L,
            ),
        )
    }

    suspend fun recordListeningProgress(track: AudioTrack, deltaMs: Long) {
        if (deltaMs <= 0L) return
        val existing = trackStatsDao.getStat(track.contentUri)
        trackStatsDao.upsertStat(
            TrackStatsEntity(
                contentUri = track.contentUri,
                title = track.title,
                artist = track.artist,
                album = track.album,
                playCount = existing?.playCount ?: 1,
                listenedMs = (existing?.listenedMs ?: 0L) + deltaMs,
            ),
        )
    }

    suspend fun createPlaylist(name: String): Long {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return -1L
        return playlistDao.insertPlaylist(PlaylistEntity(name = trimmed))
    }

    suspend fun addTrackToPlaylist(playlistId: Long, track: AudioTrack) {
        playlistDao.insertPlaylistTrack(
            PlaylistTrackEntity(
                playlistId = playlistId,
                trackUri = track.contentUri,
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationMs = track.durationMs,
                albumArtUri = track.albumArtUri,
            ),
        )
    }

    fun observePlaylistTracks(playlistId: Long): Flow<List<AudioTrack>> {
        return playlistDao.observeTracksForPlaylist(playlistId).map { list ->
            list.map { item ->
                AudioTrack(
                    id = "pl_${item.entryId}",
                    contentUri = item.trackUri,
                    title = item.title,
                    artist = item.artist,
                    album = item.album,
                    durationMs = item.durationMs,
                    albumArtUri = item.albumArtUri,
                    dateAddedMs = item.addedAt,
                )
            }
        }
    }

    suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    suspend fun savePreferences(preferences: UserPreferencesEntity) {
        preferencesDao.upsertPreferences(preferences)
    }

    private fun queryMediaStoreTracks(): List<AudioTrack> {
        val tracks = mutableListOf<AudioTrack>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"
        val albumArtBase = Uri.parse("content://media/external/audio/albumart")

        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                null,
                sortOrder,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dateAddedCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val duration = cursor.getLong(durationCol)
                    if (duration < 1000L) continue

                    val contentUri = ContentUris.withAppendedId(collection, id).toString()
                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() } ?: "Pista sin título"
                    val rawArtist = cursor.getString(artistCol)
                    val artist = if (rawArtist.isNullOrBlank() || rawArtist == "<unknown>") {
                        "Artista desconocido"
                    } else {
                        rawArtist
                    }
                    val rawAlbum = cursor.getString(albumCol)
                    val album = if (rawAlbum.isNullOrBlank() || rawAlbum == "<unknown>") {
                        "Álbum desconocido"
                    } else {
                        rawAlbum
                    }
                    val albumId = cursor.getLong(albumIdCol)
                    val artUri = ContentUris.withAppendedId(albumArtBase, albumId).toString()
                    val dateAddedSec = if (dateAddedCol >= 0) cursor.getLong(dateAddedCol) else 0L

                    tracks.add(
                        AudioTrack(
                            id = "ms_$id",
                            contentUri = contentUri,
                            title = title,
                            artist = artist,
                            album = album,
                            durationMs = duration,
                            albumArtUri = artUri,
                            dateAddedMs = if (dateAddedSec > 0L) dateAddedSec * 1000L else 0L,
                        ),
                    )
                }
            }
        }
        return tracks
    }

    private fun extractTrackFromUri(uri: Uri): ImportedTrackEntity? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?: queryDisplayName(uri)
                ?: "Audio local"
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }
                ?: "Artista desconocido"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }
                ?: "Importados"
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?: 0L

            val artPath = retriever.embeddedPicture?.let { bytes ->
                saveArtworkToCache(uri.toString(), bytes)
            }

            ImportedTrackEntity(
                contentUri = uri.toString(),
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs,
                albumArtUri = artPath,
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            cursor.getString(idx)?.substringBeforeLast('.')
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                }
        }.getOrNull()
    }

    private fun saveArtworkToCache(key: String, bytes: ByteArray): String? {
        return runCatching {
            val dir = File(context.cacheDir, "artwork").apply { mkdirs() }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(key.toByteArray())
                .joinToString("") { "%02x".format(it) }
                .take(24)
            val file = File(dir, "$digest.jpg")
            file.writeBytes(bytes)
            Uri.fromFile(file).toString()
        }.getOrNull()
    }
}
