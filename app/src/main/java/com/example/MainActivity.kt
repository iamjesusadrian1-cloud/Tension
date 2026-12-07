package com.example

import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AudioTrack
import com.example.ui.home.AxiomDestination
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeViewModel
import com.example.ui.home.SearchScreen
import com.example.ui.home.SelectPlaylistDialog
import com.example.ui.player.AudioControlsBottomSheet
import com.example.ui.player.PlayerScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.AxiomPlayerTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val homeViewModel: HomeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()
            val snackbarHostState = remember { SnackbarHostState() }
            val coroutineScope = rememberCoroutineScope()
            val context = LocalContext.current

            var audioSheetState by remember { mutableStateOf<AudioSheetState?>(null) }
            var playlistDialogTrack by remember { mutableStateOf<AudioTrack?>(null) }

            AxiomPlayerTheme(
                palette = uiState.activePalette,
                customAccent = uiState.customAccent,
            ) {
                AnimatedContent(
                    targetState = uiState.currentDestination,
                    transitionSpec = {
                        when {
                            targetState == AxiomDestination.PLAYER -> {
                                (slideInVertically { it } + fadeIn()) togetherWith fadeOut()
                            }
                            initialState == AxiomDestination.PLAYER -> {
                                fadeIn() togetherWith (slideOutVertically { it } + fadeOut())
                            }
                            else -> {
                                fadeIn() togetherWith fadeOut()
                            }
                        }
                    },
                    label = "axiom_destination",
                ) { destination ->
                    when (destination) {
                        AxiomDestination.HOME -> {
                            HomeScreen(
                                onOpenSearch = {
                                    homeViewModel.navigateTo(AxiomDestination.SEARCH)
                                },
                                onOpenSettings = {
                                    homeViewModel.navigateTo(AxiomDestination.SETTINGS)
                                },
                                onOpenPlayer = {
                                    if (uiState.playback.currentTrack != null) {
                                        homeViewModel.navigateTo(AxiomDestination.PLAYER)
                                    }
                                },
                                onOpenTrackControls = { track ->
                                    audioSheetState = AudioSheetState(track = track, showTrackActions = true)
                                },
                                snackbarHostState = snackbarHostState,
                                viewModel = homeViewModel,
                            )
                        }

                        AxiomDestination.SEARCH -> {
                            SearchScreen(
                                searchQuery = uiState.searchQuery,
                                allTracksCount = uiState.allTracks.size,
                                matchingTracks = uiState.filteredTracks,
                                playbackState = uiState.playback,
                                onSearchQueryChange = homeViewModel::updateSearchQuery,
                                onTrackClick = { track ->
                                    homeViewModel.playTrack(track, uiState.filteredTracks)
                                },
                                onMoreClick = { track ->
                                    audioSheetState = AudioSheetState(track = track, showTrackActions = true)
                                },
                                onOpenPlayer = {
                                    if (uiState.playback.currentTrack != null) {
                                        homeViewModel.navigateTo(AxiomDestination.PLAYER)
                                    }
                                },
                                onTogglePlayPause = homeViewModel::togglePlayPause,
                                onBack = { homeViewModel.navigateTo(AxiomDestination.HOME) },
                            )
                        }

                        AxiomDestination.PLAYER -> {
                            PlayerScreen(
                                playbackState = uiState.playback,
                                onCollapse = { homeViewModel.navigateTo(AxiomDestination.HOME) },
                                onTogglePlayPause = homeViewModel::togglePlayPause,
                                onSeekTo = homeViewModel::seekTo,
                                onSkipNext = homeViewModel::skipNext,
                                onSkipPrevious = homeViewModel::skipPrevious,
                                onToggleShuffle = homeViewModel::toggleShuffle,
                                onCycleRepeat = homeViewModel::cycleRepeatMode,
                                onOpenAudioControls = {
                                    audioSheetState = AudioSheetState(
                                        track = uiState.playback.currentTrack,
                                        showTrackActions = false,
                                    )
                                },
                            )
                        }

                        AxiomDestination.SETTINGS -> {
                            SettingsScreen(
                                platformInfo = uiState.platformInfo,
                                activePalette = uiState.activePalette,
                                customAccent = uiState.customAccent,
                                onSelectPalette = homeViewModel::selectPalette,
                                onCustomAccentChange = homeViewModel::updateCustomAccent,
                                onBack = { homeViewModel.navigateTo(AxiomDestination.HOME) },
                            )
                        }
                    }
                }

                audioSheetState?.let { sheet ->
                    AudioControlsBottomSheet(
                        targetTrack = sheet.track,
                        playbackSpeed = uiState.playback.playbackSpeed,
                        pitchSemitones = uiState.playback.pitchSemitones,
                        showTrackActions = sheet.showTrackActions,
                        onSpeedChange = homeViewModel::updatePlaybackSpeed,
                        onPitchChange = homeViewModel::updatePitchSemitones,
                        onResetAudio = homeViewModel::resetAudioParameters,
                        onPlayTrack = { track ->
                            homeViewModel.playTrack(track, uiState.filteredTracks)
                        },
                        onAddToPlaylist = { track ->
                            playlistDialogTrack = track
                        },
                        onDismiss = { audioSheetState = null },
                    )
                }

                playlistDialogTrack?.let { track ->
                    SelectPlaylistDialog(
                        playlists = uiState.playlists,
                        onDismiss = { playlistDialogTrack = null },
                        onSelectPlaylist = { playlist ->
                            homeViewModel.addTrackToPlaylist(playlist, track) {
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.msg_added_to_playlist, playlist.name),
                                    )
                                }
                            }
                            playlistDialogTrack = null
                        },
                        onCreateAndAdd = { name ->
                            homeViewModel.createPlaylist(name, track) { createdName ->
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.msg_added_to_playlist, createdName),
                                    )
                                }
                            }
                            playlistDialogTrack = null
                        },
                    )
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        homeViewModel.refreshPlatformInfo()
    }

    override fun onStop() {
        if (homeViewModel.uiState.value.platformInfo.isTv && homeViewModel.uiState.value.playback.isPlaying) {
            homeViewModel.togglePlayPause()
        }
        super.onStop()
    }
}

private data class AudioSheetState(
    val track: AudioTrack?,
    val showTrackActions: Boolean,
)
