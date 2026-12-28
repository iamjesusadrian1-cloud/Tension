package com.example.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import com.example.R
import com.example.data.local.TrackStatsEntity
import com.example.model.AudioTrack
import com.example.model.LibraryStats
import com.example.ui.theme.axiomMainGradientBackground
import java.io.File
import java.text.NumberFormat
import java.util.Locale

private data class ListenerNicknameInfo(
    val titleRes: Int,
    val descRes: Int,
)

private fun resolveMinutesNickname(totalMinutes: Long): ListenerNicknameInfo {
    val safeMinutes = totalMinutes.coerceAtLeast(0L)
    return when {
        safeMinutes <= 60L -> ListenerNicknameInfo(
            titleRes = R.string.stats_nickname_1_title,
            descRes = R.string.stats_level_1_desc,
        )
        safeMinutes <= 300L -> ListenerNicknameInfo(
            titleRes = R.string.stats_nickname_2_title,
            descRes = R.string.stats_level_2_desc,
        )
        safeMinutes <= 1000L -> ListenerNicknameInfo(
            titleRes = R.string.stats_nickname_3_title,
            descRes = R.string.stats_level_3_desc,
        )
        safeMinutes <= 3000L -> ListenerNicknameInfo(
            titleRes = R.string.stats_nickname_4_title,
            descRes = R.string.stats_level_4_desc,
        )
        safeMinutes <= 10000L -> ListenerNicknameInfo(
            titleRes = R.string.stats_nickname_5_title,
            descRes = R.string.stats_level_5_desc,
        )
        else -> ListenerNicknameInfo(
            titleRes = R.string.stats_nickname_6_title,
            descRes = R.string.stats_level_6_desc,
        )
    }
}

private fun resolveSongsNickname(totalSongs: Int): ListenerNicknameInfo {
    val safeSongs = totalSongs.coerceAtLeast(0)
    return when {
        safeSongs <= 10 -> ListenerNicknameInfo(
            titleRes = R.string.stats_songs_nick_1_title,
            descRes = R.string.stats_songs_nick_1_desc,
        )
        safeSongs <= 50 -> ListenerNicknameInfo(
            titleRes = R.string.stats_songs_nick_2_title,
            descRes = R.string.stats_songs_nick_2_desc,
        )
        safeSongs <= 200 -> ListenerNicknameInfo(
            titleRes = R.string.stats_songs_nick_3_title,
            descRes = R.string.stats_songs_nick_3_desc,
        )
        safeSongs <= 500 -> ListenerNicknameInfo(
            titleRes = R.string.stats_songs_nick_4_title,
            descRes = R.string.stats_songs_nick_4_desc,
        )
        safeSongs <= 1500 -> ListenerNicknameInfo(
            titleRes = R.string.stats_songs_nick_5_title,
            descRes = R.string.stats_songs_nick_5_desc,
        )
        else -> ListenerNicknameInfo(
            titleRes = R.string.stats_songs_nick_6_title,
            descRes = R.string.stats_songs_nick_6_desc,
        )
    }
}

