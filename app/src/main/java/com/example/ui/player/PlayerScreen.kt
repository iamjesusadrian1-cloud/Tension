package com.example.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.example.R
import com.example.data.lyrics.TrackLyricsData
import com.example.model.AudioTrack
import com.example.model.LiveTransitionUiState
import com.example.model.LyricsSyncStyle
import com.example.model.formatDuration
import com.example.playback.PlaybackUiState
import com.example.ui.components.TrackArtwork
import kotlinx.coroutines.launch

@Composable
fun PlayerScreen(
    playbackState: PlaybackUiState,
    isFavorite: Boolean,
    equalizerEnabled: Boolean = false,
    powerSavingModeEnabled: Boolean = false,
    isExpanded: Boolean = true,
    currentTrackLyrics: TrackLyricsData = TrackLyricsData(),
    lyricsSyncStyle: LyricsSyncStyle = LyricsSyncStyle.PHRASE,
    liveTransitionState: LiveTransitionUiState = LiveTransitionUiState(),
    knownLyricsUris: Set<String> = emptySet(),
    snackbarHostState: SnackbarHostState? = null,
    onCollapse: () -> Unit,
    onSwipeCollapseDrag: (deltaYPx: Float, containerHeightPx: Float) -> Unit = { _, _ -> },
    onSwipeCollapseEnd: (velocityYPx: Float, containerHeightPx: Float) -> Unit = { _, _ -> },
    onToggleFavorite: (AudioTrack) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSelectRepeatMode: (Int) -> Unit = {},
    onShuffleQueue: () -> Unit = {},
    onPlayQueueIndex: (Int) -> Unit = {},
    onMoveQueueItem: (Int, Int) -> Unit = { _, _ -> },
    onEditTransition: (AudioTrack, AudioTrack) -> Unit = { _, _ -> },
    onClearQueue: () -> Unit = {},
    onOpenEqualizer: () -> Unit,
    onOpenMoreMenu: () -> Unit,
    onSaveLyrics: (String) -> Unit = {},
    onSaveStructuredLyrics: (rawLyrics: String, plainLyrics: String, syncedLines: List<Pair<Long, String>>) -> Unit = { raw, _, _ ->
        onSaveLyrics(raw)
    },
    onShowLyricsMessage: (String) -> Unit = {},
    onDeleteLyrics: () -> Unit = {},
    onImportLyricsError: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val coroutineScope = rememberCoroutineScope()
    val lyricsExpansion = remember { Animatable(0f) }
    val queueExpansion = remember { Animatable(0f) }
    val isLyricsOpen = lyricsExpansion.value > 0.2f
    val isQueueOpen = queueExpansion.value > 0.2f

    LaunchedEffect(isExpanded) {
        if (!isExpanded) {
            lyricsExpansion.snapTo(0f)
            queueExpansion.snapTo(0f)
        }
    }

    BackHandler(enabled = isExpanded && !isLyricsOpen && !isQueueOpen, onBack = onCollapse)

    val context = LocalContext.current
    val track = playbackState.currentTrack
    val totalDuration = playbackState.durationMs.coerceAtLeast(1L)
    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }

    val fallbackPalette = buildFallbackGradientPalette(
        primary = MaterialTheme.colorScheme.primary,
        secondary = MaterialTheme.colorScheme.secondary,
        surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
    val coverPalette by produceState(
        initialValue = fallbackPalette,
        key1 = track?.albumArtUri,
        key2 = track?.contentUri,
        key3 = powerSavingModeEnabled,
    ) {
        value = if (powerSavingModeEnabled) {
            fallbackPalette
        } else {
            extractCoverGradientColors(
                context = context,
                albumArtUri = track?.albumArtUri,
                contentUri = track?.contentUri,
                fallback = fallbackPalette,
            )
        }
    }

    val gradTop by animateColorAsState(
        targetValue = coverPalette.primary,
        animationSpec = tween(durationMillis = 550),
        label = "player_grad_top",
    )
    val gradMid by animateColorAsState(
        targetValue = coverPalette.secondary,
        animationSpec = tween(durationMillis = 550),
        label = "player_grad_mid",
    )
    val gradBot by animateColorAsState(
        targetValue = coverPalette.tertiary,
        animationSpec = tween(durationMillis = 550),
        label = "player_grad_bot",
    )

    val fgPrimary = if (powerSavingModeEnabled) MaterialTheme.colorScheme.onBackground else Color.White
    val fgSecondary = if (powerSavingModeEnabled) MaterialTheme.colorScheme.onSurfaceVariant else Color.White.copy(alpha = 0.78f)
    val playCircleBg = if (powerSavingModeEnabled) MaterialTheme.colorScheme.onBackground else Color.White
    val playIconTint = if (powerSavingModeEnabled) MaterialTheme.colorScheme.background else gradBot
    val lyricsPillBg = if (powerSavingModeEnabled) {
        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f)
    } else {
        Color.White.copy(alpha = 0.16f)
    }
    val lyricsPillBorder = if (powerSavingModeEnabled) {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
    } else {
        Color.White.copy(alpha = 0.28f)
    }
    val lyricsPillContent = if (powerSavingModeEnabled) MaterialTheme.colorScheme.onSurfaceVariant else Color.White

    val sliderPosition = if (isDragging) {
        dragProgress
    } else {
        playbackState.positionMs.coerceIn(0L, totalDuration).toFloat()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (powerSavingModeEnabled) {
                    Modifier.background(Color.Black)
                } else {
                    Modifier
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
                                    gradTop.copy(alpha = 0.26f),
                                ),
                            ),
                        )
                        .background(
                            brush = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.00f to Color.Black.copy(alpha = 0.08f),
                                    0.60f to Color.Black.copy(alpha = 0.15f),
                                    1.00f to Color.Black.copy(alpha = 0.28f),
                                ),
                            ),
                        )
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val density = LocalDensity.current
        val containerHeightPx = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
        val allowSwipeCollapse = !isDragging &&
            lyricsExpansion.value <= 0.02f &&
            queueExpansion.value <= 0.02f

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(allowSwipeCollapse, containerHeightPx) {
                    if (!allowSwipeCollapse) return@pointerInput
                    val tracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = { tracker.resetTracking() },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            onSwipeCollapseDrag(dragAmount, containerHeightPx)
                        },
                        onDragEnd = {
                            onSwipeCollapseEnd(tracker.calculateVelocity().y, containerHeightPx)
                        },
                        onDragCancel = {
                            onSwipeCollapseEnd(0f, containerHeightPx)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .widthIn(max = 540.dp)
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
            // Top bar: minimal centered drag handle bar (tap or swipe down to collapse)
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 96.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .clickable(
                            onClickLabel = stringResource(R.string.cd_collapse_player),
                            onClick = onCollapse,
                        )
                        .testTag("player_back_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 44.dp, height = 4.5.dp)
                            .clip(CircleShape)
                            .background(fgPrimary.copy(alpha = 0.55f)),
                    )
                }

                if (powerSavingModeEnabled) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BatteryChargingFull,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = stringResource(R.string.power_saving_player_pill),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // Center large square artwork OR Live "Transición en directo" dual artwork frame
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (liveTransitionState.isActive &&
                    liveTransitionState.trackA != null &&
                    liveTransitionState.trackB != null
                ) {
                    val liveYellow = Color(0xFFF5C518)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("live_transition_overlay"),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = liveYellow.copy(alpha = 0.22f),
                            border = BorderStroke(1.dp, liveYellow),
                        ) {
                            Text(
                                text = stringResource(R.string.transition_live_banner) +
                                    if (liveTransitionState.presetLabel.isNotBlank()) " · ${liveTransitionState.presetLabel}" else "",
                                color = liveYellow,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth(0.96f)
                                .widthIn(max = 360.dp),
                            shape = RoundedCornerShape(22.dp),
                            color = Color.Black.copy(alpha = 0.35f),
                            shadowElevation = 14.dp,
                            border = BorderStroke(2.5.dp, liveYellow),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    TrackArtwork(
                                        albumArtUri = liveTransitionState.trackA.albumArtUri,
                                        title = liveTransitionState.trackA.title,
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .clip(RoundedCornerShape(14.dp)),
                                        cornerRadius = 14,
                                    )
                                    TrackArtwork(
                                        albumArtUri = liveTransitionState.trackB.albumArtUri,
                                        title = liveTransitionState.trackB.title,
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .clip(RoundedCornerShape(14.dp)),
                                        cornerRadius = 14,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.22f)),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(liveTransitionState.progress.coerceIn(0.05f, 1f))
                                            .height(4.dp)
                                            .clip(CircleShape)
                                            .background(liveYellow),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Surface(
                        modifier = Modifier
                            .widthIn(max = 340.dp)
                            .fillMaxWidth(0.92f)
                            .aspectRatio(1f),
                        shape = RoundedCornerShape(22.dp),
                        shadowElevation = 14.dp,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        ),
                    ) {
                        TrackArtwork(
                            albumArtUri = track?.albumArtUri,
                            title = track?.title ?: "",
                            modifier = Modifier.fillMaxSize(),
                            cornerRadius = 22,
                        )
                    }
                }
            }

            // Left-aligned Track Title + Artist + Right Heart
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = track?.title ?: "",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = fgPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track?.artist ?: "",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = fgSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    IconButton(
                        onClick = { if (track != null) onToggleFavorite(track) },
                        enabled = track != null,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("player_favorite_button"),
                    ) {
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
                                fgPrimary
                            },
                            modifier = Modifier.size(28.dp),
                        )
                    }

                    IconButton(
                        onClick = onOpenMoreMenu,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("player_more_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.cd_more_options),
                            tint = fgPrimary,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }

            // Seek Slider & Timestamps
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            ) {
                Slider(
                    value = sliderPosition,
                    onValueChange = { value ->
                        isDragging = true
                        dragProgress = value
                    },
                    onValueChangeFinished = {
                        onSeekTo(dragProgress.toLong())
                        isDragging = false
                    },
                    valueRange = 0f..totalDuration.toFloat(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("player_seek_slider"),
                    colors = SliderDefaults.colors(
                        thumbColor = fgPrimary,
                        activeTrackColor = fgPrimary,
                        inactiveTrackColor = fgPrimary.copy(alpha = 0.26f),
                    ),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatDuration(sliderPosition.toLong()),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = fgPrimary,
                    )
                    Text(
                        text = formatDuration(playbackState.durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = fgPrimary,
                    )
                }
            }

            // Primary Playback Controls: Previous | Big Circle Play/Pause | Next
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
            ) {
                IconButton(
                    onClick = onSkipPrevious,
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("player_previous_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = stringResource(R.string.cd_previous_track),
                        tint = fgPrimary,
                        modifier = Modifier.size(44.dp),
                    )
                }

                Surface(
                    modifier = Modifier.size(78.dp),
                    shape = CircleShape,
                    color = playCircleBg,
                    shadowElevation = 10.dp,
                ) {
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("player_play_pause_button"),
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
                            tint = playIconTint,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }

                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("player_next_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.cd_next_track),
                        tint = fgPrimary,
                        modifier = Modifier.size(44.dp),
                    )
                }
            }

            // Bottom Row: Sliders/Audio | "letras ♪" or synced lyric banner | Repeat
            val effectivePositionMs = if (isDragging) {
                dragProgress.toLong()
            } else {
                playbackState.positionMs
            }
            val syncedLines = remember(currentTrackLyrics) {
                if (currentTrackLyrics.isSynced) {
                    currentTrackLyrics.lines.filter { it.timestampMs != null && it.text.isNotBlank() }
                } else {
                    emptyList()
                }
            }
            val hasSyncedLyrics = syncedLines.isNotEmpty()
            val activeSyncedLine = remember(syncedLines, effectivePositionMs) {
                if (syncedLines.isEmpty()) {
                    null
                } else {
                    var current: String? = null
                    for (line in syncedLines) {
                        val ts = line.timestampMs ?: continue
                        if (ts <= effectivePositionMs) {
                            current = line.text
                        } else {
                            break
                        }
                    }
                    current
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = onOpenEqualizer,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("player_tune_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.cd_equalizer),
                        tint = if (equalizerEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            fgPrimary
                        },
                        modifier = Modifier.size(26.dp),
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier
                            .then(if (hasSyncedLyrics) Modifier.fillMaxWidth() else Modifier)
                            .animateContentSize(
                                animationSpec = spring(
                                    dampingRatio = 0.86f,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                            )
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .pointerInput(containerHeightPx) {
                                val tracker = VelocityTracker()
                                detectVerticalDragGestures(
                                    onDragStart = { tracker.resetTracking() },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        tracker.addPosition(change.uptimeMillis, change.position)
                                        coroutineScope.launch {
                                            val next = (lyricsExpansion.value - dragAmount / containerHeightPx)
                                                .coerceIn(0f, 1f)
                                            lyricsExpansion.snapTo(next)
                                        }
                                    },
                                    onDragEnd = {
                                        val velocityY = tracker.calculateVelocity().y
                                        val shouldOpen = velocityY < -700f ||
                                            (velocityY <= 350f && lyricsExpansion.value > 0.22f)
                                        coroutineScope.launch {
                                            lyricsExpansion.animateTo(
                                                targetValue = if (shouldOpen) 1f else 0f,
                                                animationSpec = spring(
                                                    dampingRatio = 0.86f,
                                                    stiffness = Spring.StiffnessMediumLow,
                                                ),
                                            )
                                        }
                                    },
                                    onDragCancel = {
                                        coroutineScope.launch {
                                            lyricsExpansion.animateTo(
                                                targetValue = 0f,
                                                animationSpec = spring(
                                                    dampingRatio = 0.86f,
                                                    stiffness = Spring.StiffnessMediumLow,
                                                ),
                                            )
                                        }
                                    },
                                )
                            }
                            .clickable {
                                coroutineScope.launch {
                                    lyricsExpansion.animateTo(
                                        targetValue = 1f,
                                        animationSpec = spring(
                                            dampingRatio = 0.86f,
                                            stiffness = Spring.StiffnessMediumLow,
                                        ),
                                    )
                                }
                            }
                            .testTag("player_lyrics_button"),
                        shape = RoundedCornerShape(999.dp),
                        color = lyricsPillBg,
                        border = BorderStroke(
                            width = 1.dp,
                            color = lyricsPillBorder,
                        ),
                    ) {
                        if (hasSyncedLyrics) {
                            AnimatedContent(
                                targetState = activeSyncedLine,
                                transitionSpec = {
                                    (slideInVertically(tween(240)) { it / 3 } + fadeIn(tween(220))) togetherWith
                                        (slideOutVertically(tween(180)) { -it / 3 } + fadeOut(tween(160)))
                                },
                                contentAlignment = Alignment.Center,
                                label = "player_synced_lyric_banner",
                            ) { lineText ->
                                if (lineText != null) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(
                                            space = 8.dp,
                                            alignment = Alignment.CenterHorizontally,
                                        ),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = lyricsPillContent.copy(alpha = 0.85f),
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Text(
                                            text = lineText,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 13.5.sp,
                                                lineHeight = 17.sp,
                                            ),
                                            fontWeight = FontWeight.SemiBold,
                                            color = lyricsPillContent,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 24.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(
                                            space = 8.dp,
                                            alignment = Alignment.CenterHorizontally,
                                        ),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.player_lyrics_button),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = lyricsPillContent,
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = lyricsPillContent,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }
                        } else {
                            Row(
                                modifier = Modifier.padding(horizontal = 32.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.player_lyrics_button),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = lyricsPillContent,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = lyricsPillContent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .pointerInput(containerHeightPx) {
                            val tracker = VelocityTracker()
                            detectVerticalDragGestures(
                                onDragStart = {
                                    tracker.resetTracking()
                                    coroutineScope.launch { lyricsExpansion.snapTo(0f) }
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    coroutineScope.launch {
                                        val next = (queueExpansion.value - dragAmount / containerHeightPx)
                                            .coerceIn(0f, 1f)
                                        queueExpansion.snapTo(next)
                                    }
                                },
                                onDragEnd = {
                                    val velocityY = tracker.calculateVelocity().y
                                    val shouldOpen = velocityY < -700f ||
                                        (velocityY <= 350f && queueExpansion.value > 0.22f)
                                    coroutineScope.launch {
                                        queueExpansion.animateTo(
                                            targetValue = if (shouldOpen) 1f else 0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.86f,
                                                stiffness = Spring.StiffnessMediumLow,
                                            ),
                                        )
                                    }
                                },
                                onDragCancel = {
                                    coroutineScope.launch {
                                        queueExpansion.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.86f,
                                                stiffness = Spring.StiffnessMediumLow,
                                            ),
                                        )
                                    }
                                },
                            )
                        }
                        .clickable {
                            coroutineScope.launch {
                                lyricsExpansion.snapTo(0f)
                                queueExpansion.animateTo(
                                    targetValue = 1f,
                                    animationSpec = spring(
                                        dampingRatio = 0.86f,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                )
                            }
                        }
                        .testTag("player_repeat_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    val repeatIcon = if (playbackState.repeatMode == Player.REPEAT_MODE_ONE) {
                        Icons.Rounded.RepeatOne
                    } else {
                        Icons.Rounded.Repeat
                    }
                    val repeatActive = playbackState.repeatMode != Player.REPEAT_MODE_OFF
                    Icon(
                        imageVector = repeatIcon,
                        contentDescription = stringResource(R.string.cd_repeat),
                        tint = if (repeatActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            fgPrimary
                        },
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            }
        }

        SyncedLyricsOverlay(
            expansionProgress = lyricsExpansion.value,
            playbackState = playbackState,
            lyricsData = currentTrackLyrics,
            isFavorite = isFavorite,
            powerSavingModeEnabled = powerSavingModeEnabled,
            gradTop = gradTop,
            gradMid = gradMid,
            gradBot = gradBot,
            onTogglePlayPause = onTogglePlayPause,
            onToggleFavorite = onToggleFavorite,
            onSeekTo = onSeekTo,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            onDragDelta = { deltaY, heightPx ->
                coroutineScope.launch {
                    val next = (lyricsExpansion.value - deltaY / heightPx).coerceIn(0f, 1f)
                    lyricsExpansion.snapTo(next)
                }
            },
            onDragEnd = { velocityY, _ ->
                val shouldDismiss = velocityY > 750f ||
                    (velocityY >= -350f && lyricsExpansion.value < 0.72f)
                coroutineScope.launch {
                    lyricsExpansion.animateTo(
                        targetValue = if (shouldDismiss) 0f else 1f,
                        animationSpec = spring(
                            dampingRatio = 0.86f,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    )
                }
            },
            onDismiss = {
                coroutineScope.launch {
                    lyricsExpansion.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = 0.88f,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    )
                }
            },
            lyricsSyncStyle = lyricsSyncStyle,
        )

        QueueOverlay(
            expansionProgress = queueExpansion.value,
            playbackState = playbackState,
            knownLyricsUris = knownLyricsUris,
            onTogglePlayPause = onTogglePlayPause,
            onSeekTo = onSeekTo,
            onPlayQueueIndex = onPlayQueueIndex,
            onMoveQueueItem = onMoveQueueItem,
            onEditTransition = onEditTransition,
            onSelectRepeatMode = onSelectRepeatMode,
            onShuffleQueue = onShuffleQueue,
            onDragDelta = { deltaY, heightPx ->
                coroutineScope.launch {
                    val next = (queueExpansion.value - deltaY / heightPx).coerceIn(0f, 1f)
                    queueExpansion.snapTo(next)
                }
            },
            onDragEnd = { velocityY, _ ->
                val shouldDismiss = velocityY > 750f ||
                    (velocityY >= -350f && queueExpansion.value < 0.72f)
                coroutineScope.launch {
                    queueExpansion.animateTo(
                        targetValue = if (shouldDismiss) 0f else 1f,
                        animationSpec = spring(
                            dampingRatio = 0.86f,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    )
                }
            },
            onDismiss = {
                coroutineScope.launch {
                    queueExpansion.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = 0.88f,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    )
                }
            },
        )
    }
}
