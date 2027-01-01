package com.example.data.repository

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.data.local.ArtistMediaEntity
import com.example.data.local.AxiomDatabase
import com.example.data.local.CachedMediaTrackEntity
import com.example.data.local.EqualizerSettingsEntity
import com.example.data.local.FavoriteTrackEntity
import com.example.data.local.ImportedTrackEntity
import com.example.data.local.KnownTrackUriEntity
import com.example.data.local.PlaylistEntity
import com.example.data.local.PlaylistSummary
import com.example.data.local.PlaylistTrackEntity
import com.example.data.local.TrackAnalysisEntity
import com.example.data.local.TrackLyricsEntity
import com.example.data.local.TrackOverrideEntity
import com.example.data.local.TrackStatsEntity
import com.example.data.local.TransitionConfigEntity
import com.example.data.local.UserPreferencesEntity
import com.example.data.lyrics.LrclibClient
import com.example.data.lyrics.LrclibFetchResult
import com.example.data.lyrics.LyricsExtractor
import com.example.model.AudioTrack
import com.example.model.TRASH_RETENTION_DAYS
import com.example.model.TRASH_RETENTION_MS
import com.example.model.TrackAnalysis
import com.example.model.TransitionConfig
import com.example.model.TrashTrackItem
import com.example.playback.TrackAnalyzer
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class AudioLibraryRepository(private val context: Context) {
    private val database = AxiomDatabase.getInstance(context)
    private val playlistDao = database.playlistDao()
    private val importedTrackDao = database.importedTrackDao()
    private val preferencesDao = database.userPreferencesDao()
    private val trackStatsDao = database.trackStatsDao()
    private val favoriteTrackDao = database.favoriteTrackDao()
    private val equalizerDao = database.equalizerDao()
    private val trackLyricsDao = database.trackLyricsDao()
    private val trackOverrideDao = database.trackOverrideDao()
    private val knownTrackUriDao = database.knownTrackUriDao()
    private val artistMediaDao = database.artistMediaDao()
    private val cachedMediaTrackDao = database.cachedMediaTrackDao()
    private val transitionConfigDao = database.transitionConfigDao()
    private val trackAnalysisDao = database.trackAnalysisDao()
    private val artistMediaFetcher: ArtistMediaFetcher by lazy { ArtistMediaFetcher(context) }
    private val extractedLyricsCache = ConcurrentHashMap<String, String>()
    private val lrclibResolvedCache = ConcurrentHashMap<String, String>()
    private val discoveredLyricsUris = MutableStateFlow<Set<String>>(emptySet())

    private val mediaScanMutex = Mutex()
    @Volatile
    private var lastCachedTracksSnapshot: List<AudioTrack>? = null

    private val mediaStoreTracks = MutableStateFlow<List<AudioTrack>>(emptyList())
    private val demoTracksFlow = MutableStateFlow<List<AudioTrack>>(emptyList())
    private val _isInitialLibraryLoading = MutableStateFlow(false)
    val isInitialLibraryLoading: StateFlow<Boolean> = _isInitialLibraryLoading.asStateFlow()

    val userPreferences: Flow<UserPreferencesEntity> = preferencesDao
        .observePreferences()
        .map { it ?: UserPreferencesEntity() }

    private val rawMergedTracks: Flow<List<AudioTrack>> = combine(
        mediaStoreTracks,
        importedTrackDao.observeImportedTracks(),
        demoTracksFlow,
    ) { deviceTracks, imported, demoTracks ->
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
        demoTracks.forEach { demo ->
            if (!seenUris.containsKey(demo.contentUri)) {
                seenUris[demo.contentUri] = demo
            }
        }
        seenUris.values.toList()
    }

    private val overridesByUri: Flow<Map<String, TrackOverrideEntity>> = trackOverrideDao
        .observeAllOverrides()
        .map { list -> list.associateBy { it.contentUri } }

    val allTracks: Flow<List<AudioTrack>> = combine(
        rawMergedTracks,
        overridesByUri,
    ) { tracks, overrides ->
        tracks.mapNotNull { track ->
            val ov = overrides[track.contentUri]
            if (ov != null && (ov.isHidden || ov.deletedAtMs != null || ov.permanentlyDeleted)) {
                null
            } else {
                track.applyOverride(ov)
            }
        }
    }

    val hiddenTracks: Flow<List<AudioTrack>> = combine(
        rawMergedTracks,
        overridesByUri,
    ) { tracks, overrides ->
        val trackMap = tracks.associateBy { it.contentUri }
        overrides.values
            .filter { it.isHidden && it.deletedAtMs == null && !it.permanentlyDeleted }
            .map { ov ->
                val base = trackMap[ov.contentUri] ?: ov.toFallbackTrack()
                base.applyOverride(ov)
            }
            .sortedBy { it.title.lowercase() }
    }

    val trashTracks: Flow<List<TrashTrackItem>> = combine(
        rawMergedTracks,
        overridesByUri,
    ) { tracks, overrides ->
        val now = System.currentTimeMillis()
        val trackMap = tracks.associateBy { it.contentUri }
        overrides.values
            .mapNotNull { ov ->
                val deletedAt = ov.deletedAtMs
                if (deletedAt == null || ov.permanentlyDeleted) return@mapNotNull null
                val elapsed = (now - deletedAt).coerceAtLeast(0L)
                val remainingMs = (TRASH_RETENTION_MS - elapsed).coerceAtLeast(0L)
                val daysRemaining = ceil(remainingMs / (24.0 * 60.0 * 60.0 * 1000.0))
                    .toInt()
                    .coerceIn(0, TRASH_RETENTION_DAYS)
                val base = trackMap[ov.contentUri] ?: ov.toFallbackTrack()
                TrashTrackItem(
                    track = base.applyOverride(ov),
                    deletedAtMs = deletedAt,
                    daysRemaining = daysRemaining,
                )
            }
            .sortedByDescending { it.deletedAtMs }
    }

    val playlists: Flow<List<PlaylistSummary>> = combine(
        playlistDao.observePlaylists(),
        userPreferences,
    ) { saved, prefs ->
        if (prefs.demoModeEnabled) {
            saved + DemoLibraryProvider.getDemoPlaylistSummaries()
        } else {
            saved
        }
    }

    val trackStats: Flow<List<TrackStatsEntity>> = trackStatsDao.observeAllStats()

    val favoriteUris: Flow<Set<String>> = favoriteTrackDao
        .observeFavoriteUris()
        .map { it.toSet() }

    val equalizerSettings: Flow<EqualizerSettingsEntity> = equalizerDao
        .observeEqualizerSettings()
        .map { it ?: EqualizerSettingsEntity() }

    fun markInitialLoadingIfEmpty() {
        if (mediaStoreTracks.value.isEmpty()) {
            _isInitialLibraryLoading.value = true
        }
    }

    suspend fun loadCachedLibraryIfNeeded(): Boolean = withContext(Dispatchers.IO) {
        if (mediaStoreTracks.value.isNotEmpty()) {
            _isInitialLibraryLoading.value = false
            return@withContext true
        }
        val cached = runCatching { cachedMediaTrackDao.getAllCachedTracks() }
            .getOrDefault(emptyList())
        if (cached.isNotEmpty()) {
            val mapped = cached.map { entity ->
                AudioTrack(
                    id = entity.trackId,
                    contentUri = entity.contentUri,
                    title = entity.title,
                    artist = entity.artist,
                    album = entity.album,
                    durationMs = entity.durationMs,
                    albumArtUri = entity.albumArtUri,
                    dateAddedMs = entity.dateAddedMs,
                )
            }
            lastCachedTracksSnapshot = mapped
            if (mediaStoreTracks.value.isEmpty()) {
                mediaStoreTracks.value = mapped
            }
            _isInitialLibraryLoading.value = false
            return@withContext true
        }
        false
    }

    /**
     * Scans MediaStore audio tracks progressively (emitting an early initial batch
     * when no cache exists yet) and returns the number of newly added tracks
     * since the previous known baseline.
     */
    suspend fun refreshMediaStore(): Int = mediaScanMutex.withLock {
        if (mediaStoreTracks.value.isEmpty()) {
            val loadedFromCache = loadCachedLibraryIfNeeded()
            if (!loadedFromCache && mediaStoreTracks.value.isEmpty()) {
                _isInitialLibraryLoading.value = true
            }
        }
        val hadTracksBeforeScan = mediaStoreTracks.value.isNotEmpty()
        val loaded = withContext(Dispatchers.IO) {
            queryMediaStoreTracksProgressive { partialBatch ->
                if (!hadTracksBeforeScan) {
                    mediaStoreTracks.value = partialBatch
                    _isInitialLibraryLoading.value = false
                }
            }
        }
        if (mediaStoreTracks.value != loaded) {
            mediaStoreTracks.value = loaded
        }
        _isInitialLibraryLoading.value = false
        withContext(Dispatchers.IO) {
            persistCachedMediaTracksIfChanged(loaded)
            detectAndRecordNewUris(loaded.map { it.contentUri })
        }
    }

    private suspend fun persistCachedMediaTracksIfChanged(tracks: List<AudioTrack>) {
        if (lastCachedTracksSnapshot == tracks) return
        val entities = tracks.mapIndexed { index, track ->
            CachedMediaTrackEntity(
                contentUri = track.contentUri,
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationMs = track.durationMs,
                albumArtUri = track.albumArtUri,
                dateAddedMs = track.dateAddedMs,
                sortOrderIndex = index,
            )
        }
        runCatching {
            cachedMediaTrackDao.replaceAll(entities)
            lastCachedTracksSnapshot = tracks
        }
    }

    suspend fun importAudioUris(uris: List<Uri>): Pair<Int, Int> = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext 0 to 0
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
        val newlyAdded = detectAndRecordNewUris(entities.map { it.contentUri })
        entities.size to newlyAdded
    }

    private suspend fun detectAndRecordNewUris(candidateUris: List<String>): Int {
        if (candidateUris.isEmpty()) return 0
        val known = knownTrackUriDao.getAllKnownUris().toHashSet()
        val isFirstBaseline = known.isEmpty()
        val unseen = candidateUris.filter { it !in known }
        if (unseen.isNotEmpty()) {
            val now = System.currentTimeMillis()
            knownTrackUriDao.insertKnownUris(
                unseen.map { KnownTrackUriEntity(contentUri = it, firstSeenAt = now) },
            )
        }
        return if (isFirstBaseline) 0 else unseen.size
    }

    suspend fun hideTrack(track: AudioTrack) = withContext(Dispatchers.IO) {
        val existing = trackOverrideDao.getOverride(track.contentUri)
        trackOverrideDao.upsertOverride(
            (existing ?: track.toInitialOverride()).copy(
                isHidden = true,
                deletedAtMs = null,
                permanentlyDeleted = false,
            ),
        )
    }

    suspend fun unhideTrack(contentUri: String) = withContext(Dispatchers.IO) {
        val existing = trackOverrideDao.getOverride(contentUri) ?: return@withContext
        trackOverrideDao.upsertOverride(existing.copy(isHidden = false))
    }

    suspend fun unhideAllTracks() = withContext(Dispatchers.IO) {
        trackOverrideDao.unhideAll()
    }

    suspend fun renameTrack(
        track: AudioTrack,
        newTitle: String,
        newArtist: String?,
        newArtworkUri: Uri? = null,
        preparedArtworkJpeg: ByteArray? = null,
        cachedLocalArtworkUri: String? = null,
    ): com.example.data.lyrics.AudioMetadataWriteResult = withContext(Dispatchers.IO) {
        val cleanTitle = newTitle.trim().ifEmpty { track.title }
        val cleanArtist = newArtist?.trim()?.takeIf { it.isNotEmpty() }

        val artworkJpeg = preparedArtworkJpeg ?: newArtworkUri?.let { pickerUri ->
            com.example.data.lyrics.AudioTagMetadataWriter.prepareCoverArtJpeg(context, pickerUri)
        }
        val localArtworkUri = cachedLocalArtworkUri ?: artworkJpeg?.let { bytes ->
            com.example.data.lyrics.AudioTagMetadataWriter.saveCustomArtworkLocally(
                context = context,
                trackContentUri = track.contentUri,
                jpegBytes = bytes,
            )
        }

        val existing = trackOverrideDao.getOverride(track.contentUri)
        trackOverrideDao.upsertOverride(
            (existing ?: track.toInitialOverride()).copy(
                customTitle = cleanTitle,
                customArtist = cleanArtist ?: existing?.customArtist,
                customAlbumArtUri = localArtworkUri ?: existing?.customAlbumArtUri,
            ),
        )

        val result = com.example.data.lyrics.AudioTagMetadataWriter.writeTitleAndArtist(
            context = context,
            track = track,
            newTitle = cleanTitle,
            newArtist = cleanArtist,
            newArtworkJpeg = artworkJpeg,
            localArtworkUri = localArtworkUri,
        )

        if (localArtworkUri != null) {
            com.example.platform.FailedArtworkCache.clear(localArtworkUri)
            com.example.platform.FailedArtworkCache.clear(track.albumArtUri)
        }
        if (result is com.example.data.lyrics.AudioMetadataWriteResult.EmbeddedInMp3) {
            com.example.platform.FailedArtworkCache.clear(track.albumArtUri)
            runCatching { refreshMediaStore() }
        }
        result
    }

    suspend fun moveTrackToTrash(track: AudioTrack) = withContext(Dispatchers.IO) {
        val existing = trackOverrideDao.getOverride(track.contentUri)
        trackOverrideDao.upsertOverride(
            (existing ?: track.toInitialOverride()).copy(
                isHidden = false,
                deletedAtMs = System.currentTimeMillis(),
                permanentlyDeleted = false,
            ),
        )
    }

    suspend fun restoreFromTrash(contentUri: String) = withContext(Dispatchers.IO) {
        val existing = trackOverrideDao.getOverride(contentUri) ?: return@withContext
        trackOverrideDao.upsertOverride(
            existing.copy(
                deletedAtMs = null,
                permanentlyDeleted = false,
            ),
        )
    }

    suspend fun permanentlyDeleteFromTrash(contentUri: String): TrashDeleteOutcome = withContext(Dispatchers.IO) {
        val deviceResult = com.example.platform.DeviceFileDeleter.deleteAudioUris(
            context = context,
            rawUris = listOf(contentUri),
        )
        when (deviceResult) {
            is com.example.platform.DeviceDeleteResult.Completed -> {
                finalizePurgedTrashUris(listOf(contentUri))
                TrashDeleteOutcome.Completed(deletedCount = 1)
            }
            is com.example.platform.DeviceDeleteResult.NeedsUserConfirmation -> {
                TrashDeleteOutcome.NeedsPermission(
                    result = deviceResult,
                    allTargetUris = listOf(contentUri),
                    isAutoExpired = false,
                )
            }
        }
    }

    suspend fun emptyTrash(): TrashDeleteOutcome = withContext(Dispatchers.IO) {
        val trashed = trackOverrideDao.getAllTrash()
        val uris = trashed.map { it.contentUri }
        if (uris.isEmpty()) return@withContext TrashDeleteOutcome.Completed(0)

        val deviceResult = com.example.platform.DeviceFileDeleter.deleteAudioUris(
            context = context,
            rawUris = uris,
        )
        when (deviceResult) {
            is com.example.platform.DeviceDeleteResult.Completed -> {
                finalizePurgedTrashUris(uris)
                TrashDeleteOutcome.Completed(deletedCount = uris.size)
            }
            is com.example.platform.DeviceDeleteResult.NeedsUserConfirmation -> {
                TrashDeleteOutcome.NeedsPermission(
                    result = deviceResult,
                    allTargetUris = uris,
                    isAutoExpired = false,
                )
            }
        }
    }

    suspend fun purgeExpiredTrash(): TrashDeleteOutcome = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - TRASH_RETENTION_MS
        val expired = trackOverrideDao.getExpiredTrash(cutoff)
        val uris = expired.map { it.contentUri }
        if (uris.isEmpty()) return@withContext TrashDeleteOutcome.Completed(0)

        val deviceResult = com.example.platform.DeviceFileDeleter.deleteAudioUris(
            context = context,
            rawUris = uris,
        )
        when (deviceResult) {
            is com.example.platform.DeviceDeleteResult.Completed -> {
                finalizePurgedTrashUris(uris)
                TrashDeleteOutcome.Completed(deletedCount = uris.size)
            }
            is com.example.platform.DeviceDeleteResult.NeedsUserConfirmation -> {
                TrashDeleteOutcome.NeedsPermission(
                    result = deviceResult,
                    allTargetUris = uris,
                    isAutoExpired = true,
                )
            }
        }
    }

    suspend fun finalizePurgedTrashUris(
        uris: List<String>,
        retryDeviceDelete: Boolean = false,
    ): Int = withContext(Dispatchers.IO) {
        if (retryDeviceDelete) {
            com.example.platform.DeviceFileDeleter.deleteAudioUris(
                context = context,
                rawUris = uris,
                retryAfterPermission = true,
            )
        }
        uris.forEach { contentUri ->
            val existing = trackOverrideDao.getOverride(contentUri)
            if (existing != null) {
                trackOverrideDao.upsertOverride(
                    existing.copy(
                        isHidden = false,
                        deletedAtMs = null,
                        permanentlyDeleted = true,
                    ),
                )
            }
            cleanupDeletedFileArtifacts(contentUri)
        }
        uris.size
    }

    private suspend fun cleanupDeletedFileArtifacts(contentUri: String) {
        importedTrackDao.deleteTrack(contentUri)
        favoriteTrackDao.deleteFavorite(contentUri)
        trackLyricsDao.deleteLyrics(contentUri)
        runCatching {
            val uri = Uri.parse(contentUri)
            if (uri.scheme == "file") {
                val path = uri.path ?: return@runCatching
                val file = File(path)
                val restoredDir = File(context.filesDir, "drive_restored").absolutePath
                if (file.absolutePath.startsWith(restoredDir) && file.exists()) {
                    file.delete()
                }
            }
        }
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
                lastPlayedAtMs = System.currentTimeMillis(),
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
                lastPlayedAtMs = existing?.lastPlayedAtMs?.takeIf { it > 0L }
                    ?: System.currentTimeMillis(),
            ),
        )
    }

    suspend fun createPlaylist(name: String, isMixed: Boolean = false): Long {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return -1L
        return playlistDao.insertPlaylist(PlaylistEntity(name = trimmed, isMixed = isMixed))
    }

    suspend fun setPlaylistMixed(playlistId: Long, isMixed: Boolean) {
        playlistDao.updatePlaylistMixed(playlistId, isMixed)
    }

    suspend fun reorderPlaylistTracks(playlistId: Long, orderedUris: List<String>) {
        val currentEntries = playlistDao.getTracksForPlaylist(playlistId)
        val byUri = currentEntries.associateBy { it.trackUri }
        val reordered = orderedUris.mapNotNull { byUri[it] }
        if (reordered.size == currentEntries.size) {
            playlistDao.replacePlaylistOrder(playlistId, reordered)
        }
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
        if (playlistId == DemoLibraryProvider.DEMO_PLAYLIST_INDIE_ID ||
            playlistId == DemoLibraryProvider.DEMO_PLAYLIST_ACOUSTIC_ID
        ) {
            return demoTracksFlow.map { tracks ->
                DemoLibraryProvider.getDemoTracksForPlaylist(playlistId, tracks)
            }
        }
        return combine(
            playlistDao.observeTracksForPlaylist(playlistId),
            overridesByUri,
        ) { list, overrides ->
            list.mapNotNull { item ->
                val ov = overrides[item.trackUri]
                if (ov != null && (ov.isHidden || ov.deletedAtMs != null || ov.permanentlyDeleted)) {
                    null
                } else {
                    AudioTrack(
                        id = "pl_${item.entryId}",
                        contentUri = item.trackUri,
                        title = item.title,
                        artist = item.artist,
                        album = item.album,
                        durationMs = item.durationMs,
                        albumArtUri = item.albumArtUri,
                        dateAddedMs = item.addedAt,
                    ).applyOverride(ov)
                }
            }
        }
    }

    suspend fun deletePlaylist(playlistId: Long) {
        if (playlistId < 0L) return
        playlistDao.deletePlaylist(playlistId)
    }

    suspend fun setDemoModeEnabled(enabled: Boolean) {
        if (enabled) {
            val loaded = DemoLibraryProvider.loadDemoTracks(context)
            demoTracksFlow.value = loaded
        } else {
            demoTracksFlow.value = emptyList()
        }
    }

    suspend fun clearAllArtistMediaCache() = withContext(Dispatchers.IO) {
        artistMediaDao.clearAllArtistMedia()
    }

    suspend fun savePreferences(preferences: UserPreferencesEntity) {
        preferencesDao.upsertPreferences(preferences)
    }

    suspend fun saveEqualizerSettings(settings: EqualizerSettingsEntity) {
        equalizerDao.upsertEqualizerSettings(settings)
    }

    suspend fun setFavorite(contentUri: String, isFavorite: Boolean) {
        if (isFavorite) {
            favoriteTrackDao.insertFavorite(FavoriteTrackEntity(contentUri = contentUri))
        } else {
            favoriteTrackDao.deleteFavorite(contentUri)
        }
    }

    val knownLyricsUris: Flow<Set<String>> = combine(
        trackLyricsDao.observeUrisWithLyrics(),
        discoveredLyricsUris,
    ) { savedUris, discovered ->
        savedUris.toSet() + discovered
    }

    fun observeSavedLyrics(contentUri: String): Flow<TrackLyricsEntity?> {
        return trackLyricsDao.observeLyrics(contentUri)
    }

    suspend fun saveTrackLyrics(contentUri: String, rawLyrics: String) {
        extractedLyricsCache[contentUri] = rawLyrics
        lrclibResolvedCache.remove(contentUri)
        trackLyricsDao.upsertLyrics(
            TrackLyricsEntity(
                contentUri = contentUri,
                rawLyrics = rawLyrics,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun saveAndEmbedTrackLyrics(
        track: AudioTrack,
        rawLyrics: String,
        plainLyrics: String,
        syncedLines: List<Pair<Long, String>>,
    ): com.example.data.lyrics.AudioLyricsWriteResult {
        saveTrackLyrics(track.contentUri, rawLyrics)
        return com.example.data.lyrics.AudioTagLyricsWriter.writeLyricsToAudioFile(
            context = context,
            track = track,
            plainLyrics = plainLyrics,
            syncedLines = syncedLines,
            rawLrcText = rawLyrics,
        )
    }

    suspend fun deleteTrackLyrics(contentUri: String) {
        extractedLyricsCache[contentUri] = ""
        lrclibResolvedCache.remove(contentUri)
        discoveredLyricsUris.value = discoveredLyricsUris.value - contentUri
        trackLyricsDao.upsertLyrics(
            TrackLyricsEntity(
                contentUri = contentUri,
                rawLyrics = "",
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun resolveTrackLyricsOnlineThenLocal(track: AudioTrack): String? {
        lrclibResolvedCache[track.contentUri]?.let { cachedOnline ->
            if (cachedOnline.isNotEmpty()) {
                return cachedOnline
            }
            return extractEmbeddedLyricsSilently(track)
        }

        return when (val result = LrclibClient.fetchLyrics(track)) {
            is LrclibFetchResult.Found -> {
                lrclibResolvedCache[track.contentUri] = result.rawLyrics
                discoveredLyricsUris.value = discoveredLyricsUris.value + track.contentUri
                result.rawLyrics
            }

            LrclibFetchResult.NotFound -> {
                lrclibResolvedCache[track.contentUri] = ""
                extractEmbeddedLyricsSilently(track)
            }

            LrclibFetchResult.NetworkError -> {
                // Do not cache network failure so subsequent retries can query LRCLIB online
                extractEmbeddedLyricsSilently(track)
            }
        }
    }

    suspend fun extractEmbeddedLyricsSilently(track: AudioTrack): String? {
        extractedLyricsCache[track.contentUri]?.let { cached ->
            return cached.takeIf { it.isNotEmpty() }
        }
        val extracted = LyricsExtractor.extractSilently(context, track)
        extractedLyricsCache[track.contentUri] = extracted.orEmpty()
        if (!extracted.isNullOrBlank()) {
            discoveredLyricsUris.value = discoveredLyricsUris.value + track.contentUri
        }
        return extracted
    }

    suspend fun getAllSavedLyricsSnapshot(): List<TrackLyricsEntity> = withContext(Dispatchers.IO) {
        trackLyricsDao.observeUrisWithLyrics().first().mapNotNull { uri ->
            trackLyricsDao.getLyrics(uri)
        }
    }

    suspend fun getAllPlaylistsSnapshot(): List<Pair<PlaylistSummary, List<AudioTrack>>> = withContext(Dispatchers.IO) {
        val list = playlists.first()
        list.map { summary ->
            val items = playlistDao.observeTracksForPlaylist(summary.id).first().map { item ->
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
            summary to items
        }
    }

    suspend fun registerRestoredAudioFile(
        file: File,
        fallbackTitle: String,
        fallbackArtist: String,
        fallbackAlbum: String,
        fallbackDurationMs: Long,
    ): AudioTrack = withContext(Dispatchers.IO) {
        val uri = Uri.fromFile(file)
        val extracted = extractTrackFromUri(uri)
        val entity = ImportedTrackEntity(
            contentUri = uri.toString(),
            title = extracted?.title?.takeIf { it.isNotBlank() && it != "Audio local" } ?: fallbackTitle,
            artist = extracted?.artist?.takeIf { it.isNotBlank() && it != "Artista desconocido" } ?: fallbackArtist,
            album = extracted?.album?.takeIf { it.isNotBlank() && it != "Importados" } ?: fallbackAlbum,
            durationMs = extracted?.durationMs?.takeIf { it > 0L } ?: fallbackDurationMs,
            albumArtUri = extracted?.albumArtUri,
        )
        importedTrackDao.upsertTracks(listOf(entity))
        knownTrackUriDao.insertKnownUris(listOf(KnownTrackUriEntity(contentUri = entity.contentUri)))
        AudioTrack(
            id = "restored_${entity.contentUri.hashCode()}",
            contentUri = entity.contentUri,
            title = entity.title,
            artist = entity.artist,
            album = entity.album,
            durationMs = entity.durationMs,
            albumArtUri = entity.albumArtUri,
            dateAddedMs = entity.importedAt,
        )
    }

    fun observeAllArtistAvatars(): Flow<Map<String, ByteArray>> {
        return artistMediaDao.observeAllAvatars().map { records ->
            buildMap {
                records.forEach { rec ->
                    val bytes = rec.avatarBytes
                    if (bytes != null && bytes.isNotEmpty()) {
                        put(rec.artistKey, bytes)
                    }
                }
            }
        }
    }

    fun observeArtistMedia(artistName: String): Flow<ArtistMediaEntity?> {
        val key = normalizeArtistKey(artistName)
        return artistMediaDao.observeArtistMedia(key)
    }

    suspend fun ensureArtistMediaFetched(
        artistName: String,
        forceRefresh: Boolean = false,
        overwriteCustomBanner: Boolean = false,
    ): ArtistMediaEntity? = withContext(Dispatchers.IO) {
        val key = normalizeArtistKey(artistName)
        if (key.isBlank() ||
            key == "artista desconocido" ||
            key == "unknown artist" ||
            key == "unknown" ||
            key == "<unknown>" ||
            key == "varios artistas" ||
            key == "various artists"
        ) {
            return@withContext null
        }

        val existing = artistMediaDao.getArtistMedia(key)
        val hasCustomBanner = existing?.isCustomBanner == true && !overwriteCustomBanner
        val userDeletedBanner = existing?.bannerDeletedByUser == true &&
            !forceRefresh &&
            !overwriteCustomBanner
        val cachedDuplicateBanner = !hasCustomBanner &&
            existing?.avatarBytes != null &&
            existing.bannerBytes != null &&
            artistMediaFetcher.areVisuallySimilar(existing.avatarBytes, existing.bannerBytes)
        val needAvatar = forceRefresh || existing?.avatarBytes == null
        val needBanner = !hasCustomBanner &&
            !userDeletedBanner &&
            (forceRefresh || existing?.bannerBytes == null || cachedDuplicateBanner)

        if (!needAvatar && !needBanner) {
            return@withContext existing
        }

        val now = System.currentTimeMillis()
        val effectiveCooldownMs = if (existing?.avatarBytes == null || existing.bannerBytes == null) {
            ARTIST_MISSING_RETRY_COOLDOWN_MS
        } else {
            ARTIST_FETCH_COOLDOWN_MS
        }
        if (!forceRefresh &&
            !cachedDuplicateBanner &&
            existing != null &&
            (now - existing.lastAttemptAtMs) < effectiveCooldownMs
        ) {
            return@withContext existing
        }

        val excludedUrls = existing?.excludedBannerUrlsCsv
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            .orEmpty()
        val excludedSignatures = artistMediaFetcher.parseExclusionSignatures(
            existing?.excludedBannerHashesCsv.orEmpty(),
        )

        val fetched = artistMediaFetcher.fetchArtistMedia(
            artistName = artistName,
            needAvatar = needAvatar,
            needBanner = needBanner,
            existingAvatarBytes = if (needAvatar) null else existing?.avatarBytes,
            bannerSearchHint = existing?.bannerSearchHint,
            excludedBannerUrls = excludedUrls,
            excludedBannerSignatures = excludedSignatures,
        )

        val mergedAvatar = fetched.avatarBytes ?: existing?.avatarBytes
        var usedNewBanner = false
        val mergedBanner = when {
            hasCustomBanner -> existing?.bannerBytes
            userDeletedBanner -> null
            fetched.bannerBytes != null -> {
                if (mergedAvatar != null &&
                    artistMediaFetcher.areVisuallySimilar(mergedAvatar, fetched.bannerBytes)
                ) {
                    null
                } else {
                    usedNewBanner = true
                    fetched.bannerBytes
                }
            }
            cachedDuplicateBanner -> null
            else -> existing?.bannerBytes?.takeUnless { prev ->
                mergedAvatar != null && artistMediaFetcher.areVisuallySimilar(mergedAvatar, prev)
            }
        }
        val mergedBannerUrl = when {
            hasCustomBanner || mergedBanner == null -> null
            usedNewBanner -> fetched.bannerUrl
            else -> existing?.bannerSourceUrl
        }
        val mergedBannerDeletedByUser = if (mergedBanner != null) {
            false
        } else {
            existing?.bannerDeletedByUser == true
        }

        val updated = ArtistMediaEntity(
            artistKey = key,
            artistName = artistName.trim(),
            avatarBytes = mergedAvatar,
            bannerBytes = mergedBanner,
            isCustomBanner = hasCustomBanner,
            bannerSourceUrl = mergedBannerUrl,
            bannerDeletedByUser = mergedBannerDeletedByUser,
            bannerSearchHint = existing?.bannerSearchHint,
            excludedBannerUrlsCsv = existing?.excludedBannerUrlsCsv.orEmpty(),
            excludedBannerHashesCsv = existing?.excludedBannerHashesCsv.orEmpty(),
            lastAttemptAtMs = now,
            updatedAtMs = now,
        )
        artistMediaDao.upsertArtistMedia(updated)
        updated
    }

    suspend fun searchArtistBannerWithHint(
        artistName: String,
        searchHint: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val key = normalizeArtistKey(artistName)
        val cleanHint = searchHint.trim()
        if (key.isBlank() || cleanHint.isBlank()) return@withContext false

        val existing = artistMediaDao.getArtistMedia(key)
        val now = System.currentTimeMillis()

        val excludedUrls = buildSet {
            existing?.excludedBannerUrlsCsv
                ?.lineSequence()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.forEach { add(it) }
            existing?.bannerSourceUrl
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { add(it) }
        }
        val currentBannerSig = artistMediaFetcher.buildBannerExclusionSignature(existing?.bannerBytes)
        val combinedSignaturesCsv = listOfNotNull(
            existing?.excludedBannerHashesCsv?.takeIf { it.isNotBlank() },
            currentBannerSig,
        ).joinToString(";")
        val excludedSignatures = artistMediaFetcher.parseExclusionSignatures(combinedSignaturesCsv)

        val fetched = artistMediaFetcher.fetchArtistMedia(
            artistName = artistName,
            needAvatar = existing?.avatarBytes == null,
            needBanner = true,
            existingAvatarBytes = existing?.avatarBytes,
            bannerSearchHint = cleanHint,
            excludedBannerUrls = excludedUrls,
            excludedBannerSignatures = excludedSignatures,
        )

        val mergedAvatar = fetched.avatarBytes ?: existing?.avatarBytes
        val newBanner = fetched.bannerBytes?.takeUnless { candidate ->
            mergedAvatar != null && artistMediaFetcher.areVisuallySimilar(mergedAvatar, candidate)
        }

        val updated = ArtistMediaEntity(
            artistKey = key,
            artistName = artistName.trim(),
            avatarBytes = mergedAvatar,
            bannerBytes = newBanner ?: existing?.bannerBytes,
            isCustomBanner = if (newBanner != null) false else (existing?.isCustomBanner == true),
            bannerSourceUrl = if (newBanner != null) fetched.bannerUrl else existing?.bannerSourceUrl,
            bannerDeletedByUser = if (newBanner != null) false else (existing?.bannerDeletedByUser == true),
            bannerSearchHint = cleanHint,
            excludedBannerUrlsCsv = existing?.excludedBannerUrlsCsv.orEmpty(),
            excludedBannerHashesCsv = existing?.excludedBannerHashesCsv.orEmpty(),
            lastAttemptAtMs = now,
            updatedAtMs = now,
        )
        artistMediaDao.upsertArtistMedia(updated)
        newBanner != null
    }

    suspend fun saveCustomArtistBanner(artistName: String, imageUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val key = normalizeArtistKey(artistName)
        if (key.isBlank()) return@withContext false
        val compressedBanner = artistMediaFetcher.processCustomBannerUri(imageUri) ?: return@withContext false
        val existing = artistMediaDao.getArtistMedia(key)
        val updated = ArtistMediaEntity(
            artistKey = key,
            artistName = artistName.trim(),
            avatarBytes = existing?.avatarBytes,
            bannerBytes = compressedBanner,
            isCustomBanner = true,
            bannerSourceUrl = null,
            bannerDeletedByUser = false,
            bannerSearchHint = existing?.bannerSearchHint,
            excludedBannerUrlsCsv = existing?.excludedBannerUrlsCsv.orEmpty(),
            excludedBannerHashesCsv = existing?.excludedBannerHashesCsv.orEmpty(),
            lastAttemptAtMs = existing?.lastAttemptAtMs ?: 0L,
            updatedAtMs = System.currentTimeMillis(),
        )
        artistMediaDao.upsertArtistMedia(updated)
        true
    }

    suspend fun deleteArtistBanner(artistName: String): Boolean = withContext(Dispatchers.IO) {
        val key = normalizeArtistKey(artistName)
        if (key.isBlank()) return@withContext false
        val existing = artistMediaDao.getArtistMedia(key) ?: return@withContext false
        val currentBanner = existing.bannerBytes ?: return@withContext false
        if (currentBanner.isEmpty()) return@withContext false

        val updatedExcludedUrls = LinkedHashSet<String>().apply {
            existing.excludedBannerUrlsCsv
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { add(it) }
            existing.bannerSourceUrl
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { add(it) }
        }.toList().takeLast(MAX_EXCLUDED_BANNER_HISTORY).joinToString("\n")

        val newSignature = artistMediaFetcher.buildBannerExclusionSignature(currentBanner)
        val updatedExcludedHashes = LinkedHashSet<String>().apply {
            existing.excludedBannerHashesCsv
                .split(';')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { add(it) }
            if (!newSignature.isNullOrBlank()) {
                add(newSignature)
            }
        }.toList().takeLast(MAX_EXCLUDED_BANNER_HISTORY).joinToString(";")

        artistMediaDao.upsertArtistMedia(
            existing.copy(
                bannerBytes = null,
                bannerSourceUrl = null,
                isCustomBanner = false,
                bannerDeletedByUser = true,
                excludedBannerUrlsCsv = updatedExcludedUrls,
                excludedBannerHashesCsv = updatedExcludedHashes,
                updatedAtMs = System.currentTimeMillis(),
            ),
        )
        true
    }

    suspend fun resetCustomArtistBanner(artistName: String): ArtistMediaEntity? = withContext(Dispatchers.IO) {
        val key = normalizeArtistKey(artistName)
        if (key.isBlank()) return@withContext null
        val existing = artistMediaDao.getArtistMedia(key)
        if (existing != null) {
            artistMediaDao.upsertArtistMedia(
                existing.copy(
                    bannerBytes = null,
                    bannerSourceUrl = null,
                    isCustomBanner = false,
                    bannerDeletedByUser = false,
                    updatedAtMs = System.currentTimeMillis(),
                ),
            )
        }
        ensureArtistMediaFetched(
            artistName = artistName,
            forceRefresh = true,
            overwriteCustomBanner = true,
        )
    }

    companion object {
        private const val ARTIST_FETCH_COOLDOWN_MS = 12 * 60 * 60 * 1000L
        private const val ARTIST_MISSING_RETRY_COOLDOWN_MS = 20_000L
        private const val MAX_EXCLUDED_BANNER_HISTORY = 25
        private const val INITIAL_PROGRESSIVE_BATCH_SIZE = 20
        private const val SECONDARY_PROGRESSIVE_BATCH_SIZE = 120

        fun normalizeArtistKey(artistName: String): String = artistName.trim().lowercase()
    }

    private fun AudioTrack.applyOverride(ov: TrackOverrideEntity?): AudioTrack {
        if (ov == null) return this
        return copy(
            title = ov.customTitle?.takeIf { it.isNotBlank() } ?: title,
            artist = ov.customArtist?.takeIf { it.isNotBlank() } ?: artist,
            albumArtUri = ov.customAlbumArtUri?.takeIf { it.isNotBlank() } ?: albumArtUri,
        )
    }

    private fun AudioTrack.toInitialOverride(): TrackOverrideEntity {
        return TrackOverrideEntity(
            contentUri = contentUri,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            albumArtUri = albumArtUri,
        )
    }

    private fun TrackOverrideEntity.toFallbackTrack(): AudioTrack {
        return AudioTrack(
            id = "ov_${contentUri.hashCode()}",
            contentUri = contentUri,
            title = customTitle ?: title,
            artist = customArtist ?: artist,
            album = album,
            durationMs = durationMs,
            albumArtUri = customAlbumArtUri?.takeIf { it.isNotBlank() } ?: albumArtUri,
        )
    }

    private fun queryMediaStoreTracksProgressive(
        onBatchReady: (List<AudioTrack>) -> Unit = {},
    ): List<AudioTrack> {
        val tracks = mutableListOf<AudioTrack>()
        var emittedInitialBatch = false
        var lastEmittedCount = 0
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
                    val artUri = if (albumId > 0L) {
                        ContentUris.withAppendedId(albumArtBase, albumId).toString()
                    } else {
                        null
                    }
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

                    if (!emittedInitialBatch && tracks.size >= INITIAL_PROGRESSIVE_BATCH_SIZE) {
                        emittedInitialBatch = true
                        lastEmittedCount = tracks.size
                        onBatchReady(tracks.toList())
                    } else if (emittedInitialBatch && (tracks.size - lastEmittedCount) >= SECONDARY_PROGRESSIVE_BATCH_SIZE) {
                        lastEmittedCount = tracks.size
                        onBatchReady(tracks.toList())
                    }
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

    fun observeTransitionConfig(trackAId: String, trackBId: String): Flow<TransitionConfig?> {
        return transitionConfigDao.observeConfig(trackAId, trackBId).map { entity ->
            entity?.let(TransitionConfig::fromEntity)
        }
    }

    fun observeAllTransitionConfigs(): Flow<List<TransitionConfig>> {
        return transitionConfigDao.observeAllConfigs().map { list ->
            list.map(TransitionConfig::fromEntity)
        }
    }

    suspend fun getTransitionConfig(trackAId: String, trackBId: String): TransitionConfig? {
        return transitionConfigDao.getConfig(trackAId, trackBId)?.let(TransitionConfig::fromEntity)
    }

    suspend fun saveTransitionConfig(config: TransitionConfig) {
        transitionConfigDao.upsertConfig(config.toEntity())
    }

    suspend fun deleteTransitionConfig(trackAId: String, trackBId: String) {
        transitionConfigDao.deleteConfig(trackAId, trackBId)
    }

    fun observeAllTrackAnalyses(): Flow<Map<String, TrackAnalysis>> {
        return trackAnalysisDao.observeAllAnalyses().map { list ->
            list.associate { entity ->
                entity.trackId to TrackAnalysis.fromEntity(entity)
            }
        }
    }

    suspend fun getOrAnalyzeTrack(track: AudioTrack): TrackAnalysis = withContext(Dispatchers.IO) {
        val cached: TrackAnalysisEntity? = trackAnalysisDao.getAnalysis(track.contentUri)
        if (cached != null) {
            val parsed = TrackAnalysis.fromEntity(cached)
            if (parsed.waveformPeaks.isNotEmpty() && parsed.bpm >= 60f && parsed.hasRichSpectralData) {
                return@withContext parsed
            }
        }
        val analyzed = TrackAnalyzer.analyzeTrack(context, track)
        trackAnalysisDao.upsertAnalysis(analyzed.toEntity())
        analyzed
    }
}

sealed interface TrashDeleteOutcome {
    data class Completed(val deletedCount: Int) : TrashDeleteOutcome
    data class NeedsPermission(
        val result: com.example.platform.DeviceDeleteResult.NeedsUserConfirmation,
        val allTargetUris: List<String>,
        val isAutoExpired: Boolean,
    ) : TrashDeleteOutcome
}


