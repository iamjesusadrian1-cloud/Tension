package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AudioTrack
import java.text.Normalizer
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val ALPHABET_INDEX_CHARS: List<Char> = ('A'..'Z').toList() + '#'
private val CONDENSED_ALPHABET_CHARS: List<Char> = listOf(
    'A', 'C', 'E', 'G', 'I', 'K', 'M', 'O', 'Q', 'S', 'U', 'W', 'Z', '#',
)

/**
 * Determines whether the right-side fast scroller should be displayed for a song list.
 */
@Composable
fun rememberShouldShowFastScroller(
    trackCount: Int,
    listState: LazyListState,
): Boolean {
    return remember(trackCount, listState) {
        derivedStateOf {
            trackCount >= 15 ||
                (trackCount >= 12 && (listState.canScrollForward || listState.canScrollBackward))
        }
    }.value
}

/**
 * Middle-right fast scroller for song lists:
 * - When [isAlphabetical] is true (A–Z order), renders an interactive alphabet rail with a floating letter bubble.
 * - Otherwise, renders a sleek draggable vertical slider bar without letters.
 */
@Composable
fun SongFastScroller(
    tracks: List<AudioTrack>,
    listState: LazyListState,
    isAlphabetical: Boolean,
    modifier: Modifier = Modifier,
    headerItemCount: Int = 0,
) {
    if (tracks.isEmpty()) return

    var isScrollerDragging by remember { mutableStateOf(false) }
    var isScrollerVisible by remember { mutableStateOf(false) }

    LaunchedEffect(listState.isScrollInProgress, isScrollerDragging) {
        if (listState.isScrollInProgress || isScrollerDragging) {
            isScrollerVisible = true
        } else if (isScrollerVisible) {
            delay(1600L)
            isScrollerVisible = false
        }
    }

    AnimatedVisibility(
        visible = isScrollerVisible,
        enter = fadeIn(animationSpec = tween(160)),
        exit = fadeOut(animationSpec = tween(180)),
        modifier = modifier,
    ) {
        if (isAlphabetical) {
            AlphabetFastScroller(
                tracks = tracks,
                listState = listState,
                headerItemCount = headerItemCount,
                isDragging = isScrollerDragging,
                onDraggingChange = { isScrollerDragging = it },
            )
        } else {
            ThumbSliderFastScroller(
                tracksCount = tracks.size,
                listState = listState,
                headerItemCount = headerItemCount,
                isDragging = isScrollerDragging,
                onDraggingChange = { isScrollerDragging = it },
            )
        }
    }
}

