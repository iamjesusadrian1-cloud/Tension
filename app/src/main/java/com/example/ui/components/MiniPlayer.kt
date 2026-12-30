package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.platform.LocalLowRamDevice
import com.example.R
import com.example.model.AudioTrack
import com.example.playback.PlaybackUiState

private val MiniPlayerCardColor = Color(0xFF151519)
private val MiniPlayerCornerShape = RoundedCornerShape(24.dp)
private val MiniPlayerHorizontalFadeBrush = Brush.horizontalGradient(
    colorStops = arrayOf(
        0.0f to MiniPlayerCardColor.copy(alpha = 0.12f),
        0.36f to MiniPlayerCardColor.copy(alpha = 0.28f),
        0.70f to MiniPlayerCardColor.copy(alpha = 0.86f),
        1.0f to MiniPlayerCardColor,
    ),
)
private val MiniPlayerVerticalFadeBrush = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color.Black.copy(alpha = 0.22f),
        0.3f to Color.Transparent,
        0.7f to Color.Transparent,
        1.0f to Color.Black.copy(alpha = 0.30f),
    ),
)

@Composable
fun rememberLibraryBottomPadding(hasMiniPlayer: Boolean): Dp {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return navBarBottom + if (hasMiniPlayer) 174.dp else 94.dp
}

