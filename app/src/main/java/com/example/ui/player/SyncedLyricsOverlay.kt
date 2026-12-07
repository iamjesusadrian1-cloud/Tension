package com.example.ui.player

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowCircleDown
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.lyrics.TrackLyricsData
import com.example.playback.PlaybackUiState
import com.example.ui.components.TrackArtwork

@Composable
fun SyncedLyricsOverlay(
    expansionProgress: Float,
    playbackState: PlaybackUiState,
    lyricsData: TrackLyricsData,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSaveLyrics: (String) -> Unit,
    onDeleteLyrics: () -> Unit,
    onImportLyricsError: () -> Unit,
    onDragDelta: (deltaYPx: Float, containerHeightPx: Float) -> Unit,
    onDragEnd: (velocityYPx: Float, containerHeightPx: Float) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var showEditDialog by remember { mutableStateOf(false) }

    val importLrcLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val imported = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!imported.isNullOrBlank()) {
                onSaveLyrics(imported)
            } else {
                onImportLyricsError()
            }
        }
    }

    val clampedProgress = expansionProgress.coerceIn(0f, 1f)
    if (clampedProgress > 0.004f) {
        BackHandler(enabled = clampedProgress > 0.2f, onBack = onDismiss)

        val track = playbackState.currentTrack
        val progressFraction = if (playbackState.durationMs > 0L) {
            (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        val activeIndex by remember(lyricsData, playbackState.positionMs) {
            derivedStateOf {
                if (!lyricsData.isSynced || lyricsData.lines.isEmpty()) {
                    -1
                } else {
                    val pos = playbackState.positionMs
                    var idx = -1
                    for (i in lyricsData.lines.indices) {
                        val ts = lyricsData.lines[i].timestampMs ?: continue
                        if (ts <= pos) {
                            idx = i
                        } else {
                            break
                        }
                    }
                    idx
                }
            }
        }

        val listState = rememberLazyListState()
        LaunchedEffect(activeIndex, lyricsData.isSynced) {
            if (lyricsData.isSynced && activeIndex >= 0 && activeIndex < lyricsData.lines.size) {
                val target = (activeIndex - 2).coerceAtLeast(0)
                listState.animateScrollToItem(target)
            }
        }

        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val containerHeightPx = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
            val latestProgress by rememberUpdatedState(clampedProgress)

            // Dimmed scrim behind the rising/falling lyrics overlay
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f * clampedProgress)),
            )

            val cornerRadiusDp = ((1f - clampedProgress) * 28f).dp

            val nestedScrollConnection = remember(containerHeightPx) {
                var isPullingSheet = false
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (source == NestedScrollSource.UserInput && (isPullingSheet || latestProgress < 0.995f)) {
                            onDragDelta(available.y, containerHeightPx)
                            return Offset(0f, available.y)
                        }
                        return Offset.Zero
                    }

                    override fun onPostScroll(
                        consumed: Offset,
                        available: Offset,
                        source: NestedScrollSource,
                    ): Offset {
                        if (source == NestedScrollSource.UserInput && available.y > 0f) {
                            isPullingSheet = true
                            onDragDelta(available.y, containerHeightPx)
                            return Offset(0f, available.y)
                        }
                        return Offset.Zero
                    }

                    override suspend fun onPreFling(available: Velocity): Velocity {
                        if (isPullingSheet || latestProgress < 0.995f) {
                            isPullingSheet = false
                            onDragEnd(available.y, containerHeightPx)
                            return available
                        }
                        return Velocity.Zero
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = (1f - clampedProgress) * containerHeightPx
                    }
                    .clip(RoundedCornerShape(topStart = cornerRadiusDp, topEnd = cornerRadiusDp))
                    .background(MaterialTheme.colorScheme.background)
                    .statusBarsPadding(),
            ) {
                // Top compact mini-header (swipe down anywhere here to dismiss interactively)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(containerHeightPx) {
                            val tracker = VelocityTracker()
                            detectVerticalDragGestures(
                                onDragStart = { tracker.resetTracking() },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    onDragDelta(dragAmount, containerHeightPx)
                                },
                                onDragEnd = {
                                    onDragEnd(tracker.calculateVelocity().y, containerHeightPx)
                                },
                                onDragCancel = {
                                    onDragEnd(0f, containerHeightPx)
                                },
                            )
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    TrackArtwork(
                        albumArtUri = track?.albumArtUri,
                        title = track?.title ?: "",
                        modifier = Modifier.size(56.dp),
                        cornerRadius = 12,
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = track?.title ?: "",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = track?.artist ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(progressFraction)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }

                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("lyrics_play_pause_button"),
                    ) {
                        Icon(
                            imageVector = if (playbackState.isPlaying) {
                                Icons.Rounded.Pause
                            } else {
                                Icons.Rounded.PlayArrow
                            },
                            contentDescription = stringResource(
                                if (playbackState.isPlaying) R.string.cd_pause else R.string.cd_play,
                            ),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }

                // Large Rounded Lyrics Card
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f)
                        .nestedScroll(nestedScrollConnection),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    ),
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Top center collapse chevron + vertical drag handle
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .pointerInput(containerHeightPx) {
                                        val tracker = VelocityTracker()
                                        detectVerticalDragGestures(
                                            onDragStart = { tracker.resetTracking() },
                                            onVerticalDrag = { change, dragAmount ->
                                                change.consume()
                                                tracker.addPosition(change.uptimeMillis, change.position)
                                                onDragDelta(dragAmount, containerHeightPx)
                                            },
                                            onDragEnd = {
                                                onDragEnd(tracker.calculateVelocity().y, containerHeightPx)
                                            },
                                            onDragCancel = {
                                                onDragEnd(0f, containerHeightPx)
                                            },
                                        )
                                    }
                                    .clickable(onClick = onDismiss)
                                    .testTag("lyrics_collapse_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = stringResource(R.string.cd_collapse_player),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(30.dp),
                                )
                            }

                            if (lyricsData.lines.isEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(containerHeightPx) {
                                            val tracker = VelocityTracker()
                                            detectVerticalDragGestures(
                                                onDragStart = { tracker.resetTracking() },
                                                onVerticalDrag = { change, dragAmount ->
                                                    change.consume()
                                                    tracker.addPosition(change.uptimeMillis, change.position)
                                                    onDragDelta(dragAmount, containerHeightPx)
                                                },
                                                onDragEnd = {
                                                    onDragEnd(tracker.calculateVelocity().y, containerHeightPx)
                                                },
                                                onDragCancel = {
                                                    onDragEnd(0f, containerHeightPx)
                                                },
                                            )
                                        }
                                        .padding(horizontal = 32.dp)
                                        .padding(bottom = 84.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(44.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.lyrics_empty_hint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(top = 12.dp),
                                    )
                                }
                            } else {
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("synced_lyrics_list"),
                                    contentPadding = PaddingValues(
                                        start = 24.dp,
                                        end = 24.dp,
                                        top = 4.dp,
                                        bottom = 112.dp,
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(18.dp),
                                ) {
                                    itemsIndexed(lyricsData.lines) { index, line ->
                                        val isActive = if (lyricsData.isSynced) {
                                            index == activeIndex
                                        } else {
                                            true
                                        }
                                        val textColor by animateColorAsState(
                                            targetValue = when {
                                                !lyricsData.isSynced -> MaterialTheme.colorScheme.onBackground.copy(alpha = 0.9f)
                                                isActive -> MaterialTheme.colorScheme.onBackground
                                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
                                            },
                                            animationSpec = tween(220),
                                            label = "lyric_line_color",
                                        )

                                        Text(
                                            text = line.text,
                                            style = MaterialTheme.typography.headlineSmall.copy(
                                                fontSize = if (isActive && lyricsData.isSynced) 24.sp else 22.sp,
                                                lineHeight = 31.sp,
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            color = textColor,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable(enabled = line.timestampMs != null) {
                                                    line.timestampMs?.let(onSeekTo)
                                                }
                                                .padding(vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                        }

                        // Bottom-right floating action pill: [Import LRC] [Edit] [Delete]
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .navigationBarsPadding()
                                .padding(end = 20.dp, bottom = 18.dp)
                                .testTag("lyrics_actions_pill"),
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.96f),
                            tonalElevation = 8.dp,
                            shadowElevation = 10.dp,
                            border = BorderStroke(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                            ),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = {
                                        importLrcLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("lyrics_import_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowCircleDown,
                                        contentDescription = stringResource(R.string.cd_import_lrc),
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                IconButton(
                                    onClick = { showEditDialog = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("lyrics_edit_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = stringResource(R.string.cd_edit_lyrics),
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                IconButton(
                                    onClick = onDeleteLyrics,
                                    enabled = lyricsData.lines.isNotEmpty() || lyricsData.isUserSaved,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("lyrics_delete_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.cd_delete_lyrics),
                                        tint = if (lyricsData.lines.isNotEmpty() || lyricsData.isUserSaved) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditDialog) {
        EditLyricsDialog(
            initialText = lyricsData.rawText,
            onDismiss = { showEditDialog = false },
            onSave = { newText ->
                onSaveLyrics(newText)
                showEditDialog = false
            },
        )
    }
}

@Composable
private fun EditLyricsDialog(
    initialText: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draft by remember(initialText) { mutableStateOf(initialText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = stringResource(R.string.lyrics_edit_title),
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(stringResource(R.string.lyrics_edit_hint)) },
                minLines = 6,
                maxLines = 12,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lyrics_edit_input"),
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(draft) },
                enabled = draft.isNotBlank(),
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
