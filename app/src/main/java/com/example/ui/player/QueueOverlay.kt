package com.example.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.example.R
import com.example.model.AudioTrack
import com.example.playback.PlaybackUiState
import com.example.ui.components.TrackArtwork
import kotlin.math.roundToInt

@Composable
fun QueueOverlay(
    expansionProgress: Float,
    playbackState: PlaybackUiState,
    knownLyricsUris: Set<String>,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (fromIndex: Int, toIndex: Int) -> Unit,
    onEditTransition: (trackA: AudioTrack, trackB: AudioTrack) -> Unit = { _, _ -> },
    onSelectRepeatMode: (Int) -> Unit,
    onShuffleQueue: () -> Unit,
    onDragDelta: (deltaYPx: Float, containerHeightPx: Float) -> Unit,
    onDragEnd: (velocityYPx: Float, containerHeightPx: Float) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clampedProgress = expansionProgress.coerceIn(0f, 1f)
    if (clampedProgress <= 0.004f) return

    BackHandler(enabled = clampedProgress > 0.2f, onBack = onDismiss)

    val listState = rememberLazyListState()
    val track = playbackState.currentTrack
    val progressFraction = if (playbackState.durationMs > 0L) {
        (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    LaunchedEffect(clampedProgress > 0.9f) {
        if (clampedProgress > 0.9f && playbackState.currentQueueIndex in playbackState.queue.indices) {
            val target = (playbackState.currentQueueIndex - 1).coerceAtLeast(0)
            listState.scrollToItem(target)
        }
    }

    val uniqueKeys = remember(playbackState.queue) {
        val counts = HashMap<String, Int>(playbackState.queue.size)
        playbackState.queue.map { item ->
            val nextCount = (counts[item.contentUri] ?: 0) + 1
            counts[item.contentUri] = nextCount
            "${item.contentUri}#$nextCount"
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val containerHeightPx = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
        val latestProgress by rememberUpdatedState(clampedProgress)

        // Dimmed backdrop behind the rising/falling Queue drawer
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f * clampedProgress)),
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
            // Top current-song mini header (swipe down anywhere here to close)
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
                    var isScrubbing by remember { mutableStateOf(false) }
                    var scrubFraction by remember { mutableFloatStateOf(0f) }
                    val displayedFraction = if (isScrubbing) scrubFraction else progressFraction
                    val durationMs = playbackState.durationMs
                    val latestDurationMs by rememberUpdatedState(durationMs)

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    if (latestDurationMs > 0L && size.width > 0) {
                                        val fraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        onSeekTo((fraction * latestDurationMs).toLong())
                                    }
                                }
                            }
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragStart = { startOffset ->
                                        if (latestDurationMs > 0L && size.width > 0) {
                                            isScrubbing = true
                                            scrubFraction = (startOffset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        }
                                    },
                                    onHorizontalDrag = { change, _ ->
                                        change.consume()
                                        if (latestDurationMs > 0L && size.width > 0) {
                                            scrubFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        }
                                    },
                                    onDragEnd = {
                                        if (isScrubbing && latestDurationMs > 0L) {
                                            onSeekTo((scrubFraction * latestDurationMs).toLong())
                                        }
                                        isScrubbing = false
                                    },
                                    onDragCancel = {
                                        isScrubbing = false
                                    },
                                )
                            }
                            .testTag("queue_mini_seekbar"),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        val thumbDiameter = if (isScrubbing) 16.dp else 13.dp
                        val thumbPx = with(LocalDensity.current) { thumbDiameter.toPx() }
                        val maxOffsetPx = (constraints.maxWidth.toFloat() - thumbPx).coerceAtLeast(0f)
                        val thumbOffsetX = (displayedFraction * maxOffsetPx).roundToInt()

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(displayedFraction)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }

                        Surface(
                            modifier = Modifier
                                .offset { IntOffset(thumbOffsetX, 0) }
                                .size(thumbDiameter)
                                .testTag("queue_mini_seek_thumb"),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            shadowElevation = 3.dp,
                            border = BorderStroke(
                                width = 1.5.dp,
                                color = MaterialTheme.colorScheme.background,
                            ),
                            content = {},
                        )
                    }
                }

                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("queue_play_pause_button"),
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

            // Rounded "Fila" sheet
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
                        // Top center down-chevron collapse handle
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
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
                                .testTag("queue_collapse_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.cd_collapse_player),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.size(30.dp),
                            )
                        }

                        // Sheet header: "Fila"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 22.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.queue_title),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }

                        if (playbackState.queue.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 32.dp)
                                    .padding(bottom = 96.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QueueMusic,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(44.dp),
                                )
                                Text(
                                    text = stringResource(R.string.queue_empty),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 10.dp),
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("queue_songs_list"),
                                contentPadding = PaddingValues(
                                    top = 4.dp,
                                    bottom = 112.dp,
                                ),
                            ) {
                                itemsIndexed(
                                    items = playbackState.queue,
                                    key = { idx, _ -> uniqueKeys.getOrElse(idx) { idx.toString() } },
                                ) { index, item ->
                                    val isCurrent = index == playbackState.currentQueueIndex
                                    val hasLyrics = item.contentUri in knownLyricsUris
                                    val nextTrack = playbackState.queue.getOrNull(index + 1)
                                    QueueTrackRow(
                                        track = item,
                                        index = index,
                                        queueSize = playbackState.queue.size,
                                        isCurrent = isCurrent,
                                        isPlaying = playbackState.isPlaying,
                                        hasLyrics = hasLyrics,
                                        onPlayClick = { onPlayQueueIndex(index) },
                                        onEditTransitionClick = if (nextTrack != null) {
                                            { onEditTransition(item, nextTrack) }
                                        } else {
                                            null
                                        },
                                        onMoveItem = onMoveQueueItem,
                                    )
                                }
                            }
                        }
                    }

                    // Bottom 3-pill playback mode bar: Repeat One | Repeat All | Shuffle Queue
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.92f),
                                        MaterialTheme.colorScheme.surfaceContainerLow,
                                    ),
                                ),
                            )
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val isRepeatOne = playbackState.repeatMode == Player.REPEAT_MODE_ONE
                            val isRepeatAll = playbackState.repeatMode == Player.REPEAT_MODE_ALL
                            val isShuffle = playbackState.shuffleEnabled

                            QueueModePillButton(
                                icon = Icons.Rounded.RepeatOne,
                                contentDescription = stringResource(R.string.cd_repeat_one),
                                isSelected = isRepeatOne,
                                testTag = "queue_repeat_one_button",
                                onClick = {
                                    onSelectRepeatMode(
                                        if (isRepeatOne) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE,
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )

                            QueueModePillButton(
                                icon = Icons.Rounded.Repeat,
                                contentDescription = stringResource(R.string.cd_repeat_all),
                                isSelected = isRepeatAll,
                                testTag = "queue_repeat_all_button",
                                onClick = {
                                    onSelectRepeatMode(
                                        if (isRepeatAll) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ALL,
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            )

                            QueueModePillButton(
                                icon = Icons.Rounded.Shuffle,
                                contentDescription = stringResource(R.string.cd_shuffle_queue),
                                isSelected = isShuffle,
                                testTag = "queue_shuffle_button",
                                onClick = onShuffleQueue,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueTrackRow(
    track: AudioTrack,
    index: Int,
    queueSize: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    hasLyrics: Boolean,
    onPlayClick: () -> Unit,
    onEditTransitionClick: (() -> Unit)? = null,
    onMoveItem: (fromIndex: Int, toIndex: Int) -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val rowHeightPx = with(density) { 68.dp.toPx() }
    val latestIndex by rememberUpdatedState(index)
    val latestSize by rememberUpdatedState(queueSize)
    var isDraggingRow by remember { mutableStateOf(false) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = if (isDraggingRow) dragOffsetY else 0f
                scaleX = if (isDraggingRow) 1.02f else 1f
                scaleY = if (isDraggingRow) 1.02f else 1f
            }
            .background(
                if (isCurrent) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                } else {
                    Color.Transparent
                },
            )
            .clickable(onClick = onPlayClick)
            .padding(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 8.dp)
            .testTag("queue_track_item_$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier.size(54.dp),
            contentAlignment = Alignment.Center,
        ) {
            TrackArtwork(
                albumArtUri = track.albumArtUri,
                title = track.title,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 11,
            )
            if (isCurrent) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color.Black.copy(alpha = 0.48f)),
                    contentAlignment = Alignment.Center,
                ) {
                    PlayingEqualizerBars(isPlaying = isPlaying)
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
                if (hasLyrics) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Color.Transparent,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.badge_lyrics),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                            ),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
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

        if (onEditTransitionClick != null) {
            IconButton(
                onClick = onEditTransitionClick,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("queue_edit_transition_$index"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = stringResource(R.string.cd_transition_edit),
                    tint = if (isCurrent) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    },
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .size(48.dp)
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            isDraggingRow = true
                            dragOffsetY = 0f
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            dragOffsetY += dragAmount
                            while (dragOffsetY >= rowHeightPx && latestIndex < latestSize - 1) {
                                val from = latestIndex
                                val to = from + 1
                                onMoveItem(from, to)
                                dragOffsetY -= rowHeightPx
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            while (dragOffsetY <= -rowHeightPx && latestIndex > 0) {
                                val from = latestIndex
                                val to = from - 1
                                onMoveItem(from, to)
                                dragOffsetY += rowHeightPx
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onDragEnd = {
                            isDraggingRow = false
                            dragOffsetY = 0f
                        },
                        onDragCancel = {
                            isDraggingRow = false
                            dragOffsetY = 0f
                        },
                    )
                }
                .testTag("queue_reorder_handle_$index"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.DragHandle,
                contentDescription = stringResource(R.string.cd_queue_reorder),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun PlayingEqualizerBars(isPlaying: Boolean) {
    val barHeights = if (isPlaying) {
        val infiniteTransition = rememberInfiniteTransition(label = "queue_eq_bars")
        val b1 by infiniteTransition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(420, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bar1",
        )
        val b2 by infiniteTransition.animateFloat(
            initialValue = 0.9f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(
                animation = tween(360, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bar2",
        )
        val b3 by infiniteTransition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(500, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bar3",
        )
        val b4 by infiniteTransition.animateFloat(
            initialValue = 0.75f,
            targetValue = 0.28f,
            animationSpec = infiniteRepeatable(
                animation = tween(390, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "bar4",
        )
        listOf(b1, b2, b3, b4)
    } else {
        listOf(0.35f, 0.55f, 0.4f, 0.3f)
    }

    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.height(18.dp),
    ) {
        barHeights.forEach { fraction ->
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight(fraction.coerceIn(0.22f, 1f))
                    .clip(CircleShape)
                    .background(Color.White),
            )
        }
    }
}

@Composable
private fun QueueModePillButton(
    icon: ImageVector,
    contentDescription: String,
    isSelected: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f)
        },
        animationSpec = tween(180),
        label = "queue_pill_bg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (isSelected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(180),
        label = "queue_pill_fg",
    )

    Surface(
        onClick = onClick,
        modifier = modifier
            .height(50.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        tonalElevation = if (isSelected) 4.dp else 0.dp,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = contentColor,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}
