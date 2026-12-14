package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.model.AudioTrack
import com.example.playback.PlaybackUiState
import com.example.ui.theme.LocalAxiomGradientSpec
import com.example.ui.theme.contrastingForeground
import com.example.ui.theme.isVeryDark

@Composable
fun rememberLibraryBottomPadding(hasMiniPlayer: Boolean): Dp {
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return navBarBottom + if (hasMiniPlayer) 96.dp else 20.dp
}

@Composable
fun TrackArtwork(
    albumArtUri: String?,
    title: String,
    modifier: Modifier = Modifier,
    cornerRadius: Int = 12,
    imageBytes: ByteArray? = null,
    imageCacheKey: String? = null,
) {
    val shape = RoundedCornerShape(cornerRadius.dp)
    val context = LocalContext.current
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
        if (modelData != null) {
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context)
                    .data(modelData)
                    .apply {
                        if (!imageCacheKey.isNullOrBlank() && modelData is ByteArray) {
                            memoryCacheKey("${imageCacheKey}_${modelData.size}")
                        }
                    }
                    .crossfade(true)
                    .build(),
                contentDescription = stringResource(R.string.cd_album_art, title),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                error = { ArtworkFallback() },
                loading = { ArtworkFallback() },
            )
        } else {
            ArtworkFallback()
        }
    }
}

@Composable
private fun ArtworkFallback() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                        MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
fun MiniPlayer(
    playbackState: PlaybackUiState,
    onTogglePlayPause: () -> Unit,
    onClick: () -> Unit = {},
    onSwipeDrag: (Float) -> Unit = {},
    onSwipeEnd: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val track: AudioTrack? = playbackState.currentTrack

    AnimatedVisibility(
        visible = track != null,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier,
    ) {
        if (track != null) {
            val progress = if (playbackState.durationMs > 0L) {
                (playbackState.positionMs.toFloat() / playbackState.durationMs.toFloat())
                    .coerceIn(0f, 1f)
            } else {
                0f
            }

            val gradientColors = LocalAxiomGradientSpec.current.rawColors
            val allBlack = gradientColors.all { it.isVeryDark() }
            val borderColors = if (allBlack) {
                listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.14f))
            } else if (gradientColors.size >= 2) {
                gradientColors.map { it.copy(alpha = 0.55f) }
            } else {
                listOf(gradientColors.first().copy(alpha = 0.55f), gradientColors.first().copy(alpha = 0.35f))
            }
            val barColors = if (allBlack) {
                listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary)
            } else if (gradientColors.size >= 2) {
                gradientColors
            } else {
                listOf(gradientColors.first(), gradientColors.first())
            }
            val buttonTint = barColors.first().contrastingForeground()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .testTag("mini_player")
                        .clip(RoundedCornerShape(22.dp))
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
                        .clickable(onClick = onClick),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                    tonalElevation = 8.dp,
                    shadowElevation = 10.dp,
                    border = BorderStroke(
                        width = 1.dp,
                        brush = Brush.horizontalGradient(borderColors),
                    ),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (allBlack) {
                                        Modifier
                                    } else {
                                        Modifier.background(
                                            brush = Brush.horizontalGradient(
                                                colors = barColors.map { it.copy(alpha = 0.14f) },
                                            ),
                                        )
                                    },
                                )
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            TrackArtwork(
                                albumArtUri = track.albumArtUri,
                                title = track.title,
                                modifier = Modifier.size(48.dp),
                                cornerRadius = 12,
                            )

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = track.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = track.artist,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(barColors)),
                                contentAlignment = Alignment.Center,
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
                                        tint = buttonTint,
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(fraction = progress)
                                    .background(Brush.horizontalGradient(barColors)),
                            )
                        }
                    }
                }
            }
        }
    }
}
