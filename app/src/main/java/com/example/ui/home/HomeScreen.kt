package com.example.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.model.AudioTrack
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenDeveloperMenu: () -> Unit = {},
    onTrackLongClick: (AudioTrack) -> Unit = {},
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    var showStatsDialog by remember { mutableStateOf(false) }
    var isSortMenuOpen by remember { mutableStateOf(false) }
    var devTapCount by remember { mutableIntStateOf(0) }
    var lastDevTapMs by remember { mutableLongStateOf(0L) }
    var showDevCodeDialog by remember { mutableStateOf(false) }

    val permissionDeniedMessage = stringResource(R.string.msg_permission_denied)

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.onPermissionUpdated(granted)
        if (!granted) {
            coroutineScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(permissionDeniedMessage)
            }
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



    LaunchedEffect(Unit) {
        if (viewModel.consumeInitialAutoScanNeeded()) {
            if (uiState.hasAudioPermission) {
                viewModel.refreshLibrary()
            } else {
                permissionLauncher.launch(viewModel.requiredAudioPermission())
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    title = {
                        val headerTitle = uiState.customAppHeaderName.ifBlank {
                            stringResource(R.string.app_name)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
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
                                .testTag("home_app_title"),
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_axiom_logo),
                                contentDescription = stringResource(R.string.cd_app_logo),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(
                                        width = 1.dp,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(10.dp),
                                    ),
                            )

                            Text(
                                text = headerTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                fontStyle = FontStyle.Italic,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showStatsDialog = true },
                            modifier = Modifier.testTag("stats_button"),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_stats_chart),
                                contentDescription = stringResource(R.string.cd_stats),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                isSortMenuOpen = false
                                onOpenSearch()
                            },
                            modifier = Modifier.testTag("search_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = stringResource(R.string.cd_search),
                            )
                        }
                        IconButton(
                            onClick = {
                                viewModel.selectTab(LibraryTab.SONGS)
                                isSortMenuOpen = !isSortMenuOpen
                            },
                            modifier = Modifier.testTag("sort_filter_button"),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_sort_filter),
                                contentDescription = stringResource(R.string.cd_sort_filter),
                                tint = if (isSortMenuOpen) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                isSortMenuOpen = false
                                onOpenSettings()
                            },
                            modifier = Modifier.testTag("settings_button"),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_settings_hex),
                                contentDescription = stringResource(R.string.cd_settings),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    },
                )

                LibraryTabRow(
                    selectedTab = uiState.selectedTab,
                    onTabSelected = { tab ->
                        if (tab != LibraryTab.SONGS) {
                            isSortMenuOpen = false
                        }
                        viewModel.selectTab(tab)
                    },
                )
            }
        },
    ) { innerPadding ->
        val hasMiniPlayer = uiState.playback.currentTrack != null
        val tvOverscanHorizontal = if (uiState.platformInfo.isTv) 24.dp else 0.dp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = tvOverscanHorizontal),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                AnimatedContent(
                    targetState = uiState.selectedTab,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "library_tab_content",
                ) { tab ->
                    when (tab) {
                        LibraryTab.SONGS -> {
                            SongListScreen(
                                tracks = uiState.sortedTracks,
                                allTracksCount = uiState.allTracks.size,
                                currentSortOrder = uiState.sortOrder,
                                isSortMenuOpen = isSortMenuOpen,
                                currentPlayingUri = uiState.playback.currentTrack?.contentUri,
                                isPlaying = uiState.playback.isPlaying,
                                hasMiniPlayer = hasMiniPlayer,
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

                        LibraryTab.PLAYLISTS -> {
                            PlaylistsTabView(
                                playlists = uiState.playlists,
                                selectedPlaylist = uiState.selectedPlaylist,
                                selectedPlaylistTracks = uiState.selectedPlaylistTracks,
                                favoriteTracks = uiState.favoriteTracks,
                                recentTracks = uiState.recentTracks,
                                mostPlayedTracks = uiState.mostPlayedTracks,
                                trackStatsByUri = uiState.trackStatsByUri,
                                currentPlayingUri = uiState.playback.currentTrack?.contentUri,
                                isPlaying = uiState.playback.isPlaying,
                                hasMiniPlayer = hasMiniPlayer,
                                onSelectPlaylist = viewModel::selectPlaylist,
                                onCreatePlaylist = { name -> viewModel.createPlaylist(name) },
                                onDeletePlaylist = viewModel::deletePlaylist,
                                onPlayTrack = viewModel::playTrack,
                                onPlayShuffled = viewModel::playTracksShuffled,
                                onTrackLongClick = onTrackLongClick,
                            )
                        }

                        LibraryTab.ARTISTS -> {
                            ArtistsTabView(
                                artists = uiState.artists,
                                hasMiniPlayer = hasMiniPlayer,
                                onArtistClick = { group ->
                                    viewModel.openArtistDetail(group.name)
                                },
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
        }
    }

    if (showStatsDialog) {
        StatsDialog(
            stats = uiState.libraryStats,
            onDismiss = { showStatsDialog = false },
        )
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

@Composable
private fun LibraryTabRow(
    selectedTab: LibraryTab,
    onTabSelected: (LibraryTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = LibraryTab.entries

    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .testTag("library_tab_row"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(tabs, key = { it.name }) { tab ->
            val selected = tab == selectedTab
            val containerColor by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                label = "tab_pill_bg",
            )
            val labelColor by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                label = "tab_pill_text",
            )

            Surface(
                modifier = Modifier
                    .defaultMinSize(minHeight = 42.dp)
                    .clip(CircleShape)
                    .clickable { onTabSelected(tab) }
                    .testTag(tab.testTag),
                shape = CircleShape,
                color = containerColor,
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(tab.titleRes),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = labelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
