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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AudioTrack
import com.example.ui.components.RenameTrackDialog
import com.example.ui.components.TrackInfoDialog
import com.example.ui.components.TrackLongPressMenuSheet
import com.example.ui.home.ArtistDetailScreen
import com.example.ui.home.AxiomDestination
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeViewModel
import com.example.ui.home.SearchScreen
import com.example.ui.home.SelectPlaylistDialog
import com.example.ui.player.AudioControlsBottomSheet
import com.example.ui.player.EqualizerScreen
import com.example.ui.player.InteractivePlayerHost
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
            var longPressedTrack by remember { mutableStateOf<AudioTrack?>(null) }
            var renameDialogTrack by remember { mutableStateOf<AudioTrack?>(null) }
            var infoDialogTrack by remember { mutableStateOf<AudioTrack?>(null) }

            val underlyingDestination = when (uiState.currentDestination) {
                AxiomDestination.PLAYER,
                AxiomDestination.EQUALIZER,
                AxiomDestination.SETTINGS -> uiState.playerReturnDestination
                else -> uiState.currentDestination
            }

            AxiomPlayerTheme(
                palette = uiState.activePalette,
                customAccent = uiState.customAccent,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Base browse layer (always stays mounted behind rising MiniPlayer / Full Player)
                    AnimatedContent(
                        targetState = underlyingDestination,
                        transitionSpec = {
                            fadeIn(tween(200)) togetherWith fadeOut(tween(180))
                        },
                        label = "axiom_browse_destination",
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
                                    onTrackLongClick = { track ->
                                        longPressedTrack = track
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
                                    onTrackLongClick = { track ->
                                        longPressedTrack = track
                                    },
                                    onMoreClick = { track ->
                                        audioSheetState = AudioSheetState(track = track, showTrackActions = true)
                                    },
                                    onBack = { homeViewModel.navigateTo(AxiomDestination.HOME) },
                                )
                            }

                            AxiomDestination.ARTIST_DETAIL -> {
                                val selectedArtist = uiState.selectedArtist
                                if (selectedArtist != null) {
                                    ArtistDetailScreen(
                                        artist = selectedArtist,
                                        playbackState = uiState.playback,
                                        knownLyricsUris = uiState.knownLyricsUris,
                                        onBack = homeViewModel::closeArtistDetail,
                                        onPlayAll = homeViewModel::playTracksInOrder,
                                        onShufflePlay = homeViewModel::playTracksShuffled,
                                        onTrackClick = { track, queue ->
                                            homeViewModel.playTrack(track, queue)
                                        },
                                        onTrackLongClick = { track ->
                                            longPressedTrack = track
                                        },
                                    )
                                } else {
                                    LaunchedEffect(Unit) {
                                        homeViewModel.closeArtistDetail()
                                    }
                                }
                            }

                            else -> Unit
                        }
                    }

                    // Shared interactive MiniPlayer <-> Full Player overlay
                    val currentTrack = uiState.playback.currentTrack
                    val isFavorite = currentTrack != null && currentTrack.contentUri in uiState.favoriteUris
                    val isPlayerOrEq = uiState.currentDestination == AxiomDestination.PLAYER ||
                        uiState.currentDestination == AxiomDestination.EQUALIZER
                    val showMiniPlayerBar = uiState.currentDestination != AxiomDestination.SETTINGS &&
                        uiState.currentDestination != AxiomDestination.EQUALIZER

                    InteractivePlayerHost(
                        isPlayerExpanded = isPlayerOrEq,
                        showMiniPlayer = showMiniPlayerBar,
                        playbackState = uiState.playback,
                        isFavorite = isFavorite,
                        equalizerEnabled = uiState.equalizer.enabled,
                        currentTrackLyrics = uiState.currentTrackLyrics,
                        snackbarHostState = snackbarHostState,
                        onExpandPlayer = {
                            if (uiState.currentDestination != AxiomDestination.PLAYER &&
                                uiState.currentDestination != AxiomDestination.EQUALIZER
                            ) {
                                homeViewModel.navigateTo(AxiomDestination.PLAYER)
                            }
                        },
                        onCollapsePlayer = homeViewModel::collapsePlayer,
                        onToggleFavorite = homeViewModel::toggleFavorite,
                        onTogglePlayPause = homeViewModel::togglePlayPause,
                        onSeekTo = homeViewModel::seekTo,
                        onSkipNext = homeViewModel::skipNext,
                        onSkipPrevious = homeViewModel::skipPrevious,
                        onCycleRepeat = homeViewModel::cycleRepeatMode,
                        onOpenEqualizer = {
                            homeViewModel.navigateTo(AxiomDestination.EQUALIZER)
                        },
                        onOpenAudioControls = {
                            audioSheetState = AudioSheetState(
                                track = currentTrack,
                                showTrackActions = false,
                            )
                        },
                        onSaveLyrics = { rawLyrics ->
                            homeViewModel.saveCurrentTrackLyrics(rawLyrics)
                            coroutineScope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.msg_lyrics_saved),
                                )
                            }
                        },
                        onDeleteLyrics = {
                            homeViewModel.deleteCurrentTrackLyrics()
                            coroutineScope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.msg_lyrics_deleted),
                                )
                            }
                        },
                        onImportLyricsError = {
                            coroutineScope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                snackbarHostState.showSnackbar(
                                    context.getString(R.string.msg_lyrics_import_error),
                                )
                            }
                        },
                    )

                    // Top full-screen routes (Equalizer & Settings)
                    AnimatedVisibility(
                        visible = uiState.currentDestination == AxiomDestination.EQUALIZER,
                        enter = slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(220)),
                        exit = slideOutHorizontally(tween(220)) { it / 3 } + fadeOut(tween(180)),
                    ) {
                        EqualizerScreen(
                            state = uiState.equalizer,
                            dspEngineType = uiState.dspEngineType,
                            onToggleEnabled = homeViewModel::setEqualizerEnabled,
                            onSelectPreset = homeViewModel::selectEqualizerPreset,
                            onBandGainChange = homeViewModel::updateEqualizerBand,
                            onBassBoostChange = homeViewModel::updateBassBoost,
                            onVirtualizerChange = homeViewModel::updateVirtualizer,
                            onPreAmpChange = homeViewModel::updatePreAmpDb,
                            onToggleLimiter = homeViewModel::setLimiterEnabled,
                            onToggleSlowedReverb = homeViewModel::setSlowedReverbEnabled,
                            onSlowedSpeedChange = homeViewModel::updateSlowedSpeed,
                            onReverbLevelChange = homeViewModel::updateReverbLevel,
                            onResetFlat = homeViewModel::resetEqualizerFlat,
                            onBack = { homeViewModel.navigateTo(AxiomDestination.PLAYER) },
                        )
                    }

                    AnimatedVisibility(
                        visible = uiState.currentDestination == AxiomDestination.SETTINGS,
                        enter = fadeIn(tween(200)),
                        exit = fadeOut(tween(180)),
                    ) {
                        SettingsScreen(
                            activePalette = uiState.activePalette,
                            customAccent = uiState.customAccent,
                            savedCustomAccent = uiState.savedCustomAccent,
                            demoModeEnabled = uiState.demoModeEnabled,
                            audioSettings = uiState.audioSettings,
                            notificationSettings = uiState.notificationSettings,
                            sleepTimer = uiState.sleepTimer,
                            driveBackup = uiState.driveBackup,
                            hiddenTracks = uiState.hiddenTracks,
                            trashTracks = uiState.trashTracks,
                            snackbarHostState = snackbarHostState,
                            onSelectPalette = homeViewModel::selectPalette,
                            onSelectCustomTheme = homeViewModel::selectCustomTheme,
                            onCustomAccentChange = homeViewModel::updateCustomAccent,
                            onCrossfadeChange = homeViewModel::updateCrossfadeSeconds,
                            onGaplessChange = homeViewModel::setGaplessEnabled,
                            onVolumeNormalizationChange = homeViewModel::setVolumeNormalization,
                            onSkipSilenceChange = homeViewModel::setSkipSilenceEnabled,
                            onFadeOnPauseChange = homeViewModel::setFadeOnPauseEnabled,
                            onOpenEqualizer = {
                                homeViewModel.navigateTo(AxiomDestination.EQUALIZER)
                            },
                            onUnhideTrack = homeViewModel::unhideTrack,
                            onUnhideAllTracks = homeViewModel::unhideAllTracks,
                            onRestoreTrashTrack = homeViewModel::restoreFromTrash,
                            onDeleteTrashForever = homeViewModel::permanentlyDeleteFromTrash,
                            onEmptyTrash = homeViewModel::emptyTrash,
                            onNotifyNewSongsChange = homeViewModel::setNotifyNewSongs,
                            onNotifyPlaybackChange = homeViewModel::setNotifyPlaybackStatus,
                            onNotifySleepTimerChange = homeViewModel::setNotifySleepTimer,
                            onNotifyBackupReminderChange = homeViewModel::setNotifyBackupReminder,
                            onStartSleepTimer = homeViewModel::startSleepTimer,
                            onCancelSleepTimer = homeViewModel::cancelSleepTimer,
                            onDriveCompressionChange = homeViewModel::setDriveCompressionEnabled,
                            onDriveAuthorized = homeViewModel::onDriveAuthorized,
                            onDriveDisconnect = homeViewModel::disconnectDrive,
                            onDriveBackupNow = homeViewModel::backupToGoogleDrive,
                            onDriveRestoreNow = homeViewModel::restoreFromGoogleDrive,
                            onToggleDemoMode = { enabled ->
                                homeViewModel.setDemoModeEnabled(enabled) { isNowEnabled ->
                                    coroutineScope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar(
                                            context.getString(
                                                if (isNowEnabled) {
                                                    R.string.msg_demo_enabled
                                                } else {
                                                    R.string.msg_demo_disabled
                                                },
                                            ),
                                        )
                                    }
                                }
                            },
                            onOpenDemoPlayer = homeViewModel::openDemoPlayer,
                            onBack = { homeViewModel.navigateTo(AxiomDestination.HOME) },
                        )
                    }

                    audioSheetState?.let { sheet ->
                        AudioControlsBottomSheet(
                            targetTrack = sheet.track,
                            playbackSpeed = uiState.playback.playbackSpeed,
                            pitchSemitones = uiState.playback.pitchSemitones,
                            showTrackActions = sheet.showTrackActions,
                            shuffleEnabled = uiState.playback.shuffleEnabled,
                            onToggleShuffle = homeViewModel::toggleShuffle,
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

                    longPressedTrack?.let { track ->
                        TrackLongPressMenuSheet(
                            track = track,
                            onDeleteToTrash = { target ->
                                homeViewModel.moveTrackToTrash(target)
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.msg_track_trashed),
                                    )
                                }
                            },
                            onRenameRequest = { target ->
                                renameDialogTrack = target
                            },
                            onHideTrack = { target ->
                                homeViewModel.hideTrack(target)
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.msg_track_hidden),
                                    )
                                }
                            },
                            onShowInfoRequest = { target ->
                                infoDialogTrack = target
                            },
                            onAddToPlaylist = { target ->
                                playlistDialogTrack = target
                            },
                            onDismiss = { longPressedTrack = null },
                        )
                    }

                    renameDialogTrack?.let { track ->
                        RenameTrackDialog(
                            track = track,
                            onDismiss = { renameDialogTrack = null },
                            onConfirm = { newTitle, newArtist ->
                                homeViewModel.renameTrack(track, newTitle, newArtist)
                                renameDialogTrack = null
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.msg_track_renamed),
                                    )
                                }
                            },
                        )
                    }

                    infoDialogTrack?.let { track ->
                        TrackInfoDialog(
                            track = track,
                            stats = uiState.trackStatsByUri[track.contentUri],
                            onDismiss = { infoDialogTrack = null },
                        )
                    }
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
