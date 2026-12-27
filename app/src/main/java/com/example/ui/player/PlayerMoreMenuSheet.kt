package com.example.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AudioTrack
import com.example.model.LyricsSyncStyle
import com.example.model.SleepTimerState
import com.example.ui.components.TrackArtwork
import java.util.Locale
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerMoreMenuSheet(
    track: AudioTrack,
    playbackSpeed: Float,
    pitchSemitones: Float,
    sleepTimer: SleepTimerState,
    powerSavingModeEnabled: Boolean,
    lyricsStatusBadge: String? = null,
    onEditTrack: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShare: () -> Unit,
    onOpenLyricsSettings: () -> Unit,
    onOpenSpeedControls: () -> Unit,
    onEditTransition: (() -> Unit)? = null,
    onSetAsRingtone: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onTogglePowerSaving: () -> Unit,
    onHideTrack: () -> Unit,
    onDeleteTrack: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        dragHandle = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onDismiss)
                    .padding(top = 10.dp, bottom = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.cd_collapse_menu),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(28.dp),
                )
            }
        },
        modifier = Modifier.testTag("player_more_menu_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
        ) {
            // Header row: Artwork + Title/Artist + Edit pencil
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                TrackArtwork(
                    albumArtUri = track.albumArtUri,
                    title = track.title,
                    modifier = Modifier.size(54.dp),
                    cornerRadius = 12,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = {
                        onDismiss()
                        onEditTrack()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("player_menu_edit_track"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.cd_edit_track_info),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            PlayerMenuActionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                label = stringResource(R.string.player_menu_add_to_playlist),
                testTag = "player_menu_add_to_playlist",
                onClick = {
                    onDismiss()
                    onAddToPlaylist()
                },
            )

            PlayerMenuActionRow(
                icon = Icons.Rounded.Share,
                label = stringResource(R.string.player_menu_share),
                testTag = "player_menu_share",
                onClick = {
                    onDismiss()
                    onShare()
                },
            )

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )

            PlayerMenuActionRow(
                icon = Icons.Rounded.Lyrics,
                label = stringResource(R.string.player_menu_lyrics_settings),
                trailingBadge = lyricsStatusBadge,
                testTag = "player_menu_lyrics_settings",
                onClick = {
                    onDismiss()
                    onOpenLyricsSettings()
                },
            )

            val speedBadge = if (abs(playbackSpeed - 1.0f) > 0.02f || abs(pitchSemitones) > 0.05f) {
                String.format(Locale.getDefault(), "%.2fx", playbackSpeed)
            } else {
                null
            }
            PlayerMenuActionRow(
                icon = Icons.Rounded.Speed,
                label = stringResource(R.string.player_menu_speed),
                trailingBadge = speedBadge,
                testTag = "player_menu_speed",
                onClick = {
                    onDismiss()
                    onOpenSpeedControls()
                },
            )

            if (onEditTransition != null) {
                PlayerMenuActionRow(
                    icon = Icons.Rounded.GraphicEq,
                    label = stringResource(R.string.transition_menu_action),
                    iconTint = MaterialTheme.colorScheme.primary,
                    testTag = "player_menu_edit_transition",
                    onClick = {
                        onDismiss()
                        onEditTransition()
                    },
                )
            }

            PlayerMenuActionRow(
                icon = Icons.Rounded.NotificationsNone,
                label = stringResource(R.string.player_menu_ringtone),
                testTag = "player_menu_ringtone",
                onClick = {
                    onDismiss()
                    onSetAsRingtone()
                },
            )

            val timerBadge = if (sleepTimer.isActive) {
                if (sleepTimer.remainingMs <= 0L && sleepTimer.finishCurrentSong) {
                    stringResource(R.string.sleep_timer_finish_song_wait)
                } else {
                    formatSleepCountdown(sleepTimer.remainingMs)
                }
            } else {
                null
            }
            PlayerMenuActionRow(
                icon = Icons.Rounded.Alarm,
                label = stringResource(R.string.player_menu_sleep_timer),
                trailingBadge = timerBadge,
                iconTint = if (sleepTimer.isActive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                testTag = "player_menu_sleep_timer",
                onClick = {
                    onDismiss()
                    onOpenSleepTimer()
                },
            )

            PlayerMenuActionRow(
                icon = Icons.Rounded.BatteryChargingFull,
                label = stringResource(R.string.player_menu_power_saving),
                iconTint = if (powerSavingModeEnabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                trailingContent = {
                    Switch(
                        checked = powerSavingModeEnabled,
                        onCheckedChange = { onTogglePowerSaving() },
                    )
                },
                testTag = "player_menu_power_saving",
                onClick = onTogglePowerSaving,
            )

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )

            PlayerMenuActionRow(
                icon = Icons.Rounded.VisibilityOff,
                label = stringResource(R.string.player_menu_hide),
                testTag = "player_menu_hide",
                onClick = {
                    onDismiss()
                    onHideTrack()
                },
            )

            PlayerMenuActionRow(
                icon = Icons.Rounded.DeleteOutline,
                label = stringResource(R.string.player_menu_delete),
                iconTint = MaterialTheme.colorScheme.error,
                labelColor = MaterialTheme.colorScheme.error,
                testTag = "player_menu_delete",
                onClick = {
                    onDismiss()
                    onDeleteTrack()
                },
            )
        }
    }
}

