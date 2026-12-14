package com.example.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.example.data.lyrics.TrackLyricsData
import com.example.model.AudioTrack
import com.example.playback.PlaybackUiState
import com.example.ui.components.MiniPlayer
import kotlinx.coroutines.launch

@Composable
fun InteractivePlayerHost(
    isPlayerExpanded: Boolean,
    showMiniPlayer: Boolean,
    playbackState: PlaybackUiState,
    isFavorite: Boolean,
    equalizerEnabled: Boolean,
    powerSavingModeEnabled: Boolean,
    currentTrackLyrics: TrackLyricsData,
    knownLyricsUris: Set<String>,
    snackbarHostState: SnackbarHostState,
    onExpandPlayer: () -> Unit,
    onCollapsePlayer: () -> Unit,
    onToggleFavorite: (AudioTrack) -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSelectRepeatMode: (Int) -> Unit,
    onShuffleQueue: () -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onClearQueue: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenMoreMenu: () -> Unit,
    onSaveLyrics: (String) -> Unit,
    onSaveStructuredLyrics: (rawLyrics: String, plainLyrics: String, syncedLines: List<Pair<Long, String>>) -> Unit,
    onShowLyricsMessage: (String) -> Unit,
    onDeleteLyrics: () -> Unit,
    onImportLyricsError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (playbackState.currentTrack == null) return

    val coroutineScope = rememberCoroutineScope()
    val expansion = remember { Animatable(if (isPlayerExpanded) 1f else 0f) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(isPlayerExpanded) {
        if (isPlayerExpanded) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
        val target = if (isPlayerExpanded) 1f else 0f
        if (expansion.targetValue != target || kotlin.math.abs(expansion.value - target) > 0.001f) {
            expansion.animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = 0.86f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val containerHeightPx = with(density) { maxHeight.toPx().coerceAtLeast(1f) }
        val progress = expansion.value.coerceIn(0f, 1f)

        // Interactive dim scrim behind the rising/falling player sheet
        if (progress > 0.004f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.6f * progress)),
            )
        }

        // Docked MiniPlayer with upward swipe-to-open gesture
        if (showMiniPlayer && progress < 0.45f) {
            val miniAlpha = (1f - progress / 0.34f).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer {
                        alpha = miniAlpha
                        translationY = progress * 72f
                    },
            ) {
                MiniPlayer(
                    playbackState = playbackState,
                    onTogglePlayPause = onTogglePlayPause,
                    onClick = {
                        onExpandPlayer()
                        coroutineScope.launch {
                            expansion.animateTo(
                                targetValue = 1f,
                                animationSpec = spring(
                                    dampingRatio = 0.86f,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                            )
                        }
                    },
                    onSwipeDrag = { deltaY ->
                        coroutineScope.launch {
                            val next = (expansion.value - deltaY / containerHeightPx).coerceIn(0f, 1f)
                            expansion.snapTo(next)
                        }
                    },
                    onSwipeEnd = { velocityY ->
                        val shouldExpand = velocityY < -700f ||
                            (velocityY <= 350f && expansion.value > 0.22f)
                        if (shouldExpand) {
                            onExpandPlayer()
                        } else {
                            onCollapsePlayer()
                        }
                        coroutineScope.launch {
                            expansion.animateTo(
                                targetValue = if (shouldExpand) 1f else 0f,
                                animationSpec = spring(
                                    dampingRatio = 0.86f,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                            )
                        }
                    },
                )
            }
        }

        // Full Player sheet rising/collapsing interactively over the screen
        if (progress > 0.004f) {
            val topCornerDp = ((1f - progress) * 32f).dp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = (1f - progress) * containerHeightPx
                        alpha = (progress * 4.5f).coerceIn(0f, 1f)
                    }
                    .clip(RoundedCornerShape(topStart = topCornerDp, topEnd = topCornerDp)),
            ) {
                PlayerScreen(
                    playbackState = playbackState,
                    isFavorite = isFavorite,
                    equalizerEnabled = equalizerEnabled,
                    powerSavingModeEnabled = powerSavingModeEnabled,
                    isExpanded = isPlayerExpanded,
                    currentTrackLyrics = currentTrackLyrics,
                    knownLyricsUris = knownLyricsUris,
                    snackbarHostState = snackbarHostState,
                    onCollapse = {
                        onCollapsePlayer()
                        coroutineScope.launch {
                            expansion.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(
                                    dampingRatio = 0.86f,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                            )
                        }
                    },
                    onSwipeCollapseDrag = { deltaY, heightPx ->
                        coroutineScope.launch {
                            val next = (expansion.value - deltaY / heightPx).coerceIn(0f, 1f)
                            expansion.snapTo(next)
                        }
                    },
                    onSwipeCollapseEnd = { velocityY, _ ->
                        val shouldCollapse = velocityY > 700f ||
                            (velocityY >= -350f && expansion.value < 0.78f)
                        if (shouldCollapse) {
                            onCollapsePlayer()
                        } else {
                            onExpandPlayer()
                        }
                        coroutineScope.launch {
                            expansion.animateTo(
                                targetValue = if (shouldCollapse) 0f else 1f,
                                animationSpec = spring(
                                    dampingRatio = 0.86f,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                            )
                        }
                    },
                    onToggleFavorite = onToggleFavorite,
                    onTogglePlayPause = onTogglePlayPause,
                    onSeekTo = onSeekTo,
                    onSkipNext = onSkipNext,
                    onSkipPrevious = onSkipPrevious,
                    onSelectRepeatMode = onSelectRepeatMode,
                    onShuffleQueue = onShuffleQueue,
                    onPlayQueueIndex = onPlayQueueIndex,
                    onMoveQueueItem = onMoveQueueItem,
                    onClearQueue = onClearQueue,
                    onOpenEqualizer = onOpenEqualizer,
                    onOpenMoreMenu = onOpenMoreMenu,
                    onSaveLyrics = onSaveLyrics,
                    onSaveStructuredLyrics = onSaveStructuredLyrics,
                    onShowLyricsMessage = onShowLyricsMessage,
                    onDeleteLyrics = onDeleteLyrics,
                    onImportLyricsError = onImportLyricsError,
                )
            }
        }
    }
}
