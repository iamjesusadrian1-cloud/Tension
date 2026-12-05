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
import com.example.data.local.UserPreferencesEntity
import com.example.data.repository.AudioLibraryRepository
import com.example.model.AudioTrack
import com.example.playback.PlaybackController
import com.example.playback.PlaybackUiState
import com.example.ui.theme.AxiomThemePalette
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
    val activePalette: AxiomThemePalette = AxiomThemePalette.NEON_VICE,
    val customAccent: Color? = null,
    val searchQuery: String = "",
    val hasAudioPermission: Boolean = false,
    val allTracks: List<AudioTrack> = emptyList(),
    val filteredTracks: List<AudioTrack> = emptyList(),
    val playlists: List<PlaylistSummary> = emptyList(),
    val selectedPlaylist: PlaylistSummary? = null,
    val selectedPlaylistTracks: List<AudioTrack> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val playback: PlaybackUiState = PlaybackUiState(),
)

private data class LocalUiFilterState(
    val currentDestination: AxiomDestination = AxiomDestination.HOME,
    val selectedTab: LibraryTab = LibraryTab.SONGS,
    val searchQuery: String = "",
    val hasAudioPermission: Boolean = false,
    val selectedPlaylistId: Long? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = AudioLibraryRepository(application)
    private val playbackController = PlaybackController(application)

    private val localFilterState = MutableStateFlow(
        LocalUiFilterState(hasAudioPermission = checkAudioPermission()),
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
        val playback = values[5] as PlaybackUiState

        val query = filter.searchQuery.trim()
        val filtered = if (query.isEmpty()) {
            tracks
        } else {
            tracks.filter {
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

        val palette = runCatching { AxiomThemePalette.valueOf(prefs.paletteName) }
            .getOrDefault(AxiomThemePalette.NEON_VICE)
        val customAccent = prefs.customAccentArgb?.let { Color(it.toInt()) }
        val selectedPlaylist = playlists.firstOrNull { it.id == filter.selectedPlaylistId }

        HomeUiState(
            currentDestination = filter.currentDestination,
            selectedTab = filter.selectedTab,
            activePalette = palette,
            customAccent = customAccent,
            searchQuery = filter.searchQuery,
            hasAudioPermission = filter.hasAudioPermission,
            allTracks = tracks,
            filteredTracks = filtered,
            playlists = playlists,
            selectedPlaylist = selectedPlaylist,
            selectedPlaylistTracks = playlistTracks,
            artists = artists,
            albums = albums,
            playback = playback,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = HomeUiState(hasAudioPermission = checkAudioPermission()),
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

    fun navigateTo(destination: AxiomDestination) {
        localFilterState.update { it.copy(currentDestination = destination) }
    }

    fun selectTab(tab: LibraryTab) {
        localFilterState.update { it.copy(selectedTab = tab) }
    }

    fun updateSearchQuery(query: String) {
        localFilterState.update { it.copy(searchQuery = query) }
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