@Composable
private fun PlayerMenuActionRow(
    icon: ImageVector,
    label: String,
    testTag: String,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    labelColor: Color = MaterialTheme.colorScheme.onSurface,
    trailingBadge: String? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 54.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (trailingContent != null) {
            trailingContent()
        } else if (trailingBadge != null) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
            ) {
                Text(
                    text = trailingBadge,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSettingsBottomSheet(
    track: AudioTrack,
    hasLyrics: Boolean,
    lyricsStatusLabel: String,
    lyricsSyncStyle: LyricsSyncStyle = LyricsSyncStyle.PHRASE,
    onSelectLyricsSyncStyle: (LyricsSyncStyle) -> Unit = {},
    onOpenEditor: () -> Unit,
    onImportLrcFile: () -> Unit,
    onDeleteLyrics: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("lyrics_settings_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lyrics,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.player_menu_lyrics_settings),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "${track.title} · $lyricsStatusLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.lyrics_sync_style_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.lyrics_sync_style_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        LyricsSyncStyleOptionPill(
                            icon = Icons.AutoMirrored.Rounded.FormatAlignLeft,
                            label = stringResource(R.string.lyrics_sync_style_phrase),
                            selected = lyricsSyncStyle == LyricsSyncStyle.PHRASE,
                            testTag = "lyrics_style_phrase_button",
                            onClick = { onSelectLyricsSyncStyle(LyricsSyncStyle.PHRASE) },
                            modifier = Modifier.weight(1f),
                        )
                        LyricsSyncStyleOptionPill(
                            icon = Icons.Rounded.TextFields,
                            label = stringResource(R.string.lyrics_sync_style_word),
                            selected = lyricsSyncStyle == LyricsSyncStyle.WORD,
                            testTag = "lyrics_style_word_button",
                            onClick = { onSelectLyricsSyncStyle(LyricsSyncStyle.WORD) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            LyricsSettingsActionCard(
                icon = Icons.Rounded.Edit,
                title = stringResource(R.string.lyrics_settings_edit_title),
                subtitle = stringResource(R.string.lyrics_settings_edit_subtitle),
                tint = MaterialTheme.colorScheme.primary,
                testTag = "lyrics_edit_button",
                onClick = {
                    onDismiss()
                    onOpenEditor()
                },
            )

            LyricsSettingsActionCard(
                icon = Icons.Rounded.ArrowCircleDown,
                title = stringResource(R.string.lyrics_settings_import_title),
                subtitle = stringResource(R.string.lyrics_settings_import_subtitle),
                tint = MaterialTheme.colorScheme.onSurface,
                testTag = "lyrics_import_button",
                onClick = {
                    onDismiss()
                    onImportLrcFile()
                },
            )

            LyricsSettingsActionCard(
                icon = Icons.Rounded.DeleteOutline,
                title = stringResource(R.string.lyrics_settings_delete_title),
                subtitle = stringResource(R.string.lyrics_settings_delete_subtitle),
                tint = if (hasLyrics) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                enabled = hasLyrics,
                testTag = "lyrics_delete_button",
                onClick = {
                    onDismiss()
                    onDeleteLyrics()
                },
            )
        }
    }
}

@Composable
private fun LyricsSyncStyleOptionPill(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun LyricsSettingsActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    testTag: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSleepTimerSheet(
    sleepTimer: SleepTimerState,
    onStartTimer: (minutes: Int, fadeOut: Boolean, finishSong: Boolean) -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var fadeOut by remember(sleepTimer.fadeOutBeforeStop) { mutableStateOf(sleepTimer.fadeOutBeforeStop) }
    var finishSong by remember(sleepTimer.finishCurrentSong) { mutableStateOf(sleepTimer.finishCurrentSong) }
    var customMinutesText by remember { mutableStateOf("45") }

    val presets = listOf(
        15 to stringResource(R.string.sleep_preset_15),
        20 to stringResource(R.string.sleep_preset_20),
        25 to stringResource(R.string.sleep_preset_25),
        60 to stringResource(R.string.sleep_preset_60),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("player_sleep_timer_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Alarm,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    text = stringResource(R.string.player_menu_sleep_timer),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (sleepTimer.isActive) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.sleep_timer_active_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = if (sleepTimer.remainingMs <= 0L && sleepTimer.finishCurrentSong) {
                                    stringResource(R.string.sleep_timer_finish_song_wait)
                                } else {
                                    formatSleepCountdown(sleepTimer.remainingMs)
                                },
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                onCancelTimer()
                                onDismiss()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("player_sleep_cancel_button"),
                        ) {
                            Text(stringResource(R.string.sleep_timer_cancel))
                        }
                    }
                }
            }

            presets.forEach { (minutes, label) ->
                val isSelected = sleepTimer.isActive && sleepTimer.totalMinutes == minutes
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 50.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            onStartTimer(minutes, fadeOut, finishSong)
                            onDismiss()
                        }
                        .testTag("player_sleep_preset_$minutes"),
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "$minutes min",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // Custom minutes row
            val parsedMinutes = customMinutesText.toIntOrNull()?.coerceIn(1, 180)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = customMinutesText,
                    onValueChange = { raw ->
                        customMinutesText = raw.filter { it.isDigit() }.take(3)
                    },
                    label = { Text(stringResource(R.string.sleep_custom_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        if (parsedMinutes != null) {
                            onStartTimer(parsedMinutes, fadeOut, finishSong)
                            onDismiss()
                        }
                    },
                    enabled = parsedMinutes != null,
                    modifier = Modifier.height(52.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(stringResource(R.string.sleep_custom_start))
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { fadeOut = !fadeOut },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.sleep_opt_fade_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = fadeOut, onCheckedChange = { fadeOut = it })
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { finishSong = !finishSong },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.sleep_opt_song_end_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = finishSong, onCheckedChange = { finishSong = it })
                    }
                }
            }
        }
    }
}

@Composable
fun RingtonePermissionDialog(
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = stringResource(R.string.ringtone_permission_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.ringtone_permission_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            Button(onClick = onOpenSettings) {
                Text(stringResource(R.string.ringtone_permission_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

private fun formatSleepCountdown(remainingMs: Long): String {
    val totalSec = (remainingMs / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
