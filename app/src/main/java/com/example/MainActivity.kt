package com.example

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.lyrics.AudioLyricsWriteResult
import com.example.data.lyrics.AudioMetadataWriteResult
import com.example.model.AudioTrack
import com.example.platform.NotificationHelper
import com.example.platform.TrackSystemActions
import com.example.playback.PlaybackRuntime
import com.example.playback.QueueShuffleResult
import com.example.ui.components.AxiomBottomNavBar
import com.example.ui.components.RenameTrackDialog
import com.example.ui.components.TrackInfoDialog
import com.example.ui.components.TrackLongPressMenuSheet
import com.example.ui.home.HomeNavSection
import com.example.ui.home.ArtistDetailScreen
import com.example.ui.home.AxiomDestination
import com.example.ui.home.DeveloperMenuScreen
import com.example.ui.home.EditProfileDialog
import com.example.ui.home.HomeScreen
import com.example.ui.home.HomeViewModel
import com.example.ui.home.ProfileMenuOverlay
import com.example.ui.home.SearchScreen
import com.example.ui.home.StatsScreen
import com.example.ui.home.SelectPlaylistDialog
import com.example.ui.player.AudioControlsBottomSheet
import com.example.ui.player.EditTransitionModal
import com.example.ui.player.EqualizerScreen
import com.example.ui.player.InteractivePlayerHost
import com.example.ui.player.LyricsEditorDialog
import com.example.ui.player.LyricsSettingsBottomSheet
import com.example.ui.player.PlayerMoreMenuSheet
import com.example.ui.player.PlayerSleepTimerSheet
import com.example.ui.player.RingtonePermissionDialog
import com.example.ui.onboarding.OnboardingScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.AxiomPlayerTheme
import com.example.ui.theme.axiomMainGradientBackground
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val homeViewModel: HomeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.example.platform.DevicePerformance.configureOptimizedImageLoader(this)
        val isLowRamDevice = com.example.platform.DevicePerformance.isLowRamDevice(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        handleOpenPlayerIntent(intent)
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                com.example.platform.LocalLowRamDevice provides isLowRamDevice,
            ) {
            val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()
            val snackbarHostState = remember { SnackbarHostState() }
            val coroutineScope = rememberCoroutineScope()
            val context = LocalContext.current

            val playbackNotificationPermLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission(),
            ) { granted ->
                if (granted) {
                    PlaybackRuntime.onNotificationPermissionGranted(context)
                }
            }

            LaunchedEffect(Unit) {
                withFrameNanos { }
                homeViewModel.warmUpPlaybackRuntime()
            }

            LaunchedEffect(uiState.playback.isPlaying, uiState.onboardingCompleted) {
                if (uiState.onboardingCompleted &&
                    uiState.playback.isPlaying &&
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
                    NotificationHelper.shouldAutoPromptNotificationPermission(context)
                ) {
                    NotificationHelper.markNotificationPermissionPrompted(context)
                    playbackNotificationPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            var audioSheetState by remember { mutableStateOf<AudioSheetState?>(null) }
            var showPlayerMoreMenu by remember { mutableStateOf(false) }
            var showLyricsSettingsSheet by remember { mutableStateOf(false) }
            var showLyricsEditorDialog by remember { mutableStateOf(false) }
            var showPlayerSleepTimerSheet by remember { mutableStateOf(false) }
            var pendingRingtoneTrack by remember { mutableStateOf<AudioTrack?>(null) }
            var showRingtonePermissionDialog by remember { mutableStateOf(false) }
            var playlistDialogTrack by remember { mutableStateOf<AudioTrack?>(null) }
            var longPressedTrack by remember { mutableStateOf<AudioTrack?>(null) }
            var renameDialogTrack by remember { mutableStateOf<AudioTrack?>(null) }
            var infoDialogTrack by remember { mutableStateOf<AudioTrack?>(null) }
            var pendingLyricsSave by remember { mutableStateOf<PendingLyricsSave?>(null) }
            var pendingMetadataRename by remember { mutableStateOf<PendingMetadataRename?>(null) }
            var pendingArtworkPickerTrack by remember { mutableStateOf<AudioTrack?>(null) }
            var activeDeviceDeleteRequest by remember {
                mutableStateOf<com.example.ui.home.PendingDeviceDeleteRequest?>(null)
            }
            var isProfileMenuOpen by remember { mutableStateOf(false) }
            var showEditProfileDialog by remember { mutableStateOf(false) }

            LaunchedEffect(uiState.currentDestination, uiState.isSearchInputActive) {
                if (uiState.currentDestination != AxiomDestination.HOME ||
                    (uiState.selectedNavSection == HomeNavSection.SEARCH && uiState.isSearchInputActive)
                ) {
                    isProfileMenuOpen = false
                }
            }

            val importLrcLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument(),
            ) { uri ->
                if (uri != null) {
                    val imported = runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                    if (!imported.isNullOrBlank()) {
                        homeViewModel.saveCurrentTrackLyrics(imported)
                        coroutineScope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.msg_lyrics_saved),
                            )
                        }
                    } else {
                        coroutineScope.launch {
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.msg_lyrics_import_error),
                            )
                        }
                    }
                }
            }

            val writeSettingsLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult(),
            ) {
                val targetTrack = pendingRingtoneTrack
                pendingRingtoneTrack = null
                if (targetTrack != null && TrackSystemActions.canWriteSystemSettings(context)) {
                    coroutineScope.launch {
                        val res = TrackSystemActions.setTrackAsRingtone(context, targetTrack)
                        val msg = if (res.isSuccess) {
                            context.getString(R.string.msg_ringtone_success, targetTrack.title)
                        } else {
                            context.getString(R.string.msg_ringtone_error)
                        }
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(msg)
                    }
                }
            }

            val mp3WritePermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult(),
            ) { activityResult ->
                val pending = pendingLyricsSave
                pendingLyricsSave = null
                if (activityResult.resultCode == Activity.RESULT_OK && pending != null) {
                    homeViewModel.saveStructuredLyrics(
                        rawLyrics = pending.rawLyrics,
                        plainLyrics = pending.plainLyrics,
                        syncedLines = pending.syncedLines,
                    ) { retryResult ->
                        coroutineScope.launch {
                            val msg = when (retryResult) {
                                AudioLyricsWriteResult.EmbeddedInMp3 ->
                                    context.getString(R.string.msg_lyrics_embedded_mp3)
                                AudioLyricsWriteResult.SavedAppOnly,
                                is AudioLyricsWriteResult.NeedsWritePermission ->
                                    context.getString(R.string.msg_lyrics_saved_app)
                                is AudioLyricsWriteResult.Error -> retryResult.message
                            }
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(msg)
                        }
                    }
                } else if (pending != null) {
                    coroutineScope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.msg_lyrics_saved_app),
                        )
                    }
                }
            }

            val metadataWritePermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult(),
            ) { activityResult ->
                val pending = pendingMetadataRename
                pendingMetadataRename = null
                if (activityResult.resultCode == Activity.RESULT_OK && pending != null) {
                    homeViewModel.renameTrack(
                        track = pending.track,
                        newTitle = pending.newTitle,
                        newArtist = pending.newArtist,
                        preparedArtworkJpeg = pending.preparedArtworkJpeg,
                        cachedLocalArtworkUri = pending.cachedLocalArtworkUri,
                    ) { retryResult, _, _ ->
                        coroutineScope.launch {
                            val msg = when (retryResult) {
                                is AudioMetadataWriteResult.EmbeddedInMp3 ->
                                    context.getString(
                                        if (pending.isArtworkOnly) {
                                            R.string.msg_track_artwork_embedded_mp3
                                        } else {
                                            R.string.msg_track_renamed_embedded_mp3
                                        },
                                    )
                                is AudioMetadataWriteResult.UnsupportedFormat ->
                                    context.getString(R.string.msg_track_renamed_unsupported)
                                is AudioMetadataWriteResult.SavedAppOnly,
                                is AudioMetadataWriteResult.NeedsWritePermission ->
                                    context.getString(R.string.msg_track_renamed_app_only)
                                is AudioMetadataWriteResult.Error -> retryResult.message
                            }
                            snackbarHostState.currentSnackbarData?.dismiss()
                            snackbarHostState.showSnackbar(msg)
                        }
                    }
                } else if (pending != null) {
                    coroutineScope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar(
                            context.getString(R.string.msg_track_renamed_app_only),
                        )
                    }
                }
            }

            val quickTrackArtworkPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.PickVisualMedia(),
            ) { pickedUri ->
                val targetTrack = pendingArtworkPickerTrack
                pendingArtworkPickerTrack = null
                if (pickedUri != null && targetTrack != null) {
                    homeViewModel.renameTrack(
                        track = targetTrack,
                        newTitle = targetTrack.title,
                        newArtist = targetTrack.artist,
                        newArtworkUri = pickedUri,
                    ) { result, jpegBytes, localArtUri ->
                        when (result) {
                            is AudioMetadataWriteResult.NeedsWritePermission -> {
                                pendingMetadataRename = PendingMetadataRename(
                                    track = targetTrack,
                                    newTitle = targetTrack.title,
                                    newArtist = targetTrack.artist,
                                    preparedArtworkJpeg = jpegBytes,
                                    cachedLocalArtworkUri = localArtUri,
                                    isArtworkOnly = true,
                                )
                                metadataWritePermissionLauncher.launch(
                                    IntentSenderRequest.Builder(result.intentSender).build(),
                                )
                            }
                            else -> {
                                coroutineScope.launch {
                                    val msg = when (result) {
                                        is AudioMetadataWriteResult.EmbeddedInMp3 ->
                                            context.getString(R.string.msg_track_artwork_embedded_mp3)
                                        is AudioMetadataWriteResult.UnsupportedFormat ->
                                            context.getString(R.string.msg_track_renamed_unsupported)
                                        is AudioMetadataWriteResult.SavedAppOnly ->
                                            context.getString(R.string.msg_track_renamed_app_only)
                                        is AudioMetadataWriteResult.Error -> result.message
                                        is AudioMetadataWriteResult.NeedsWritePermission ->
                                            context.getString(R.string.msg_track_renamed_app_only)
                                    }
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(msg)
                                }
                            }
                        }
                    }
                }
            }

            val pendingDeviceDelete by homeViewModel.pendingDeviceDeleteRequest.collectAsStateWithLifecycle()
            val deviceDeletePermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartIntentSenderForResult(),
            ) { activityResult ->
                val request = activeDeviceDeleteRequest
                activeDeviceDeleteRequest = null
                if (request != null) {
                    val granted = activityResult.resultCode == Activity.RESULT_OK
                    homeViewModel.onDeviceDeleteResult(granted, request) { deletedCount ->
                        coroutineScope.launch {
                            val msg = when {
                                granted && deletedCount == 1 ->
                                    context.getString(R.string.msg_trash_deleted_device_one)
                                granted && deletedCount > 1 ->
                                    context.getString(R.string.msg_trash_deleted_device_plural, deletedCount)
                                !granted && request.isAutoExpired ->
                                    context.getString(R.string.msg_trash_expired_denied)
                                !granted ->
                                    context.getString(R.string.msg_trash_deleted_denied_manual)
                                else -> null
                            }
                            if (msg != null) {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                snackbarHostState.showSnackbar(msg)
                            }
                        }
                    }
                }
            }

            LaunchedEffect(pendingDeviceDelete) {
                if (pendingDeviceDelete != null && activeDeviceDeleteRequest == null) {
                    val request = homeViewModel.consumePendingDeviceDeleteRequest() ?: return@LaunchedEffect
                    activeDeviceDeleteRequest = request
                    runCatching {
                        deviceDeletePermissionLauncher.launch(
                            IntentSenderRequest.Builder(request.intentSender).build(),
                        )
                    }.onFailure {
                        activeDeviceDeleteRequest = null
                    }
                }
            }

            val underlyingDestination = when (uiState.currentDestination) {
                AxiomDestination.PLAYER,
                AxiomDestination.EQUALIZER,
                AxiomDestination.SETTINGS,
                AxiomDestination.STATS,
                AxiomDestination.DEVELOPER_MENU ->
                    if (uiState.playerReturnDestination == AxiomDestination.STATS) {
                        AxiomDestination.HOME
                    } else {
                        uiState.playerReturnDestination
                    }
                else -> uiState.currentDestination
            }

            val activeCustomGradient = if (uiState.customAccent != null) {
                uiState.savedCustomGradientColors.take(uiState.customGradientColorCount)
            } else {
                null
            }

            AxiomPlayerTheme(
                palette = uiState.activePalette,
                customAccent = uiState.customAccent,
                customGradientColors = activeCustomGradient,
            ) {
                if (!uiState.onboardingCompleted) {
                    OnboardingScreen(
                        hasAudioPermission = uiState.hasAudioPermission,
                        requiredAudioPermission = homeViewModel.requiredAudioPermission(),
                        initialUserName = uiState.userDisplayName,
                        onAudioPermissionChanged = homeViewModel::onPermissionUpdated,
                        onComplete = homeViewModel::completeOnboarding,
                    )
                } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .axiomMainGradientBackground(),
                ) {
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
                                        homeViewModel.selectNavSection(HomeNavSection.SEARCH)
                                    },
                                    onOpenSettings = {
                                        homeViewModel.navigateTo(AxiomDestination.SETTINGS)
                                    },
                                    onOpenProfileMenu = {
                                        isProfileMenuOpen = !isProfileMenuOpen
                                    },
                                    isProfileMenuOpen = isProfileMenuOpen,
                                    onOpenPlayer = {
                                        if (uiState.playback.currentTrack != null) {
                                            homeViewModel.navigateTo(AxiomDestination.PLAYER)
                                        }
                                    },
                                    onOpenDeveloperMenu = {
                                        homeViewModel.navigateTo(AxiomDestination.DEVELOPER_MENU)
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
                                    onBack = { homeViewModel.navigateTo(AxiomDestination.HOME) },
                                )
                            }

                            AxiomDestination.ARTIST_DETAIL -> {
                                val selectedArtist = uiState.selectedArtist
                                if (selectedArtist != null) {
                                    ArtistDetailScreen(
                                        artist = selectedArtist,
                                        artistMedia = uiState.selectedArtistMedia,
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
                                        onPickCustomBanner = { uri ->
                                            homeViewModel.setCustomArtistBanner(selectedArtist.name, uri) { saved ->
                                                coroutineScope.launch {
                                                    val msg = if (saved) {
                                                        context.getString(R.string.msg_artist_banner_saved, selectedArtist.name)
                                                    } else {
                                                        context.getString(R.string.msg_artist_banner_error)
                                                    }
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar(msg)
                                                }
                                            }
                                        },
                                        onRefreshOnlineMedia = {
                                            homeViewModel.refreshArtistMedia(selectedArtist.name) { found ->
                                                coroutineScope.launch {
                                                    val msg = if (found) {
                                                        context.getString(R.string.msg_artist_media_updated)
                                                    } else {
                                                        context.getString(R.string.msg_artist_media_not_found)
                                                    }
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar(msg)
                                                }
                                            }
                                        },
                                        onSearchBannerAs = { hint ->
                                            homeViewModel.searchArtistBannerWithHint(selectedArtist.name, hint) { found ->
                                                coroutineScope.launch {
                                                    val msg = if (found) {
                                                        context.getString(R.string.msg_artist_banner_search_as_updated)
                                                    } else {
                                                        context.getString(R.string.msg_artist_media_not_found)
                                                    }
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar(msg)
                                                }
                                            }
                                        },
                                        onRestoreAutoBanner = {
                                            homeViewModel.restoreAutoArtistBanner(selectedArtist.name) { restored ->
                                                coroutineScope.launch {
                                                    val msg = if (restored) {
                                                        context.getString(R.string.msg_artist_banner_restored)
                                                    } else {
                                                        context.getString(R.string.msg_artist_media_not_found)
                                                    }
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar(msg)
                                                }
                                            }
                                        },
                                        onDeleteBanner = {
                                            homeViewModel.deleteArtistBanner(selectedArtist.name) { deleted ->
                                                if (deleted) {
                                                    coroutineScope.launch {
                                                        snackbarHostState.currentSnackbarData?.dismiss()
                                                        snackbarHostState.showSnackbar(
                                                            context.getString(R.string.msg_artist_banner_deleted),
                                                        )
                                                    }
                                                }
                                            }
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
                    val showBottomNavBar = uiState.currentDestination == AxiomDestination.HOME ||
                        uiState.currentDestination == AxiomDestination.ARTIST_DETAIL
                    val showMiniPlayerBar = uiState.currentDestination != AxiomDestination.SETTINGS &&
                        uiState.currentDestination != AxiomDestination.EQUALIZER &&
                        uiState.currentDestination != AxiomDestination.STATS

                    AnimatedVisibility(
                        visible = showBottomNavBar,
                        enter = slideInVertically { it } + fadeIn(tween(180)),
                        exit = slideOutVertically { it } + fadeOut(tween(150)),
                        modifier = Modifier.align(Alignment.BottomCenter),
                    ) {
                        AxiomBottomNavBar(
                            selectedSection = uiState.selectedNavSection,
                            onSelectSection = homeViewModel::selectNavSection,
                        )
                    }

                    val liveTransitionState by homeViewModel.liveTransitionState.collectAsStateWithLifecycle()

                    Box(modifier = Modifier.fillMaxSize()) {
                        InteractivePlayerHost(
                            isPlayerExpanded = isPlayerOrEq,
                            showMiniPlayer = showMiniPlayerBar,
                            showBottomNavBar = showBottomNavBar,
                            playbackState = uiState.playback,
                            positionMsFlow = homeViewModel.playbackPositionMs,
                            isFavorite = isFavorite,
                            equalizerEnabled = uiState.equalizer.enabled,
                            currentTrackLyrics = uiState.currentTrackLyrics,
                            lyricsSyncStyle = uiState.lyricsSyncStyle,
                            liveTransitionState = liveTransitionState,
                            knownLyricsUris = uiState.knownLyricsUris,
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
                        onSelectRepeatMode = homeViewModel::setRepeatMode,
                        onShuffleQueue = {
                            val msgRes = when (homeViewModel.shuffleQueue()) {
                                QueueShuffleResult.SHUFFLED -> R.string.msg_queue_shuffled
                                QueueShuffleResult.RESTORED -> R.string.msg_queue_shuffle_restored
                                QueueShuffleResult.UNCHANGED -> null
                            }
                            if (msgRes != null) {
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        context.getString(msgRes),
                                    )
                                }
                            }
                        },
                        onPlayQueueIndex = homeViewModel::playQueueIndex,
                        onMoveQueueItem = homeViewModel::moveQueueItem,
                        onEditTransition = homeViewModel::openEditTransition,
                        onClearQueue = {
                            if (homeViewModel.clearQueue()) {
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.msg_queue_cleared),
                                    )
                                }
                            }
                        },
                        onOpenEqualizer = {
                            homeViewModel.navigateTo(AxiomDestination.EQUALIZER)
                        },
                        onOpenMoreMenu = {
                            if (currentTrack != null) {
                                showPlayerMoreMenu = true
                            }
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
                        onSaveStructuredLyrics = { rawLyrics, plainLyrics, syncedLines ->
                            if (rawLyrics.isBlank()) {
                                homeViewModel.deleteCurrentTrackLyrics()
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.msg_lyrics_deleted),
                                    )
                                }
                            } else {
                                homeViewModel.saveStructuredLyrics(
                                    rawLyrics = rawLyrics,
                                    plainLyrics = plainLyrics,
                                    syncedLines = syncedLines,
                                ) { result ->
                                    when (result) {
                                        AudioLyricsWriteResult.EmbeddedInMp3 -> {
                                            coroutineScope.launch {
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar(
                                                    context.getString(R.string.msg_lyrics_embedded_mp3),
                                                )
                                            }
                                        }
                                        AudioLyricsWriteResult.SavedAppOnly -> {
                                            coroutineScope.launch {
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar(
                                                    context.getString(R.string.msg_lyrics_saved_app),
                                                )
                                            }
                                        }
                                        is AudioLyricsWriteResult.NeedsWritePermission -> {
                                            pendingLyricsSave = PendingLyricsSave(
                                                rawLyrics = rawLyrics,
                                                plainLyrics = plainLyrics,
                                                syncedLines = syncedLines,
                                            )
                                            mp3WritePermissionLauncher.launch(
                                                IntentSenderRequest.Builder(result.intentSender).build(),
                                            )
                                        }
                                        is AudioLyricsWriteResult.Error -> {
                                            coroutineScope.launch {
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar(result.message)
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        onShowLyricsMessage = { msg ->
                            coroutineScope.launch {
                                snackbarHostState.currentSnackbarData?.dismiss()
                                snackbarHostState.showSnackbar(msg)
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
                    }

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
                            customGradientColorCount = uiState.customGradientColorCount,
                            savedCustomGradientColors = uiState.savedCustomGradientColors,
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
                            onCustomGradientColorChange = homeViewModel::updateCustomGradientColor,
                            onCustomGradientCountChange = homeViewModel::setCustomGradientColorCount,
                            onCrossfadeChange = homeViewModel::updateCrossfadeSeconds,
                            onGaplessChange = homeViewModel::setGaplessEnabled,
                            onVolumeNormalizationChange = homeViewModel::setVolumeNormalization,
                            onSkipSilenceChange = homeViewModel::setSkipSilenceEnabled,
                            onFadeOnPauseChange = homeViewModel::setFadeOnPauseEnabled,
                            onFadeOnPauseDurationChange = homeViewModel::updateFadeOnPauseDurationMs,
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
                            onShareBackupWithOtherApp = homeViewModel::createShareableBackupArchive,
                            onExportBackupToUri = homeViewModel::exportBackupArchiveToUri,
                            onRestoreBackupFromUri = homeViewModel::restoreBackupFromUri,
                            onBack = { homeViewModel.navigateTo(AxiomDestination.HOME) },
                        )
                    }

                    AnimatedVisibility(
                        visible = uiState.currentDestination == AxiomDestination.STATS,
                        enter = slideInHorizontally { it / 3 } + fadeIn(tween(220)),
                        exit = slideOutHorizontally { it / 3 } + fadeOut(tween(180)),
                    ) {
                        StatsScreen(
                            userDisplayName = uiState.userDisplayName,
                            userAvatarPath = uiState.userAvatarPath,
                            stats = uiState.libraryStats,
                            artists = uiState.artists,
                            mostPlayedTracks = uiState.mostPlayedTracks,
                            trackStatsByUri = uiState.trackStatsByUri,
                            onPlayTrack = { track, queue ->
                                homeViewModel.playTrack(track, queue)
                            },
                            onBack = { homeViewModel.navigateTo(AxiomDestination.HOME) },
                        )
                    }

                    AnimatedVisibility(
                        visible = uiState.currentDestination == AxiomDestination.DEVELOPER_MENU,
                        enter = fadeIn(tween(200)),
                        exit = fadeOut(tween(180)),
                    ) {
                        DeveloperMenuScreen(
                            demoModeEnabled = uiState.demoModeEnabled,
                            customHeaderName = uiState.customAppHeaderName,
                            totalTracksCount = uiState.allTracks.size,
                            totalArtistsCount = uiState.artists.size,
                            totalPlaylistsCount = uiState.playlists.size,
                            totalAlbumsCount = uiState.albums.size,
                            onToggleDemoMode = homeViewModel::setDemoModeEnabled,
                            onSaveHeaderName = homeViewModel::setCustomAppHeaderName,
                            onRescanLibrary = homeViewModel::refreshLibrary,
                            onClearArtistCache = homeViewModel::clearArtistMediaCache,
                            onBack = { homeViewModel.navigateTo(AxiomDestination.HOME) },
                        )
                    }

                    if (showPlayerMoreMenu && currentTrack != null) {
                        val lyricsBadge = when {
                            uiState.currentTrackLyrics.isSynced -> stringResource(R.string.lyrics_status_synced)
                            uiState.currentTrackLyrics.lines.isNotEmpty() -> stringResource(R.string.lyrics_status_plain)
                            else -> null
                        }
                        PlayerMoreMenuSheet(
                            track = currentTrack,
                            playbackSpeed = uiState.playback.playbackSpeed,
                            pitchSemitones = uiState.playback.pitchSemitones,
                            sleepTimer = uiState.sleepTimer,
                            lyricsStatusBadge = lyricsBadge,
                            onEditTrack = {
                                renameDialogTrack = currentTrack
                            },
                            onAddToPlaylist = {
                                playlistDialogTrack = currentTrack
                            },
                            onShare = {
                                coroutineScope.launch {
                                    val result = TrackSystemActions.shareAudioTrack(context, currentTrack)
                                    if (result.isFailure) {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.msg_share_error),
                                        )
                                    }
                                }
                            },
                            onOpenLyricsSettings = {
                                showLyricsSettingsSheet = true
                            },
                            onOpenSpeedControls = {
                                audioSheetState = AudioSheetState(
                                    track = currentTrack,
                                    showTrackActions = false,
                                )
                            },
                            onEditTransition = run {
                                val nextQueueTrack = uiState.playback.queue.let { queue ->
                                    val idx = uiState.playback.currentQueueIndex
                                    when {
                                        idx in queue.indices && idx + 1 < queue.size -> queue[idx + 1]
                                        queue.size > 1 -> queue.first()
                                        else -> null
                                    }
                                }
                                if (nextQueueTrack != null && nextQueueTrack.contentUri != currentTrack.contentUri) {
                                    { homeViewModel.openEditTransition(currentTrack, nextQueueTrack) }
                                } else {
                                    null
                                }
                            },
                            onSetAsRingtone = {
                                if (TrackSystemActions.canWriteSystemSettings(context)) {
                                    coroutineScope.launch {
                                        val res = TrackSystemActions.setTrackAsRingtone(context, currentTrack)
                                        val msg = if (res.isSuccess) {
                                            context.getString(R.string.msg_ringtone_success, currentTrack.title)
                                        } else {
                                            context.getString(R.string.msg_ringtone_error)
                                        }
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar(msg)
                                    }
                                } else {
                                    pendingRingtoneTrack = currentTrack
                                    showRingtonePermissionDialog = true
                                }
                            },
                            onOpenSleepTimer = {
                                showPlayerSleepTimerSheet = true
                            },
                            onHideTrack = {
                                homeViewModel.hideTrack(currentTrack)
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.msg_track_hidden),
                                    )
                                }
                            },
                            onDeleteTrack = {
                                homeViewModel.moveTrackToTrash(currentTrack)
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.msg_track_trashed),
                                    )
                                }
                            },
                            onDismiss = { showPlayerMoreMenu = false },
                        )
                    }

                    val activeTransitionSession by homeViewModel.editTransitionSession.collectAsStateWithLifecycle()
                    activeTransitionSession?.let { transitionSession ->
                        EditTransitionModal(
                            session = transitionSession,
                            onPauseMainPlayback = homeViewModel::pauseMainPlaybackForPreview,
                            onSave = { updatedConfig ->
                                homeViewModel.saveTransitionConfig(updatedConfig) {
                                    coroutineScope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.transition_saved_msg),
                                        )
                                    }
                                }
                            },
                            onDismiss = homeViewModel::closeEditTransition,
                        )
                    }

                    if (showLyricsSettingsSheet && currentTrack != null) {
                        val hasLyrics = uiState.currentTrackLyrics.lines.isNotEmpty() || uiState.currentTrackLyrics.isUserSaved
                        val lyricsStatusLabel = when {
                            uiState.currentTrackLyrics.isSynced -> stringResource(R.string.lyrics_status_synced)
                            uiState.currentTrackLyrics.lines.isNotEmpty() -> stringResource(R.string.lyrics_status_plain)
                            else -> stringResource(R.string.lyrics_status_none)
                        }
                        LyricsSettingsBottomSheet(
                            track = currentTrack,
                            hasLyrics = hasLyrics,
                            lyricsStatusLabel = lyricsStatusLabel,
                            lyricsSyncStyle = uiState.lyricsSyncStyle,
                            onSelectLyricsSyncStyle = homeViewModel::setLyricsSyncStyle,
                            onOpenEditor = { showLyricsEditorDialog = true },
                            onImportLrcFile = {
                                importLrcLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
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
                            onDismiss = { showLyricsSettingsSheet = false },
                        )
                    }

                    if (showLyricsEditorDialog && currentTrack != null) {
                        val livePlaybackForEditor by homeViewModel.livePlaybackState.collectAsStateWithLifecycle()
                        LyricsEditorDialog(
                            playbackState = livePlaybackForEditor,
                            lyricsData = uiState.currentTrackLyrics,
                            onTogglePlayPause = homeViewModel::togglePlayPause,
                            onSeekTo = homeViewModel::seekTo,
                            onNotify = { msg ->
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(msg)
                                }
                            },
                            onDismiss = { showLyricsEditorDialog = false },
                            onSave = { rawLyrics, plainLyrics, syncedLines ->
                                showLyricsEditorDialog = false
                                if (rawLyrics.isBlank()) {
                                    homeViewModel.deleteCurrentTrackLyrics()
                                    coroutineScope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.msg_lyrics_deleted),
                                        )
                                    }
                                } else {
                                    homeViewModel.saveStructuredLyrics(
                                        rawLyrics = rawLyrics,
                                        plainLyrics = plainLyrics,
                                        syncedLines = syncedLines,
                                    ) { result ->
                                        when (result) {
                                            AudioLyricsWriteResult.EmbeddedInMp3 -> {
                                                coroutineScope.launch {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar(
                                                        context.getString(R.string.msg_lyrics_embedded_mp3),
                                                    )
                                                }
                                            }
                                            AudioLyricsWriteResult.SavedAppOnly -> {
                                                coroutineScope.launch {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar(
                                                        context.getString(R.string.msg_lyrics_saved_app),
                                                    )
                                                }
                                            }
                                            is AudioLyricsWriteResult.NeedsWritePermission -> {
                                                pendingLyricsSave = PendingLyricsSave(
                                                    rawLyrics = rawLyrics,
                                                    plainLyrics = plainLyrics,
                                                    syncedLines = syncedLines,
                                                )
                                                mp3WritePermissionLauncher.launch(
                                                    IntentSenderRequest.Builder(result.intentSender).build(),
                                                )
                                            }
                                            is AudioLyricsWriteResult.Error -> {
                                                coroutineScope.launch {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar(result.message)
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                        )
                    }

                    if (showPlayerSleepTimerSheet) {
                        PlayerSleepTimerSheet(
                            sleepTimer = uiState.sleepTimer,
                            onStartTimer = homeViewModel::startSleepTimer,
                            onCancelTimer = homeViewModel::cancelSleepTimer,
                            onDismiss = { showPlayerSleepTimerSheet = false },
                        )
                    }

                    if (showRingtonePermissionDialog) {
                        RingtonePermissionDialog(
                            onOpenSettings = {
                                showRingtonePermissionDialog = false
                                writeSettingsLauncher.launch(
                                    TrackSystemActions.buildWriteSettingsIntent(context),
                                )
                            },
                            onDismiss = {
                                showRingtonePermissionDialog = false
                                pendingRingtoneTrack = null
                            },
                        )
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
                            onChangeArtworkRequest = { target ->
                                pendingArtworkPickerTrack = target
                                quickTrackArtworkPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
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
                            onConfirm = { newTitle, newArtist, newArtworkUri ->
                                renameDialogTrack = null
                                homeViewModel.renameTrack(
                                    track = track,
                                    newTitle = newTitle,
                                    newArtist = newArtist,
                                    newArtworkUri = newArtworkUri,
                                ) { result, jpegBytes, localArtUri ->
                                    when (result) {
                                        is AudioMetadataWriteResult.NeedsWritePermission -> {
                                            pendingMetadataRename = PendingMetadataRename(
                                                track = track,
                                                newTitle = newTitle,
                                                newArtist = newArtist,
                                                preparedArtworkJpeg = jpegBytes,
                                                cachedLocalArtworkUri = localArtUri,
                                                isArtworkOnly = false,
                                            )
                                            metadataWritePermissionLauncher.launch(
                                                IntentSenderRequest.Builder(result.intentSender).build(),
                                            )
                                        }
                                        else -> {
                                            coroutineScope.launch {
                                                val msg = when (result) {
                                                    is AudioMetadataWriteResult.EmbeddedInMp3 ->
                                                        context.getString(R.string.msg_track_renamed_embedded_mp3)
                                                    is AudioMetadataWriteResult.UnsupportedFormat ->
                                                        context.getString(R.string.msg_track_renamed_unsupported)
                                                    is AudioMetadataWriteResult.SavedAppOnly ->
                                                        context.getString(R.string.msg_track_renamed_app_only)
                                                    is AudioMetadataWriteResult.Error -> result.message
                                                    is AudioMetadataWriteResult.NeedsWritePermission ->
                                                        context.getString(R.string.msg_track_renamed_app_only)
                                                }
                                                snackbarHostState.currentSnackbarData?.dismiss()
                                                snackbarHostState.showSnackbar(msg)
                                            }
                                        }
                                    }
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

                    ProfileMenuOverlay(
                        visible = isProfileMenuOpen && uiState.currentDestination == AxiomDestination.HOME,
                        userDisplayName = uiState.userDisplayName,
                        userAvatarPath = uiState.userAvatarPath,
                        onDismiss = { isProfileMenuOpen = false },
                        onOpenSettings = {
                            isProfileMenuOpen = false
                            homeViewModel.navigateTo(AxiomDestination.SETTINGS)
                        },
                        onOpenStats = {
                            isProfileMenuOpen = false
                            homeViewModel.navigateTo(AxiomDestination.STATS)
                        },
                        onOpenEditProfile = {
                            isProfileMenuOpen = false
                            showEditProfileDialog = true
                        },
                        onPickAvatar = { uri ->
                            homeViewModel.updateUserAvatar(uri) { saved ->
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        context.getString(
                                            if (saved) R.string.profile_photo_updated else R.string.profile_photo_error,
                                        ),
                                    )
                                }
                            }
                        },
                    )

                    if (showEditProfileDialog) {
                        EditProfileDialog(
                            initialName = uiState.userDisplayName,
                            userAvatarPath = uiState.userAvatarPath,
                            onDismiss = { showEditProfileDialog = false },
                            onSaveName = { updatedName ->
                                homeViewModel.updateUserDisplayName(updatedName)
                                coroutineScope.launch {
                                    snackbarHostState.currentSnackbarData?.dismiss()
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.profile_saved_msg),
                                    )
                                }
                            },
                            onPickAvatar = { uri ->
                                homeViewModel.updateUserAvatar(uri) { saved ->
                                    coroutineScope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        snackbarHostState.showSnackbar(
                                            context.getString(
                                                if (saved) R.string.profile_photo_updated else R.string.profile_photo_error,
                                            ),
                                        )
                                    }
                                }
                            },
                            onRemoveAvatar = {
                                homeViewModel.clearUserAvatar()
                            },
                        )
                    }

                    val miniPlayerVisible = currentTrack != null && showMiniPlayerBar && !isPlayerOrEq
                    val snackbarBottomPadding = when {
                        miniPlayerVisible && showBottomNavBar -> 184.dp
                        miniPlayerVisible -> 108.dp
                        showBottomNavBar -> 96.dp
                        else -> 16.dp
                    }
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = snackbarBottomPadding),
                    )
                }
                }
            }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpenPlayerIntent(intent)
    }

    private fun handleOpenPlayerIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_PLAYER, false) == true) {
            intent.removeExtra(EXTRA_OPEN_PLAYER)
            if (com.example.playback.PlaybackRuntime.playbackState.value.currentTrack != null) {
                homeViewModel.navigateTo(AxiomDestination.PLAYER)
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

    companion object {
        const val EXTRA_OPEN_PLAYER = "com.example.EXTRA_OPEN_PLAYER"
    }
}

private data class AudioSheetState(
    val track: AudioTrack?,
    val showTrackActions: Boolean,
)

private data class PendingLyricsSave(
    val rawLyrics: String,
    val plainLyrics: String,
    val syncedLines: List<Pair<Long, String>>,
)

private data class PendingMetadataRename(
    val track: AudioTrack,
    val newTitle: String,
    val newArtist: String?,
    val preparedArtworkJpeg: ByteArray? = null,
    val cachedLocalArtworkUri: String? = null,
    val isArtworkOnly: Boolean = false,
)