@Composable
fun StatsScreen(
    userDisplayName: String,
    userAvatarPath: String?,
    stats: LibraryStats,
    artists: List<ArtistGroup>,
    mostPlayedTracks: List<AudioTrack>,
    trackStatsByUri: Map<String, TrackStatsEntity>,
    onPlayTrack: (AudioTrack, List<AudioTrack>) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val displayName = userDisplayName.trim().ifBlank {
        stringResource(R.string.profile_default_name)
    }
    val minutesNickname = remember(stats.totalMinutesPlayed) {
        resolveMinutesNickname(stats.totalMinutesPlayed)
    }
    val songsNickname = remember(stats.totalSongs) {
        resolveSongsNickname(stats.totalSongs)
    }
    val numberFormat = remember { NumberFormat.getIntegerInstance(Locale.getDefault()) }

    val favoriteArtistGroup = remember(stats.favoriteArtist, artists) {
        val target = stats.favoriteArtist?.trim()
        if (target.isNullOrEmpty()) {
            null
        } else {
            artists.firstOrNull { it.name.equals(target, ignoreCase = true) }
        }
    }

    val topFour = remember(mostPlayedTracks) { mostPlayedTracks.take(4) }
    val avatarFile = remember(userAvatarPath) {
        userAvatarPath?.let { File(it) }?.takeIf { it.exists() }
    }
    val noData = stringResource(R.string.stats_no_data)
    val resolvedArtist = stats.favoriteArtist?.takeIf { it.isNotBlank() } ?: noData
    val resolvedAlbum = stats.topAlbum?.takeIf { it.isNotBlank() } ?: noData

    Box(
        modifier = modifier
            .fillMaxSize()
            .axiomMainGradientBackground()
            .testTag("stats_standalone_screen"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Standalone Header (no SoundDeck logo, no greeting, no bottom nav, no mini-player)
            Row(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("stats_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_stats_back),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }

                Text(
                    text = stringResource(R.string.stats_user_title, displayName),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                if (avatarFile != null) {
                    AsyncImage(
                        model = avatarFile,
                        contentDescription = stringResource(R.string.cd_profile_photo),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .padding(end = 10.dp)
                            .size(38.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), CircleShape),
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // 1) Minutes listened card: Big value -> Medium nickname -> Small description
                item {
                    StatNicknameCard(
                        icon = Icons.Rounded.Schedule,
                        eyebrow = stringResource(R.string.stats_minutes_heard_header),
                        bigValue = stringResource(
                            R.string.stats_minutes_value_big,
                            numberFormat.format(stats.totalMinutesPlayed),
                        ),
                        nicknameTitle = stringResource(minutesNickname.titleRes),
                        description = stringResource(minutesNickname.descRes),
                        testTag = "stats_minutes_nickname_card",
                    )
                }

                // 2) Songs count card: Matching visual hierarchy (no duplicated bottom summary row)
                item {
                    val songsBigText = if (stats.totalSongs == 1) {
                        stringResource(R.string.stats_songs_value_big_one)
                    } else {
                        stringResource(
                            R.string.stats_songs_value_big,
                            numberFormat.format(stats.totalSongs),
                        )
                    }
                    StatNicknameCard(
                        icon = Icons.Rounded.MusicNote,
                        eyebrow = stringResource(R.string.stats_songs_header),
                        bigValue = songsBigText,
                        nicknameTitle = stringResource(songsNickname.titleRes),
                        description = stringResource(songsNickname.descRes),
                        testTag = "stats_songs_nickname_card",
                    )
                }

                // 3) Favorite Artist & Top Album section (generous spacing + divider, titles ABOVE photos)
                item {
                    SectionSeparator()
                    val artistSubtitle = if (stats.favoriteArtistPlays > 0 || stats.favoriteArtistMinutes > 0L) {
                        stringResource(
                            R.string.stats_favorite_artist_meta,
                            numberFormat.format(stats.favoriteArtistMinutes),
                            stats.favoriteArtistPlays,
                        )
                    } else {
                        null
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SectionHeaderLabel(
                                icon = Icons.Rounded.Person,
                                title = stringResource(R.string.stats_favorite_artist_label),
                            )
                            CleanShowcaseCard(
                                imageModel = favoriteArtistGroup?.avatarBytes ?: favoriteArtistGroup?.latestArtUri,
                                imageContentDescription = stringResource(R.string.cd_stats_artist_photo, resolvedArtist),
                                fallbackIcon = Icons.Rounded.Person,
                                title = resolvedArtist,
                                subtitle = artistSubtitle,
                                testTag = "stats_favorite_artist_card",
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SectionHeaderLabel(
                                icon = Icons.Rounded.Album,
                                title = stringResource(R.string.stats_top_album_label),
                            )
                            CleanShowcaseCard(
                                imageModel = stats.topAlbumArtUri ?: favoriteArtistGroup?.latestArtUri,
                                imageContentDescription = stringResource(R.string.cd_stats_album_cover, resolvedAlbum),
                                fallbackIcon = Icons.Rounded.Album,
                                title = resolvedAlbum,
                                subtitle = stats.favoriteArtist?.takeIf { it.isNotBlank() },
                                testTag = "stats_top_album_card",
                            )
                        }
                    }
                }

                // 4) Top 4 Most Played section (generous spacing + divider)
                item {
                    SectionSeparator()
                    SectionHeaderLabel(
                        icon = Icons.Rounded.LocalFireDepartment,
                        title = stringResource(R.string.stats_top_four_section),
                    )
                }

                if (topFour.isEmpty()) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(34.dp),
                                )
                                Text(
                                    text = stringResource(R.string.stats_top_four_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else {
                    val rows = topFour.chunked(2)
                    rows.forEachIndexed { rowIndex, rowItems ->
                        item(key = "stats_top_row_$rowIndex") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                rowItems.forEachIndexed { colIndex, track ->
                                    val rank = rowIndex * 2 + colIndex + 1
                                    val plays = trackStatsByUri[track.contentUri]?.playCount ?: 0
                                    TopTrackGridCard(
                                        rank = rank,
                                        track = track,
                                        playCount = plays,
                                        onClick = { onPlayTrack(track, mostPlayedTracks) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (rowItems.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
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
private fun SectionSeparator() {
    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            thickness = 1.dp,
        )
        Spacer(modifier = Modifier.height(22.dp))
    }
}

@Composable
private fun SectionHeaderLabel(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun StatNicknameCard(
    icon: ImageVector,
    eyebrow: String,
    bigValue: String,
    nicknameTitle: String,
    description: String,
    testTag: String,
) {
    val primary = MaterialTheme.colorScheme.primary

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, primary.copy(alpha = 0.42f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            primary.copy(alpha = 0.22f),
                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                        ),
                    ),
                )
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = eyebrow,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = primary,
                        letterSpacing = 0.3.sp,
                    )
                }

                // Largest text: minutes listened or songs count
                Text(
                    text = bigValue,
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontSize = 32.sp,
                        lineHeight = 36.sp,
                    ),
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                // Medium text: nickname
                Text(
                    text = nicknameTitle,
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.94f),
                )

                // Small text: description
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.5.sp,
                        lineHeight = 19.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.74f),
                )
            }
        }
    }
}

@Composable
private fun CleanShowcaseCard(
    imageModel: Any?,
    imageContentDescription: String,
    fallbackIcon: ImageVector,
    title: String,
    subtitle: String?,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.80f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                if (imageModel != null) {
                    SubcomposeAsyncImage(
                        model = imageModel,
                        contentDescription = imageContentDescription,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        error = {
                            Icon(
                                imageVector = fallbackIcon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(38.dp),
                            )
                        },
                    )
                } else {
                    Icon(
                        imageVector = fallbackIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(38.dp),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TopTrackGridCard(
    rank: Int,
    track: AudioTrack,
    playCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("stats_top_track_$rank"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.80f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                if (!track.albumArtUri.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = track.albumArtUri,
                        contentDescription = stringResource(R.string.cd_stats_album_cover, track.title),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        error = {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(34.dp),
                            )
                        },
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(34.dp),
                    )
                }

                // Rank badge (top-left)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.68f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp),
                ) {
                    Text(
                        text = "#$rank",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }

                if (playCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.90f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(7.dp),
                    ) {
                        Text(
                            text = "${playCount}×",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
