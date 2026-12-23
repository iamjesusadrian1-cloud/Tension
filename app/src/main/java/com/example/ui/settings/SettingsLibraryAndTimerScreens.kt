package com.example.ui.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.AudioTrack
import com.example.model.NotificationSettingsState
import com.example.model.SleepTimerState
import com.example.model.TrashTrackItem
import com.example.platform.NotificationHelper
import com.example.ui.components.TrackArtwork
import java.util.Locale

@Composable
fun HiddenFilesSubScreen(
    hiddenTracks: List<AudioTrack>,
    onUnhideTrack: (String) -> Unit,
    onUnhideAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (hiddenTracks.isEmpty()) {
        SubScreenEmptyState(
            icon = Icons.Rounded.VisibilityOff,
            title = stringResource(R.string.hidden_empty_title),
            subtitle = stringResource(R.string.hidden_empty_subtitle),
            modifier = modifier,
        )
    } else {
        LazyColumn(
            modifier = modifier
                .widthIn(max = 700.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (hiddenTracks.size == 1) {
                            stringResource(R.string.settings_single_file_count)
                        } else {
                            stringResource(R.string.settings_files_count, hiddenTracks.size)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(
                        onClick = onUnhideAll,
                        modifier = Modifier.testTag("hidden_unhide_all_button"),
                    ) {
                        Text(stringResource(R.string.hidden_show_all))
                    }
                }
            }

            items(hiddenTracks, key = { it.contentUri }) { track ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TrackArtwork(
                            albumArtUri = track.albumArtUri,
                            title = track.title,
                            modifier = Modifier.size(48.dp),
                            cornerRadius = 10,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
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
                        OutlinedButton(
                            onClick = { onUnhideTrack(track.contentUri) },
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Visibility,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(stringResource(R.string.hidden_show_action))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TrashFilesSubScreen(
    trashTracks: List<TrashTrackItem>,
    onRestoreTrack: (String) -> Unit,
    onDeleteForever: (String) -> Unit,
    onEmptyTrash: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmEmpty by remember { mutableStateOf(false) }

    if (trashTracks.isEmpty()) {
        SubScreenEmptyState(
            icon = Icons.Rounded.DeleteOutline,
            title = stringResource(R.string.trash_empty_title),
            subtitle = stringResource(R.string.trash_empty_subtitle),
            modifier = modifier,
        )
    } else {
        LazyColumn(
            modifier = modifier
                .widthIn(max = 700.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.trash_banner_text),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { confirmEmpty = true },
                            modifier = Modifier.testTag("trash_empty_all_button"),
                        ) {
                            Text(
                                text = stringResource(R.string.trash_empty_all),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            items(trashTracks, key = { it.track.contentUri }) { item ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TrackArtwork(
                            albumArtUri = item.track.albumArtUri,
                            title = item.track.title,
                            modifier = Modifier.size(48.dp),
                            cornerRadius = 10,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.track.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.track.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (item.daysRemaining <= 1) {
                                    stringResource(R.string.trash_one_day_left)
                                } else {
                                    stringResource(R.string.trash_days_left, item.daysRemaining)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        IconButton(
                            onClick = { onRestoreTrack(item.track.contentUri) },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestoreFromTrash,
                                contentDescription = stringResource(R.string.trash_restore),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(
                            onClick = { onDeleteForever(item.track.contentUri) },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(R.string.trash_delete_forever),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = { Text(stringResource(R.string.trash_confirm_empty_title)) },
            text = { Text(stringResource(R.string.trash_confirm_empty_body, trashTracks.size)) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmEmpty = false
                        onEmptyTrash()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.trash_empty_all))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmEmpty = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
fun NotificationSettingsSubScreen(
    settings: NotificationSettingsState,
    onNotifyNewSongsChange: (Boolean) -> Unit,
    onNotifyPlaybackChange: (Boolean) -> Unit,
    onNotifySleepTimerChange: (Boolean) -> Unit,
    onNotifyBackupReminderChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        if (granted) {
            com.example.playback.PlaybackRuntime.onNotificationPermissionGranted(context)
        }
    }

    LazyColumn(
        modifier = modifier
            .widthIn(max = 700.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!hasPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = stringResource(R.string.notif_permission_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text = stringResource(R.string.notif_permission_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("notif_grant_permission_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(stringResource(R.string.notif_permission_button))
                        }
                    }
                }
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    SettingsSwitchItem(
                        icon = Icons.Rounded.MusicNote,
                        title = stringResource(R.string.notif_new_songs_pref_title),
                        subtitle = stringResource(R.string.notif_new_songs_pref_desc),
                        checked = settings.notifyNewSongs,
                        onCheckedChange = {
                            if (it && !hasPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            onNotifyNewSongsChange(it)
                        },
                        testTag = "notif_new_songs_switch",
                    )
                    SettingsSwitchItem(
                        icon = Icons.Rounded.Notifications,
                        title = stringResource(R.string.notif_playback_pref_title),
                        subtitle = stringResource(R.string.notif_playback_pref_desc),
                        checked = settings.notifyPlaybackStatus,
                        onCheckedChange = {
                            if (it && !hasPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            onNotifyPlaybackChange(it)
                        },
                        testTag = "notif_playback_switch",
                    )
                    SettingsSwitchItem(
                        icon = Icons.Rounded.Alarm,
                        title = stringResource(R.string.notif_sleep_pref_title),
                        subtitle = stringResource(R.string.notif_sleep_pref_desc),
                        checked = settings.notifySleepTimer,
                        onCheckedChange = onNotifySleepTimerChange,
                        testTag = "notif_sleep_switch",
                    )
                    SettingsSwitchItem(
                        icon = Icons.Rounded.CloudUpload,
                        title = stringResource(R.string.notif_backup_pref_title),
                        subtitle = stringResource(R.string.notif_backup_pref_desc),
                        checked = settings.notifyBackupReminder,
                        onCheckedChange = onNotifyBackupReminderChange,
                        testTag = "notif_backup_switch",
                    )
                }
            }
        }
    }
}

@Composable
fun SleepTimerSubScreen(
    sleepTimer: SleepTimerState,
    onStartTimer: (minutes: Int, fadeOut: Boolean, finishSong: Boolean) -> Unit,
    onCancelTimer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var fadeOut by remember(sleepTimer.fadeOutBeforeStop) { mutableStateOf(sleepTimer.fadeOutBeforeStop) }
    var finishSong by remember(sleepTimer.finishCurrentSong) { mutableStateOf(sleepTimer.finishCurrentSong) }
    var customMinutesText by remember { mutableStateOf("45") }

    val presets = listOf(
        15 to stringResource(R.string.sleep_preset_15),
        20 to stringResource(R.string.sleep_preset_20),
        25 to stringResource(R.string.sleep_preset_25),
        60 to stringResource(R.string.sleep_preset_60),
    )

    LazyColumn(
        modifier = modifier
            .widthIn(max = 700.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (sleepTimer.isActive) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.sleep_timer_active_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (sleepTimer.remainingMs <= 0L && sleepTimer.finishCurrentSong) {
                                stringResource(R.string.sleep_timer_finish_song_wait)
                            } else {
                                formatCountdown(sleepTimer.remainingMs)
                            },
                            style = MaterialTheme.typography.displaySmall.copy(fontSize = 36.sp),
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        OutlinedButton(
                            onClick = onCancelTimer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("sleep_cancel_button"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(stringResource(R.string.sleep_timer_cancel))
                        }
                    }
                }
            }
        }

        // Preset duration options: 15, 20, 25, 60 min
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presets.forEach { (minutes, label) ->
                        val isSelected = sleepTimer.isActive && sleepTimer.totalMinutes == minutes
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 50.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onStartTimer(minutes, fadeOut, finishSong) }
                                .testTag("sleep_preset_${minutes}"),
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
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
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Alarm,
                                        contentDescription = null,
                                        tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    text = "${minutes} min",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Custom timer minutes
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.sleep_custom_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = customMinutesText,
                            onValueChange = { input ->
                                customMinutesText = input.filter { it.isDigit() }.take(3)
                            },
                            label = { Text(stringResource(R.string.sleep_custom_hint)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("sleep_custom_input"),
                        )
                        val parsedMin = customMinutesText.toIntOrNull()?.coerceIn(1, 240)
                        Button(
                            onClick = {
                                if (parsedMin != null) {
                                    onStartTimer(parsedMin, fadeOut, finishSong)
                                }
                            },
                            enabled = parsedMin != null && parsedMin > 0,
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("sleep_custom_start_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(stringResource(R.string.sleep_custom_start))
                        }
                    }
                }
            }
        }

        // Behavior options
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    SettingsSwitchItem(
                        icon = Icons.Rounded.VolumeDown,
                        title = stringResource(R.string.sleep_opt_fade_title),
                        subtitle = stringResource(R.string.sleep_opt_fade_desc),
                        checked = fadeOut,
                        onCheckedChange = { fadeOut = it },
                        testTag = "sleep_fade_switch",
                    )
                    SettingsSwitchItem(
                        icon = Icons.Rounded.MusicNote,
                        title = stringResource(R.string.sleep_opt_song_end_title),
                        subtitle = stringResource(R.string.sleep_opt_song_end_desc),
                        checked = finishSong,
                        onCheckedChange = { finishSong = it },
                        testTag = "sleep_finish_song_switch",
                    )
                }
            }
        }
    }
}

@Composable
private fun SubScreenEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier.size(68.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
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

fun formatCountdown(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0L) {
        String.format(Locale.getDefault(), "%d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.getDefault(), "%02d:%02d", mins, secs)
    }
}
