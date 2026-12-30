package com.example.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.PlaylistSummary
import com.example.data.local.TrackStatsEntity
import com.example.model.AudioTrack
import com.example.model.CamelotWheel
import com.example.model.TrackAnalysis
import com.example.model.TransitionConfig
import com.example.model.TransitionPreset
import com.example.ui.components.TrackArtwork
import com.example.ui.components.rememberLibraryBottomPadding
import com.example.ui.player.CamelotWheelSheet
import kotlin.math.roundToInt

private val MixEmerald = Color(0xFF1ED760)
private val MixAlertRed = Color(0xFFEF5350)

private const val SMART_PLAYLIST_FAVORITES = "smart:favorites"
private const val SMART_PLAYLIST_RECENT = "smart:recent"
private const val SMART_PLAYLIST_MOST_PLAYED = "smart:most_played"

@Composable
fun PlaylistsTabView(
    playlists: List<PlaylistSummary>,
    selectedPlaylist: PlaylistSummary?,
    selectedPlaylistTracks: List<AudioTrack>,
    favoriteTracks: List<AudioTrack>,
    recentTracks: List<AudioTrack>,
    mostPlayedTracks: List<AudioTrack>,
    trackStatsByUri: Map<String, TrackStatsEntity>,
    allTracks: List<AudioTrack> = emptyList(),
    trackAnalysesByUri: Map<String, TrackAnalysis> = emptyMap(),
    transitionConfigsByPair: Map<String, TransitionConfig> = emptyMap(),
    isDjSorting: Boolean = false,
    currentPlayingUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onSelectPlaylist: (Long?) -> Unit,
    onCreatePlaylist: (String, Boolean) -> Unit,
    onAddTracksToPlaylist: (Long, List<AudioTrack>) -> Unit = { _, _ -> },
    onDeletePlaylist: (Long) -> Unit,
    onTogglePlaylistMixed: (Long, Boolean, List<AudioTrack>) -> Unit = { _, _, _ -> },
    onSortPlaylistAsDj: (Long, List<AudioTrack>) -> Unit = { _, _ -> },
    onEditTransition: (AudioTrack, AudioTrack) -> Unit = { _, _ -> },
    onPlayPlaylistTrack: (PlaylistSummary, AudioTrack, List<AudioTrack>) -> Unit = { _, t, q -> },
    onPlayTrack: (AudioTrack, List<AudioTrack>) -> Unit,
    onPlayShuffled: (List<AudioTrack>) -> Unit,
    onTrackLongClick: (AudioTrack) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var showAddSongsDialog by remember { mutableStateOf(false) }
    var selectedSmartKey by rememberSaveable { mutableStateOf<String?>(null) }
    var camelotFocusKey by remember { mutableStateOf<String?>(null) }
    var camelotCompareKey by remember { mutableStateOf<String?>(null) }

    val activeSmartDetail: Triple<String, List<AudioTrack>, Boolean>? = when (selectedSmartKey) {
        SMART_PLAYLIST_FAVORITES -> Triple(
            stringResource(R.string.smart_album_favorites),
            favoriteTracks,
            false,
        )
        SMART_PLAYLIST_RECENT -> Triple(
            stringResource(R.string.smart_album_recent),
            recentTracks,
            false,
        )
        SMART_PLAYLIST_MOST_PLAYED -> Triple(
            stringResource(R.string.smart_album_most_played),
            mostPlayedTracks,
            true,
        )
        else -> null
    }

    if (selectedPlaylist != null) {
        BackHandler { onSelectPlaylist(null) }
        Column(
            modifier = modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = { onSelectPlaylist(null) },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedPlaylist.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.tracks_count_label, selectedPlaylistTracks.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (selectedPlaylistTracks.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            onPlayPlaylistTrack(selectedPlaylist, selectedPlaylistTracks.first(), selectedPlaylistTracks)
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.action_play_artist),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(
                        onClick = { onPlayShuffled(selectedPlaylistTracks) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = stringResource(R.string.action_shuffle_artist),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = { showAddSongsDialog = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("playlist_add_songs_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = stringResource(R.string.action_add_songs_playlist),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(
                    onClick = { onDeletePlaylist(selectedPlaylist.id) },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.action_delete_playlist),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Mix Controls Row: Mix toggle + Rueda Camelot + Ordenar como DJ
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = {
                        onTogglePlaylistMixed(selectedPlaylist.id, !selectedPlaylist.isMixed, selectedPlaylistTracks)
                    },
                    shape = RoundedCornerShape(999.dp),
                    color = if (selectedPlaylist.isMixed) MixEmerald else MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("playlist_mix_toggle_button"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = if (selectedPlaylist.isMixed) Color.Black else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.playlist_mix_toggle),
                            color = if (selectedPlaylist.isMixed) Color.Black else MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                    }
                }

                if (selectedPlaylist.isMixed) {
                    Surface(
                        onClick = {
                            val firstKey = selectedPlaylistTracks.firstOrNull()
                                ?.let { trackAnalysesByUri[it.contentUri]?.camelotKey }
                                ?: "8A"
                            camelotFocusKey = firstKey
                            camelotCompareKey = selectedPlaylistTracks.getOrNull(1)
                                ?.let { trackAnalysesByUri[it.contentUri]?.camelotKey }
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("playlist_camelot_wheel_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = MixEmerald,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.playlist_camelot_wheel_btn),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                    }

                    if (selectedPlaylistTracks.size >= 3) {
                        Surface(
                            onClick = {
                                if (!isDjSorting) {
                                    onSortPlaylistAsDj(selectedPlaylist.id, selectedPlaylistTracks)
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("playlist_sort_dj_button"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (isDjSorting) {
                                    CircularProgressIndicator(
                                        color = MixEmerald,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(14.dp),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = MixEmerald,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.playlist_sort_dj_btn),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            if (selectedPlaylistTracks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.empty_playlist_tracks),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = { showAddSongsDialog = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("playlist_empty_add_songs_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(stringResource(R.string.action_add_songs_playlist))
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 6.dp,
                        bottom = rememberLibraryBottomPadding(hasMiniPlayer),
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = selectedPlaylistTracks,
                        key = { _, t -> t.id },
                        contentType = { _, _ -> "playlist_track_row" },
                    ) { idx, track ->
                        val isCurrent = track.contentUri == currentPlayingUri
                        val analysisA = trackAnalysesByUri[track.contentUri]

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SongListItem(
                                track = track,
                                isCurrent = isCurrent,
                                isPlaying = isCurrent && isPlaying,
                                onClick = {
                                    onPlayPlaylistTrack(selectedPlaylist, track, selectedPlaylistTracks)
                                },
                                onLongClick = { onTrackLongClick(track) },
                            )

                            if (selectedPlaylist.isMixed) {
                                // BPM + colored Camelot key badge + transition pill to next track
                                val nextTrack = selectedPlaylistTracks.getOrNull(idx + 1)
                                val analysisB = nextTrack?.let { trackAnalysesByUri[it.contentUri] }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 58.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (analysisA != null) {
                                        val entryA = CamelotWheel.getEntry(analysisA.camelotKey)
                                        Surface(
                                            onClick = {
                                                camelotFocusKey = entryA.code
                                                camelotCompareKey = analysisB?.camelotKey
                                            },
                                            shape = RoundedCornerShape(6.dp),
                                            color = entryA.color.copy(alpha = 0.22f),
                                            border = BorderStroke(1.dp, entryA.color.copy(alpha = 0.6f)),
                                            modifier = Modifier.heightIn(min = 32.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = "${analysisA.bpm.roundToInt()} BPM · ${entryA.code}",
                                                    color = entryA.color,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                    }

                                    if (nextTrack != null && analysisA != null && analysisB != null) {
                                        val harm = CamelotWheel.evaluateCompatibility(analysisA.camelotKey, analysisB.camelotKey)
                                        val bpmOk = CamelotWheel.isBpmCompatible(analysisA.bpm, analysisB.bpm)
                                        val dotColor = if (harm.isCompatible && bpmOk) MixEmerald else MixAlertRed
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape),
                                        ) {
                                            Surface(color = dotColor, modifier = Modifier.fillMaxSize()) {}
                                        }
                                        Text(
                                            text = if (harm.isCompatible && bpmOk) "Compatible" else "Ajustar",
                                            color = dotColor,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                        )
                                    }

                                    Spacer(modifier = Modifier.weight(1f))

                                    if (nextTrack != null) {
                                        val saved = transitionConfigsByPair["${track.contentUri}|${nextTrack.contentUri}"]
                                        val pillLabel = (saved?.preset ?: TransitionPreset.AUTO).label
                                        Surface(
                                            onClick = { onEditTransition(track, nextTrack) },
                                            shape = RoundedCornerShape(999.dp),
                                            color = if (saved != null) MixEmerald.copy(alpha = 0.20f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                                            border = BorderStroke(
                                                1.dp,
                                                if (saved != null) MixEmerald.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                            ),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("playlist_transition_pill_$idx"),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    text = pillLabel,
                                                    color = if (saved != null) MixEmerald else MaterialTheme.colorScheme.onSurface,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                                Icon(
                                                    imageVector = Icons.Rounded.ChevronRight,
                                                    contentDescription = stringResource(R.string.cd_transition_edit),
                                                    tint = if (saved != null) MixEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (showAddSongsDialog) {
            val existingUris = remember(selectedPlaylistTracks) {
                selectedPlaylistTracks.map { it.contentUri }.toSet()
            }
            AddSongsToPlaylistDialog(
                playlistName = selectedPlaylist.name,
                allTracks = allTracks,
                existingTrackUris = existingUris,
                onDismiss = { showAddSongsDialog = false },
                onConfirmAdd = { chosenTracks ->
                    onAddTracksToPlaylist(selectedPlaylist.id, chosenTracks)
                    showAddSongsDialog = false
                },
            )
        }
    } else if (activeSmartDetail != null) {
        val (smartTitle, smartTracks, showPlayCounts) = activeSmartDetail
        BackHandler { selectedSmartKey = null }
        Column(
            modifier = modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = { selectedSmartKey = null },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = smartTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.tracks_count_label, smartTracks.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (smartTracks.isNotEmpty()) {
                    IconButton(
                        onClick = { onPlayTrack(smartTracks.first(), smartTracks) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.action_play_artist),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(
                        onClick = { onPlayShuffled(smartTracks) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = stringResource(R.string.action_shuffle_artist),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (smartTracks.isEmpty()) {
                SimpleEmptyTabState(
                    icon = Icons.Rounded.MusicNote,
                    title = smartTitle,
                    subtitle = stringResource(R.string.smart_album_empty),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("smart_playlist_detail_list"),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = rememberLibraryBottomPadding(hasMiniPlayer),
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(
                        items = smartTracks,
                        key = { it.contentUri },
                        contentType = { "smart_track_row" },
                    ) { track ->
                        val isCurrent = track.contentUri == currentPlayingUri
                        val playCount = if (showPlayCounts) {
                            trackStatsByUri[track.contentUri]?.playCount ?: 0
                        } else {
                            null
                        }
                        SongListItem(
                            track = track,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            onClick = { onPlayTrack(track, smartTracks) },
                            onLongClick = { onTrackLongClick(track) },
                            playCountBadge = playCount,
                        )
                    }
                }
            }
        }
    } else {
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("playlists_lazy_column"),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = rememberLibraryBottomPadding(hasMiniPlayer),
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "create_playlist_card") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .clickable { showCreateDialog = true }
                        .testTag("new_playlist_card"),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.58f),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 26.dp, horizontal = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            text = stringResource(R.string.action_new_playlist),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = SMART_PLAYLIST_FAVORITES) {
                SmartPlaylistCard(
                    title = stringResource(R.string.smart_album_favorites),
                    icon = Icons.Rounded.Favorite,
                    iconTint = MaterialTheme.colorScheme.error,
                    tracks = favoriteTracks,
                    showPlayCountPreview = false,
                    trackStatsByUri = trackStatsByUri,
                    testTag = "smart_playlist_favorites_card",
                    onClick = { selectedSmartKey = SMART_PLAYLIST_FAVORITES },
                )
            }

            item(key = SMART_PLAYLIST_RECENT) {
                SmartPlaylistCard(
                    title = stringResource(R.string.smart_album_recent),
                    icon = Icons.Rounded.Schedule,
                    iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                    tracks = recentTracks,
                    showPlayCountPreview = false,
                    trackStatsByUri = trackStatsByUri,
                    testTag = "smart_playlist_recent_card",
                    onClick = { selectedSmartKey = SMART_PLAYLIST_RECENT },
                )
            }

            item(key = SMART_PLAYLIST_MOST_PLAYED) {
                SmartPlaylistCard(
                    title = stringResource(R.string.smart_album_most_played),
                    icon = Icons.Rounded.LocalFireDepartment,
                    iconTint = MaterialTheme.colorScheme.primary,
                    tracks = mostPlayedTracks,
                    showPlayCountPreview = true,
                    trackStatsByUri = trackStatsByUri,
                    testTag = "smart_playlist_most_played_card",
                    onClick = { selectedSmartKey = SMART_PLAYLIST_MOST_PLAYED },
                )
            }

            items(
                items = playlists,
                key = { it.id },
                contentType = { "playlist_card" },
            ) { playlist ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .clickable { onSelectPlaylist(playlist.id) },
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.60f),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Surface(
                            modifier = Modifier.size(60.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = playlist.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (playlist.isMixed) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MixEmerald.copy(alpha = 0.2f),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.playlist_mix_badge),
                                            color = MixEmerald,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                text = stringResource(R.string.tracks_count_label, playlist.trackCount),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var isMixedNew by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.dialog_new_playlist_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.dialog_playlist_name_hint)) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { isMixedNew = !isMixedNew },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.playlist_create_mixed_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = isMixedNew,
                            onCheckedChange = { isMixedNew = it },
                            modifier = Modifier.testTag("create_mixed_playlist_switch"),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            onCreatePlaylist(name, isMixedNew)
                            showCreateDialog = false
                        }
                    },
                    enabled = name.isNotBlank(),
                ) {
                    Text(stringResource(R.string.action_create))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (camelotFocusKey != null) {
        CamelotWheelSheet(
            initialKey = camelotFocusKey,
            compareKey = camelotCompareKey,
            onDismiss = {
                camelotFocusKey = null
                camelotCompareKey = null
            },
        )
    }
}

@Composable
fun ArtistsTabView(
    artists: List<ArtistGroup>,
    hasMiniPlayer: Boolean,
    onArtistClick: (ArtistGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (artists.isEmpty()) {
        SimpleEmptyTabState(
            icon = Icons.Rounded.Person,
            title = stringResource(R.string.empty_artists_title),
            subtitle = stringResource(R.string.empty_artists_subtitle),
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
        )
    } else {
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("artists_lazy_column"),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = rememberLibraryBottomPadding(hasMiniPlayer),
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(
                items = artists,
                key = { it.name },
                contentType = { "artist_card" },
            ) { group ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("artist_card_${group.name}")
                        .clip(RoundedCornerShape(22.dp))
                        .clickable { onArtistClick(group) },
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.60f),
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        TrackArtwork(
                            albumArtUri = group.latestArtUri,
                            title = group.name,
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CircleShape),
                            cornerRadius = 38,
                            imageBytes = group.avatarBytes,
                            imageCacheKey = "artist_avatar_${group.name.lowercase()}",
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = group.name,
                                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = group.tracks.size.toString(),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            group.tracks.take(2).forEach { previewTrack ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = previewTrack.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AlbumsTabView(
    albums: List<AlbumGroup>,
    currentPlayingUri: String?,
    isPlaying: Boolean,
    hasMiniPlayer: Boolean,
    onPlayTrack: (AudioTrack, List<AudioTrack>) -> Unit,
    onPlayShuffled: (List<AudioTrack>) -> Unit,
    onTrackLongClick: (AudioTrack) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var selectedAlbumName by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedAlbum = remember(albums, selectedAlbumName) {
        selectedAlbumName?.let { name -> albums.firstOrNull { it.name == name } }
    }

    if (selectedAlbum != null) {
        BackHandler { selectedAlbumName = null }
        Column(
            modifier = modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(
                    onClick = { selectedAlbumName = null },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedAlbum.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.tracks_count_label, selectedAlbum.tracks.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (selectedAlbum.tracks.isNotEmpty()) {
                    IconButton(
                        onClick = { onPlayTrack(selectedAlbum.tracks.first(), selectedAlbum.tracks) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.action_play_artist),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(
                        onClick = { onPlayShuffled(selectedAlbum.tracks) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = stringResource(R.string.action_shuffle_artist),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("album_detail_list"),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = rememberLibraryBottomPadding(hasMiniPlayer),
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(
                    items = selectedAlbum.tracks,
                    key = { it.contentUri },
                    contentType = { "album_track_row" },
                ) { track ->
                    val isCurrent = track.contentUri == currentPlayingUri
                    SongListItem(
                        track = track,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        onClick = { onPlayTrack(track, selectedAlbum.tracks) },
                        onLongClick = { onTrackLongClick(track) },
                    )
                }
            }
        }
    } else if (albums.isEmpty()) {
        SimpleEmptyTabState(
            icon = Icons.Rounded.MusicNote,
            title = stringResource(R.string.empty_albums_title),
            subtitle = stringResource(R.string.empty_albums_subtitle),
            modifier = modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
        )
    } else {
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("albums_lazy_column"),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = rememberLibraryBottomPadding(hasMiniPlayer),
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(
                items = albums,
                key = { it.name },
                contentType = { "album_card" },
            ) { group ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { selectedAlbumName = group.name },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.58f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.48f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TrackArtwork(
                            albumArtUri = group.albumArtUri,
                            title = group.name,
                            modifier = Modifier.size(52.dp),
                            cornerRadius = 12,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = group.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${group.artist} · ${stringResource(R.string.songs_count_label, group.tracks.size)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartPlaylistCard(
    title: String,
    icon: ImageVector,
    iconTint: Color,
    tracks: List<AudioTrack>,
    showPlayCountPreview: Boolean,
    trackStatsByUri: Map<String, TrackStatsEntity>,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.60f),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val coverArt = tracks.firstOrNull { !it.albumArtUri.isNullOrBlank() }?.albumArtUri
            if (coverArt != null) {
                TrackArtwork(
                    albumArtUri = coverArt,
                    title = title,
                    modifier = Modifier.size(84.dp),
                    cornerRadius = 16,
                )
            } else {
                Surface(
                    modifier = Modifier.size(84.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (tracks.isNotEmpty()) {
                        Text(
                            text = tracks.size.toString(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (tracks.isEmpty()) {
                    Text(
                        text = stringResource(R.string.smart_album_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    tracks.take(2).forEach { preview ->
                        val count = if (showPlayCountPreview) {
                            trackStatsByUri[preview.contentUri]?.playCount ?: 0
                        } else {
                            0
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = preview.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (showPlayCountPreview && count > 0) {
                                Text(
                                    text = "· ${
                                        if (count == 1) {
                                            stringResource(R.string.play_count_singular)
                                        } else {
                                            stringResource(R.string.play_count_plural, count)
                                        }
                                    }",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SimpleEmptyTabState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.size(64.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.62f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
