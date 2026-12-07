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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.model.AudioTrack
import com.example.ui.components.MiniPlayer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenTrackControls: (AudioTrack) -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    var showStatsDialog by remember { mutableStateOf(false) }
    var isSortMenuOpen by remember { mutableStateOf(false) }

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



    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.statusBars,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(
                    bottom = if (uiState.playback.currentTrack != null) 88.dp else 16.dp,
                ),
            )
        },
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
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

                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontFamily = FontFamily.SansSerif,
                                    fontWeight = FontWeight.Bold,
                                    fontStyle = FontStyle.Italic,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )

                                Row(
                                    modifier = Modifier.testTag("platform_badge"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = if (uiState.platformInfo.isTv) {
                                            Icons.Rounded.Tv
                                        } else {
                                            Icons.Rounded.Smartphone
                                        },
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(12.dp),
                                    )
                                    Text(
                                        text = stringResource(
                                            if (uiState.platformInfo.isTv) {
                                                R.string.platform_badge_tv
                                            } else {
                                                R.string.platform_badge_smartphone
                                            },
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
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
                                onMoreClick = onOpenTrackControls,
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
                                currentPlayingUri = uiState.playback.currentTrack?.contentUri,
                                isPlaying = uiState.playback.isPlaying,
                                hasMiniPlayer = hasMiniPlayer,
                                onSelectPlaylist = viewModel::selectPlaylist,
                                onCreatePlaylist = { name -> viewModel.createPlaylist(name) },
                                onDeletePlaylist = viewModel::deletePlaylist,
                                onPlayTrack = viewModel::playTrack,
                                onMoreClick = onOpenTrackControls,
                            )
                        }

                        LibraryTab.ARTISTS -> {
                            ArtistsTabView(
                                artists = uiState.artists,
                                hasMiniPlayer = hasMiniPlayer,
                                onPlayGroup = { groupTracks ->
                                    groupTracks.firstOrNull()?.let { first ->
                                        viewModel.playTrack(first, groupTracks)
                                    }
                                },
                            )
                        }

                        LibraryTab.ALBUMS -> {
                            AlbumsTabView(
                                albums = uiState.albums,
                                hasMiniPlayer = hasMiniPlayer,
                                onPlayGroup = { groupTracks ->
                                    groupTracks.firstOrNull()?.let { first ->
                                        viewModel.playTrack(first, groupTracks)
                                    }
                                },
                            )
                        }
                    }
                }
            }

            MiniPlayer(
                playbackState = uiState.playback,
                onTogglePlayPause = viewModel::togglePlayPause,
                onClick = onOpenPlayer,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    if (showStatsDialog) {
        StatsDialog(
            stats = uiState.libraryStats,
            onDismiss = { showStatsDialog = false },
        )
    }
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
