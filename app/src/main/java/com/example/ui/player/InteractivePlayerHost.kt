package com.example.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import com.example.data.lyrics.TrackLyricsData
import com.example.model.AudioTrack
import com.example.model.LiveTransitionUiState
import com.example.model.LyricsSyncStyle
import com.example.playback.PlaybackUiState
import com.example.ui.components.MiniPlayer
import kotlinx.coroutines.launch

private val PlayerSheetRoundedShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

@Composable
fun InteractivePlayerHost(
    isPlayerExpanded: Boolean,
    showMiniPlayer: Boolean,
    showBottomNavBar: Boolean = false,
    playbackState: PlaybackUiState,
    isFavorite: Boolean,
    equalizerEnabled: Boolean,
    powerSavingModeEnabled: Boolean,
    currentTrackLyrics: TrackLyricsData,
    lyricsSyncStyle: LyricsSyncStyle = LyricsSyncStyle.PHRASE,
    liveTransitionState: LiveTransitionUiState = LiveTransitionUiState(),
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
    onEditTransition: (AudioTrack, AudioTrack) -> Unit = { _, _ -> },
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
    // Start at 0f so even the very first song tapped animates smoothly from the bottom into full player
    val expansion = remember { Animatable(0f) }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val playerSpringSpec = remember {
        spring<Float>(
            dampingRatio = 0.85f,
            stiffness = 360f,
        )
    }

    // Read Animatable value via derivedStateOf so expansion only recomposes at visibility boundaries,
    // keeping all 60/120fps motion purely on GPU graphicsLayer transforms.
    val currentShowMiniPlayer by rememberUpdatedState(showMiniPlayer)
    val showScrim by remember { derivedStateOf { expansion.value > 0.004f } }
    val showMini by remember { derivedStateOf { currentShowMiniPlayer && expansion.value < 0.45f } }
    val showFull by remember { derivedStateOf { expansion.value > 0.004f } }
    val useRoundedTop by remember { derivedStateOf { expansion.value < 0.992f } }

    LaunchedEffect(isPlayerExpanded) {
        if (isPlayerExpanded) {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
        val target = if (isPlayerExpanded) 1f else 0f
        if (expansion.targetValue != target || kotlin.math.abs(expansion.value - target) > 0.001f) {
            expansion.animateTo(
                targetValue = target,
                animationSpec = playerSpringSpec,
            )
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val containerHeightPx = with(density) { maxHeight.toPx().coerceAtLeast(1f) }

        // Interactive dim scrim driven purely by graphicsLayer alpha (no per-frame Color allocation)
        if (showScrim) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = expansion.value.coerceIn(0f, 1f) * 0.62f
                    }
                    .background(Color.Black),
            )
        }

        // Docked MiniPlayer with upward swipe-to-open gesture and subtle GPU sink/fade
        if (showMini) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer {
                        val p = expansion.value.coerceIn(0f, 1f)
                        alpha = (1f - p / 0.32f).coerceIn(0f, 1f)
                        translationY = p * 72f
                        val s = 1f - (p * 0.06f)
                        scaleX = s
                        scaleY = s
                    },
            ) {
                MiniPlayer(
                    playbackState = playbackState,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    bottomBarHeightOffset = if (showBottomNavBar) 74.dp else 0.dp,
                    onClick = {
                        onExpandPlayer()
                        coroutineScope.launch {
                            expansion.animateTo(
                                targetValue = 1f,
                                animationSpec = playerSpringSpec,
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
                                animationSpec = playerSpringSpec,
                            )
                        }
                    },
                )
            }
        }

        // Full Player sheet expanding/collapsing smoothly like a card on the GPU RenderNode
        if (showFull) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = expansion.value.coerceIn(0f, 1f)
                        translationY = (1f - p) * containerHeightPx * 0.65f
                        val cardScale = 0.88f + (0.12f * p)
                        scaleX = cardScale
                        scaleY = cardScale
                        transformOrigin = TransformOrigin(0.5f, 0.92f)
                        alpha = (p * 3.2f).coerceIn(0f, 1f)
                        shape = if (useRoundedTop) PlayerSheetRoundedShape else RectangleShape
                        clip = useRoundedTop
                    },
            ) {
                PlayerScreen(
                    playbackState = playbackState,
                    isFavorite = isFavorite,
                    equalizerEnabled = equalizerEnabled,
                    powerSavingModeEnabled = powerSavingModeEnabled,
                    isExpanded = isPlayerExpanded,
                    currentTrackLyrics = currentTrackLyrics,
                    lyricsSyncStyle = lyricsSyncStyle,
                    liveTransitionState = liveTransitionState,
                    knownLyricsUris = knownLyricsUris,
                    snackbarHostState = snackbarHostState,
                    onCollapse = {
                        onCollapsePlayer()
                        coroutineScope.launch {
                            expansion.animateTo(
                                targetValue = 0f,
                                animationSpec = playerSpringSpec,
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
                                animationSpec = playerSpringSpec,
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
                    onEditTransition = onEditTransition,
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
