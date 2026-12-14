package com.example.ui.home

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.ManageSearch
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.model.AudioTrack
import com.example.playback.PlaybackUiState
import com.example.ui.components.SongFastScroller
import com.example.ui.components.TrackArtwork
import com.example.ui.components.rememberLibraryBottomPadding
import com.example.ui.components.rememberShouldShowFastScroller
import com.example.ui.theme.LocalAxiomGradientSpec
import com.example.ui.theme.axiomMainGradientBackground

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistDetailScreen(
    artist: ArtistGroup,
    artistMedia: ArtistDetailMediaState,
    playbackState: PlaybackUiState,
    knownLyricsUris: Set<String>,
    onBack: () -> Unit,
    onPlayAll: (List<AudioTrack>) -> Unit,
    onShufflePlay: (List<AudioTrack>) -> Unit,
    onTrackClick: (AudioTrack, List<AudioTrack>) -> Unit,
    onTrackLongClick: (AudioTrack) -> Unit,
    onPickCustomBanner: (Uri) -> Unit,
    onRefreshOnlineMedia: () -> Unit,
    onSearchBannerAs: (String) -> Unit,
    onRestoreAutoBanner: () -> Unit,
    onDeleteBanner: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val displayedTracks = artist.tracks
    var showEditSheet by remember { mutableStateOf(false) }
    var showSearchAsDialog by remember { mutableStateOf(false) }
    var searchAsQuery by remember(artist.name, artistMedia.bannerSearchHint) {
        mutableStateOf(artistMedia.bannerSearchHint.orEmpty())
    }

    val bannerPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onPickCustomBanner(uri)
        }
    }

    val hasMiniPlayer = playbackState.currentTrack != null
    val currentPlayingUri = playbackState.currentTrack?.contentUri
    val listState = rememberLazyListState()
    val isAlphabetical = false
    val showFastScroller = rememberShouldShowFastScroller(
        trackCount = displayedTracks.size,
        listState = listState,
    )
    val bottomClearance = rememberLibraryBottomPadding(hasMiniPlayer)
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val heroHeight = statusBarTop + 264.dp
    val backgroundColor = LocalAxiomGradientSpec.current.topColor
    val primaryColor = MaterialTheme.colorScheme.primary
    val resolvedAvatarBytes = artistMedia.avatarBytes ?: artist.avatarBytes
    val rawBannerBytes = artistMedia.bannerBytes
    val safeBannerBytes = remember(
        rawBannerBytes,
        resolvedAvatarBytes,
        artistMedia.isCustomBanner,
    ) {
        when {
            rawBannerBytes == null || rawBannerBytes.isEmpty() -> null
            !artistMedia.isCustomBanner &&
                resolvedAvatarBytes != null &&
                rawBannerBytes.contentEquals(resolvedAvatarBytes) -> null
            else -> rawBannerBytes
        }
    }
    val hasEstablishedBanner = safeBannerBytes != null

    Box(
        modifier = modifier
            .fillMaxSize()
            .axiomMainGradientBackground(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("artist_detail_list"),
            contentPadding = PaddingValues(
                bottom = bottomClearance,
            ),
        ) {
            // Full-bleed Hero Banner with smooth gradient fade + circular artist face on left & name on right
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heroHeight),
                ) {
                    val avatarFallbackUri = if (resolvedAvatarBytes == null) artist.latestArtUri else null

                    val bannerCacheKey = remember(safeBannerBytes, artist.name) {
                        safeBannerBytes?.let { bytes ->
                            val headSig = (bytes.getOrNull(0)?.toInt() ?: 0) * 31 +
                                (bytes.getOrNull(bytes.size / 2)?.toInt() ?: 0) * 17 +
                                (bytes.getOrNull(bytes.lastIndex)?.toInt() ?: 0)
                            "artist_banner_${artist.name.lowercase()}_${bytes.size}_$headSig"
                        }
                    }

                    @Composable
                    fun StylizedArtistBannerBackground() {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(
                                            primaryColor.copy(alpha = 0.28f),
                                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
                                            backgroundColor,
                                        ),
                                    ),
                                ),
                        ) {
                            Text(
                                text = artist.name.uppercase(),
                                style = MaterialTheme.typography.displayMedium.copy(
                                    fontSize = 42.sp,
                                    lineHeight = 46.sp,
                                    letterSpacing = 2.sp,
                                ),
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.11f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(
                                        top = statusBarTop + 58.dp,
                                        start = 20.dp,
                                        end = 20.dp,
                                    ),
                            )
                        }
                    }

                    if (safeBannerBytes != null) {
                        SubcomposeAsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(safeBannerBytes)
                                .apply {
                                    if (bannerCacheKey != null) {
                                        memoryCacheKey(bannerCacheKey)
                                    }
                                }
                                .crossfade(true)
                                .build(),
                            contentDescription = stringResource(R.string.cd_artist_banner, artist.name),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                            loading = { StylizedArtistBannerBackground() },
                            error = { StylizedArtistBannerBackground() },
                        )
                    } else {
                        StylizedArtistBannerBackground()
                    }

                    if (artistMedia.isFetching && safeBannerBytes == null) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = statusBarTop + 20.dp)
                                .size(22.dp),
                            strokeWidth = 2.2.dp,
                            color = primaryColor,
                        )
                    }

                    // Smooth fade from upper banner down over artist name right into Play/Shuffle row
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                brush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.00f to backgroundColor.copy(alpha = 0.42f),
                                        0.26f to backgroundColor.copy(alpha = 0.14f),
                                        0.52f to backgroundColor.copy(alpha = 0.38f),
                                        0.80f to backgroundColor.copy(alpha = 0.82f),
                                        1.00f to backgroundColor,
                                    ),
                                ),
                            ),
                    )

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Surface(
                                modifier = Modifier.size(116.dp),
                                shape = CircleShape,
                                shadowElevation = 10.dp,
                                border = BorderStroke(
                                    width = 1.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                ),
                            ) {
                                TrackArtwork(
                                    albumArtUri = avatarFallbackUri,
                                    title = artist.name,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(CircleShape),
                                    cornerRadius = 58,
                                    imageBytes = resolvedAvatarBytes,
                                    imageCacheKey = "artist_avatar_${artist.name.lowercase()}",
                                )
                            }

                            if (artistMedia.isFetching && artistMedia.avatarBytes == null) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(26.dp),
                                    strokeWidth = 2.5.dp,
                                    color = primaryColor,
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = artist.name,
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontSize = 26.sp,
                                    lineHeight = 30.sp,
                                ),
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )

                            Text(
                                text = if (artist.tracks.size == 1) {
                                    stringResource(R.string.artist_single_song_count)
                                } else {
                                    stringResource(R.string.artist_songs_count, artist.tracks.size)
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Play & Shuffle buttons right beneath the faded banner
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 6.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = displayedTracks.isNotEmpty()) {
                                onPlayAll(displayedTracks)
                            }
                            .testTag("artist_play_all_button"),
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = primaryColor,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = stringResource(R.string.action_play_artist),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = displayedTracks.isNotEmpty()) {
                                onShufflePlay(displayedTracks)
                            }
                            .testTag("artist_shuffle_button"),
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        ),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = null,
                                tint = primaryColor,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = stringResource(R.string.action_shuffle_artist),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                    }
                }
            }

            // Track rows stacked cleanly in column
            items(
                items = displayedTracks,
                key = { it.contentUri },
            ) { track ->
                val isCurrent = track.contentUri == currentPlayingUri
                val hasLyrics = track.contentUri in knownLyricsUris
                ArtistTrackRow(
                    track = track,
                    isCurrent = isCurrent,
                    isPlaying = isCurrent && playbackState.isPlaying,
                    hasLyricsBadge = hasLyrics,
                    onClick = { onTrackClick(track, displayedTracks) },
                    onLongClick = { onTrackLongClick(track) },
                )
            }
        }

        // Pinned top controls over the hero banner: Back button on left, Edit pencil button on right
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                ),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("artist_detail_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                ),
            ) {
                IconButton(
                    onClick = { showEditSheet = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("artist_edit_banner_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.cd_edit_artist_banner),
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        if (showFastScroller) {
            SongFastScroller(
                tracks = displayedTracks,
                listState = listState,
                isAlphabetical = isAlphabetical,
                headerItemCount = 2,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(
                        end = 4.dp,
                        top = 64.dp,
                        bottom = (bottomClearance - 16.dp).coerceAtLeast(16.dp),
                    ),
            )
        }
    }

    if (showEditSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showEditSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.artist_edit_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(modifier = Modifier.height(4.dp))

                ArtistEditActionRow(
                    icon = Icons.Rounded.Image,
                    title = stringResource(R.string.artist_edit_pick_banner),
                    subtitle = stringResource(R.string.artist_edit_pick_banner_desc),
                    testTag = "artist_pick_custom_banner_option",
                    onClick = {
                        showEditSheet = false
                        bannerPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                )

                ArtistEditActionRow(
                    icon = Icons.Rounded.Refresh,
                    title = stringResource(R.string.artist_edit_search_online),
                    subtitle = stringResource(R.string.artist_edit_search_online_desc),
                    isBusy = artistMedia.isFetching,
                    testTag = "artist_refresh_online_media_option",
                    onClick = {
                        showEditSheet = false
                        onRefreshOnlineMedia()
                    },
                )

                val savedHint = artistMedia.bannerSearchHint?.trim().orEmpty()
                ArtistEditActionRow(
                    icon = Icons.Rounded.ManageSearch,
                    title = stringResource(R.string.artist_edit_search_as),
                    subtitle = if (savedHint.isNotEmpty()) {
                        stringResource(R.string.artist_edit_search_as_current_desc, savedHint)
                    } else {
                        stringResource(R.string.artist_edit_search_as_desc)
                    },
                    isBusy = artistMedia.isFetching,
                    testTag = "artist_search_as_option",
                    onClick = {
                        showEditSheet = false
                        searchAsQuery = savedHint
                        showSearchAsDialog = true
                    },
                )

                if (artistMedia.isCustomBanner) {
                    ArtistEditActionRow(
                        icon = Icons.Rounded.RestartAlt,
                        title = stringResource(R.string.artist_edit_restore_banner),
                        subtitle = stringResource(R.string.artist_edit_restore_banner_desc),
                        testTag = "artist_restore_auto_banner_option",
                        onClick = {
                            showEditSheet = false
                            onRestoreAutoBanner()
                        },
                    )
                }

                if (hasEstablishedBanner) {
                    ArtistEditActionRow(
                        icon = Icons.Rounded.DeleteOutline,
                        title = stringResource(R.string.artist_edit_delete_banner),
                        subtitle = stringResource(R.string.artist_edit_delete_banner_desc),
                        isDestructive = true,
                        testTag = "artist_delete_banner_option",
                        onClick = {
                            showEditSheet = false
                            onDeleteBanner()
                        },
                    )
                }
            }
        }
    }

    if (showSearchAsDialog) {
        AlertDialog(
            onDismissRequest = { showSearchAsDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    text = stringResource(R.string.artist_search_as_dialog_title),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.artist_search_as_dialog_body, artist.name),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = searchAsQuery,
                        onValueChange = { searchAsQuery = it },
                        label = {
                            Text(stringResource(R.string.artist_search_as_label))
                        },
                        placeholder = {
                            Text(stringResource(R.string.artist_search_as_placeholder, artist.name))
                        },
                        singleLine = true,
                        trailingIcon = {
                            if (searchAsQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchAsQuery = "" },
                                    modifier = Modifier.testTag("artist_search_as_clear_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.cd_clear_search),
                                    )
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                val trimmed = searchAsQuery.trim()
                                if (trimmed.isNotEmpty()) {
                                    showSearchAsDialog = false
                                    onSearchBannerAs(trimmed)
                                }
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("artist_search_as_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = searchAsQuery.trim()
                        if (trimmed.isNotEmpty()) {
                            showSearchAsDialog = false
                            onSearchBannerAs(trimmed)
                        }
                    },
                    enabled = searchAsQuery.isNotBlank(),
                    modifier = Modifier.testTag("artist_search_as_confirm_button"),
                ) {
                    Text(stringResource(R.string.artist_search_as_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSearchAsDialog = false },
                    modifier = Modifier.testTag("artist_search_as_cancel_button"),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun ArtistEditActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String,
    isBusy: Boolean = false,
    isDestructive: Boolean = false,
) {
    val accentTint = if (isDestructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = !isBusy, onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            width = 1.dp,
            color = if (isDestructive) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            },
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = accentTint.copy(alpha = 0.16f),
                modifier = Modifier.size(44.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = accentTint,
                        )
                    } else {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accentTint,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArtistTrackRow(
    track: AudioTrack,
    isCurrent: Boolean,
    isPlaying: Boolean,
    hasLyricsBadge: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("artist_track_row_${track.id}")
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            TrackArtwork(
                albumArtUri = track.albumArtUri,
                title = track.title,
                modifier = Modifier.size(56.dp),
                cornerRadius = 12,
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.52f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onBackground
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (hasLyricsBadge) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.badge_lyrics),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                letterSpacing = 0.4.sp,
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp),
                        )
                    }
                }

                Text(
                    text = "${track.artist} - ${track.album}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
