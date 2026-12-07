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
import com.example.data.local.PlaylistSummary
import com.example.data.local.TrackStatsEntity
import com.example.data.local.UserPreferencesEntity
import com.example.data.repository.AudioLibraryRepository
import com.example.model.AudioTrack
import com.example.model.LibraryStats
import com.example.model.SongSortOrder
import com.example.platform.DevicePlatformInfo
import com.example.platform.PlatformDetector
import com.example.playback.PlaybackController
import com.example.playback.PlaybackUiState
import com.example.ui.theme.AxiomThemePalette
import kotlin.random.Random
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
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
    PLAYER,
    SETTINGS,
}

data class ArtistGroup(
    val name: String,
    val tracks: List<AudioTrack>,
)

data class AlbumGroup(
    val name: String,
    val artist: String,
    val albumArtUri: String?,
    val tracks: List<AudioTrack>,
)

data class HomeUiState(
    val currentDestination: AxiomDestination = AxiomDestination.HOME,
    val selectedTab: LibraryTab = LibraryTab.SONGS,
    val platformInfo: DevicePlatformInfo = DevicePlatformInfo(),
    val activePalette: AxiomThemePalette = AxiomThemePalette.NEON_VICE,
    val customAccent: Color? = null,
    val sortOrder: SongSortOrder = SongSortOrder.ALPHABETICAL_AZ,
    val searchQuery: String = "",
    val hasAudioPermission: Boolean = false,
    val allTracks: List<AudioTrack> = emptyList(),
    val sortedTracks: List<AudioTrack> = emptyList(),
    val filteredTracks: List<AudioTrack> = emptyList(),
    val playlists: List<PlaylistSummary> = emptyList(),
    val selectedPlaylist: PlaylistSummary? = null,
    val selectedPlaylistTracks: List<AudioTrack> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val libraryStats: LibraryStats = LibraryStats(),
    val playback: PlaybackUiState = PlaybackUiState(),
)

private data class LocalUiFilterState(
    val currentDestination: AxiomDestination = AxiomDestination.HOME,
    val selectedTab: LibraryTab = LibraryTab.SONGS,
    val platformInfo: DevicePlatformInfo = DevicePlatformInfo(),
    val searchQuery: String = "",
    val hasAudioPermission: Boolean = false,
    val selectedPlaylistId: Long? = null,
    val sortShuffleSeed: Long = System.currentTimeMillis(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = AudioLibraryRepository(application)
    private val playbackController = PlaybackController(
        context = application,
        onTrackStarted = { track ->
            viewModelScope.launch { repository.recordTrackStarted(track) }
        },
        onListeningElapsed = { track, deltaMs ->
            viewModelScope.launch { repository.recordListeningProgress(track, deltaMs) }
        },
    )

    private val localFilterState = MutableStateFlow(
        LocalUiFilterState(
            platformInfo = PlatformDetector.detect(application),
            hasAudioPermission = checkAudioPermission(),
        ),
    )

    private val selectedPlaylistTracksFlow = localFilterState
        .flatMapLatest { filter ->
            val id = filter.selectedPlaylistId
            if (id != null) repository.observePlaylistTracks(id) else flowOf(emptyList())
        }

    val uiState: StateFlow<HomeUiState> = combine(
        localFilterState,
        repository.allTracks,
        repository.playlists,
        selectedPlaylistTracksFlow,
        repository.userPreferences,
        repository.trackStats,
        playbackController.playbackState,
    ) { values ->
        val filter = values[0] as LocalUiFilterState
        @Suppress("UNCHECKED_CAST")
        val tracks = values[1] as List<AudioTrack>
        @Suppress("UNCHECKED_CAST")
        val playlists = values[2] as List<PlaylistSummary>
        @Suppress("UNCHECKED_CAST")
        val playlistTracks = values[3] as List<AudioTrack>
        val prefs = values[4] as UserPreferencesEntity
        @Suppress("UNCHECKED_CAST")
        val statsList = values[5] as List<TrackStatsEntity>
        val playback = values[6] as PlaybackUiState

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
            .map { (artist, groupTracks) -> ArtistGroup(artist, groupTracks) }
            .sortedBy { it.name.lowercase() }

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

        val libraryStats = computeLibraryStats(tracks, statsList)

        val palette = runCatching { AxiomThemePalette.valueOf(prefs.paletteName) }
            .getOrDefault(AxiomThemePalette.NEON_VICE)
        val customAccent = prefs.customAccentArgb?.let { Color(it.toInt()) }
        val selectedPlaylist = playlists.firstOrNull { it.id == filter.selectedPlaylistId }

        HomeUiState(
            currentDestination = filter.currentDestination,
            selectedTab = filter.selectedTab,
            platformInfo = filter.platformInfo,
            activePalette = palette,
            customAccent = customAccent,
            sortOrder = sortOrder,
            searchQuery = filter.searchQuery,
            hasAudioPermission = filter.hasAudioPermission,
            allTracks = tracks,
            sortedTracks = sortedTracks,
            filteredTracks = filtered,
            playlists = playlists,
            selectedPlaylist = selectedPlaylist,
            selectedPlaylistTracks = playlistTracks,
            artists = artists,
            albums = albums,
            libraryStats = libraryStats,
            playback = playback,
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
        if (checkAudioPermission()) {
            refreshLibrary()
        }
        viewModelScope.launch {
            val prefs = repository.userPreferences.first()
            playbackController.setSpeedAndPitch(prefs.playbackSpeed, prefs.pitchSemitones)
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
            if (destination != AxiomDestination.SEARCH && state.currentDestination == AxiomDestination.SEARCH) {
                state.copy(currentDestination = destination, searchQuery = "")
            } else {
                state.copy(currentDestination = destination)
            }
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

    fun onPermissionUpdated(granted: Boolean) {
        localFilterState.update { it.copy(hasAudioPermission = granted) }
        if (granted) {
            refreshLibrary()
        }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            repository.refreshMediaStore()
        }
    }

    fun importAudioUris(uris: List<Uri>, onResult: (Int) -> Unit) {
        viewModelScope.launch {
            val count = repository.importAudioUris(uris)
            onResult(count)
        }
    }

    fun playTrack(track: AudioTrack, queue: List<AudioTrack>) {
        playbackController.playTrack(track, queue)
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

    fun cycleRepeatMode() {
        playbackController.cycleRepeatMode()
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

    fun updateCustomAccent(color: Color?) {
        viewModelScope.launch {
            val current = repository.userPreferences.first()
            repository.savePreferences(
                current.copy(
                    customAccentArgb = color?.toArgb()?.toLong(),
                ),
            )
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
