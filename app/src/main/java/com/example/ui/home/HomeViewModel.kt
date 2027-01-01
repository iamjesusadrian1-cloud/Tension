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
import com.example.data.drive.GoogleDriveBackupManager
import com.example.data.local.EqualizerSettingsEntity
import com.example.data.local.PlaylistSummary
import com.example.data.local.TrackStatsEntity
import com.example.data.local.UserPreferencesEntity
import com.example.data.lyrics.AudioMetadataWriteResult
import com.example.data.lyrics.LyricsExtractor
import com.example.data.lyrics.TrackLyricsData
import com.example.data.repository.AudioLibraryRepository
import com.example.data.repository.TrashDeleteOutcome
import com.example.model.AudioSettingsState
import com.example.model.AudioTrack
import com.example.model.DriveBackupState
import com.example.model.EditTransitionSession
import com.example.model.EQ_MAX_DB
import com.example.model.EQ_MIN_DB
import com.example.model.EqualizerPreset
import com.example.model.EqualizerState
import com.example.model.LibraryStats
import com.example.model.LiveTransitionUiState
import com.example.model.LyricsSyncStyle
import com.example.model.NotificationSettingsState
import com.example.model.SleepTimerState
import com.example.model.SongSortOrder
import com.example.model.TrackAnalysis
import com.example.model.TransitionConfig
import com.example.model.TrashTrackItem
import com.example.model.calculateTransitionDurationMs
import com.example.platform.DeviceDeleteResult
import com.example.platform.DevicePlatformInfo
import com.example.platform.NotificationHelper
import com.example.platform.PlatformDetector
import com.example.playback.AutoMixTransitionEngine
import com.example.playback.AxiomPlaybackService
import com.example.playback.DspEngineType
import com.example.playback.PlaybackController
import com.example.playback.PlaybackRuntime
import com.example.playback.PlaybackUiState
import com.example.playback.QueueShuffleResult
import com.example.playback.SmartAutoMixEngine
import com.example.ui.theme.AxiomThemePalette
import android.util.Log
import kotlin.math.roundToInt
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class HomeNavSection(
    @StringRes val titleRes: Int,
    val testTag: String,
) {
    SONGS(titleRes = R.string.nav_songs, testTag = "nav_songs"),
    LIBRARY(titleRes = R.string.nav_library, testTag = "nav_library"),
    SEARCH(titleRes = R.string.nav_search, testTag = "nav_search"),
    STATS(titleRes = R.string.nav_stats, testTag = "nav_stats"),
}

enum class LibraryTab(
    @StringRes val titleRes: Int,
    val testTag: String,
) {
    SONGS(titleRes = R.string.tab_songs, testTag = "tab_songs"),
    ARTISTS(titleRes = R.string.tab_artists, testTag = "tab_artists"),
    PLAYLISTS(titleRes = R.string.tab_playlists, testTag = "tab_playlists"),
    ALBUMS(titleRes = R.string.tab_albums, testTag = "tab_albums"),
}

enum class AxiomDestination {
    HOME,
    SEARCH,
    ARTIST_DETAIL,
    PLAYER,
    EQUALIZER,
    SETTINGS,
    STATS,
    DEVELOPER_MENU,
}

data class ArtistGroup(
    val name: String,
    val tracks: List<AudioTrack>,
    val latestArtUri: String? = null,
    val avatarBytes: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ArtistGroup) return false
        if (name != other.name) return false
        if (tracks != other.tracks) return false
        if (latestArtUri != other.latestArtUri) return false
        if (!avatarBytes.contentEquals(other.avatarBytes)) return false
        return true
    }

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + tracks.hashCode()
        result = 31 * result + (latestArtUri?.hashCode() ?: 0)
        result = 31 * result + (avatarBytes?.contentHashCode() ?: 0)
        return result
    }
}

data class ArtistDetailMediaState(
    val avatarBytes: ByteArray? = null,
    val bannerBytes: ByteArray? = null,
    val isCustomBanner: Boolean = false,
    val bannerSearchHint: String? = null,
    val isFetching: Boolean = false,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ArtistDetailMediaState) return false
        if (!avatarBytes.contentEquals(other.avatarBytes)) return false
        if (!bannerBytes.contentEquals(other.bannerBytes)) return false
        if (isCustomBanner != other.isCustomBanner) return false
        if (bannerSearchHint != other.bannerSearchHint) return false
        if (isFetching != other.isFetching) return false
        return true
    }

    override fun hashCode(): Int {
        var result = avatarBytes?.contentHashCode() ?: 0
        result = 31 * result + (bannerBytes?.contentHashCode() ?: 0)
        result = 31 * result + isCustomBanner.hashCode()
        result = 31 * result + (bannerSearchHint?.hashCode() ?: 0)
        result = 31 * result + isFetching.hashCode()
        return result
    }
}

data class AlbumGroup(
    val name: String,
    val artist: String,
    val albumArtUri: String?,
    val tracks: List<AudioTrack>,
)

data class HomeUiState(
    val currentDestination: AxiomDestination = AxiomDestination.HOME,
    val playerReturnDestination: AxiomDestination = AxiomDestination.HOME,
    val selectedNavSection: HomeNavSection = HomeNavSection.SONGS,
    val selectedTab: LibraryTab = LibraryTab.ARTISTS,
    val platformInfo: DevicePlatformInfo = DevicePlatformInfo(),
    val activePalette: AxiomThemePalette = AxiomThemePalette.NEON_VICE,
    val customAccent: Color? = Color(0xFF000000),
    val savedCustomAccent: Color = Color(0xFF000000),
    val customGradientColorCount: Int = 1,
    val savedCustomGradientColors: List<Color> = listOf(
        Color(0xFF000000),
        Color(0xFFFF007F),
        Color(0xFF00E5FF),
    ),
    val sortOrder: SongSortOrder = SongSortOrder.ALPHABETICAL_AZ,
    val searchQuery: String = "",
    val isSearchInputActive: Boolean = false,
    val searchHistory: List<String> = emptyList(),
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
    val selectedArtistMedia: ArtistDetailMediaState = ArtistDetailMediaState(),
    val albums: List<AlbumGroup> = emptyList(),
    val favoriteTracks: List<AudioTrack> = emptyList(),
    val recentTracks: List<AudioTrack> = emptyList(),
    val mostPlayedTracks: List<AudioTrack> = emptyList(),
    val recommendedTracks: List<AudioTrack> = emptyList(),
    val libraryStats: LibraryStats = LibraryStats(),
    val equalizer: EqualizerState = EqualizerState(),
    val audioSettings: AudioSettingsState = AudioSettingsState(),
    val notificationSettings: NotificationSettingsState = NotificationSettingsState(),
    val sleepTimer: SleepTimerState = SleepTimerState(),
    val driveBackup: DriveBackupState = DriveBackupState(),
    val dspEngineType: DspEngineType = DspEngineType.STANDBY,
    val playback: PlaybackUiState = PlaybackUiState(),
    val currentTrackLyrics: TrackLyricsData = TrackLyricsData(),
    val demoModeEnabled: Boolean = false,
    val customAppHeaderName: String = "",
    val isInitialLibraryLoading: Boolean = false,
    val onboardingCompleted: Boolean = true,
    val userDisplayName: String = "",
    val userAvatarPath: String? = null,
    val lyricsSyncStyle: LyricsSyncStyle = LyricsSyncStyle.PHRASE,
)

data class PendingDeviceDeleteRequest(
    val intentSender: android.content.IntentSender,
    val allTargetUris: List<String>,
    val pendingMediaStoreUris: List<String>,
    val isMediaStoreBatchDelete: Boolean,
    val isAutoExpired: Boolean,
)