@Composable
fun TrackArtwork(
    albumArtUri: String?,
    title: String,
    modifier: Modifier = Modifier,
    cornerRadius: Int = 12,
    imageBytes: ByteArray? = null,
    imageCacheKey: String? = null,
    decodeSizePx: Int = 168,
) {
    val shape = RoundedCornerShape(cornerRadius.dp)
    val context = LocalContext.current
    val isLowRam = LocalLowRamDevice.current
    Surface(
        modifier = modifier.clip(shape),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        val modelData: Any? = when {
            imageBytes != null && imageBytes.isNotEmpty() -> imageBytes
            !albumArtUri.isNullOrBlank() -> albumArtUri
            else -> null
        }
        Box(modifier = Modifier.fillMaxSize()) {
            // Lightweight always-present fallback avoids SubcomposeAsyncImage subcomposition jank in LazyColumn.
            ArtworkFallback()
            if (modelData != null) {
                val request = remember(context, modelData, imageCacheKey, decodeSizePx, isLowRam) {
                    ImageRequest.Builder(context)
                        .data(modelData)
                        .size(decodeSizePx)
                        .allowRgb565(isLowRam)
                        .crossfade(if (isLowRam) 140 else 200)
                        .apply {
                            if (!imageCacheKey.isNullOrBlank() && modelData is ByteArray) {
                                memoryCacheKey("${imageCacheKey}_${modelData.size}")
                            }
                        }
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = stringResource(R.string.cd_album_art, title),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun ArtworkFallback() {
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val isLowRam = LocalLowRamDevice.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isLowRam) {
                    Modifier.background(surfaceVariant)
                } else {
                    Modifier.drawWithCache {
                        val brush = Brush.linearGradient(
                            colors = listOf(
                                primaryColor.copy(alpha = 0.25f),
                                surfaceVariant,
                            ),
                        )
                        onDrawBehind {
                            drawRect(brush = brush)
                        }
                    }
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = primaryColor,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
fun MiniPlayer(
    playbackState: PlaybackUiState,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit = {},
    bottomBarHeightOffset: Dp = 0.dp,
    onClick: () -> Unit = {},
    onSwipeDrag: (Float) -> Unit = {},
    onSwipeEnd: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val track: AudioTrack? = playbackState.currentTrack

    AnimatedVisibility(
        visible = track != null,
        enter = slideInVertically(
            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        ) { it / 2 } + fadeIn(tween(160)) + scaleIn(
            initialScale = 0.96f,
            animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        ),
        exit = slideOutVertically(tween(140)) { it / 2 } + fadeOut(tween(120)),
        modifier = modifier,
    ) {
        if (track != null) {
            val cardInteractionSource = remember { MutableInteractionSource() }
            val isCardPressed by cardInteractionSource.collectIsPressedAsState()
            val cardPressScale = animateFloatAsState(
                targetValue = if (isCardPressed) 0.975f else 1f,
                animationSpec = tween(
                    durationMillis = 110,
                    easing = FastOutSlowInEasing,
                ),
                label = "mini_player_press_scale",
            )

            val context = LocalContext.current
            val isLowRam = LocalLowRamDevice.current

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = bottomBarHeightOffset + 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxWidth()
                        .height(66.dp)
                        .graphicsLayer {
                            val s = cardPressScale.value
                            scaleX = s
                            scaleY = s
                        }
                        .testTag("mini_player")
                        .clip(MiniPlayerCornerShape)
                        .pointerInput(Unit) {
                            val velocityTracker = VelocityTracker()
                            detectVerticalDragGestures(
                                onDragStart = { velocityTracker.resetTracking() },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                                    onSwipeDrag(dragAmount)
                                },
                                onDragEnd = {
                                    onSwipeEnd(velocityTracker.calculateVelocity().y)
                                },
                                onDragCancel = {
                                    onSwipeEnd(0f)
                                },
                            )
                        }
                        .clickable(
                            interactionSource = cardInteractionSource,
                            indication = null,
                            onClick = onClick,
                        ),
                    shape = MiniPlayerCornerShape,
                    color = MiniPlayerCardColor,
                    tonalElevation = 0.dp,
                    shadowElevation = if (isLowRam) 0.dp else 10.dp,
                    border = BorderStroke(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.08f),
                    ),
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Full-bleed left album art smoothly dissolving left-to-right into dark charcoal
                        AnimatedContent(
                            targetState = track.albumArtUri to track.title,
                            transitionSpec = {
                                fadeIn(tween(160, easing = FastOutSlowInEasing)) togetherWith
                                    fadeOut(tween(120)) using SizeTransform(clip = false)
                            },
                            modifier = Modifier
                                .width(126.dp)
                                .fillMaxHeight()
                                .align(Alignment.CenterStart),
                            label = "mini_player_art_fade",
                        ) { (artUri, title) ->
                            Box(modifier = Modifier.fillMaxSize()) {
                                ArtworkFallback()
                                if (!artUri.isNullOrBlank()) {
                                    val decodeW = if (isLowRam) 220 else 260
                                    val decodeH = if (isLowRam) 132 else 148
                                    val miniReq = remember(context, artUri, decodeW, decodeH, isLowRam) {
                                        ImageRequest.Builder(context)
                                            .data(artUri)
                                            .size(decodeW, decodeH)
                                            .allowRgb565(isLowRam)
                                            .crossfade(if (isLowRam) 140 else 200)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = miniReq,
                                        contentDescription = stringResource(R.string.cd_album_art, title),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }

                        if (!track.albumArtUri.isNullOrBlank()) {
                            // Horizontal fade mask from left artwork seamlessly into solid MiniPlayerCardColor
                            Box(
                                modifier = Modifier
                                    .width(130.dp)
                                    .fillMaxHeight()
                                    .align(Alignment.CenterStart)
                                    .background(MiniPlayerHorizontalFadeBrush),
                            )

                            // Soft top/bottom tint to keep the rounded edge clean against bright covers
                            Box(
                                modifier = Modifier
                                    .width(130.dp)
                                    .fillMaxHeight()
                                    .align(Alignment.CenterStart)
                                    .background(MiniPlayerVerticalFadeBrush),
                            )
                        }

                        // Foreground row: animated track title/subtitle + clean white Play/Pause & FastForward
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(start = 74.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AnimatedContent(
                                targetState = track,
                                transitionSpec = {
                                    (fadeIn(tween(150, easing = FastOutSlowInEasing)) +
                                        slideInVertically(tween(150, easing = FastOutSlowInEasing)) { it / 4 }) togetherWith
                                        (fadeOut(tween(120)) +
                                            slideOutVertically(tween(120)) { -it / 4 }) using SizeTransform(clip = false)
                                },
                                modifier = Modifier.weight(1f),
                                label = "mini_player_track_text",
                            ) { current ->
                                val subtitleText = rememberSubtitleText(current)
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(1.dp),
                                ) {
                                    Text(
                                        text = current.title,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontSize = 15.sp,
                                            lineHeight = 19.sp,
                                        ),
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = subtitleText,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 12.5.sp,
                                            lineHeight = 16.sp,
                                        ),
                                        color = Color.White.copy(alpha = 0.68f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(0.dp),
                            ) {
                                IconButton(
                                    onClick = onTogglePlayPause,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("mini_player_play_pause"),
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
                                        modifier = Modifier.size(28.dp),
                                    )
                                }

                                IconButton(
                                    onClick = onSkipNext,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("mini_player_next"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.FastForward,
                                        contentDescription = stringResource(R.string.cd_next_track),
                                        tint = Color.White,
                                        modifier = Modifier.size(26.dp),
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

private fun rememberSubtitleText(track: AudioTrack): String {
    val album = track.album.trim()
    val hasAlbum = album.isNotEmpty() &&
        !album.equals("Álbum desconocido", ignoreCase = true) &&
        !album.equals("Importados", ignoreCase = true) &&
        !album.equals(track.artist.trim(), ignoreCase = true)
    return if (hasAlbum) "${track.artist} — $album" else track.artist
}
