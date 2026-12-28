package com.example.ui.home

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.model.AudioTrack
import com.example.platform.NotificationHelper
import com.example.playback.PlaybackRuntime
import com.example.ui.theme.LocalAxiomGradientSpec
import com.example.ui.theme.isVeryDark
import java.util.Calendar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProfileMenu: () -> Unit = {},
    isProfileMenuOpen: Boolean = false,
    onOpenPlayer: () -> Unit,
    onOpenDeveloperMenu: () -> Unit = {},
    onTrackLongClick: (AudioTrack) -> Unit = {},
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val allTrackAnalyses by viewModel.allTrackAnalyses.collectAsStateWithLifecycle()
    val allTransitionConfigs by viewModel.allTransitionConfigs.collectAsStateWithLifecycle()
    val isDjSorting by viewModel.isDjSorting.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    var isSortMenuOpen by remember { mutableStateOf(false) }
    var devTapCount by remember { mutableIntStateOf(0) }
    var lastDevTapMs by remember { mutableLongStateOf(0L) }
    var showDevCodeDialog by remember { mutableStateOf(false) }

    val permissionDeniedMessage = stringResource(R.string.msg_permission_denied)

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            PlaybackRuntime.onNotificationPermissionGranted(context)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.onPermissionUpdated(granted)
        if (!granted) {
            coroutineScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(permissionDeniedMessage)
            }
        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            NotificationHelper.shouldAutoPromptNotificationPermission(context)
        ) {
            NotificationHelper.markNotificationPermissionPrompted(context)
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val importAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importAudioUris(uris) { importedCount ->
                coroutineScope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.msg_imported_count, importedCount),
                    )
                }
            }
        }
    }

    LaunchedEffect(uiState.onboardingCompleted) {
        if (!uiState.onboardingCompleted) return@LaunchedEffect
        if (viewModel.consumeInitialAutoScanNeeded()) {
            if (uiState.hasAudioPermission) {
                viewModel.refreshLibrary()
            }
        }
    }

    var currentHour by remember {
        mutableIntStateOf(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        }
    }
    val greetingText = stringResource(
        when (currentHour) {
            in 5..11 -> R.string.greeting_morning
            in 12..18 -> R.string.greeting_afternoon
            else -> R.string.greeting_evening
        },
    )

    val gradientSpec = LocalAxiomGradientSpec.current
    val gradientColors = gradientSpec.rawColors
    val allBlack = gradientColors.all { it.isVeryDark() }
    val isSingleSolidBlack = gradientColors.size == 1 && gradientColors[0].isVeryDark()
    val effectiveTopLeftColor = if (isSingleSolidBlack) {
        Color.Black
    } else {
        lerp(gradientSpec.topColor, Color.Black, 0.14f)
    }
    val useDarkMenuLogo = remember(effectiveTopLeftColor) {
        ColorUtils.calculateLuminance(effectiveTopLeftColor.toArgb()) > 0.179
    }
    val activeLibraryTab = if (uiState.selectedTab == LibraryTab.SONGS) {
        LibraryTab.ARTISTS
    } else {
        uiState.selectedTab
    }

    BackHandler(enabled = uiState.selectedNavSection != HomeNavSection.SONGS) {
        isSortMenuOpen = false
        viewModel.selectNavSection(HomeNavSection.SONGS)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            if (!(uiState.selectedNavSection == HomeNavSection.SEARCH && uiState.isSearchInputActive)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 760.dp)
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (uiState.selectedNavSection == HomeNavSection.SEARCH) {
                                Text(
                                    text = stringResource(R.string.search_header_title),
                                    style = MaterialTheme.typography.headlineMedium.copy(
                                        fontSize = 28.sp,
                                        lineHeight = 32.sp,
                                    ),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color.White,
                                    modifier = Modifier
                                        .padding(start = 2.dp)
                                        .testTag("search_header_title"),
                                )
                            } else {
                                val customHeaderTitle = uiState.customAppHeaderName.trim()
                                val userDisplayName = uiState.userDisplayName.trim()
                                val headerTextColor = if (useDarkMenuLogo) {
                                    Color(0xFF101014)
                                } else {
                                    MaterialTheme.colorScheme.onBackground
                                }
                                val titleFontSize = (MaterialTheme.typography.titleLarge.fontSize.value - 2f)
                                    .coerceAtLeast(15f)
                                    .sp

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .padding(end = 8.dp)
                                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                        ) {
                                            val now = System.currentTimeMillis()
                                            val nextCount = if (now - lastDevTapMs > 2_500L) 1 else devTapCount + 1
                                            lastDevTapMs = now
                                            if (nextCount >= 10) {
                                                devTapCount = 0
                                                showDevCodeDialog = true
                                            } else {
                                                devTapCount = nextCount
                                            }
                                        }
                                        .padding(horizontal = 4.dp)
                                        .testTag("home_app_title"),
                                ) {
                                    Crossfade(
                                        targetState = useDarkMenuLogo,
                                        label = "home_menu_logo_contrast",
                                    ) { useDark ->
                                        Image(
                                            painter = painterResource(
                                                if (useDark) {
                                                    R.drawable.ic_sounddeck_menu_black
                                                } else {
                                                    R.drawable.ic_sounddeck_menu_white
                                                },
                                            ),
                                            contentDescription = stringResource(R.string.cd_app_logo),
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.size(34.dp),
                                        )
                                    }

                                    if (customHeaderTitle.isNotEmpty()) {
                                        Text(
                                            text = customHeaderTitle,
                                            style = MaterialTheme.typography.titleLarge.copy(
                                                fontSize = titleFontSize,
                                                lineHeight = 22.sp,
                                            ),
                                            fontWeight = FontWeight.ExtraBold,
                                            fontStyle = FontStyle.Italic,
                                            color = headerTextColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    } else if (userDisplayName.isNotEmpty()) {
                                        Column(
                                            verticalArrangement = Arrangement.Center,
                                            modifier = Modifier.testTag("home_greeting_text"),
                                        ) {
                                            Text(
                                                text = greetingText,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontSize = 12.sp,
                                                    lineHeight = 14.sp,
                                                ),
                                                fontWeight = FontWeight.Medium,
                                                color = headerTextColor.copy(alpha = 0.72f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = userDisplayName,
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontSize = 16.sp,
                                                    lineHeight = 19.sp,
                                                ),
                                                fontWeight = FontWeight.Bold,
                                                color = headerTextColor,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = greetingText,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontSize = 16.sp,
                                                lineHeight = 19.sp,
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = headerTextColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.testTag("home_greeting_text"),
                                        )
                                    }
                                }
                            }

                        ProfileHeaderButton(
                            userDisplayName = uiState.userDisplayName,
                            userAvatarPath = uiState.userAvatarPath,
                            isMenuOpen = isProfileMenuOpen,
                            onClick = {
                                isSortMenuOpen = false
                                onOpenProfileMenu()
                            },
                        )
                    }

                    AnimatedVisibility(
                        visible = uiState.selectedNavSection == HomeNavSection.LIBRARY,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        TopLibraryTabRow(
                            selectedTab = activeLibraryTab,
                            allBlack = allBlack,
                            gradientColors = gradientColors,
                            onTabSelected = { tab ->
                                isSortMenuOpen = false
                                viewModel.selectTab(tab)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            }
        },
    ) { innerPadding ->
        val hasMiniPlayer = uiState.playback.currentTrack != null
        val tvOverscanHorizontal = if (uiState.platformInfo.isTv) 24.dp else 0.dp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .padding(horizontal = tvOverscanHorizontal),
            contentAlignment = Alignment.TopCenter,
        ) {
            AnimatedContent(
                targetState = uiState.selectedNavSection,
                transitionSpec = {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val enter = slideInHorizontally(
                        animationSpec = tween(240, easing = FastOutSlowInEasing),
                    ) { fullWidth ->
                        if (forward) fullWidth / 14 else -fullWidth / 14
                    } + fadeIn(
                        animationSpec = tween(210, easing = FastOutSlowInEasing),
                    ) + scaleIn(
                        initialScale = 0.985f,
                        animationSpec = tween(240, easing = FastOutSlowInEasing),
                    )
                    val exit = slideOutHorizontally(
                        animationSpec = tween(180, easing = FastOutSlowInEasing),
                    ) { fullWidth ->
                        if (forward) -fullWidth / 16 else fullWidth / 16
                    } + fadeOut(
                        animationSpec = tween(140),
                    )
                    (enter togetherWith exit) using SizeTransform(clip = false)
                },
                label = "home_nav_section_content",
            ) { navSection ->
                when (navSection) {
                    HomeNavSection.SONGS -> {
                        SongListScreen(
                            tracks = uiState.sortedTracks,
                            allTracksCount = uiState.allTracks.size,
                            isLibraryLoading = uiState.isInitialLibraryLoading,
                            currentSortOrder = uiState.sortOrder,
                            isSortMenuOpen = isSortMenuOpen,
                            currentPlayingUri = uiState.playback.currentTrack?.contentUri,
                            isPlaying = uiState.playback.isPlaying,
                            hasMiniPlayer = hasMiniPlayer,
                            onToggleSortMenu = { isSortMenuOpen = !isSortMenuOpen },
                            onSelectSortOrder = viewModel::setSortOrder,
                            onDismissSortMenu = { isSortMenuOpen = false },
                            onTrackClick = { track ->
                                viewModel.playTrack(track, uiState.sortedTracks)
                            },
                            onTrackLongClick = onTrackLongClick,
                            onScanDeviceClick = {
                                if (uiState.hasAudioPermission) {
                                    viewModel.refreshLibrary()
                                } else {
                                    permissionLauncher.launch(viewModel.requiredAudioPermission())
                                }
                            },
                            onImportAudioClick = {
                                importAudioLauncher.launch(arrayOf("audio/*"))
                            },
                        )
                    }

                    HomeNavSection.LIBRARY -> {
                        AnimatedContent(
                            targetState = activeLibraryTab,
                            transitionSpec = {
                                val forward = targetState.ordinal >= initialState.ordinal
                                val enter = slideInHorizontally(
                                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                                ) { fullWidth ->
                                    if (forward) fullWidth / 16 else -fullWidth / 16
                                } + fadeIn(tween(190, easing = FastOutSlowInEasing))
                                val exit = slideOutHorizontally(
                                    animationSpec = tween(160, easing = FastOutSlowInEasing),
                                ) { fullWidth ->
                                    if (forward) -fullWidth / 18 else fullWidth / 18
                                } + fadeOut(tween(130))
                                (enter togetherWith exit) using SizeTransform(clip = false)
                            },
                            label = "library_tab_content",
                        ) { tab ->
                            when (tab) {
                                LibraryTab.ARTISTS, LibraryTab.SONGS -> {
                                    ArtistsTabView(
                                        artists = uiState.artists,
                                        hasMiniPlayer = hasMiniPlayer,
                                        onArtistClick = { group ->
                                            viewModel.openArtistDetail(group.name)
                                        },
                                    )
                                }

                                LibraryTab.PLAYLISTS -> {
                                    PlaylistsTabView(
                                        playlists = uiState.playlists,
                                        selectedPlaylist = uiState.selectedPlaylist,
                                        selectedPlaylistTracks = uiState.selectedPlaylistTracks,
                                        favoriteTracks = uiState.favoriteTracks,
                                        recentTracks = uiState.recentTracks,
                                        mostPlayedTracks = uiState.mostPlayedTracks,
                                        trackStatsByUri = uiState.trackStatsByUri,
                                        allTracks = uiState.allTracks,
                                        trackAnalysesByUri = allTrackAnalyses,
                                        transitionConfigsByPair = allTransitionConfigs,
                                        isDjSorting = isDjSorting,
                                        currentPlayingUri = uiState.playback.currentTrack?.contentUri,
                                        isPlaying = uiState.playback.isPlaying,
                                        hasMiniPlayer = hasMiniPlayer,
                                        onSelectPlaylist = viewModel::selectPlaylist,
                                        onCreatePlaylist = { name, isMixed ->
                                            viewModel.createPlaylist(name, isMixed = isMixed, autoOpen = true)
                                        },
                                        onAddTracksToPlaylist = { playlistId, tracks ->
                                            viewModel.addTracksToPlaylist(playlistId, tracks) { count ->
                                                coroutineScope.launch {
                                                    val msg = if (count == 1) {
                                                        context.getString(R.string.playlist_songs_added_one)
                                                    } else {
                                                        context.getString(R.string.playlist_songs_added_plural, count)
                                                    }
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar(msg)
                                                }
                                            }
                                        },
                                        onDeletePlaylist = viewModel::deletePlaylist,
                                        onTogglePlaylistMixed = viewModel::togglePlaylistMixed,
                                        onSortPlaylistAsDj = { playlistId, tracks ->
                                            viewModel.sortPlaylistAsDj(playlistId, tracks) {
                                                coroutineScope.launch {
                                                    snackbarHostState.currentSnackbarData?.dismiss()
                                                    snackbarHostState.showSnackbar(
                                                        context.getString(R.string.playlist_sort_dj_done),
                                                    )
                                                }
                                            }
                                        },
                                        onEditTransition = viewModel::openEditTransition,
                                        onPlayPlaylistTrack = { playlist, track, queue ->
                                            viewModel.playPlaylistTrack(playlist, track, queue)
                                        },
                                        onPlayTrack = viewModel::playTrack,
                                        onPlayShuffled = viewModel::playTracksShuffled,
                                        onTrackLongClick = onTrackLongClick,
                                    )
                                }

                                LibraryTab.ALBUMS -> {
                                    AlbumsTabView(
                                        albums = uiState.albums,
                                        currentPlayingUri = uiState.playback.currentTrack?.contentUri,
                                        isPlaying = uiState.playback.isPlaying,
                                        hasMiniPlayer = hasMiniPlayer,
                                        onPlayTrack = viewModel::playTrack,
                                        onPlayShuffled = viewModel::playTracksShuffled,
                                        onTrackLongClick = onTrackLongClick,
                                    )
                                }
                            }
                        }
                    }

                    HomeNavSection.SEARCH -> {
                        SearchTabContent(
                            searchQuery = uiState.searchQuery,
                            isSearchInputActive = uiState.isSearchInputActive,
                            searchHistory = uiState.searchHistory,
                            albums = uiState.albums,
                            recommendedTracks = uiState.recommendedTracks,
                            matchingTracks = uiState.filteredTracks,
                            playbackState = uiState.playback,
                            onSetSearchInputActive = viewModel::setSearchInputActive,
                            onSearchQueryChange = viewModel::updateSearchQuery,
                            onRecordSearchHistory = viewModel::recordSearchHistory,
                            onRemoveSearchHistoryItem = viewModel::removeSearchHistoryItem,
                            onOpenSettings = onOpenSettings,
                            onPlayTrack = viewModel::playTrack,
                            onPlayShuffled = viewModel::playTracksShuffled,
                            onTrackLongClick = onTrackLongClick,
                        )
                    }

                    HomeNavSection.STATS -> {
                        StatsTabContent(
                            stats = uiState.libraryStats,
                            mostPlayedTracks = uiState.mostPlayedTracks,
                            recentTracks = uiState.recentTracks,
                            trackStatsByUri = uiState.trackStatsByUri,
                            currentPlayingUri = uiState.playback.currentTrack?.contentUri,
                            isPlaying = uiState.playback.isPlaying,
                            hasMiniPlayer = hasMiniPlayer,
                            onPlayTrack = { track, queue ->
                                viewModel.playTrack(track, queue)
                            },
                            onTrackLongClick = onTrackLongClick,
                        )
                    }
                }
            }
        }
    }

    if (showDevCodeDialog) {
        DeveloperAccessDialog(
            onDismiss = { showDevCodeDialog = false },
            onUnlocked = {
                showDevCodeDialog = false
                onOpenDeveloperMenu()
            },
        )
    }
}

