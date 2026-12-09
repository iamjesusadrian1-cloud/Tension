package com.example.ui.home

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.demo.DemoLibraryProvider
import com.example.data.drive.GoogleDriveBackupManager
import com.example.data.local.EqualizerSettingsEntity
import com.example.data.local.PlaylistSummary
import com.example.data.local.TrackStatsEntity
import com.example.data.local.UserPreferencesEntity
import com.example.data.lyrics.LyricsExtractor
import com.example.data.lyrics.TrackLyricsData
import com.example.data.repository.AudioLibraryRepository
import com.example.model.AudioSettingsState
import com.example.model.AudioTrack
import com.example.model.DriveBackupState
import com.example.model.EQ_MAX_DB
import com.example.model.EQ_MIN_DB
import com.example.model.EqualizerPreset
import com.example.model.EqualizerState
import com.example.model.LibraryStats
import com.example.model.NotificationSettingsState
import com.example.model.SleepTimerState
import com.example.model.SongSortOrder
import com.example.model.TrashTrackItem
import com.example.platform.DevicePlatformInfo
import com.example.platform.NotificationHelper
import com.example.platform.PlatformDetector
import com.example.playback.DspEngineType
import com.example.playback.PlaybackController
import com.example.playback.PlaybackUiState
import com.example.ui.theme.AxiomThemePalette
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryTab(
    @StringRes val titleRes: Int,
    val testTag: String,
) {
    SONGS(titleRes = R.string.tab_songs, testTag = "tab_songs"),
    PLAYLISTS(titleRes = R.string.tab_playlists, testTag = "tab_playlists"),
    ARTISTS(titleRes = R.string.tab_artists, testTag = "tab_artists"),
    ALBUMS(titleRes = R.string.tab_albums, testTag = "tab_albums"),
}

enum class AxiomDestination {
    HOME,
    SEARCH,
    ARTIST_DETAIL,
    PLAYER,
    EQUALIZER,
    SETTINGS,
}

data class ArtistGroup(
    val name: String,
    val tracks: List<AudioTrack>,
    val latestArtUri: String? = null,
)

data class AlbumGroup(
    val name: String,
    val artist: String,
    val albumArtUri: String?,
    val tracks: List<AudioTrack>,
)

data class HomeUiState(
    val currentDestination: AxiomDestination = AxiomDestination.HOME,
    val playerReturnDestination: AxiomDestination = AxiomDestination.HOME,
    val selectedTab: LibraryTab = LibraryTab.SONGS,
    val platformInfo: DevicePlatformInfo = DevicePlatformInfo(),
    val activePalette: AxiomThemePalette = AxiomThemePalette.NEON_VICE,
    val customAccent: Color? = null,
    val savedCustomAccent: Color = Color(0xFFA855F7),
    val demoModeEnabled: Boolean = false,
    val sortOrder: SongSortOrder = SongSortOrder.ALPHABETICAL_AZ,
    val searchQuery: String = "",
    val hasAudioPermission: Boolean = false,
    val allTracks: List<AudioTrack> = emptyList(),
    val sortedTracks: List<AudioTrack> = emptyList(),
    val filteredTracks: List<AudioTrack> = emptyList(),
    val hiddenTracks: List<AudioTrack> = emptyList(),
    val trashTracks: List<TrashTrackItem> = emptyList(),
    val trackStatsByUri: Map<String, TrackStatsEntity> = emptyMap(),
    val favoriteUris: Set<String> = emptySet(),
    val knownLyricsUris: Set<String> = emptySet(),
    val playlists: List<PlaylistSummary> = emptyList(),
    val selectedPlaylist: PlaylistSummary? = null,
    val selectedPlaylistTracks: List<AudioTrack> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
    val selectedArtist: ArtistGroup? = null,
    val albums: List<AlbumGroup> = emptyList(),
    val favoriteTracks: List<AudioTrack> = emptyList(),
    val recentTracks: List<AudioTrack> = emptyList(),
    val mostPlayedTracks: List<AudioTrack> = emptyList(),
    val libraryStats: LibraryStats = LibraryStats(),
    val equalizer: EqualizerState = EqualizerState(),
    val audioSettings: AudioSettingsState = AudioSettingsState(),
    val notificationSettings: NotificationSettingsState = NotificationSettingsState(),
    val sleepTimer: SleepTimerState = SleepTimerState(),
    val powerSavingModeEnabled: Boolean = false,
    val driveBackup: DriveBackupState = DriveBackupState(),
    val dspEngineType: DspEngineType = DspEngineType.STANDBY,
    val playback: PlaybackUiState = PlaybackUiState(),
    val currentTrackLyrics: TrackLyricsData = TrackLyricsData(),
)

