package com.example.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.lyrics.TrackLyricsData
import com.example.model.AudioTrack
import com.example.model.LyricsSyncStyle
import com.example.model.formatDuration
import com.example.playback.PlaybackUiState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.TrackArtwork
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@Composable
fun SyncedLyricsOverlay(
    expansionProgress: Float,
    playbackState: PlaybackUiState,
    positionMsFlow: StateFlow<Long> = remember { MutableStateFlow(playbackState.positionMs) },
    lyricsData: TrackLyricsData,
    isFavorite: Boolean,
    gradTop: Color,
    gradMid: Color,
    gradBot: Color,
    onTogglePlayPause: () -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onDragDelta: (deltaYPx: Float, containerHeightPx: Float) -> Unit,
    onDragEnd: (velocityYPx: Float, containerHeightPx: Float) -> Unit,
    onDismiss: () -> Unit,
    lyricsSyncStyle: LyricsSyncStyle = LyricsSyncStyle.PHRASE,
    modifier: Modifier = Modifier,
) {
    val clampedProgress = expansionProgress.coerceIn(0f, 1f)
    if (clampedProgress > 0.004f) {
        BackHandler(enabled = clampedProgress > 0.2f, onBack = onDismiss)

        val track = playbackState.currentTrack
        val totalDuration = playbackState.durationMs.coerceAtLeast(1L)

        val livePositionMs by positionMsFlow.collectAsStateWithLifecycle()

        // Smooth 60fps position interpolation only when word-by-word sweep is active
        var smoothPositionMs by remember { mutableLongStateOf(livePositionMs) }
        val needsFrameClock = playbackState.isPlaying &&
            lyricsData.isSynced &&
            lyricsSyncStyle == LyricsSyncStyle.WORD
        LaunchedEffect(
            livePositionMs,
            needsFrameClock,
            playbackState.playbackSpeed,
            track?.contentUri,
        ) {
            smoothPositionMs = livePositionMs
            if (needsFrameClock) {
                val basePosition = livePositionMs
                var startFrameMs = -1L
                while (true) {
                    withFrameMillis { frameMs ->
                        if (startFrameMs < 0L) {
                            startFrameMs = frameMs
                        }
                        val deltaMs = ((frameMs - startFrameMs) * playbackState.playbackSpeed).toLong()
                        smoothPositionMs = (basePosition + deltaMs).coerceIn(0L, totalDuration)
                    }
                }
            }
        }

        // Temporary bottom playback controls overlay (toggled on tap or manual scroll)
        var showControls by remember { mutableStateOf(false) }
        var isDraggingSlider by remember { mutableStateOf(false) }
        var sliderDragValue by remember { mutableFloatStateOf(0f) }
        var controlsInteractionTick by remember { mutableIntStateOf(0) }

        LaunchedEffect(showControls, isDraggingSlider, controlsInteractionTick) {
            if (showControls && !isDraggingSlider) {
                delay(3800L)
                showControls = false
            }
        }

        val effectivePositionMs = if (isDraggingSlider) sliderDragValue.toLong() else smoothPositionMs
        val currentTimeSec = effectivePositionMs / 1000.0

        val activeIndex by remember(lyricsData, currentTimeSec) {
            derivedStateOf {
                if (!lyricsData.isSynced || lyricsData.lines.isEmpty()) {
                    -1
                } else {
                    var idx = -1
                    for (i in lyricsData.lines.indices) {
                        val lineSec = lyricsData.lines[i].timeSeconds ?: continue
                        if (lineSec <= currentTimeSec) {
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
        var isProgrammaticScroll by remember { mutableStateOf(false) }
        var lastUserScrollMs by remember { mutableLongStateOf(0L) }

        LaunchedEffect(listState) {
            snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
                if (scrolling && !isProgrammaticScroll) {
                    lastUserScrollMs = System.currentTimeMillis()
                }
            }
        }

        LaunchedEffect(activeIndex, lyricsData.isSynced, track?.contentUri) {
            if (!lyricsData.isSynced || activeIndex !in lyricsData.lines.indices) return@LaunchedEffect
            val sinceUserScroll = System.currentTimeMillis() - lastUserScrollMs
            if (listState.isScrollInProgress || (lastUserScrollMs > 0L && sinceUserScroll < 2800L)) {
                return@LaunchedEffect
            }
            isProgrammaticScroll = true
            try {
                val visibleItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex }
                if (visibleItem != null) {
                    val viewportCenter = (listState.layoutInfo.viewportStartOffset + listState.layoutInfo.viewportEndOffset) / 2
                    val itemCenter = visibleItem.offset + visibleItem.size / 2
                    val delta = (itemCenter - viewportCenter).toFloat()
                    if (abs(delta) > 2f) {
                        listState.animateScrollBy(
                            value = delta,
                            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                        )
                    }
                } else {
                    listState.animateScrollToItem(activeIndex)
                    val settledItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex }
                    if (settledItem != null) {
                        val viewportCenter = (listState.layoutInfo.viewportStartOffset + listState.layoutInfo.viewportEndOffset) / 2
                        val itemCenter = settledItem.offset + settledItem.size / 2
                        val delta = (itemCenter - viewportCenter).toFloat()
                        if (abs(delta) > 2f) {
                            listState.animateScrollBy(
                                value = delta,
                                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                            )
                        }
                    }
                }
            } finally {
                isProgrammaticScroll = false
            }
        }

        val nextTrack = remember(playbackState.queue, playbackState.currentQueueIndex) {
            val nextIdx = playbackState.currentQueueIndex + 1
            if (nextIdx in playbackState.queue.indices) playbackState.queue[nextIdx] else null
        }

        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val containerHeightPx = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
            val latestProgress by rememberUpdatedState(clampedProgress)
            val cornerRadiusDp = ((1f - clampedProgress) * 28f).dp

            val nestedScrollConnection = remember(containerHeightPx) {
                var isPullingSheet = false
                object : NestedScrollConnection {
                    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                        if (source == NestedScrollSource.UserInput) {
                            if (!showControls) {
                                showControls = true
                            }
                            controlsInteractionTick++
                        }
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

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = (1f - clampedProgress) * containerHeightPx
                    }
                    .clip(RoundedCornerShape(topStart = cornerRadiusDp, topEnd = cornerRadiusDp))
                    .background(
                        brush = Brush.verticalGradient(
                            colors = listOf(gradTop, gradMid, gradBot),
                        ),
                    )
                    .background(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                gradMid.copy(alpha = 0.36f),
                                Color.Transparent,
                                gradTop.copy(alpha = 0.28f),
                            ),
                        ),
                    )
                    .background(
                        brush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.00f to Color.Black.copy(alpha = 0.22f),
                                0.55f to Color.Black.copy(alpha = 0.30f),
                                1.00f to Color.Black.copy(alpha = 0.44f),
                            ),
                        ),
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Top slim handle + compact song header (swipe down to collapse)
                    Column(
                        modifier = Modifier
                            .widthIn(max = 600.dp)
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
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onDismiss,
                            )
                            .padding(top = 10.dp, bottom = 8.dp, start = 20.dp, end = 20.dp)
                            .testTag("lyrics_collapse_button"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(38.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.38f)),
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            TrackArtwork(
                                albumArtUri = track?.albumArtUri,
                                title = track?.title ?: "",
                                modifier = Modifier.size(46.dp),
                                cornerRadius = 10,
                            )

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = track?.title ?: "",
                                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = track?.artist ?: "",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Full-bleed lyrics body with soft top & bottom edge fade
                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 600.dp)
                            .fillMaxWidth()
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onTap = {
                                        showControls = !showControls
                                        controlsInteractionTick++
                                    },
                                )
                            }
                            .nestedScroll(nestedScrollConnection),
                    ) {
                        val lyricsViewportHeight = maxHeight
                        val distantBlurDp = with(density) { 1f.toDp() }

                        if (lyricsData.lines.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 32.dp)
                                    .padding(bottom = 84.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                if (lyricsData.isLoading) {
                                    CircularProgressIndicator(
                                        color = Color.White.copy(alpha = 0.85f),
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(26.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.lyrics_loading_hint),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White.copy(alpha = 0.68f),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(top = 12.dp),
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.72f),
                                        modifier = Modifier.size(40.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.lyrics_empty_hint),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = Color.White.copy(alpha = 0.68f),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(top = 12.dp),
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                    .drawWithContent {
                                        drawContent()
                                        drawRect(
                                            brush = Brush.verticalGradient(
                                                0.00f to Color.Transparent,
                                                0.07f to Color.Black,
                                                0.88f to Color.Black,
                                                1.00f to Color.Transparent,
                                            ),
                                            blendMode = BlendMode.DstIn,
                                        )
                                    }
                                    .testTag("synced_lyrics_list"),
                                contentPadding = PaddingValues(
                                    start = 24.dp,
                                    end = 24.dp,
                                    top = (lyricsViewportHeight * 0.34f).coerceAtLeast(32.dp),
                                    bottom = (lyricsViewportHeight * 0.44f).coerceAtLeast(160.dp),
                                ),
                                verticalArrangement = Arrangement.spacedBy(22.dp),
                            ) {
                                itemsIndexed(
                                    items = lyricsData.lines,
                                    key = { index, line -> "${index}_${line.timestampMs ?: -1L}" },
                                    contentType = { _, _ -> "lyric_line" },
                                ) { index, line ->
                                    val isActive = lyricsData.isSynced && index == activeIndex
                                    val useWordMode = lyricsSyncStyle == LyricsSyncStyle.WORD

                                    if (isActive && useWordMode) {
                                        val lineStartSec = line.timeSeconds ?: 0.0
                                        val nextSec = lyricsData.lines.getOrNull(index + 1)?.timeSeconds
                                        val totalSec = totalDuration / 1000.0
                                        val lineEndSec = (nextSec ?: totalSec.coerceAtLeast(lineStartSec + 3.5))
                                            .coerceAtLeast(lineStartSec + 0.35)
                                        val progressFraction = ((currentTimeSec - lineStartSec) /
                                            (lineEndSec - lineStartSec)).toFloat().coerceIn(0f, 1f)

                                        val annotated = remember(line.text, progressFraction) {
                                            buildWordHighlightLyrics(
                                                text = line.text,
                                                progress = progressFraction,
                                            )
                                        }

                                        Text(
                                            text = annotated,
                                            style = MaterialTheme.typography.headlineSmall.copy(
                                                fontSize = 27.sp,
                                                lineHeight = 36.sp,
                                            ),
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable(enabled = line.timestampMs != null) {
                                                    lastUserScrollMs = 0L
                                                    line.timestampMs?.let(onSeekTo)
                                                }
                                                .padding(vertical = 2.dp),
                                        )
                                    } else {
                                        val distance = if (activeIndex >= 0) abs(index - activeIndex) else (index + 1)
                                        val targetAlpha = when {
                                            !lyricsData.isSynced -> 0.88f
                                            isActive -> 1.0f
                                            distance <= 1 -> 0.44f
                                            else -> 0.32f
                                        }
                                        val targetScale = when {
                                            !lyricsData.isSynced -> 1.0f
                                            isActive -> 1.0f
                                            else -> 0.94f
                                        }
                                        val blurRadius = if (
                                            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                                            lyricsData.isSynced && !isActive && distance >= 2
                                        ) {
                                            distantBlurDp
                                        } else {
                                            0.dp
                                        }

                                        val lineAlphaState = animateFloatAsState(
                                            targetValue = targetAlpha,
                                            animationSpec = tween(240, easing = FastOutSlowInEasing),
                                            label = "lyric_line_alpha",
                                        )
                                        val lineScaleState = animateFloatAsState(
                                            targetValue = targetScale,
                                            animationSpec = tween(260, easing = FastOutSlowInEasing),
                                            label = "lyric_line_scale",
                                        )

                                        Text(
                                            text = line.text,
                                            style = MaterialTheme.typography.headlineSmall.copy(
                                                fontSize = if (isActive) 27.sp else 24.sp,
                                                lineHeight = if (isActive) 36.sp else 33.sp,
                                            ),
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                            color = Color.White,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .graphicsLayer {
                                                    alpha = lineAlphaState.value
                                                    val s = lineScaleState.value
                                                    scaleX = s
                                                    scaleY = s
                                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                                }
                                                .then(
                                                    if (blurRadius > 0.dp) {
                                                        Modifier.blur(
                                                            radius = blurRadius,
                                                            edgeTreatment = BlurredEdgeTreatment.Unbounded,
                                                        )
                                                    } else {
                                                        Modifier
                                                    },
                                                )
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable {
                                                    if (line.timestampMs != null) {
                                                        lastUserScrollMs = 0L
                                                        onSeekTo(line.timestampMs)
                                                    } else {
                                                        showControls = !showControls
                                                        controlsInteractionTick++
                                                    }
                                                }
                                                .padding(vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Temporary floating bottom playback controls (shown on tap / scroll, auto-hides)
                AnimatedVisibility(
                    visible = showControls,
                    enter = fadeIn(tween(200)) + slideInVertically(tween(220)) { it / 4 },
                    exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 4 },
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    val sliderVal = if (isDraggingSlider) {
                        sliderDragValue
                    } else {
                        livePositionMs.coerceIn(0L, totalDuration).toFloat()
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                brush = Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.00f to Color.Transparent,
                                        0.28f to Color.Black.copy(alpha = 0.62f),
                                        1.00f to Color.Black.copy(alpha = 0.90f),
                                    ),
                                ),
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { controlsInteractionTick++ },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 560.dp)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Slider(
                                        value = sliderVal,
                                        onValueChange = { value ->
                                            isDraggingSlider = true
                                            sliderDragValue = value
                                            controlsInteractionTick++
                                        },
                                        onValueChangeFinished = {
                                            onSeekTo(sliderDragValue.toLong())
                                            isDraggingSlider = false
                                            controlsInteractionTick++
                                        },
                                        valueRange = 0f..totalDuration.toFloat(),
                                        colors = SliderDefaults.colors(
                                            thumbColor = Color.White,
                                            activeTrackColor = Color.White,
                                            inactiveTrackColor = Color.White.copy(alpha = 0.28f),
                                        ),
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = formatDuration(sliderVal.toLong()),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White.copy(alpha = 0.85f),
                                        )
                                        Text(
                                            text = formatDuration(playbackState.durationMs),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White.copy(alpha = 0.85f),
                                        )
                                    }
                                }

                                Column(
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    IconButton(
                                        onClick = onDismiss,
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Surface(
                                            modifier = Modifier.size(36.dp),
                                            shape = CircleShape,
                                            color = Color.White.copy(alpha = 0.14f),
                                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                                    contentDescription = stringResource(R.string.cd_collapse_player),
                                                    tint = Color.White,
                                                    modifier = Modifier.size(22.dp),
                                                )
                                            }
                                        }
                                    }

                                    IconButton(
                                        onClick = {
                                            if (track != null) onToggleFavorite(track)
                                            controlsInteractionTick++
                                        },
                                        enabled = track != null,
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Surface(
                                            modifier = Modifier.size(36.dp),
                                            shape = CircleShape,
                                            color = Color.White.copy(alpha = 0.14f),
                                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = if (isFavorite) {
                                                        Icons.Rounded.Favorite
                                                    } else {
                                                        Icons.Rounded.FavoriteBorder
                                                    },
                                                    contentDescription = stringResource(
                                                        if (isFavorite) R.string.cd_unfavorite else R.string.cd_favorite,
                                                    ),
                                                    tint = if (isFavorite) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        Color.White
                                                    },
                                                    modifier = Modifier.size(19.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
                            ) {
                                IconButton(
                                    onClick = {
                                        onSkipPrevious()
                                        controlsInteractionTick++
                                    },
                                    modifier = Modifier.size(56.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FastRewind,
                                        contentDescription = stringResource(R.string.cd_previous_track),
                                        tint = Color.White,
                                        modifier = Modifier.size(36.dp),
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        onTogglePlayPause()
                                        controlsInteractionTick++
                                    },
                                    modifier = Modifier
                                        .size(64.dp)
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
                                        tint = Color.White,
                                        modifier = Modifier.size(44.dp),
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        onSkipNext()
                                        controlsInteractionTick++
                                    },
                                    modifier = Modifier.size(56.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FastForward,
                                        contentDescription = stringResource(R.string.cd_next_track),
                                        tint = Color.White,
                                        modifier = Modifier.size(36.dp),
                                    )
                                }
                            }

                            if (nextTrack != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            onSkipNext()
                                            controlsInteractionTick++
                                        }
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    TrackArtwork(
                                        albumArtUri = nextTrack.albumArtUri,
                                        title = nextTrack.title,
                                        modifier = Modifier.size(34.dp),
                                        cornerRadius = 8,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.lyrics_next_song_label),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White.copy(alpha = 0.64f),
                                        )
                                        Text(
                                            text = "${nextTrack.title} - ${nextTrack.artist}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White,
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
}

private fun buildWordHighlightLyrics(
    text: String,
    progress: Float,
) = buildAnnotatedString {
    if (text.isEmpty()) return@buildAnnotatedString
    val clamped = progress.coerceIn(0f, 1f)
    val softWhite = Color.White.copy(alpha = 0.45f)

    // Smooth character-weighted sweep anchored at word boundaries
    val totalLen = text.length.toFloat()
    val cursor = clamped * totalLen

    var idx = 0
    while (idx < text.length) {
        val isSpace = text[idx].isWhitespace()
        var end = idx + 1
        while (end < text.length && text[end].isWhitespace() == isSpace) {
            end++
        }
        val segment = text.substring(idx, end)
        if (isSpace) {
            withStyle(SpanStyle(color = if (end <= cursor) Color.White else softWhite)) {
                append(segment)
            }
        } else {
            val segLen = (end - idx).coerceAtLeast(1).toFloat()
            val wordProgress = ((cursor - idx.toFloat()) / segLen).coerceIn(0f, 1f)
            val color = lerp(softWhite, Color.White, wordProgress)
            withStyle(SpanStyle(color = color)) {
                append(segment)
            }
        }
        idx = end
    }
}