private fun darkenTabTone(color: Color): Color {
    if (color.isVeryDark()) return Color(0xFF1A1A22)
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(color.toArgb(), hsl)
    if (hsl[1] > 0.05f) {
        hsl[1] = (hsl[1] + 0.06f).coerceIn(0f, 0.92f)
    }
    hsl[2] = (hsl[2] * 0.52f).coerceIn(0.14f, 0.27f)
    return Color(ColorUtils.HSLToColor(hsl))
}

@Composable
private fun TopLibraryTabRow(
    selectedTab: LibraryTab,
    allBlack: Boolean,
    gradientColors: List<Color>,
    onTabSelected: (LibraryTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val baseColor = remember(gradientColors) {
        gradientColors.firstOrNull { !it.isVeryDark() } ?: gradientColors.first()
    }
    val darkSelectedColor = remember(baseColor, allBlack) {
        if (allBlack) Color(0xFF1B1B24) else darkenTabTone(baseColor)
    }
    val darkUnselectedColor = remember(darkSelectedColor, allBlack) {
        if (allBlack) Color(0xFF101016) else darkSelectedColor.copy(alpha = 0.44f)
    }

    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .testTag("library_tab_row"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(LibraryTab.ARTISTS, LibraryTab.PLAYLISTS, LibraryTab.ALBUMS).forEach { tab ->
            val selected = tab == selectedTab
            val textColor by animateColorAsState(
                targetValue = if (selected) {
                    Color.White
                } else {
                    Color.White.copy(alpha = 0.84f)
                },
                label = "top_tab_text",
            )
            val containerColor by animateColorAsState(
                targetValue = if (selected) darkSelectedColor else darkUnselectedColor,
                label = "top_tab_container",
            )

            Surface(
                modifier = Modifier
                    .height(40.dp)
                    .clip(CircleShape)
                    .clickable { onTabSelected(tab) }
                    .testTag(tab.testTag),
                shape = CircleShape,
                color = containerColor,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selected) {
                        if (allBlack) {
                            Color.White.copy(alpha = 0.36f)
                        } else {
                            baseColor.copy(alpha = 0.68f)
                        }
                    } else {
                        if (allBlack) {
                            Color.White.copy(alpha = 0.16f)
                        } else {
                            baseColor.copy(alpha = 0.26f)
                        }
                    },
                ),
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(tab.titleRes),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = textColor,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(4.dp))
    }
}

private const val DEV_ACCESS_CODE = "18062009"

@Composable
private fun DeveloperAccessDialog(
    onDismiss: () -> Unit,
    onUnlocked: () -> Unit,
) {
    var codeInput by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text = stringResource(R.string.dev_unlock_title),
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.dev_unlock_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { value ->
                        if (value.length <= 12) {
                            codeInput = value.filter { it.isDigit() }
                            showError = false
                        }
                    },
                    label = { Text(stringResource(R.string.dev_unlock_hint)) },
                    singleLine = true,
                    isError = showError,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dev_unlock_code_input"),
                )
                if (showError) {
                    Text(
                        text = stringResource(R.string.dev_unlock_wrong_code),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (codeInput.trim() == DEV_ACCESS_CODE) {
                        onUnlocked()
                    } else {
                        showError = true
                    }
                },
                modifier = Modifier.testTag("dev_unlock_confirm_button"),
            ) {
                Text(stringResource(R.string.dev_unlock_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