private data class LocalUiFilterState(
    val currentDestination: AxiomDestination = AxiomDestination.HOME,
    val playerReturnDestination: AxiomDestination = AxiomDestination.HOME,
    val selectedTab: LibraryTab = LibraryTab.SONGS,
    val platformInfo: DevicePlatformInfo = DevicePlatformInfo(),
    val searchQuery: String = "",
    val hasAudioPermission: Boolean = false,
    val selectedPlaylistId: Long? = null,
    val selectedArtistName: String? = null,
    val powerSavingModeEnabled: Boolean = false,
    val sortShuffleSeed: Long = System.currentTimeMillis(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = AudioLibraryRepository(application)
    private val driveBackupManager = GoogleDriveBackupManager(application, repository)
    private val driveLiveStatus = MutableStateFlow(DriveLiveProgress())
    private var latestNotificationSettings = NotificationSettingsState()

    private val playbackController = PlaybackController(
        context = application,
        onTrackStarted = { track ->
            viewModelScope.launch { repository.recordTrackStarted(track) }
        },
        onListeningElapsed = { track, deltaMs ->
            viewModelScope.launch { repository.recordListeningProgress(track, deltaMs) }
        },
        onPlaybackVisualChanged = { track, isPlaying ->
            if (track != null && latestNotificationSettings.notifyPlaybackStatus) {
                NotificationHelper.notifyPlaybackState(
                    context = getApplication(),
                    title = track.title,
                    artist = track.artist,
                    isPlaying = isPlaying,
                )
            } else {
                NotificationHelper.clearPlaybackNotification(getApplication())
            }
        },
        onSleepTimerEnded = {
            if (latestNotificationSettings.notifySleepTimer) {
                NotificationHelper.notifySleepTimerFinished(getApplication())
            }
        },
    )

    private val powerPrefs = application.getSharedPreferences("axiom_power_prefs", android.content.Context.MODE_PRIVATE)
    private var initialAutoScanConsumed = false

    private val localFilterState = MutableStateFlow(
        LocalUiFilterState(
            platformInfo = PlatformDetector.detect(application),
            hasAudioPermission = checkAudioPermission(),
            powerSavingModeEnabled = powerPrefs.getBoolean("power_saving_mode", false),
        ),
    )

    private val selectedPlaylistTracksFlow = localFilterState
        .flatMapLatest { filter ->
            val id = filter.selectedPlaylistId
            if (id != null) repository.observePlaylistTracks(id) else flowOf(emptyList())
        }

    private data class DriveLiveProgress(
        val isBusy: Boolean = false,
        val statusMessage: String? = null,
        val progressCurrent: Int = 0,
        val progressTotal: Int = 0,
    )

    private data class SecondarySettingsData(
        val hiddenTracks: List<AudioTrack>,
        val trashTracks: List<TrashTrackItem>,
        val sleepTimer: SleepTimerState,
        val driveProgress: DriveLiveProgress,
    )

    private val secondarySettingsFlow = combine(
        repository.hiddenTracks,
        repository.trashTracks,
        playbackController.sleepTimerState,
        driveLiveStatus,
    ) { hidden, trash, sleepTimer, driveProgress ->
        SecondarySettingsData(
            hiddenTracks = hidden,
            trashTracks = trash,
            sleepTimer = sleepTimer,
            driveProgress = driveProgress,
        )
    }

    private data class PersistedData(
        val prefs: UserPreferencesEntity,
        val stats: List<TrackStatsEntity>,
        val favoriteUris: Set<String>,
        val equalizerEntity: EqualizerSettingsEntity,
        val dspEngineType: DspEngineType,
        val knownLyricsUris: Set<String>,
        val secondary: SecondarySettingsData,
    )

    @Suppress("UNCHECKED_CAST")
    private val userPersistedDataFlow = combine(
        repository.userPreferences,
        repository.trackStats,
        repository.favoriteUris,
        repository.equalizerSettings,
        playbackController.dspEngineType,
        repository.knownLyricsUris,
        secondarySettingsFlow,
    ) { values ->
        PersistedData(
            prefs = values[0] as UserPreferencesEntity,
            stats = values[1] as List<TrackStatsEntity>,
            favoriteUris = values[2] as Set<String>,
            equalizerEntity = values[3] as EqualizerSettingsEntity,
            dspEngineType = values[4] as DspEngineType,
            knownLyricsUris = values[5] as Set<String>,
            secondary = values[6] as SecondarySettingsData,
        )
    }

    private val currentTrackLyricsFlow = playbackController.playbackState
        .map { it.currentTrack }
        .distinctUntilChangedBy { it?.contentUri }
        .flatMapLatest { track ->
            if (track == null) {
                flowOf(TrackLyricsData())
            } else {
                repository.observeSavedLyrics(track.contentUri)
                    .mapLatest { savedEntity ->
                        if (savedEntity != null) {
                            if (savedEntity.rawLyrics.isBlank()) {
                                TrackLyricsData()
                            } else {
                                LyricsExtractor.parseLyrics(savedEntity.rawLyrics, isUserSaved = true)
                            }
                        } else {
                            val extracted = repository.extractEmbeddedLyricsSilently(track)
                            if (!extracted.isNullOrBlank()) {
                                LyricsExtractor.parseLyrics(extracted, isUserSaved = false)
                            } else {
                                TrackLyricsData()
                            }
                        }
                    }
                    .onStart { emit(TrackLyricsData()) }
            }
        }

    val uiState: StateFlow<HomeUiState> = combine(
        localFilterState,
        repository.allTracks,
        repository.playlists,
        selectedPlaylistTracksFlow,
        userPersistedDataFlow,
        playbackController.playbackState,
        currentTrackLyricsFlow,
    ) { values ->
        val filter = values[0] as LocalUiFilterState
        @Suppress("UNCHECKED_CAST")
        val tracks = values[1] as List<AudioTrack>
        @Suppress("UNCHECKED_CAST")
        val playlists = values[2] as List<PlaylistSummary>
        @Suppress("UNCHECKED_CAST")
        val playlistTracks = values[3] as List<AudioTrack>
        val persisted = values[4] as PersistedData
        val prefs = persisted.prefs
        val statsList = persisted.stats
        val favoriteUris = persisted.favoriteUris
        val equalizerState = persisted.equalizerEntity.toModel()
        val dspType = persisted.dspEngineType
        val playback = values[5] as PlaybackUiState
        val currentTrackLyrics = values[6] as TrackLyricsData

        val sortOrder = runCatching { SongSortOrder.valueOf(prefs.sortOrder) }
            .getOrDefault(SongSortOrder.ALPHABETICAL_AZ)
        val sortedTracks = sortTracks(tracks, sortOrder, filter.sortShuffleSeed)

        val query = filter.searchQuery.trim()
        val filtered = if (query.isEmpty()) {
            sortedTracks
        } else {
            sortedTracks.filter {
                it.title.contains(query, ignoreCase = true) ||
                    it.artist.contains(query, ignoreCase = true) ||
                    it.album.contains(query, ignoreCase = true)
            }
        }

        val artists = tracks
            .groupBy { it.artist }
            .map { (artist, groupTracks) ->
                val latestFirst = groupTracks.sortedByDescending { it.dateAddedMs }
                val latestArtUri = latestFirst.firstOrNull()?.albumArtUri
                    ?: latestFirst.firstNotNullOfOrNull { it.albumArtUri }
                ArtistGroup(
                    name = artist,
                    tracks = latestFirst,
                    latestArtUri = latestArtUri,
                )
            }
            .sortedWith(
                compareByDescending<ArtistGroup> { it.tracks.size }
                    .thenBy { it.name.lowercase() },
            )

        val albums = tracks
            .groupBy { it.album }
            .map { (album, groupTracks) ->
                val first = groupTracks.first()
                AlbumGroup(
                    name = album,
                    artist = first.artist,
                    albumArtUri = groupTracks.firstNotNullOfOrNull { it.albumArtUri },
                    tracks = groupTracks,
                )
            }
            .sortedBy { it.name.lowercase() }

        val tracksByUri = tracks.associateBy { it.contentUri }
        val favoriteTracks = favoriteUris.mapNotNull { tracksByUri[it] }
        val recentTracks = statsList
            .asSequence()
            .filter { it.playCount > 0 || it.lastPlayedAtMs > 0L }
            .sortedWith(
                compareByDescending<TrackStatsEntity> { it.lastPlayedAtMs }
                    .thenByDescending { it.listenedMs }
                    .thenByDescending { it.playCount },
            )
            .mapNotNull { tracksByUri[it.contentUri] }
            .take(100)
            .toList()
        val mostPlayedTracks = statsList
            .asSequence()
            .filter { it.playCount > 0 }
            .sortedWith(
                compareByDescending<TrackStatsEntity> { it.playCount }
                    .thenByDescending { it.listenedMs },
            )
            .mapNotNull { tracksByUri[it.contentUri] }
            .take(100)
            .toList()

        val libraryStats = computeLibraryStats(tracks, statsList)

        val palette = runCatching { AxiomThemePalette.valueOf(prefs.paletteName) }
            .getOrDefault(AxiomThemePalette.NEON_VICE)
        val customAccent = prefs.customAccentArgb?.let { Color(it.toInt()) }
        val savedCustomAccent = prefs.savedCustomAccentArgb?.let { Color(it.toInt()) } ?: Color(0xFFA855F7)
        val audioSettings = AudioSettingsState(
            crossfadeSeconds = prefs.crossfadeSeconds.coerceIn(0, 12),
            gaplessEnabled = prefs.gaplessEnabled,
            volumeNormalization = prefs.volumeNormalization,
            skipSilenceEnabled = prefs.skipSilenceEnabled,
            fadeOnPauseEnabled = prefs.fadeOnPauseEnabled,
        )
        val notificationSettings = NotificationSettingsState(
            notifyNewSongs = prefs.notifyNewSongs,
            notifyPlaybackStatus = prefs.notifyPlaybackStatus,
            notifySleepTimer = prefs.notifySleepTimer,
            notifyBackupReminder = prefs.notifyBackupReminder,
        )
        val driveBackup = DriveBackupState(
            isConnected = !prefs.driveConnectedEmail.isNullOrBlank(),
            connectedEmail = prefs.driveConnectedEmail,
            compressionEnabled = prefs.driveBackupCompression,
            isBusy = persisted.secondary.driveProgress.isBusy,
            statusMessage = persisted.secondary.driveProgress.statusMessage,
            progressCurrent = persisted.secondary.driveProgress.progressCurrent,
            progressTotal = persisted.secondary.driveProgress.progressTotal,
            lastBackupMs = prefs.lastDriveBackupMs,
            backedUpSongCount = prefs.lastDriveBackupCount,
            backupBytesUsed = prefs.lastDriveBackupBytes,
            backupBytesSaved = prefs.lastDriveSavedBytes,
        )

        val selectedPlaylist = playlists.firstOrNull { it.id == filter.selectedPlaylistId }
        val selectedArtist = filter.selectedArtistName?.let { name ->
            artists.firstOrNull { it.name == name }
        }
        val demoUris = tracks.asSequence().filter { it.isDemo }.map { it.contentUri }.toSet()

        HomeUiState(
            currentDestination = filter.currentDestination,
            playerReturnDestination = filter.playerReturnDestination,
            selectedTab = filter.selectedTab,
            platformInfo = filter.platformInfo,
            activePalette = palette,
            customAccent = customAccent,
            savedCustomAccent = savedCustomAccent,
            demoModeEnabled = prefs.demoModeEnabled,
            sortOrder = sortOrder,
            searchQuery = filter.searchQuery,
            hasAudioPermission = filter.hasAudioPermission,
            allTracks = tracks,
            sortedTracks = sortedTracks,
            filteredTracks = filtered,
            hiddenTracks = persisted.secondary.hiddenTracks,
            trashTracks = persisted.secondary.trashTracks,
            trackStatsByUri = statsList.associateBy { it.contentUri },
            favoriteUris = favoriteUris,
            knownLyricsUris = persisted.knownLyricsUris + demoUris,
            playlists = playlists,
            selectedPlaylist = selectedPlaylist,
            selectedPlaylistTracks = playlistTracks,
            artists = artists,
            selectedArtist = selectedArtist,
            albums = albums,
            favoriteTracks = favoriteTracks,
            recentTracks = recentTracks,
            mostPlayedTracks = mostPlayedTracks,
            libraryStats = libraryStats,
            equalizer = equalizerState,
            audioSettings = audioSettings,
            notificationSettings = notificationSettings,
            sleepTimer = persisted.secondary.sleepTimer,
            powerSavingModeEnabled = filter.powerSavingModeEnabled,
            driveBackup = driveBackup,
            dspEngineType = dspType,
            playback = playback,
            currentTrackLyrics = currentTrackLyrics,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = HomeUiState(
            platformInfo = PlatformDetector.detect(application),
            hasAudioPermission = checkAudioPermission(),
        ),
    )

    init {
        NotificationHelper.ensureChannels(application)
        viewModelScope.launch {
            repository.purgeExpiredTrash()
        }
        if (checkAudioPermission()) {
            refreshLibrary()
        }
        viewModelScope.launch {
            val prefs = repository.userPreferences.first()
            playbackController.setSpeedAndPitch(prefs.playbackSpeed, prefs.pitchSemitones)
        }
        viewModelScope.launch {
            repository.userPreferences.collect { prefs ->
                latestNotificationSettings = NotificationSettingsState(
                    notifyNewSongs = prefs.notifyNewSongs,
                    notifyPlaybackStatus = prefs.notifyPlaybackStatus,
                    notifySleepTimer = prefs.notifySleepTimer,
                    notifyBackupReminder = prefs.notifyBackupReminder,
                )
                playbackController.applyAudioSettings(
                    AudioSettingsState(
                        crossfadeSeconds = prefs.crossfadeSeconds.coerceIn(0, 12),
                        gaplessEnabled = prefs.gaplessEnabled,
                        volumeNormalization = prefs.volumeNormalization,
                        skipSilenceEnabled = prefs.skipSilenceEnabled,
                        fadeOnPauseEnabled = prefs.fadeOnPauseEnabled,
                    ),
                )
            }
        }
        viewModelScope.launch {
            repository.equalizerSettings.collect { entity ->
                playbackController.applyEqualizer(entity.toModel())
            }
        }
    }

    private fun sortTracks(
        tracks: List<AudioTrack>,
        order: SongSortOrder,
        shuffleSeed: Long,
    ): List<AudioTrack> {
        if (tracks.isEmpty()) return emptyList()
        return when (order) {
            SongSortOrder.ALPHABETICAL_AZ -> tracks.sortedBy { it.title.lowercase() }
            SongSortOrder.RECENT_FIRST -> {
                val (known, unknown) = tracks.partition { it.dateAddedMs > 0L }
                val distinctKnownTimestamps = known.map { it.dateAddedMs }.distinct().size
                if (known.isEmpty() || (tracks.size > 1 && distinctKnownTimestamps <= 1 && unknown.isEmpty())) {
                    // Arrival order cannot be distinguished -> fall back to random order
                    tracks.shuffled(Random(shuffleSeed))
                } else {
                    val sortedKnown = known.sortedByDescending { it.dateAddedMs }
                    val shuffledUnknown = unknown.shuffled(Random(shuffleSeed))
                    sortedKnown + shuffledUnknown
                }
            }
        }
    }

    private fun computeLibraryStats(
        tracks: List<AudioTrack>,
        stats: List<TrackStatsEntity>,
    ): LibraryStats {
        val totalMinutes = stats.sumOf { it.listenedMs } / 60_000L
        val validArtistStats = stats.filter {
            it.artist.isNotBlank() && it.artist != "Artista desconocido"
        }.ifEmpty { stats }
        val favoriteArtist = validArtistStats
            .groupBy { it.artist }
            .maxByOrNull { (_, group) ->
                group.sumOf { it.listenedMs } * 1000L + group.sumOf { it.playCount }
            }
            ?.key

        val validAlbumStats = stats.filter {
            it.album.isNotBlank() && it.album != "Álbum desconocido" && it.album != "Importados"
        }.ifEmpty { stats }
        val topAlbum = validAlbumStats
            .groupBy { it.album }
            .maxByOrNull { (_, group) ->
                group.sumOf { it.listenedMs } * 1000L + group.sumOf { it.playCount }
            }
            ?.key

        return LibraryStats(
            totalSongs = tracks.size,
            totalMinutesPlayed = totalMinutes,
            favoriteArtist = favoriteArtist,
            topAlbum = topAlbum,
        )
    }

    fun refreshPlatformInfo() {
        val detected = PlatformDetector.detect(getApplication())
        localFilterState.update { it.copy(platformInfo = detected) }
    }

    fun navigateTo(destination: AxiomDestination) {
        localFilterState.update { state ->
            val updatedReturn = if (
                destination == AxiomDestination.PLAYER &&
                state.currentDestination != AxiomDestination.PLAYER &&
                state.currentDestination != AxiomDestination.EQUALIZER
            ) {
                state.currentDestination
            } else {
                state.playerReturnDestination
            }
            if (destination != AxiomDestination.SEARCH && state.currentDestination == AxiomDestination.SEARCH) {
                state.copy(
                    currentDestination = destination,
                    playerReturnDestination = updatedReturn,
                    searchQuery = "",
                )
            } else {
                state.copy(
                    currentDestination = destination,
                    playerReturnDestination = updatedReturn,
                )
            }
        }
    }

    fun collapsePlayer() {
        localFilterState.update { state ->
            val target = if (state.playerReturnDestination == AxiomDestination.ARTIST_DETAIL &&
                state.selectedArtistName == null
            ) {
                AxiomDestination.HOME
            } else {
                state.playerReturnDestination
            }
            state.copy(currentDestination = target)
        }
    }

    fun openArtistDetail(artistName: String) {
        localFilterState.update {
            it.copy(
                selectedArtistName = artistName,
                currentDestination = AxiomDestination.ARTIST_DETAIL,
            )
        }
    }

    fun closeArtistDetail() {
        localFilterState.update {
            it.copy(
                selectedArtistName = null,
                currentDestination = AxiomDestination.HOME,
            )
        }
    }

    fun selectTab(tab: LibraryTab) {
        localFilterState.update { it.copy(selectedTab = tab) }
    }

    fun updateSearchQuery(query: String) {
        localFilterState.update { it.copy(searchQuery = query) }
    }

    fun setSortOrder(order: SongSortOrder) {
        if (order == SongSortOrder.RECENT_FIRST) {
            localFilterState.update { it.copy(sortShuffleSeed = System.currentTimeMillis()) }
        }
        viewModelScope.launch {
            val current = repository.userPreferences.first()
            repository.savePreferences(current.copy(sortOrder = order.name))
        }
    }

    fun consumeInitialAutoScanNeeded(): Boolean {
        if (initialAutoScanConsumed) return false
        initialAutoScanConsumed = true
        return true
    }

    fun onPermissionUpdated(granted: Boolean) {
        localFilterState.update { it.copy(hasAudioPermission = granted) }
        if (granted) {
            refreshLibrary()
        }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            val newlyAdded = repository.refreshMediaStore()
            if (newlyAdded > 0 && latestNotificationSettings.notifyNewSongs) {
                NotificationHelper.notifyNewSongsAdded(getApplication(), newlyAdded)
            }
        }
    }

    fun importAudioUris(uris: List<Uri>, onResult: (Int) -> Unit) {
        viewModelScope.launch {
            val (count, newlyAdded) = repository.importAudioUris(uris)
            if (newlyAdded > 0 && latestNotificationSettings.notifyNewSongs) {
                NotificationHelper.notifyNewSongsAdded(getApplication(), newlyAdded)
            }
            onResult(count)
        }
    }

    fun playTrack(track: AudioTrack, queue: List<AudioTrack>, openPlayer: Boolean = true) {
        playbackController.playTrack(track, queue)
        if (openPlayer) {
            navigateTo(AxiomDestination.PLAYER)
        }
    }

    fun playTracksInOrder(tracks: List<AudioTrack>) {
        val first = tracks.firstOrNull() ?: return
        playbackController.playTrack(first, tracks, markShuffled = false)
        navigateTo(AxiomDestination.PLAYER)
    }

    fun playTracksShuffled(tracks: List<AudioTrack>) {
        if (tracks.isEmpty()) return
        val shuffled = tracks.shuffled()
        playbackController.playTrack(shuffled.first(), shuffled, markShuffled = true)
        navigateTo(AxiomDestination.PLAYER)
    }

    fun togglePlayPause() {
        playbackController.togglePlayPause()
    }

    fun seekTo(positionMs: Long) {
        playbackController.seekTo(positionMs)
    }

    fun skipNext() {
        playbackController.skipNext()
    }

    fun skipPrevious() {
        playbackController.skipPrevious()
    }

    fun toggleShuffle() {
        playbackController.toggleShuffle()
    }

    fun setRepeatMode(mode: Int) {
        playbackController.setRepeatMode(mode)
    }

    fun cycleRepeatMode() {
        playbackController.cycleRepeatMode()
    }

    fun shuffleQueue(): Boolean {
        return playbackController.shuffleQueuePreservingCurrent()
    }

    fun playQueueIndex(index: Int) {
        playbackController.playQueueIndex(index)
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        playbackController.moveQueueItem(fromIndex, toIndex)
    }

    fun clearQueue(): Boolean {
        return playbackController.clearQueueExceptCurrent()
    }

    fun updatePlaybackSpeed(speed: Float) {
        val currentPitch = playbackController.playbackState.value.pitchSemitones
        setSpeedAndPitch(speed, currentPitch)
    }

    fun updatePitchSemitones(pitchSemitones: Float) {
        val currentSpeed = playbackController.playbackState.value.playbackSpeed
        setSpeedAndPitch(currentSpeed, pitchSemitones)
    }

    fun resetAudioParameters() {
        setSpeedAndPitch(1.0f, 0.0f)
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        updateEqualizer { it.copy(enabled = enabled) }
    }

    fun selectEqualizerPreset(preset: EqualizerPreset) {
        updateEqualizer {
            if (preset == EqualizerPreset.CUSTOM) {
                it.copy(enabled = true, preset = EqualizerPreset.CUSTOM)
            } else {
                it.copy(
                    enabled = true,
                    preset = preset,
                    bandGainsDb = preset.bandsDb,
                    bassBoost = preset.bassBoost,
                    virtualizer = preset.virtualizer,
                    preAmpDb = preset.preAmpDb,
                )
            }
        }
    }

    fun updateEqualizerBand(bandIndex: Int, gainDb: Float) {
        if (bandIndex !in 0..9) return
        updateEqualizer { current ->
            val updatedBands = current.bandGainsDb.toMutableList().apply {
                while (size < 10) add(0f)
                this[bandIndex] = gainDb.coerceIn(EQ_MIN_DB, EQ_MAX_DB)
            }
            current.copy(
                enabled = true,
                preset = EqualizerPreset.CUSTOM,
                bandGainsDb = updatedBands,
            )
        }
    }

    fun updateBassBoost(value: Float) {
        updateEqualizer { current ->
            current.copy(
                enabled = true,
                preset = EqualizerPreset.CUSTOM,
                bassBoost = value.coerceIn(0f, 1f),
            )
        }
    }

    fun updateVirtualizer(value: Float) {
        updateEqualizer { current ->
            current.copy(
                enabled = true,
                preset = EqualizerPreset.CUSTOM,
                virtualizer = value.coerceIn(0f, 1f),
            )
        }
    }

    fun updatePreAmpDb(gainDb: Float) {
        updateEqualizer { current ->
            current.copy(
                enabled = true,
                preset = EqualizerPreset.CUSTOM,
                preAmpDb = gainDb.coerceIn(-10f, 12f),
            )
        }
    }

    fun setLimiterEnabled(enabled: Boolean) {
        updateEqualizer { it.copy(limiterEnabled = enabled) }
    }

    fun setSlowedReverbEnabled(enabled: Boolean) {
        updateEqualizer { it.copy(slowedReverbEnabled = enabled) }
    }

    fun updateSlowedSpeed(speed: Float) {
        val snapped = ((speed * 100f).roundToInt() / 100f).coerceIn(0.65f, 0.95f)
        updateEqualizer {
            it.copy(
                slowedReverbEnabled = true,
                slowedSpeed = snapped,
            )
        }
    }

    fun updateReverbLevel(level: Float) {
        updateEqualizer {
            it.copy(
                slowedReverbEnabled = true,
                reverbLevel = level.coerceIn(0f, 1f),
            )
        }
    }

    fun resetEqualizerFlat() {
        updateEqualizer { current ->
            current.copy(
                preset = EqualizerPreset.FLAT,
                bandGainsDb = EqualizerPreset.FLAT.bandsDb,
                bassBoost = 0f,
                virtualizer = 0f,
                preAmpDb = 0f,
                limiterEnabled = true,
                slowedReverbEnabled = false,
                slowedSpeed = 0.84f,
                reverbLevel = 0.75f,
            )
        }
    }

    private fun updateEqualizer(transform: (EqualizerState) -> EqualizerState) {
        val updated = transform(uiState.value.equalizer)
        playbackController.applyEqualizer(updated)
        viewModelScope.launch {
            repository.saveEqualizerSettings(updated.toEntity())
        }
    }

    private fun EqualizerSettingsEntity.toModel(): EqualizerState {
        val preset = runCatching { EqualizerPreset.valueOf(presetName) }
            .getOrDefault(EqualizerPreset.FLAT)
        val parsedBands = bandGainsCsv
            .split(',')
            .mapNotNull { it.trim().toFloatOrNull() }
            .let { list ->
                List(10) { idx -> (list.getOrNull(idx) ?: 0f).coerceIn(EQ_MIN_DB, EQ_MAX_DB) }
            }
        return EqualizerState(
            enabled = enabled,
            preset = preset,
            bandGainsDb = parsedBands,
            bassBoost = bassBoost.coerceIn(0f, 1f),
            virtualizer = virtualizer.coerceIn(0f, 1f),
            preAmpDb = preAmpDb.coerceIn(-10f, 12f),
            limiterEnabled = limiterEnabled,
            slowedReverbEnabled = slowedReverbEnabled,
            slowedSpeed = slowedSpeed.coerceIn(0.65f, 0.95f),
            reverbLevel = reverbLevel.coerceIn(0f, 1f),
        )
    }

    private fun EqualizerState.toEntity(): EqualizerSettingsEntity {
        val bandsCsv = List(10) { idx ->
            (bandGainsDb.getOrNull(idx) ?: 0f).coerceIn(EQ_MIN_DB, EQ_MAX_DB)
        }.joinToString(",")
        return EqualizerSettingsEntity(
            id = 1,
            enabled = enabled,
            presetName = preset.name,
            bandGainsCsv = bandsCsv,
            bassBoost = bassBoost.coerceIn(0f, 1f),
            virtualizer = virtualizer.coerceIn(0f, 1f),
            preAmpDb = preAmpDb.coerceIn(-10f, 12f),
            limiterEnabled = limiterEnabled,
            slowedReverbEnabled = slowedReverbEnabled,
            slowedSpeed = slowedSpeed.coerceIn(0.65f, 0.95f),
            reverbLevel = reverbLevel.coerceIn(0f, 1f),
        )
    }

    private fun setSpeedAndPitch(speed: Float, pitchSemitones: Float) {
        playbackController.setSpeedAndPitch(speed, pitchSemitones)
        viewModelScope.launch {
            val current = repository.userPreferences.first()
            repository.savePreferences(
                current.copy(
                    playbackSpeed = speed.coerceIn(0.25f, 3.0f),
                    pitchSemitones = pitchSemitones.coerceIn(-12.0f, 12.0f),
                ),
            )
        }
    }

    fun selectPalette(palette: AxiomThemePalette) {
        viewModelScope.launch {
            val current = repository.userPreferences.first()
            repository.savePreferences(
                current.copy(
                    paletteName = palette.name,
                    customAccentArgb = null,
                ),
            )
        }
    }

    fun selectCustomTheme() {
        viewModelScope.launch {
            val current = repository.userPreferences.first()
            val saved = current.savedCustomAccentArgb ?: 0xFFA855F7L
            repository.savePreferences(
                current.copy(
                    customAccentArgb = saved,
                    savedCustomAccentArgb = saved,
                ),
            )
        }
    }

    fun updateCustomAccent(color: Color?) {
        viewModelScope.launch {
            val current = repository.userPreferences.first()
            val argb = color?.toArgb()?.toLong()
            repository.savePreferences(
                current.copy(
                    customAccentArgb = argb,
                    savedCustomAccentArgb = argb ?: current.savedCustomAccentArgb,
                ),
            )
        }
    }

    // Audio improvement settings
    fun updateCrossfadeSeconds(seconds: Int) {
        updatePreferences { it.copy(crossfadeSeconds = seconds.coerceIn(0, 12)) }
    }

    fun setGaplessEnabled(enabled: Boolean) {
        updatePreferences { it.copy(gaplessEnabled = enabled) }
    }

    fun setVolumeNormalization(enabled: Boolean) {
        updatePreferences { it.copy(volumeNormalization = enabled) }
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        updatePreferences { it.copy(skipSilenceEnabled = enabled) }
    }

    fun setFadeOnPauseEnabled(enabled: Boolean) {
        updatePreferences { it.copy(fadeOnPauseEnabled = enabled) }
    }

    // Notifications settings
    fun setNotifyNewSongs(enabled: Boolean) {
        updatePreferences { it.copy(notifyNewSongs = enabled) }
    }

    fun setNotifyPlaybackStatus(enabled: Boolean) {
        updatePreferences { it.copy(notifyPlaybackStatus = enabled) }
        if (!enabled) {
            NotificationHelper.clearPlaybackNotification(getApplication())
        } else {
            val current = playbackController.playbackState.value
            current.currentTrack?.let { tr ->
                NotificationHelper.notifyPlaybackState(
                    context = getApplication(),
                    title = tr.title,
                    artist = tr.artist,
                    isPlaying = current.isPlaying,
                )
            }
        }
    }

    fun setNotifySleepTimer(enabled: Boolean) {
        updatePreferences { it.copy(notifySleepTimer = enabled) }
    }

    fun setNotifyBackupReminder(enabled: Boolean) {
        updatePreferences { it.copy(notifyBackupReminder = enabled) }
        if (enabled && uiState.value.allTracks.any { !it.isDemo }) {
            val prefs = uiState.value.driveBackup
            if (prefs.lastBackupMs == null) {
                NotificationHelper.notifyDriveBackupReminder(
                    getApplication(),
                    uiState.value.allTracks.count { !it.isDemo },
                )
            }
        }
    }

    // Hidden & 15-day Trash track actions
    fun hideTrack(track: AudioTrack) {
        viewModelScope.launch {
            playbackController.clearTrackIfPlaying(track.contentUri)
            if (playbackController.playbackState.value.currentTrack == null &&
                localFilterState.value.currentDestination == AxiomDestination.PLAYER
            ) {
                collapsePlayer()
            }
            repository.hideTrack(track)
        }
    }

    fun unhideTrack(contentUri: String) {
        viewModelScope.launch {
            repository.unhideTrack(contentUri)
        }
    }

    fun unhideAllTracks() {
        viewModelScope.launch {
            repository.unhideAllTracks()
        }
    }

    fun renameTrack(track: AudioTrack, newTitle: String, newArtist: String?) {
        playbackController.updateTrackMetadata(track.contentUri, newTitle, newArtist)
        viewModelScope.launch {
            repository.renameTrack(track, newTitle, newArtist)
        }
    }

    fun moveTrackToTrash(track: AudioTrack) {
        viewModelScope.launch {
            playbackController.clearTrackIfPlaying(track.contentUri)
            if (playbackController.playbackState.value.currentTrack == null &&
                localFilterState.value.currentDestination == AxiomDestination.PLAYER
            ) {
                collapsePlayer()
            }
            repository.moveTrackToTrash(track)
        }
    }

    fun restoreFromTrash(contentUri: String) {
        viewModelScope.launch {
            repository.restoreFromTrash(contentUri)
        }
    }

    fun permanentlyDeleteFromTrash(contentUri: String) {
        viewModelScope.launch {
            repository.permanentlyDeleteFromTrash(contentUri)
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            repository.emptyTrash()
        }
    }

    // Power saving mode
    fun togglePowerSavingMode(): Boolean {
        val next = !localFilterState.value.powerSavingModeEnabled
        powerPrefs.edit().putBoolean("power_saving_mode", next).apply()
        localFilterState.update { it.copy(powerSavingModeEnabled = next) }
        return next
    }

    // Sleep timer
    fun startSleepTimer(minutes: Int, fadeOutBeforeStop: Boolean, finishCurrentSong: Boolean) {
        playbackController.startSleepTimer(minutes, fadeOutBeforeStop, finishCurrentSong)
    }

    fun cancelSleepTimer() {
        playbackController.cancelSleepTimer()
    }

    // Google Drive Backup & Restore
    fun setDriveCompressionEnabled(enabled: Boolean) {
        updatePreferences { it.copy(driveBackupCompression = enabled) }
    }

    fun onDriveAuthorized(accessToken: String) {
        viewModelScope.launch {
            val email = driveBackupManager.fetchAccountEmail(accessToken)
            updatePreferences { it.copy(driveConnectedEmail = email ?: "Google Drive conectado") }
            driveLiveStatus.update {
                it.copy(
                    isBusy = false,
                    statusMessage = getApplication<Application>().getString(R.string.drive_status_connected),
                )
            }
        }
    }

    fun disconnectDrive() {
        updatePreferences { it.copy(driveConnectedEmail = null) }
        driveLiveStatus.value = DriveLiveProgress()
    }

    fun backupToGoogleDrive(accessToken: String, onComplete: (String) -> Unit) {
        if (driveLiveStatus.value.isBusy) return
        viewModelScope.launch {
            driveLiveStatus.value = DriveLiveProgress(
                isBusy = true,
                statusMessage = getApplication<Application>().getString(R.string.drive_status_preparing),
            )
            runCatching {
                val snapshot = uiState.value
                driveBackupManager.backupLibraryToDrive(
                    accessToken = accessToken,
                    tracks = snapshot.allTracks,
                    favoriteUris = snapshot.favoriteUris,
                    compressionEnabled = snapshot.driveBackup.compressionEnabled,
                    onProgress = { current, total, title ->
                        driveLiveStatus.value = DriveLiveProgress(
                            isBusy = true,
                            statusMessage = title,
                            progressCurrent = current,
                            progressTotal = total,
                        )
                    },
                )
            }.onSuccess { result ->
                val msg = getApplication<Application>().getString(
                    R.string.drive_backup_success,
                    result.backedUpCount,
                )
                updatePreferences {
                    it.copy(
                        driveConnectedEmail = result.email ?: it.driveConnectedEmail ?: "Google Drive conectado",
                        lastDriveBackupMs = System.currentTimeMillis(),
                        lastDriveBackupCount = result.backedUpCount,
                        lastDriveBackupBytes = result.totalDriveBytes,
                        lastDriveSavedBytes = result.bytesSaved,
                    )
                }
                driveLiveStatus.value = DriveLiveProgress(
                    isBusy = false,
                    statusMessage = msg,
                )
                onComplete(msg)
            }.onFailure { err ->
                val msg = err.message ?: getApplication<Application>().getString(R.string.drive_backup_error)
                driveLiveStatus.value = DriveLiveProgress(
                    isBusy = false,
                    statusMessage = msg,
                )
                onComplete(msg)
            }
        }
    }

    fun restoreFromGoogleDrive(accessToken: String, onComplete: (String) -> Unit) {
        if (driveLiveStatus.value.isBusy) return
        viewModelScope.launch {
            driveLiveStatus.value = DriveLiveProgress(
                isBusy = true,
                statusMessage = getApplication<Application>().getString(R.string.drive_status_restoring),
            )
            runCatching {
                val snapshot = uiState.value
                driveBackupManager.restoreLibraryFromDrive(
                    accessToken = accessToken,
                    existingTracks = snapshot.allTracks,
                    onProgress = { current, total, title ->
                        driveLiveStatus.value = DriveLiveProgress(
                            isBusy = true,
                            statusMessage = title,
                            progressCurrent = current,
                            progressTotal = total,
                        )
                    },
                )
            }.onSuccess { result ->
                val msg = getApplication<Application>().getString(
                    R.string.drive_restore_success,
                    result.restoredSongsCount,
                    result.restoredPlaylistsCount,
                )
                driveLiveStatus.value = DriveLiveProgress(
                    isBusy = false,
                    statusMessage = msg,
                )
                onComplete(msg)
            }.onFailure { err ->
                val msg = err.message ?: getApplication<Application>().getString(R.string.drive_restore_error)
                driveLiveStatus.value = DriveLiveProgress(
                    isBusy = false,
                    statusMessage = msg,
                )
                onComplete(msg)
            }
        }
    }

    private fun updatePreferences(transform: (UserPreferencesEntity) -> UserPreferencesEntity) {
        viewModelScope.launch {
            val current = repository.userPreferences.first()
            repository.savePreferences(transform(current))
        }
    }

    fun toggleFavorite(track: AudioTrack) {
        val currentlyFavorite = track.contentUri in uiState.value.favoriteUris
        viewModelScope.launch {
            repository.setFavorite(track.contentUri, !currentlyFavorite)
        }
    }

    fun saveCurrentTrackLyrics(rawLyrics: String) {
        val track = playbackController.playbackState.value.currentTrack ?: return
        val cleaned = rawLyrics.trim()
        if (cleaned.isEmpty()) return
        val parsed = com.example.data.lyrics.LyricsExtractor.parseLyrics(cleaned, isUserSaved = true)
        val plainText = parsed.lines.joinToString("\n") { it.text }.ifBlank { cleaned }
        val syncedPairs = parsed.lines.mapNotNull { line ->
            val ts = line.timestampMs
            if (ts != null) ts to line.text else null
        }
        saveStructuredLyrics(
            rawLyrics = cleaned,
            plainLyrics = plainText,
            syncedLines = syncedPairs,
            onResult = {},
        )
    }

    fun saveStructuredLyrics(
        rawLyrics: String,
        plainLyrics: String,
        syncedLines: List<Pair<Long, String>>,
        onResult: (com.example.data.lyrics.AudioLyricsWriteResult) -> Unit,
    ) {
        val track = playbackController.playbackState.value.currentTrack ?: return
        viewModelScope.launch {
            val result = repository.saveAndEmbedTrackLyrics(
                track = track,
                rawLyrics = rawLyrics,
                plainLyrics = plainLyrics,
                syncedLines = syncedLines,
            )
            if (result is com.example.data.lyrics.AudioLyricsWriteResult.EmbeddedInMp3) {
                playbackController.reloadCurrentTrackIfMatches(track.contentUri)
            }
            onResult(result)
        }
    }

    fun deleteCurrentTrackLyrics() {
        val uri = playbackController.playbackState.value.currentTrack?.contentUri ?: return
        viewModelScope.launch {
            repository.deleteTrackLyrics(uri)
        }
    }

    fun setDemoModeEnabled(enabled: Boolean, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            if (!enabled) {
                playbackController.clearIfDemo()
            }
            val current = repository.userPreferences.first()
            repository.savePreferences(current.copy(demoModeEnabled = enabled))
            if (enabled) {
                val demoTracks = DemoLibraryProvider.getOrCreateDemoTracks(getApplication())
                if (playbackController.playbackState.value.currentTrack == null && demoTracks.isNotEmpty()) {
                    playbackController.playTrack(demoTracks.first(), demoTracks)
                }
            }
            onDone(enabled)
        }
    }

    fun openDemoPlayer() {
        viewModelScope.launch {
            val demoTracks = DemoLibraryProvider.getOrCreateDemoTracks(getApplication())
            if (demoTracks.isNotEmpty()) {
                val current = playbackController.playbackState.value.currentTrack
                if (current == null || !current.isDemo) {
                    playbackController.playTrack(demoTracks.first(), demoTracks)
                }
                navigateTo(AxiomDestination.PLAYER)
            }
        }
    }

    fun selectPlaylist(playlistId: Long?) {
        localFilterState.update { it.copy(selectedPlaylistId = playlistId) }
    }

    fun createPlaylist(name: String, trackToAdd: AudioTrack? = null, onDone: (String) -> Unit = {}) {
        viewModelScope.launch {
            val id = repository.createPlaylist(name)
            if (id > 0L && trackToAdd != null) {
                repository.addTrackToPlaylist(id, trackToAdd)
            }
            if (id > 0L) {
                onDone(name.trim())
            }
        }
    }

    fun addTrackToPlaylist(playlist: PlaylistSummary, track: AudioTrack, onDone: () -> Unit) {
        viewModelScope.launch {
            repository.addTrackToPlaylist(playlist.id, track)
            onDone()
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch {
            if (localFilterState.value.selectedPlaylistId == playlistId) {
                localFilterState.update { it.copy(selectedPlaylistId = null) }
            }
            repository.deletePlaylist(playlistId)
        }
    }

    fun requiredAudioPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    private fun checkAudioPermission(): Boolean {
        val perm = requiredAudioPermission()
        return ContextCompat.checkSelfPermission(
            getApplication(),
            perm,
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onCleared() {
        playbackController.release()
        super.onCleared()
    }
}