private data class LocalUiFilterState(
    val currentDestination: AxiomDestination = AxiomDestination.HOME,
    val playerReturnDestination: AxiomDestination = AxiomDestination.HOME,
    val selectedNavSection: HomeNavSection = HomeNavSection.SONGS,
    val selectedTab: LibraryTab = LibraryTab.ARTISTS,
    val platformInfo: DevicePlatformInfo = DevicePlatformInfo(),
    val searchQuery: String = "",
    val isSearchInputActive: Boolean = false,
    val searchHistory: List<String> = emptyList(),
    val hasAudioPermission: Boolean = false,
    val selectedPlaylistId: Long? = null,
    val selectedArtistName: String? = null,
    val customAppHeaderName: String = "",
    val recommendationSeed: Long = System.currentTimeMillis(),
    val onboardingCompleted: Boolean = false,
    val userDisplayName: String = "",
    val userAvatarPath: String? = null,
    val lyricsSyncStyle: LyricsSyncStyle = LyricsSyncStyle.PHRASE,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = PlaybackRuntime.getRepository(application)
    private val driveBackupManager: GoogleDriveBackupManager by lazy {
        GoogleDriveBackupManager(application, repository)
    }
    private val driveLiveStatus = MutableStateFlow(DriveLiveProgress())
    private var latestNotificationSettings = NotificationSettingsState()

    private val _editTransitionSession = MutableStateFlow<EditTransitionSession?>(null)
    val editTransitionSession: StateFlow<EditTransitionSession?> = _editTransitionSession
    private var transitionLoadJob: Job? = null

    val allTrackAnalyses: StateFlow<Map<String, TrackAnalysis>> = repository.observeAllTrackAnalyses()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyMap(),
        )

    val allTransitionConfigs: StateFlow<Map<String, TransitionConfig>> = repository.observeAllTransitionConfigs()
        .map { list ->
            list.associateBy { "${it.trackAId}|${it.trackBId}" }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyMap(),
        )

    private val _isDjSorting = MutableStateFlow(false)
    val isDjSorting: StateFlow<Boolean> = _isDjSorting

    private val _pendingDeviceDeleteRequest = MutableStateFlow<PendingDeviceDeleteRequest?>(null)
    val pendingDeviceDeleteRequest: StateFlow<PendingDeviceDeleteRequest?> =
        _pendingDeviceDeleteRequest.asStateFlow()

    private var liveAutoMixEngineInstance: AutoMixTransitionEngine? = null
    private val _liveTransitionState = MutableStateFlow(LiveTransitionUiState())
    val liveTransitionState: StateFlow<LiveTransitionUiState> = _liveTransitionState.asStateFlow()
    private val activeMixedPlaylistIdFlow = MutableStateFlow<Long?>(null)
    private var liveTransitionFiredForUri: String? = null

    private fun getOrCreateLiveAutoMixEngine(): AutoMixTransitionEngine {
        liveAutoMixEngineInstance?.let { return it }
        return AutoMixTransitionEngine(context = getApplication()).also { engine ->
            liveAutoMixEngineInstance = engine
            viewModelScope.launch {
                engine.liveTransitionState.collect { state ->
                    _liveTransitionState.value = state
                }
            }
        }
    }

    private val playbackController: PlaybackController
        get() = PlaybackRuntime.getController(getApplication())

    private val powerPrefs = application.getSharedPreferences("axiom_power_prefs", android.content.Context.MODE_PRIVATE)
    private val initialPlatformInfo = PlatformDetector.detect(application)
    private val initialHasAudioPermission = checkAudioPermission()
    private var initialAutoScanConsumed = false

    private val localFilterState = MutableStateFlow(
        LocalUiFilterState(
            platformInfo = initialPlatformInfo,
            searchHistory = loadSearchHistory(),
            hasAudioPermission = initialHasAudioPermission,
            customAppHeaderName = powerPrefs.getString("custom_app_header_name", "").orEmpty(),
            onboardingCompleted = powerPrefs.getBoolean("onboarding_completed", false),
            userDisplayName = powerPrefs.getString("user_display_name", "").orEmpty(),
            userAvatarPath = loadValidAvatarPath(),
            lyricsSyncStyle = loadLyricsSyncStyle(),
        ),
    )

    private val selectedPlaylistTracksFlow = localFilterState
        .map { it.selectedPlaylistId }
        .distinctUntilChanged()
        .flatMapLatest { id ->
            if (id != null) repository.observePlaylistTracks(id) else flowOf(emptyList())
        }

    private data class DriveLiveProgress(
        val isBusy: Boolean = false,
        val statusMessage: String? = null,
        val progressCurrent: Int = 0,
        val progressTotal: Int = 0,
    )

    private val fetchingArtistKeys = MutableStateFlow<Set<String>>(emptySet())
    private val pendingArtistDeleteJobs = ConcurrentHashMap<String, Job>()

    private val selectedArtistMediaFlow = localFilterState
        .map { it.selectedArtistName }
        .distinctUntilChanged()
        .flatMapLatest { artistName ->
            if (artistName.isNullOrBlank()) {
                flowOf(ArtistDetailMediaState())
            } else {
                val key = AudioLibraryRepository.normalizeArtistKey(artistName)
                combine(
                    repository.observeArtistMedia(artistName),
                    fetchingArtistKeys,
                ) { entity, fetchingKeys ->
                    ArtistDetailMediaState(
                        avatarBytes = entity?.avatarBytes,
                        bannerBytes = entity?.bannerBytes,
                        isCustomBanner = entity?.isCustomBanner == true,
                        bannerSearchHint = entity?.bannerSearchHint,
                        isFetching = key in fetchingKeys,
                    )
                }
            }
        }

    private data class SecondarySettingsData(
        val hiddenTracks: List<AudioTrack>,
        val trashTracks: List<TrashTrackItem>,
        val sleepTimer: SleepTimerState,
        val driveProgress: DriveLiveProgress,
    )

    private val artistAvatarsFlow = repository.observeAllArtistAvatars()

    private val secondarySettingsFlow = combine(
        repository.hiddenTracks,
        repository.trashTracks,
        PlaybackRuntime.sleepTimerState,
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
        val selectedArtistMedia: ArtistDetailMediaState,
    )

    @Suppress("UNCHECKED_CAST")
    private val userPersistedDataFlow = combine(
        repository.userPreferences,
        repository.trackStats,
        repository.favoriteUris,
        repository.equalizerSettings,
        PlaybackRuntime.dspEngineType,
        repository.knownLyricsUris,
        secondarySettingsFlow,
        selectedArtistMediaFlow,
    ) { values ->
        PersistedData(
            prefs = values[0] as UserPreferencesEntity,
            stats = values[1] as List<TrackStatsEntity>,
            favoriteUris = values[2] as Set<String>,
            equalizerEntity = values[3] as EqualizerSettingsEntity,
            dspEngineType = values[4] as DspEngineType,
            knownLyricsUris = values[5] as Set<String>,
            secondary = values[6] as SecondarySettingsData,
            selectedArtistMedia = values[7] as ArtistDetailMediaState,
        )
    }

    private val currentTrackLyricsFlow = PlaybackRuntime.playbackState
        .map { it.currentTrack }
        .distinctUntilChangedBy { it?.contentUri }
        .flatMapLatest { track ->
            if (track == null) {
                flowOf(TrackLyricsData())
            } else {
                repository.observeSavedLyrics(track.contentUri)
                    .transformLatest { savedEntity ->
                        if (savedEntity != null) {
                            if (savedEntity.rawLyrics.isBlank()) {
                                emit(TrackLyricsData())
                            } else {
                                emit(LyricsExtractor.parseLyrics(savedEntity.rawLyrics, isUserSaved = true))
                            }
                        } else {
                            emit(TrackLyricsData(isLoading = true))
                            val resolved = repository.resolveTrackLyricsOnlineThenLocal(track)
                            if (!resolved.isNullOrBlank()) {
                                emit(LyricsExtractor.parseLyrics(resolved, isUserSaved = false))
                            } else {
                                emit(TrackLyricsData())
                            }
                        }
                    }
            }
        }

    /**
     * Real-time playback stream (includes positionMs ticks) intended ONLY for isolated player,
     * lyrics, queue, and lyrics-editor scopes so ticks never recompose the library or root shell.
     */
    val livePlaybackState: StateFlow<PlaybackUiState> = PlaybackRuntime.playbackState

    /**
     * Isolated position-only stream so progress sliders and lyric highlights can update
     * without recomposing InteractivePlayerHost, MiniPlayer, PlayerScreen, or QueueOverlay.
     */
    val playbackPositionMs: StateFlow<Long> = PlaybackRuntime.playbackState
        .map { it.positionMs }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = 0L,
        )

    private val structuralPlaybackFlow = PlaybackRuntime.playbackState
        .map { it.copy(positionMs = 0L) }
        .distinctUntilChanged()

    private data class BaseCatalogData(
        val tracks: List<AudioTrack>,
        val tracksByUri: Map<String, AudioTrack>,
        val artists: List<ArtistGroup>,
        val albums: List<AlbumGroup>,
    )

    private val baseCatalogFlow = combine(
        repository.allTracks,
        artistAvatarsFlow,
    ) { tracks, artistAvatars ->
        val tracksByUri = tracks.associateBy { it.contentUri }
        val artists = tracks
            .groupBy { it.artist }
            .map { (artist, groupTracks) ->
                val latestFirst = groupTracks.sortedByDescending { it.dateAddedMs }
                val latestArtUri = latestFirst.firstOrNull()?.albumArtUri
                    ?: latestFirst.firstNotNullOfOrNull { it.albumArtUri }
                val avatarBytes = artistAvatars[AudioLibraryRepository.normalizeArtistKey(artist)]
                ArtistGroup(
                    name = artist,
                    tracks = latestFirst,
                    latestArtUri = latestArtUri,
                    avatarBytes = avatarBytes,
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

        BaseCatalogData(
            tracks = tracks,
            tracksByUri = tracksByUri,
            artists = artists,
            albums = albums,
        )
    }.flowOn(Dispatchers.Default)

    private data class DerivedLibraryData(
        val catalog: BaseCatalogData,
        val statsByUri: Map<String, TrackStatsEntity>,
        val sortOrder: SongSortOrder,
        val sortedTracks: List<AudioTrack>,
        val favoriteTracks: List<AudioTrack>,
        val recentTracks: List<AudioTrack>,
        val mostPlayedTracks: List<AudioTrack>,
        val recommendedTracks: List<AudioTrack>,
        val libraryStats: LibraryStats,
    )

    private val sortOrderFlow = repository.userPreferences
        .map { prefs ->
            runCatching { SongSortOrder.valueOf(prefs.sortOrder) }
                .getOrDefault(SongSortOrder.ALPHABETICAL_AZ)
        }
        .distinctUntilChanged()

    private val recommendationSeedFlow = localFilterState
        .map { it.recommendationSeed }
        .distinctUntilChanged()

    private val derivedLibraryFlow = combine(
        baseCatalogFlow,
        repository.trackStats,
        repository.favoriteUris,
        sortOrderFlow,
        recommendationSeedFlow,
    ) { catalog, statsList, favoriteUris, sortOrder, seed ->
        val statsByUri = statsList.associateBy { it.contentUri }
        val sortedTracks = sortTracks(catalog.tracks, sortOrder, statsByUri)
        val favoriteTracks = favoriteUris.mapNotNull { catalog.tracksByUri[it] }
        val recentTracks = statsList
            .asSequence()
            .filter { it.playCount > 0 || it.lastPlayedAtMs > 0L }
            .sortedWith(
                compareByDescending<TrackStatsEntity> { it.lastPlayedAtMs }
                    .thenByDescending { it.listenedMs }
                    .thenByDescending { it.playCount },
            )
            .mapNotNull { catalog.tracksByUri[it.contentUri] }
            .take(100)
            .toList()
        val mostPlayedTracks = statsList
            .asSequence()
            .filter { it.playCount > 0 }
            .sortedWith(
                compareByDescending<TrackStatsEntity> { it.playCount }
                    .thenByDescending { it.listenedMs },
            )
            .mapNotNull { catalog.tracksByUri[it.contentUri] }
            .take(100)
            .toList()
        val recommendedTracks = computeRecommendedTracks(
            tracks = catalog.tracks,
            statsByUri = statsByUri,
            seed = seed,
        )
        val libraryStats = computeLibraryStats(catalog.tracks, statsList)

        DerivedLibraryData(
            catalog = catalog,
            statsByUri = statsByUri,
            sortOrder = sortOrder,
            sortedTracks = sortedTracks,
            favoriteTracks = favoriteTracks,
            recentTracks = recentTracks,
            mostPlayedTracks = mostPlayedTracks,
            recommendedTracks = recommendedTracks,
            libraryStats = libraryStats,
        )
    }.flowOn(Dispatchers.Default)

    private val searchQueryFlow = localFilterState
        .map { it.searchQuery.trim() }
        .distinctUntilChanged()

    private val filteredTracksFlow = combine(
        derivedLibraryFlow.map { it.sortedTracks }.distinctUntilChanged(),
        searchQueryFlow,
    ) { sortedTracks, query ->
        if (query.isEmpty()) {
            sortedTracks
        } else {
            sortedTracks.filter {
                it.title.contains(query, ignoreCase = true) ||
                    it.artist.contains(query, ignoreCase = true) ||
                    it.album.contains(query, ignoreCase = true)
            }
        }
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<HomeUiState> = combine(
        localFilterState,
        derivedLibraryFlow,
        filteredTracksFlow,
        repository.playlists,
        selectedPlaylistTracksFlow,
        userPersistedDataFlow,
        structuralPlaybackFlow,
        currentTrackLyricsFlow,
        repository.isInitialLibraryLoading,
    ) { values ->
        val filter = values[0] as LocalUiFilterState
        val derived = values[1] as DerivedLibraryData
        @Suppress("UNCHECKED_CAST")
        val filtered = values[2] as List<AudioTrack>
        @Suppress("UNCHECKED_CAST")
        val playlists = values[3] as List<PlaylistSummary>
        @Suppress("UNCHECKED_CAST")
        val playlistTracks = values[4] as List<AudioTrack>
        val persisted = values[5] as PersistedData
        val prefs = persisted.prefs
        val favoriteUris = persisted.favoriteUris
        val equalizerState = persisted.equalizerEntity.toModel()
        val dspType = persisted.dspEngineType
        val playback = values[6] as PlaybackUiState
        val currentTrackLyrics = values[7] as TrackLyricsData
        val isInitialLibraryLoading = values[8] as Boolean

        val palette = runCatching { AxiomThemePalette.valueOf(prefs.paletteName) }
            .getOrDefault(AxiomThemePalette.NEON_VICE)
        val customAccent = prefs.customAccentArgb?.let { Color(it.toInt()) }
        val savedCustomAccent = prefs.savedCustomAccentArgb?.let { Color(it.toInt()) } ?: Color(0xFF000000)
        val customGradientColorCount = prefs.customGradientColorCount.coerceIn(1, 3)
        val savedCustomGradientColors = listOf(
            savedCustomAccent,
            Color(prefs.savedCustomSecondaryArgb.toInt()),
            Color(prefs.savedCustomTertiaryArgb.toInt()),
        )
        val audioSettings = AudioSettingsState(
            crossfadeSeconds = prefs.crossfadeSeconds.coerceIn(0, 12),
            gaplessEnabled = prefs.gaplessEnabled,
            volumeNormalization = prefs.volumeNormalization,
            skipSilenceEnabled = prefs.skipSilenceEnabled,
            fadeOnPauseEnabled = prefs.fadeOnPauseEnabled,
            fadeOnPauseDurationMs = prefs.fadeOnPauseDurationMs.coerceIn(
                0,
                com.example.model.MAX_FADE_PAUSE_MS,
            ),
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
            compressionEnabled = true,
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
            derived.catalog.artists.firstOrNull { it.name == name }
        }

        HomeUiState(
            currentDestination = filter.currentDestination,
            playerReturnDestination = filter.playerReturnDestination,
            selectedNavSection = filter.selectedNavSection,
            selectedTab = filter.selectedTab,
            platformInfo = filter.platformInfo,
            activePalette = palette,
            customAccent = customAccent,
            savedCustomAccent = savedCustomAccent,
            customGradientColorCount = customGradientColorCount,
            savedCustomGradientColors = savedCustomGradientColors,
            sortOrder = derived.sortOrder,
            searchQuery = filter.searchQuery,
            isSearchInputActive = filter.isSearchInputActive,
            searchHistory = filter.searchHistory,
            hasAudioPermission = filter.hasAudioPermission,
            allTracks = derived.catalog.tracks,
            sortedTracks = derived.sortedTracks,
            filteredTracks = filtered,
            hiddenTracks = persisted.secondary.hiddenTracks,
            trashTracks = persisted.secondary.trashTracks,
            trackStatsByUri = derived.statsByUri,
            favoriteUris = favoriteUris,
            knownLyricsUris = persisted.knownLyricsUris,
            playlists = playlists,
            selectedPlaylist = selectedPlaylist,
            selectedPlaylistTracks = playlistTracks,
            artists = derived.catalog.artists,
            selectedArtist = selectedArtist,
            selectedArtistMedia = persisted.selectedArtistMedia,
            albums = derived.catalog.albums,
            favoriteTracks = derived.favoriteTracks,
            recentTracks = derived.recentTracks,
            mostPlayedTracks = derived.mostPlayedTracks,
            recommendedTracks = derived.recommendedTracks,
            libraryStats = derived.libraryStats,
            equalizer = equalizerState,
            audioSettings = audioSettings,
            notificationSettings = notificationSettings,
            sleepTimer = persisted.secondary.sleepTimer,
            driveBackup = driveBackup,
            dspEngineType = dspType,
            playback = playback,
            currentTrackLyrics = currentTrackLyrics,
            demoModeEnabled = prefs.demoModeEnabled,
            customAppHeaderName = filter.customAppHeaderName,
            isInitialLibraryLoading = isInitialLibraryLoading,
            onboardingCompleted = filter.onboardingCompleted,
            userDisplayName = filter.userDisplayName,
            userAvatarPath = filter.userAvatarPath,
            lyricsSyncStyle = filter.lyricsSyncStyle,
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = HomeUiState(
                platformInfo = initialPlatformInfo,
                hasAudioPermission = initialHasAudioPermission,
                isInitialLibraryLoading = initialHasAudioPermission,
                onboardingCompleted = powerPrefs.getBoolean("onboarding_completed", false),
                userDisplayName = powerPrefs.getString("user_display_name", "").orEmpty(),
                userAvatarPath = loadValidAvatarPath(),
                lyricsSyncStyle = loadLyricsSyncStyle(),
            ),
        )

    init {
        if (PlaybackRuntime.playbackState.value.currentTrack != null) {
            PlaybackRuntime.ensurePlaybackServiceConnected(application)
        }
        if (initialHasAudioPermission) {
            initialAutoScanConsumed = true
            repository.markInitialLoadingIfEmpty()
            viewModelScope.launch(Dispatchers.IO) {
                repository.loadCachedLibraryIfNeeded()
                val newlyAdded = repository.refreshMediaStore()
                if (newlyAdded > 0 && latestNotificationSettings.notifyNewSongs) {
                    NotificationHelper.notifyNewSongsAdded(getApplication(), newlyAdded)
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            NotificationHelper.ensureChannels(application)
            delay(1500L)
            handleTrashDeleteOutcome(repository.purgeExpiredTrash())
        }
        viewModelScope.launch {
            var lastDemoEnabled: Boolean? = null
            repository.userPreferences.collect { prefs ->
                if (lastDemoEnabled != prefs.demoModeEnabled) {
                    val wasEnabledPreviously = lastDemoEnabled == true
                    lastDemoEnabled = prefs.demoModeEnabled
                    if (prefs.demoModeEnabled || wasEnabledPreviously) {
                        repository.setDemoModeEnabled(prefs.demoModeEnabled)
                    }
                }
                latestNotificationSettings = NotificationSettingsState(
                    notifyNewSongs = prefs.notifyNewSongs,
                    notifyPlaybackStatus = prefs.notifyPlaybackStatus,
                    notifySleepTimer = prefs.notifySleepTimer,
                    notifyBackupReminder = prefs.notifyBackupReminder,
                )
                PlaybackRuntime.updateNotificationSettings(latestNotificationSettings)
            }
        }
        viewModelScope.launch {
            localFilterState
                .map { state ->
                    state.selectedNavSection == HomeNavSection.SEARCH &&
                        state.isSearchInputActive &&
                        state.searchQuery.isBlank()
                }
                .distinctUntilChanged()
                .collectLatest { isSearchIdle ->
                    if (!isSearchIdle) return@collectLatest
                    while (true) {
                        delay(30_000L)
                        localFilterState.update { state ->
                            state.copy(recommendationSeed = nextRecommendationSeed(state.recommendationSeed))
                        }
                    }
                }
        }
        // Live AutoMix watcher: runs ONLY while a mixed playlist is actively selected
        viewModelScope.launch {
            activeMixedPlaylistIdFlow.collectLatest { mixedId ->
                if (mixedId == null) return@collectLatest
                while (true) {
                    delay(400L)
                    maybeTriggerLiveMixedTransition(mixedId)
                }
            }
        }
    }

    private fun maybeTriggerLiveMixedTransition(mixedId: Long) {
        val playlist = uiState.value.playlists.firstOrNull { it.id == mixedId && it.isMixed } ?: return
        if (_liveTransitionState.value.isActive) return
        val pb = playbackController.playbackState.value
        val currentTrack = pb.currentTrack ?: return
        if (!pb.isPlaying || pb.durationMs <= 10_000L) return
        val queue = pb.queue
        val idx = pb.currentQueueIndex
        if (queue.size < 2 || idx !in queue.indices) return
        val nextTrack = if (idx + 1 < queue.size) queue[idx + 1] else queue.first()
        if (nextTrack.contentUri == currentTrack.contentUri) return
        if (liveTransitionFiredForUri == currentTrack.contentUri) return

        val analysisA = allTrackAnalyses.value[currentTrack.contentUri]
        val analysisB = allTrackAnalyses.value[nextTrack.contentUri]
        val savedCfg = allTransitionConfigs.value["${currentTrack.contentUri}|${nextTrack.contentUri}"]
        val cfg = savedCfg ?: if (analysisA != null && analysisB != null) {
            SmartAutoMixEngine.recommend(currentTrack, nextTrack, analysisA, analysisB).config
        } else {
            TransitionConfig.defaultFor(currentTrack.contentUri, nextTrack.contentUri)
        }

        val engine = getOrCreateLiveAutoMixEngine()
        val (mixStartA, _, _) = engine.resolveMixAnchors(
            trackA = currentTrack,
            trackB = nextTrack,
            config = cfg,
            analysisA = analysisA,
            analysisB = analysisB,
        )
        val triggerWindowStart = (mixStartA - 450L).coerceAtLeast(3_000L)
        if (pb.positionMs in triggerWindowStart..(triggerWindowStart + 2_500L)) {
            liveTransitionFiredForUri = currentTrack.contentUri
            if (pb.isPlaying) {
                playbackController.togglePlayPause()
            }
            engine.executeLiveTransition(
                trackA = currentTrack,
                trackB = nextTrack,
                config = cfg,
                analysisA = analysisA,
                analysisB = analysisB,
                onFinished = { resumePosMs ->
                    liveTransitionFiredForUri = null
                    val targetIdx = if (idx + 1 < queue.size) idx + 1 else 0
                    playbackController.playQueueIndex(targetIdx)
                    if (resumePosMs > 500L) {
                        viewModelScope.launch {
                            delay(260L)
                            playbackController.seekTo(resumePosMs.coerceAtMost(nextTrack.durationMs))
                        }
                    }
                },
            )
        }
    }

    fun warmUpPlaybackRuntime() {
        PlaybackRuntime.warmUpControllerIfNeeded(getApplication())
    }

    fun setDemoModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setDemoModeEnabled(enabled)
            val current = repository.userPreferences.first()
            repository.savePreferences(current.copy(demoModeEnabled = enabled))
        }
    }

    fun setCustomAppHeaderName(name: String) {
        val cleaned = name.trim().take(28)
        powerPrefs.edit().putString("custom_app_header_name", cleaned).apply()
        localFilterState.update { it.copy(customAppHeaderName = cleaned) }
    }

    fun clearArtistMediaCache(onDone: () -> Unit) {
        viewModelScope.launch {
            repository.clearAllArtistMediaCache()
            onDone()
        }
    }

    private fun sortTracks(
        tracks: List<AudioTrack>,
        order: SongSortOrder,
        statsByUri: Map<String, TrackStatsEntity>,
    ): List<AudioTrack> {
        if (tracks.isEmpty()) return emptyList()
        return when (order) {
            SongSortOrder.ALPHABETICAL_AZ -> tracks.sortedBy { it.title.lowercase() }
            SongSortOrder.MOST_PLAYED -> tracks.sortedWith(
                compareByDescending<AudioTrack> { statsByUri[it.contentUri]?.playCount ?: 0 }
                    .thenByDescending { statsByUri[it.contentUri]?.listenedMs ?: 0L }
                    .thenBy { it.title.lowercase() },
            )
        }
    }

    private fun nextRecommendationSeed(previous: Long): Long {
        val now = System.currentTimeMillis()
        return if (now == previous) previous + 1L else now
    }

    private fun computeRecommendedTracks(
        tracks: List<AudioTrack>,
        statsByUri: Map<String, TrackStatsEntity>,
        seed: Long,
    ): List<AudioTrack> {
        if (tracks.isEmpty()) return emptyList()
        return tracks
            .groupBy { statsByUri[it.contentUri]?.playCount ?: 0 }
            .toSortedMap()
            .entries
            .flatMap { (playCount, bucket) ->
                val bucketSeed = seed xor (playCount.toLong() * 0x7F4A7C159E3779B9L)
                val rng = kotlin.random.Random(bucketSeed)
                bucket
                    .sortedWith(
                        compareBy<AudioTrack> { statsByUri[it.contentUri]?.listenedMs ?: 0L }
                            .thenBy { it.contentUri },
                    )
                    .shuffled(rng)
            }
            .take(4)
    }

    private fun computeLibraryStats(
        tracks: List<AudioTrack>,
        stats: List<TrackStatsEntity>,
    ): LibraryStats {
        val totalMinutes = stats.sumOf { it.listenedMs } / 60_000L
        val tracksByUri = tracks.associateBy { it.contentUri }
        val validArtistStats = stats.filter {
            it.artist.isNotBlank() && it.artist != "Artista desconocido"
        }.ifEmpty { stats }

        val topArtistEntry = validArtistStats
            .groupBy { it.artist }
            .maxByOrNull { (_, group) ->
                group.sumOf { it.listenedMs } * 1000L + group.sumOf { it.playCount }
            }
        val favoriteArtist = topArtistEntry?.key
        val favoriteArtistMinutes = (topArtistEntry?.value?.sumOf { it.listenedMs } ?: 0L) / 60_000L
        val favoriteArtistPlays = topArtistEntry?.value?.sumOf { it.playCount } ?: 0

        val isKnownAlbum: (String) -> Boolean = { album ->
            album.isNotBlank() && album != "Álbum desconocido" && album != "Importados"
        }
        val favoriteArtistAlbumStats = if (favoriteArtist != null) {
            stats.filter {
                it.artist.equals(favoriteArtist, ignoreCase = true) && isKnownAlbum(it.album)
            }
        } else {
            emptyList()
        }
        val validAlbumStats = favoriteArtistAlbumStats.ifEmpty {
            stats.filter { isKnownAlbum(it.album) }.ifEmpty { stats }
        }
        val topAlbumEntry = validAlbumStats
            .groupBy { it.album }
            .maxByOrNull { (_, group) ->
                group.sumOf { it.listenedMs } * 1000L + group.sumOf { it.playCount }
            }
        val topAlbum = topAlbumEntry?.key
        val topAlbumArtUri = topAlbumEntry?.value
            ?.sortedByDescending { it.listenedMs }
            ?.firstNotNullOfOrNull { tracksByUri[it.contentUri]?.albumArtUri?.takeIf(String::isNotBlank) }
            ?: topAlbum?.let { albumName ->
                tracks.firstOrNull {
                    it.album.equals(albumName, ignoreCase = true) &&
                        !it.albumArtUri.isNullOrBlank() &&
                        (favoriteArtist == null || it.artist.equals(favoriteArtist, ignoreCase = true))
                }?.albumArtUri
                    ?: tracks.firstOrNull {
                        it.album.equals(albumName, ignoreCase = true) && !it.albumArtUri.isNullOrBlank()
                    }?.albumArtUri
            }

        return LibraryStats(
            totalSongs = tracks.size,
            totalMinutesPlayed = totalMinutes,
            favoriteArtist = favoriteArtist,
            favoriteArtistMinutes = favoriteArtistMinutes,
            favoriteArtistPlays = favoriteArtistPlays,
            topAlbum = topAlbum,
            topAlbumArtUri = topAlbumArtUri,
        )
    }

    fun refreshPlatformInfo() {
        val detected = PlatformDetector.detect(getApplication())
        localFilterState.update { it.copy(platformInfo = detected) }
    }

    fun navigateTo(destination: AxiomDestination) {
        if (destination == AxiomDestination.EQUALIZER) {
            playbackController.ensureAudioEffectsAttached()
        }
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
            val leavingSearchToBrowse = state.currentDestination == AxiomDestination.SEARCH &&
                destination != AxiomDestination.SEARCH &&
                destination != AxiomDestination.PLAYER &&
                destination != AxiomDestination.EQUALIZER
            if (leavingSearchToBrowse) {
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
        fetchArtistMediaInternal(
            artistName = artistName,
            forceRefresh = false,
            overwriteCustomBanner = false,
        )
    }

    fun refreshArtistMedia(artistName: String, onDone: (Boolean) -> Unit = {}) {
        fetchArtistMediaInternal(
            artistName = artistName,
            forceRefresh = true,
            overwriteCustomBanner = true,
            onDone = onDone,
        )
    }

    fun setCustomArtistBanner(artistName: String, imageUri: Uri, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val saved = repository.saveCustomArtistBanner(artistName, imageUri)
            onDone(saved)
        }
    }

    fun searchArtistBannerWithHint(
        artistName: String,
        searchHint: String,
        onDone: (Boolean) -> Unit = {},
    ) {
        val key = AudioLibraryRepository.normalizeArtistKey(artistName)
        if (key.isBlank() || searchHint.isBlank() || key in fetchingArtistKeys.value) {
            onDone(false)
            return
        }
        viewModelScope.launch {
            pendingArtistDeleteJobs[key]?.join()
            fetchingArtistKeys.update { it + key }
            val found = try {
                repository.searchArtistBannerWithHint(artistName, searchHint)
            } finally {
                fetchingArtistKeys.update { it - key }
            }
            onDone(found)
        }
    }

    fun deleteArtistBanner(artistName: String, onDone: (Boolean) -> Unit = {}) {
        val key = AudioLibraryRepository.normalizeArtistKey(artistName)
        if (key.isBlank()) {
            onDone(false)
            return
        }
        val job = viewModelScope.launch {
            val deleted = repository.deleteArtistBanner(artistName)
            onDone(deleted)
        }
        pendingArtistDeleteJobs[key] = job
        job.invokeOnCompletion {
            pendingArtistDeleteJobs.remove(key, job)
        }
    }

    fun restoreAutoArtistBanner(artistName: String, onDone: (Boolean) -> Unit) {
        val key = AudioLibraryRepository.normalizeArtistKey(artistName)
        if (key in fetchingArtistKeys.value) return
        viewModelScope.launch {
            pendingArtistDeleteJobs[key]?.join()
            fetchingArtistKeys.update { it + key }
            val result = try {
                repository.resetCustomArtistBanner(artistName)
            } finally {
                fetchingArtistKeys.update { it - key }
            }
            onDone(result?.bannerBytes != null)
        }
    }

    private fun fetchArtistMediaInternal(
        artistName: String,
        forceRefresh: Boolean,
        overwriteCustomBanner: Boolean,
        onDone: (Boolean) -> Unit = {},
    ) {
        val key = AudioLibraryRepository.normalizeArtistKey(artistName)
        if (key.isBlank() || key in fetchingArtistKeys.value) return
        viewModelScope.launch {
            pendingArtistDeleteJobs[key]?.join()
            fetchingArtistKeys.update { it + key }
            val result = try {
                repository.ensureArtistMediaFetched(
                    artistName = artistName,
                    forceRefresh = forceRefresh,
                    overwriteCustomBanner = overwriteCustomBanner,
                )
            } finally {
                fetchingArtistKeys.update { it - key }
            }
            onDone(result?.avatarBytes != null || result?.bannerBytes != null)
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

    fun selectNavSection(section: HomeNavSection) {
        localFilterState.update { state ->
            val resetSearch = section != HomeNavSection.SEARCH
            state.copy(
                currentDestination = AxiomDestination.HOME,
                selectedNavSection = section,
                searchQuery = if (resetSearch) "" else state.searchQuery,
                isSearchInputActive = if (resetSearch) false else state.isSearchInputActive,
                recommendationSeed = if (section == HomeNavSection.SEARCH) {
                    nextRecommendationSeed(state.recommendationSeed)
                } else {
                    state.recommendationSeed
                },
            )
        }
    }

    fun selectTab(tab: LibraryTab) {
        localFilterState.update { it.copy(selectedTab = tab) }
    }

    fun setSearchInputActive(active: Boolean) {
        localFilterState.update { state ->
            state.copy(
                isSearchInputActive = active,
                searchQuery = if (!active) "" else state.searchQuery,
                recommendationSeed = if (active) {
                    nextRecommendationSeed(state.recommendationSeed)
                } else {
                    state.recommendationSeed
                },
            )
        }
    }

    fun updateSearchQuery(query: String) {
        localFilterState.update { it.copy(searchQuery = query) }
    }

    fun recordSearchHistory(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        val updated = buildList {
            add(trimmed)
            localFilterState.value.searchHistory.forEach { existing ->
                if (!existing.equals(trimmed, ignoreCase = true) && size < 6) {
                    add(existing)
                }
            }
        }
        saveSearchHistory(updated)
        localFilterState.update { it.copy(searchHistory = updated) }
    }

    fun removeSearchHistoryItem(query: String) {
        val updated = localFilterState.value.searchHistory.filterNot { it == query }
        saveSearchHistory(updated)
        localFilterState.update { it.copy(searchHistory = updated) }
    }

    private fun loadSearchHistory(): List<String> {
        val raw = powerPrefs.getString("search_history_json", null) ?: return emptyList()
        return runCatching {
            val arr = org.json.JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim()
                    if (item.isNotEmpty()) add(item)
                }
            }.take(6)
        }.getOrDefault(emptyList())
    }

    private fun saveSearchHistory(history: List<String>) {
        val arr = org.json.JSONArray()
        history.take(6).forEach { arr.put(it) }
        powerPrefs.edit().putString("search_history_json", arr.toString()).apply()
    }

    fun setSortOrder(order: SongSortOrder) {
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

    fun completeOnboarding(userName: String) {
        val cleaned = userName.trim().take(40)
        powerPrefs.edit()
            .putBoolean("onboarding_completed", true)
            .putString("user_display_name", cleaned)
            .apply()
        val hasAudio = checkAudioPermission()
        localFilterState.update {
            it.copy(
                onboardingCompleted = true,
                userDisplayName = cleaned,
                hasAudioPermission = hasAudio,
            )
        }
        if (hasAudio) {
            refreshLibrary()
        }
    }

    private fun loadValidAvatarPath(): String? {
        val path = powerPrefs.getString("user_avatar_path", null)?.takeIf { it.isNotBlank() } ?: return null
        return if (java.io.File(path).exists()) path else null
    }

    private fun loadLyricsSyncStyle(): LyricsSyncStyle {
        val raw = powerPrefs.getString("lyrics_sync_style", LyricsSyncStyle.PHRASE.name)
        return runCatching { LyricsSyncStyle.valueOf(raw ?: LyricsSyncStyle.PHRASE.name) }
            .getOrDefault(LyricsSyncStyle.PHRASE)
    }

    fun setLyricsSyncStyle(style: LyricsSyncStyle) {
        powerPrefs.edit()
            .putString("lyrics_sync_style", style.name)
            .apply()
        localFilterState.update { it.copy(lyricsSyncStyle = style) }
    }

    fun updateUserDisplayName(userName: String) {
        val cleaned = userName.trim().take(40)
        powerPrefs.edit()
            .putString("user_display_name", cleaned)
            .apply()
        localFilterState.update { it.copy(userDisplayName = cleaned) }
    }

    fun updateUserAvatar(sourceUri: Uri, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val savedPath = runCatching {
                val app = getApplication<Application>()
                val oldPath = powerPrefs.getString("user_avatar_path", null)
                val destFile = java.io.File(app.filesDir, "user_profile_avatar_${System.currentTimeMillis()}.jpg")
                app.contentResolver.openInputStream(sourceUri)?.use { input ->
                    destFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                } ?: return@runCatching null
                if (!destFile.exists() || destFile.length() == 0L) {
                    destFile.delete()
                    return@runCatching null
                }
                if (!oldPath.isNullOrBlank() && oldPath != destFile.absolutePath) {
                    runCatching { java.io.File(oldPath).delete() }
                }
                destFile.absolutePath
            }.getOrNull()

            if (savedPath != null) {
                powerPrefs.edit().putString("user_avatar_path", savedPath).apply()
                localFilterState.update { it.copy(userAvatarPath = savedPath) }
            }
            withContext(Dispatchers.Main) {
                onComplete(savedPath != null)
            }
        }
    }

    fun clearUserAvatar() {
        viewModelScope.launch(Dispatchers.IO) {
            val oldPath = powerPrefs.getString("user_avatar_path", null)
            if (!oldPath.isNullOrBlank()) {
                runCatching { java.io.File(oldPath).delete() }
            }
            powerPrefs.edit().remove("user_avatar_path").apply()
            localFilterState.update { it.copy(userAvatarPath = null) }
        }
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
        activeMixedPlaylistIdFlow.value = null
        liveTransitionFiredForUri = null
        liveAutoMixEngineInstance?.stopPreview(resetPlayhead = true)
        playbackController.playTrack(track, queue)
        if (openPlayer) {
            navigateTo(AxiomDestination.PLAYER)
        }
    }

    fun playPlaylistTrack(
        playlist: PlaylistSummary,
        track: AudioTrack,
        queue: List<AudioTrack>,
        openPlayer: Boolean = true,
    ) {
        liveTransitionFiredForUri = null
        liveAutoMixEngineInstance?.stopPreview(resetPlayhead = true)
        activeMixedPlaylistIdFlow.value = if (playlist.isMixed) playlist.id else null
        playbackController.playTrack(track, queue)
        if (openPlayer) {
            navigateTo(AxiomDestination.PLAYER)
        }
        if (playlist.isMixed) {
            analyzePlaylistTracks(queue)
        }
    }

    fun playTracksInOrder(tracks: List<AudioTrack>) {
        activeMixedPlaylistIdFlow.value = null
        val first = tracks.firstOrNull() ?: return
        playbackController.playTrack(first, tracks, markShuffled = false)
        navigateTo(AxiomDestination.PLAYER)
    }

    fun playTracksShuffled(tracks: List<AudioTrack>) {
        if (tracks.isEmpty()) return
        val shuffled = tracks.shuffled()
        playbackController.playTrack(
            track = shuffled.first(),
            queue = shuffled,
            markShuffled = true,
            originalQueue = tracks,
        )
        navigateTo(AxiomDestination.PLAYER)
    }

    fun togglePlayPause() {
        playbackController.togglePlayPause()
    }

    fun pauseMainPlaybackForPreview() {
        if (playbackController.playbackState.value.isPlaying) {
            playbackController.togglePlayPause()
        }
    }

    fun openEditTransition(trackA: AudioTrack, trackB: AudioTrack) {
        transitionLoadJob?.cancel()
        _editTransitionSession.value = EditTransitionSession(
            trackA = trackA,
            trackB = trackB,
            config = TransitionConfig.defaultFor(trackA.contentUri, trackB.contentUri),
            isLoading = true,
        )
        transitionLoadJob = viewModelScope.launch {
            val savedConfig = repository.getTransitionConfig(trackA.contentUri, trackB.contentUri)
            val analysisA = repository.getOrAnalyzeTrack(trackA)
            val analysisB = repository.getOrAnalyzeTrack(trackB)
            val smartRecommendation = SmartAutoMixEngine.recommend(
                trackA = trackA,
                trackB = trackB,
                analysisA = analysisA,
                analysisB = analysisB,
            )
            _editTransitionSession.value = EditTransitionSession(
                trackA = trackA,
                trackB = trackB,
                analysisA = analysisA,
                analysisB = analysisB,
                config = savedConfig ?: smartRecommendation.config,
                smartRecommendation = smartRecommendation,
                isLoading = false,
            )
        }
    }

    fun saveTransitionConfig(config: TransitionConfig, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.saveTransitionConfig(config)
            _editTransitionSession.value = null
            onDone()
        }
    }

    fun closeEditTransition() {
        transitionLoadJob?.cancel()
        _editTransitionSession.value = null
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

    fun shuffleQueue(): QueueShuffleResult {
        return playbackController.toggleQueueShuffle()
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
        val currentPitch = PlaybackRuntime.playbackState.value.pitchSemitones
        setSpeedAndPitch(speed, currentPitch)
    }

    fun updatePitchSemitones(pitchSemitones: Float) {
        val currentSpeed = PlaybackRuntime.playbackState.value.playbackSpeed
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
            val saved = current.savedCustomAccentArgb ?: 0xFF000000L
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

    fun updateCustomGradientColor(slotIndex: Int, color: Color) {
        viewModelScope.launch {
            val current = repository.userPreferences.first()
            val argb = color.toArgb().toLong()
            val primaryArgb = if (slotIndex == 0) argb else (current.savedCustomAccentArgb ?: 0xFF000000L)
            repository.savePreferences(
                current.copy(
                    customAccentArgb = primaryArgb,
                    savedCustomAccentArgb = primaryArgb,
                    savedCustomSecondaryArgb = if (slotIndex == 1) argb else current.savedCustomSecondaryArgb,
                    savedCustomTertiaryArgb = if (slotIndex == 2) argb else current.savedCustomTertiaryArgb,
                ),
            )
        }
    }

    fun setCustomGradientColorCount(count: Int) {
        viewModelScope.launch {
            val current = repository.userPreferences.first()
            val clamped = count.coerceIn(1, 3)
            val savedPrimary = current.savedCustomAccentArgb ?: 0xFF000000L
            repository.savePreferences(
                current.copy(
                    customAccentArgb = savedPrimary,
                    savedCustomAccentArgb = savedPrimary,
                    customGradientColorCount = clamped,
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

    fun updateFadeOnPauseDurationMs(durationMs: Int) {
        val clamped = durationMs.coerceIn(0, com.example.model.MAX_FADE_PAUSE_MS)
        updatePreferences { it.copy(fadeOnPauseDurationMs = clamped) }
    }

    // Notifications settings
    fun setNotifyNewSongs(enabled: Boolean) {
        updatePreferences { it.copy(notifyNewSongs = enabled) }
    }

    fun setNotifyPlaybackStatus(enabled: Boolean) {
        val updated = latestNotificationSettings.copy(notifyPlaybackStatus = enabled)
        latestNotificationSettings = updated
        PlaybackRuntime.updateNotificationSettings(updated)
        updatePreferences { it.copy(notifyPlaybackStatus = enabled) }
        NotificationHelper.clearPlaybackNotification(getApplication())
        if (enabled) {
            AxiomPlaybackService.syncActiveNotification(getApplication())
        } else {
            AxiomPlaybackService.hideNotificationIfPaused()
        }
    }

    fun setNotifySleepTimer(enabled: Boolean) {
        updatePreferences { it.copy(notifySleepTimer = enabled) }
    }

    fun setNotifyBackupReminder(enabled: Boolean) {
        updatePreferences { it.copy(notifyBackupReminder = enabled) }
        if (enabled && uiState.value.allTracks.isNotEmpty()) {
            val prefs = uiState.value.driveBackup
            if (prefs.lastBackupMs == null) {
                NotificationHelper.notifyDriveBackupReminder(
                    getApplication(),
                    uiState.value.allTracks.size,
                )
            }
        }
    }

    // Hidden & 15-day Trash track actions
    fun hideTrack(track: AudioTrack) {
        viewModelScope.launch {
            PlaybackRuntime.existingControllerOrNull()?.clearTrackIfPlaying(track.contentUri)
            if (PlaybackRuntime.playbackState.value.currentTrack == null &&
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

    fun renameTrack(
        track: AudioTrack,
        newTitle: String,
        newArtist: String?,
        newArtworkUri: android.net.Uri? = null,
        preparedArtworkJpeg: ByteArray? = null,
        cachedLocalArtworkUri: String? = null,
        onResult: (AudioMetadataWriteResult, ByteArray?, String?) -> Unit = { _, _, _ -> },
    ) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val jpegBytes = preparedArtworkJpeg ?: newArtworkUri?.let { pickerUri ->
                com.example.data.lyrics.AudioTagMetadataWriter.prepareCoverArtJpeg(app, pickerUri)
            }
            val localArtUri = cachedLocalArtworkUri ?: jpegBytes?.let { bytes ->
                com.example.data.lyrics.AudioTagMetadataWriter.saveCustomArtworkLocally(
                    context = app,
                    trackContentUri = track.contentUri,
                    jpegBytes = bytes,
                )
            }

            PlaybackRuntime.existingControllerOrNull()?.updateTrackMetadata(
                contentUri = track.contentUri,
                newTitle = newTitle,
                newArtist = newArtist,
                newArtworkUri = localArtUri,
            )

            val result = repository.renameTrack(
                track = track,
                newTitle = newTitle,
                newArtist = newArtist,
                preparedArtworkJpeg = jpegBytes,
                cachedLocalArtworkUri = localArtUri,
            )
            onResult(result, jpegBytes, localArtUri)
        }
    }

    fun moveTrackToTrash(track: AudioTrack) {
        viewModelScope.launch {
            PlaybackRuntime.existingControllerOrNull()?.clearTrackIfPlaying(track.contentUri)
            if (PlaybackRuntime.playbackState.value.currentTrack == null &&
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
            handleTrashDeleteOutcome(repository.permanentlyDeleteFromTrash(contentUri))
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            handleTrashDeleteOutcome(repository.emptyTrash())
        }
    }

    private suspend fun handleTrashDeleteOutcome(outcome: TrashDeleteOutcome) {
        when (outcome) {
            is TrashDeleteOutcome.Completed -> {
                if (outcome.deletedCount > 0) {
                    repository.refreshMediaStore()
                }
            }
            is TrashDeleteOutcome.NeedsPermission -> {
                _pendingDeviceDeleteRequest.value = PendingDeviceDeleteRequest(
                    intentSender = outcome.result.intentSender,
                    allTargetUris = outcome.allTargetUris,
                    pendingMediaStoreUris = outcome.result.pendingUris,
                    isMediaStoreBatchDelete = outcome.result.isMediaStoreBatchDelete,
                    isAutoExpired = outcome.isAutoExpired,
                )
            }
        }
    }

    fun consumePendingDeviceDeleteRequest(): PendingDeviceDeleteRequest? {
        val current = _pendingDeviceDeleteRequest.value
        _pendingDeviceDeleteRequest.value = null
        return current
    }

    fun onDeviceDeleteResult(
        granted: Boolean,
        request: PendingDeviceDeleteRequest,
        onComplete: (Int) -> Unit = {},
    ) {
        viewModelScope.launch {
            if (granted) {
                // On API 30+, MediaStore.createDeleteRequest already removed the files;
                // on API 29, retry contentResolver.delete() now that permission was granted.
                val count = repository.finalizePurgedTrashUris(
                    uris = request.allTargetUris,
                    retryDeviceDelete = !request.isMediaStoreBatchDelete,
                )
                repository.refreshMediaStore()
                onComplete(count)
            } else if (request.isAutoExpired) {
                // Avoid re-prompting on every launch for 15-day-old items user chose to keep on phone.
                repository.finalizePurgedTrashUris(
                    uris = request.allTargetUris,
                    retryDeviceDelete = false,
                )
                onComplete(0)
            } else {
                onComplete(0)
            }
        }
    }

    // Power saving mode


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
                    compressionEnabled = true,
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

    fun createShareableBackupArchive(onReady: (Uri?, String) -> Unit) {
        if (driveLiveStatus.value.isBusy) return
        viewModelScope.launch {
            driveLiveStatus.value = DriveLiveProgress(
                isBusy = true,
                statusMessage = getApplication<Application>().getString(R.string.drive_status_preparing),
            )
            runCatching {
                val snapshot = uiState.value
                driveBackupManager.createShareableBackupZip(
                    tracks = snapshot.allTracks,
                    favoriteUris = snapshot.favoriteUris,
                    compressionEnabled = true,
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
                    R.string.backup_archive_ready,
                    result.backedUpCount,
                )
                updatePreferences {
                    it.copy(
                        lastDriveBackupMs = System.currentTimeMillis(),
                        lastDriveBackupCount = result.backedUpCount,
                        lastDriveBackupBytes = result.totalArchiveBytes,
                        lastDriveSavedBytes = result.bytesSaved,
                    )
                }
                driveLiveStatus.value = DriveLiveProgress(
                    isBusy = false,
                    statusMessage = msg,
                )
                onReady(result.shareUri, msg)
            }.onFailure { err ->
                val msg = err.message ?: getApplication<Application>().getString(R.string.backup_archive_error)
                driveLiveStatus.value = DriveLiveProgress(
                    isBusy = false,
                    statusMessage = msg,
                )
                onReady(null, msg)
            }
        }
    }

    fun exportBackupArchiveToUri(destinationUri: Uri, onComplete: (String) -> Unit) {
        if (driveLiveStatus.value.isBusy) return
        viewModelScope.launch {
            driveLiveStatus.value = DriveLiveProgress(
                isBusy = true,
                statusMessage = getApplication<Application>().getString(R.string.drive_status_preparing),
            )
            runCatching {
                val snapshot = uiState.value
                driveBackupManager.exportPortableBackupToUri(
                    destinationUri = destinationUri,
                    tracks = snapshot.allTracks,
                    favoriteUris = snapshot.favoriteUris,
                    compressionEnabled = true,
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
                    R.string.backup_file_saved,
                    result.backedUpCount,
                )
                updatePreferences {
                    it.copy(
                        lastDriveBackupMs = System.currentTimeMillis(),
                        lastDriveBackupCount = result.backedUpCount,
                        lastDriveBackupBytes = result.totalArchiveBytes,
                        lastDriveSavedBytes = result.bytesSaved,
                    )
                }
                driveLiveStatus.value = DriveLiveProgress(
                    isBusy = false,
                    statusMessage = msg,
                )
                onComplete(msg)
            }.onFailure { err ->
                val msg = err.message ?: getApplication<Application>().getString(R.string.backup_archive_error)
                driveLiveStatus.value = DriveLiveProgress(
                    isBusy = false,
                    statusMessage = msg,
                )
                onComplete(msg)
            }
        }
    }

    fun restoreBackupFromUri(sourceUri: Uri, onComplete: (String) -> Unit) {
        if (driveLiveStatus.value.isBusy) return
        viewModelScope.launch {
            driveLiveStatus.value = DriveLiveProgress(
                isBusy = true,
                statusMessage = getApplication<Application>().getString(R.string.backup_file_restoring),
            )
            runCatching {
                val snapshot = uiState.value
                driveBackupManager.restoreLibraryFromBackupUri(
                    sourceUri = sourceUri,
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
                val msg = err.message ?: getApplication<Application>().getString(R.string.backup_file_restore_error)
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

    fun selectPlaylist(playlistId: Long?) {
        localFilterState.update { it.copy(selectedPlaylistId = playlistId) }
    }

    fun createPlaylist(
        name: String,
        trackToAdd: AudioTrack? = null,
        isMixed: Boolean = false,
        autoOpen: Boolean = false,
        onDone: (String) -> Unit = {},
    ) {
        viewModelScope.launch {
            val id = repository.createPlaylist(name, isMixed = isMixed)
            if (id > 0L && trackToAdd != null) {
                repository.addTrackToPlaylist(id, trackToAdd)
            }
            if (id > 0L) {
                if (autoOpen) {
                    localFilterState.update { it.copy(selectedPlaylistId = id) }
                }
                onDone(name.trim())
            }
        }
    }

    fun togglePlaylistMixed(playlistId: Long, isMixed: Boolean, tracks: List<AudioTrack>) {
        viewModelScope.launch {
            repository.setPlaylistMixed(playlistId, isMixed)
            if (isMixed && tracks.isNotEmpty()) {
                analyzePlaylistTracks(tracks)
            }
        }
    }

    fun analyzePlaylistTracks(tracks: List<AudioTrack>) {
        if (tracks.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            tracks.forEach { track ->
                val existing = allTrackAnalyses.value[track.contentUri]
                if (existing == null || !existing.hasRichSpectralData) {
                    runCatching { repository.getOrAnalyzeTrack(track) }
                }
            }
        }
    }

    fun sortPlaylistAsDj(playlistId: Long, tracks: List<AudioTrack>, onDone: () -> Unit = {}) {
        if (tracks.size <= 2 || _isDjSorting.value) return
        _isDjSorting.value = true
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val analysisMap = mutableMapOf<String, TrackAnalysis>()
                tracks.forEach { track ->
                    val analyzed = runCatching { repository.getOrAnalyzeTrack(track) }.getOrNull()
                    if (analyzed != null) {
                        analysisMap[track.contentUri] = analyzed
                    }
                }
                val ordered = SmartAutoMixEngine.optimizePlaylistOrder(tracks, analysisMap)
                repository.reorderPlaylistTracks(playlistId, ordered.map { it.contentUri })
                withContext(Dispatchers.Main) {
                    onDone()
                }
            } finally {
                _isDjSorting.value = false
            }
        }
    }

    fun addTrackToPlaylist(playlist: PlaylistSummary, track: AudioTrack, onDone: () -> Unit) {
        viewModelScope.launch {
            repository.addTrackToPlaylist(playlist.id, track)
            onDone()
        }
    }

    fun addTracksToPlaylist(
        playlistId: Long,
        tracks: List<AudioTrack>,
        onDone: (Int) -> Unit = {},
    ) {
        if (tracks.isEmpty()) return
        viewModelScope.launch {
            tracks.forEach { track ->
                repository.addTrackToPlaylist(playlistId, track)
            }
            onDone(tracks.size)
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
        runCatching { liveAutoMixEngineInstance?.release() }
        // PlaybackController lives in PlaybackRuntime + AxiomPlaybackService so background playback persists.
        super.onCleared()
    }
}
