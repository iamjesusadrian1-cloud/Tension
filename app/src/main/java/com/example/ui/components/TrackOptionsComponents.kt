package com.example.ui.components

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.TrackStatsEntity
import com.example.model.AudioTrack
import com.example.model.formatDuration
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackLongPressMenuSheet(
    track: AudioTrack,
    onDeleteToTrash: (AudioTrack) -> Unit,
    onRenameRequest: (AudioTrack) -> Unit,
    onChangeArtworkRequest: (AudioTrack) -> Unit = {},
    onHideTrack: (AudioTrack) -> Unit,
    onShowInfoRequest: (AudioTrack) -> Unit,
    onAddToPlaylist: (AudioTrack) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("track_long_press_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TrackArtwork(
                    albumArtUri = track.albumArtUri,
                    title = track.title,
                    modifier = Modifier.size(50.dp),
                    cornerRadius = 12,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${track.artist} · ${track.album}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            TrackContextActionRow(
                icon = Icons.Rounded.Edit,
                title = stringResource(R.string.track_action_rename),
                subtitle = stringResource(R.string.track_action_rename_desc),
                tint = MaterialTheme.colorScheme.primary,
                testTag = "track_menu_rename",
                onClick = {
                    onDismiss()
                    onRenameRequest(track)
                },
            )

            TrackContextActionRow(
                icon = Icons.Rounded.AddPhotoAlternate,
                title = stringResource(R.string.track_action_artwork),
                subtitle = stringResource(R.string.track_action_artwork_desc),
                tint = MaterialTheme.colorScheme.primary,
                testTag = "track_menu_artwork",
                onClick = {
                    onDismiss()
                    onChangeArtworkRequest(track)
                },
            )

            TrackContextActionRow(
                icon = Icons.Rounded.VisibilityOff,
                title = stringResource(R.string.track_action_hide),
                subtitle = stringResource(R.string.track_action_hide_desc),
                tint = MaterialTheme.colorScheme.primary,
                testTag = "track_menu_hide",
                onClick = {
                    onDismiss()
                    onHideTrack(track)
                },
            )

            TrackContextActionRow(
                icon = Icons.Rounded.Info,
                title = stringResource(R.string.track_action_info),
                subtitle = stringResource(R.string.track_action_info_desc),
                tint = MaterialTheme.colorScheme.primary,
                testTag = "track_menu_info",
                onClick = {
                    onDismiss()
                    onShowInfoRequest(track)
                },
            )

            TrackContextActionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                title = stringResource(R.string.action_add_to_playlist),
                subtitle = stringResource(R.string.track_action_playlist_desc),
                tint = MaterialTheme.colorScheme.onSurface,
                testTag = "track_menu_playlist",
                onClick = {
                    onDismiss()
                    onAddToPlaylist(track)
                },
            )

            TrackContextActionRow(
                icon = Icons.Rounded.DeleteOutline,
                title = stringResource(R.string.track_action_delete),
                subtitle = stringResource(R.string.track_action_delete_desc),
                tint = MaterialTheme.colorScheme.error,
                testTag = "track_menu_delete",
                onClick = {
                    onDismiss()
                    onDeleteToTrash(track)
                },
            )
        }
    }
}

@Composable
private fun TrackContextActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = tint.copy(alpha = 0.14f),
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (tint == MaterialTheme.colorScheme.error) tint else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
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
fun RenameTrackDialog(
    track: AudioTrack,
    onDismiss: () -> Unit,
    onConfirm: (newTitle: String, newArtist: String?, newArtworkUri: Uri?) -> Unit,
) {
    var titleText by remember(track) { mutableStateOf(track.title) }
    var artistText by remember(track) { mutableStateOf(track.artist) }
    var selectedArtworkUri by remember(track) { mutableStateOf<Uri?>(null) }

    val artworkPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { pickedUri ->
        if (pickedUri != null) {
            selectedArtworkUri = pickedUri
        }
    }

    val previewArtworkUri = selectedArtworkUri?.toString() ?: track.albumArtUri
    val hasChanges = titleText.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = stringResource(R.string.dialog_rename_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    TrackArtwork(
                        albumArtUri = previewArtworkUri,
                        title = titleText.ifBlank { track.title },
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                artworkPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            }
                            .testTag("rename_artwork_preview"),
                        cornerRadius = 14,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.dialog_artwork_label),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = {
                                artworkPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("rename_pick_artwork_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddPhotoAlternate,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = stringResource(
                                    if (selectedArtworkUri != null) {
                                        R.string.dialog_artwork_change
                                    } else {
                                        R.string.dialog_artwork_add
                                    },
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = stringResource(
                                if (selectedArtworkUri != null) {
                                    R.string.dialog_artwork_selected
                                } else {
                                    R.string.dialog_artwork_hint
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (selectedArtworkUri != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = { Text(stringResource(R.string.dialog_rename_song_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_title_input"),
                )
                OutlinedTextField(
                    value = artistText,
                    onValueChange = { artistText = it },
                    label = { Text(stringResource(R.string.dialog_rename_artist_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_artist_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (hasChanges) {
                        onConfirm(titleText, artistText, selectedArtworkUri)
                    }
                },
                enabled = hasChanges,
                modifier = Modifier.testTag("rename_confirm_button"),
            ) {
                Text(stringResource(R.string.lyrics_save))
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
fun TrackInfoDialog(
    track: AudioTrack,
    stats: TrackStatsEntity?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val fileInfo = remember(track.contentUri) { resolveTrackFileMetadata(context, track.contentUri) }
    val dateLabel = remember(track.dateAddedMs) {
        if (track.dateAddedMs > 0L) {
            SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(track.dateAddedMs))
        } else {
            "—"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = stringResource(R.string.dialog_info_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoLine(stringResource(R.string.info_label_title), track.title)
                InfoLine(stringResource(R.string.info_label_artist), track.artist)
                InfoLine(stringResource(R.string.info_label_album), track.album)
                InfoLine(stringResource(R.string.info_label_duration), formatDuration(track.durationMs))
                InfoLine(stringResource(R.string.info_label_file), fileInfo.displayName)
                InfoLine(stringResource(R.string.info_label_size), fileInfo.formattedSize)
                InfoLine(stringResource(R.string.info_label_added), dateLabel)
                InfoLine(
                    stringResource(R.string.info_label_plays),
                    "${stats?.playCount ?: 0} · ${(stats?.listenedMs ?: 0L) / 60_000L} min",
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("track_info_close_button"),
            ) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}

@Composable
private fun InfoLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
    }
}

private data class TrackFileMeta(
    val displayName: String,
    val formattedSize: String,
)

private fun resolveTrackFileMetadata(context: Context, contentUri: String): TrackFileMeta {
    val uri = Uri.parse(contentUri)
    if (uri.scheme == "file") {
        val path = uri.path.orEmpty()
        val file = File(path)
        val name = file.name.ifBlank { contentUri }
        val sizeStr = if (file.exists()) formatBytes(file.length()) else "—"
        return TrackFileMeta(name, sizeStr)
    }

    var name: String? = null
    var sizeBytes: Long? = null
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx)
                if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
            }
        }
    }
    return TrackFileMeta(
        displayName = name ?: uri.lastPathSegment ?: contentUri,
        formattedSize = sizeBytes?.let { formatBytes(it) } ?: "—",
    )
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.2f MB", mb)
    } else {
        String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    }
}