@Composable
private fun AlphabetFastScroller(
    tracks: List<AudioTrack>,
    listState: LazyListState,
    headerItemCount: Int,
    isDragging: Boolean,
    onDraggingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val trackBuckets = remember(tracks) {
        tracks.map { resolveAlphabetBucket(it.title) }
    }

    val letterIndexMap = remember(trackBuckets) {
        buildMap<Char, Int> {
            trackBuckets.forEachIndexed { index, bucket ->
                if (!containsKey(bucket)) {
                    put(bucket, index)
                }
            }
        }
    }

    val currentVisibleLetter by remember(trackBuckets, listState, headerItemCount) {
        derivedStateOf {
            val idx = (listState.firstVisibleItemIndex - headerItemCount)
                .coerceIn(0, trackBuckets.lastIndex)
            trackBuckets[idx]
        }
    }

    var draggedLetter by remember { mutableStateOf<Char?>(null) }

    val activeLetter = draggedLetter ?: currentVisibleLetter

    BoxWithConstraints(
        modifier = modifier.testTag("song_fast_scroller_alphabet"),
        contentAlignment = Alignment.CenterEnd,
    ) {
        val displayChars = remember(maxHeight) {
            when {
                maxHeight >= 350.dp -> ALPHABET_INDEX_CHARS
                maxHeight >= 210.dp -> CONDENSED_ALPHABET_CHARS
                else -> listOf('A', 'E', 'I', 'M', 'Q', 'U', 'Z', '#')
            }
        }
        val latestDisplayChars by rememberUpdatedState(displayChars)
        val latestLetterMap by rememberUpdatedState(letterIndexMap)
        val latestTracksSize by rememberUpdatedState(tracks.size)
        var railHeightPx by remember { mutableStateOf(0) }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AnimatedVisibility(
                visible = isDragging && draggedLetter != null,
                enter = fadeIn() + scaleIn(initialScale = 0.8f),
                exit = fadeOut() + scaleOut(targetScale = 0.8f),
            ) {
                Surface(
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("fast_scroller_letter_bubble"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    shadowElevation = 8.dp,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = (draggedLetter ?: 'A').toString(),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }

            // Wide touch zone (~48.dp) on the right while keeping the visual pill compact
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .padding(vertical = 4.dp)
                    .onSizeChanged { railHeightPx = it.height }
                    .pointerInput(tracks, headerItemCount) {
                        fun handleTouchY(yPos: Float) {
                            val chars = latestDisplayChars
                            val h = railHeightPx.coerceAtLeast(1)
                            val fraction = (yPos / h.toFloat()).coerceIn(0f, 1f)
                            val charIdx = (fraction * (chars.size - 1)).roundToInt()
                                .coerceIn(0, chars.lastIndex)
                            val pickedChar = chars[charIdx]

                            if (draggedLetter != pickedChar) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            draggedLetter = pickedChar

                            val targetTrackIndex = findNearestTrackIndex(
                                targetChar = pickedChar,
                                letterMap = latestLetterMap,
                                totalTracks = latestTracksSize,
                            )
                            coroutineScope.launch {
                                listState.scrollToItem(targetTrackIndex + headerItemCount)
                            }
                        }

                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            onDraggingChange(true)
                            handleTouchY(down.position.y)
                            drag(down.id) { change ->
                                change.consume()
                                handleTouchY(change.position.y)
                            }
                            onDraggingChange(false)
                            draggedLetter = null
                        }
                    },
                contentAlignment = Alignment.CenterEnd,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                        alpha = if (isDragging) 0.94f else 0.78f,
                    ),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isDragging) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        },
                    ),
                    shadowElevation = if (isDragging) 6.dp else 2.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        val primaryColor = MaterialTheme.colorScheme.primary
                        val onSurfaceColor = MaterialTheme.colorScheme.onSurface
                        val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                        displayChars.forEach { letter ->
                            val isSelected = letter == activeLetter
                            val hasTracks = letter in letterIndexMap
                            val textColor = when {
                                isSelected -> primaryColor
                                hasTracks -> onSurfaceColor
                                else -> mutedColor
                            }
                            Text(
                                text = letter.toString(),
                                fontSize = if (displayChars.size > 20) 9.5.sp else 11.sp,
                                lineHeight = if (displayChars.size > 20) 11.sp else 13.sp,
                                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Bold,
                                color = textColor,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThumbSliderFastScroller(
    tracksCount: Int,
    listState: LazyListState,
    headerItemCount: Int,
    isDragging: Boolean,
    onDraggingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current

    var dragFraction by remember { mutableFloatStateOf(0f) }

    val scrollFraction by remember(tracksCount, listState, headerItemCount) {
        derivedStateOf {
            when {
                !listState.canScrollBackward -> 0f
                !listState.canScrollForward -> 1f
                else -> {
                    val layoutInfo = listState.layoutInfo
                    val totalItems = (layoutInfo.totalItemsCount - headerItemCount).coerceAtLeast(1)
                    val visibleCount = layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
                    val maxFirstIndex = (totalItems - visibleCount).coerceAtLeast(1)
                    val firstSongIndex = (listState.firstVisibleItemIndex - headerItemCount).coerceAtLeast(0)
                    (firstSongIndex.toFloat() / maxFirstIndex.toFloat()).coerceIn(0f, 1f)
                }
            }
        }
    }

    val effectiveFraction = if (isDragging) dragFraction else scrollFraction
    val thumbWidth by animateDpAsState(
        targetValue = if (isDragging) 11.dp else 7.dp,
        label = "slider_thumb_width",
    )
    val trackWidth by animateDpAsState(
        targetValue = if (isDragging) 12.dp else 8.dp,
        label = "slider_track_width",
    )

    BoxWithConstraints(
        modifier = modifier.testTag("song_fast_scroller_slider"),
        contentAlignment = Alignment.CenterEnd,
    ) {
        val trackHeightDp = (maxHeight * 0.56f).coerceIn(48.dp, 260.dp)
        val thumbHeightDp = 46.dp.coerceAtMost(trackHeightDp * 0.5f)
        val trackHeightPx = with(density) { trackHeightDp.toPx() }
        val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
        val maxThumbTravelPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
        val latestTracksCount by rememberUpdatedState(tracksCount)

        // Wide invisible touch target (~48.dp) wrapping the visual track + thumb
        Box(
            modifier = Modifier
                .width(48.dp)
                .height(trackHeightDp)
                .pointerInput(tracksCount, headerItemCount) {
                    fun handleTouchY(yPos: Float) {
                        val fraction = (yPos / trackHeightPx).coerceIn(0f, 1f)
                        dragFraction = fraction
                        val lastTrackIdx = (latestTracksCount - 1).coerceAtLeast(0)
                        val targetIndex = (fraction * lastTrackIdx).roundToInt() + headerItemCount
                        coroutineScope.launch {
                            listState.scrollToItem(targetIndex)
                        }
                    }

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        onDraggingChange(true)
                        handleTouchY(down.position.y)
                        drag(down.id) { change ->
                            change.consume()
                            handleTouchY(change.position.y)
                        }
                        onDraggingChange(false)
                    }
                },
            contentAlignment = Alignment.TopEnd,
        ) {
            // Subtle vertical track rail
            Box(
                modifier = Modifier
                    .padding(end = 6.dp)
                    .width(trackWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                            alpha = if (isDragging) 0.9f else 0.65f,
                        ),
                    ),
            )

            // Draggable capsule thumb
            Box(
                modifier = Modifier
                    .padding(end = 6.dp)
                    .offset {
                        IntOffset(
                            x = 0,
                            y = (effectiveFraction * maxThumbTravelPx).roundToInt(),
                        )
                    }
                    .width(thumbWidth)
                    .height(thumbHeightDp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        if (isDragging) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.82f)
                        },
                    ),
            )
        }
    }
}

private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")

private fun resolveAlphabetBucket(title: String): Char {
    val trimmed = title.trim()
    if (trimmed.isEmpty()) return '#'
    val normalized = Normalizer.normalize(trimmed.substring(0, 1), Normalizer.Form.NFD)
        .replace(COMBINING_MARKS_REGEX, "")
    val ch = normalized.firstOrNull()?.uppercaseChar() ?: '#'
    return if (ch in 'A'..'Z') ch else '#'
}

private fun findNearestTrackIndex(
    targetChar: Char,
    letterMap: Map<Char, Int>,
    totalTracks: Int,
): Int {
    letterMap[targetChar]?.let { return it }
    if (totalTracks <= 0) return 0

    val targetPos = ALPHABET_INDEX_CHARS.indexOf(targetChar).coerceAtLeast(0)
    // Prefer the closest following letter that exists, otherwise the closest preceding letter
    for (i in targetPos until ALPHABET_INDEX_CHARS.size) {
        letterMap[ALPHABET_INDEX_CHARS[i]]?.let { return it }
    }
    for (i in targetPos downTo 0) {
        letterMap[ALPHABET_INDEX_CHARS[i]]?.let { return it }
    }
    return 0
}
