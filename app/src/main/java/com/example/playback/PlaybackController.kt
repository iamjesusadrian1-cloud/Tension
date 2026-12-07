package com.example.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.model.AudioTrack
import kotlin.math.pow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackUiState(
    val currentTrack: AudioTrack? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val pitchSemitones: Float = 0.0f,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
)

class PlaybackController(
    context: Context,
    private val onTrackStarted: (AudioTrack) -> Unit = {},
    private val onListeningElapsed: (AudioTrack, Long) -> Unit = { _, _ -> },
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _playbackState = MutableStateFlow(PlaybackUiState())
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    private val exoPlayer: ExoPlayer
    private var progressJob: Job? = null
    private var activeQueue: List<AudioTrack> = emptyList()
    private var lastRecordedStartUri: String? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncFromPlayer()
            if (isPlaying) {
                startProgressTicker()
            } else {
                progressJob?.cancel()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncFromPlayer()
            val current = _playbackState.value.currentTrack
            if (current != null && current.contentUri != lastRecordedStartUri) {
                lastRecordedStartUri = current.contentUri
                onTrackStarted(current)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            syncFromPlayer()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            syncFromPlayer()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            syncFromPlayer()
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            _playbackState.update { it.copy(playbackSpeed = playbackParameters.speed) }
        }
    }

    init {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        exoPlayer = ExoPlayer.Builder(appContext)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .apply {
                addListener(playerListener)
            }
    }

    fun playTrack(track: AudioTrack, queue: List<AudioTrack>) {
        val resolvedQueue = if (queue.any { it.contentUri == track.contentUri }) queue else listOf(track)
        activeQueue = resolvedQueue
        lastRecordedStartUri = track.contentUri
        onTrackStarted(track)

        _playbackState.update {
            it.copy(
                currentTrack = track,
                durationMs = track.durationMs.coerceAtLeast(0L),
                positionMs = 0L,
            )
        }

        val items = resolvedQueue.map { it.toMediaItem() }
        val startIndex = resolvedQueue
            .indexOfFirst { it.contentUri == track.contentUri }
            .coerceAtLeast(0)
        exoPlayer.setMediaItems(items, startIndex, 0L)
        applyStoredParameters()
        exoPlayer.prepare()
        exoPlayer.play()
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            if (exoPlayer.playbackState == Player.STATE_IDLE && activeQueue.isNotEmpty()) {
                exoPlayer.prepare()
            }
            exoPlayer.play()
        }
    }

    fun seekTo(positionMs: Long) {
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
        _playbackState.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun skipNext() {
        if (exoPlayer.hasNextMediaItem()) {
            exoPlayer.seekToNextMediaItem()
        }
    }

    fun skipPrevious() {
        if (exoPlayer.currentPosition > 3000L || !exoPlayer.hasPreviousMediaItem()) {
            exoPlayer.seekTo(0L)
        } else {
            exoPlayer.seekToPreviousMediaItem()
        }
    }

    fun toggleShuffle() {
        exoPlayer.shuffleModeEnabled = !exoPlayer.shuffleModeEnabled
        syncFromPlayer()
    }

    fun cycleRepeatMode() {
        exoPlayer.repeatMode = when (exoPlayer.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        syncFromPlayer()
    }

    fun setSpeedAndPitch(speed: Float, pitchSemitones: Float) {
        val clampedSpeed = speed.coerceIn(0.25f, 3.0f)
        val clampedPitch = pitchSemitones.coerceIn(-12.0f, 12.0f)
        _playbackState.update {
            it.copy(
                playbackSpeed = clampedSpeed,
                pitchSemitones = clampedPitch,
            )
        }
        applyStoredParameters()
    }

    private fun applyStoredParameters() {
        val current = _playbackState.value
        val pitchMultiplier = 2.0f.pow(current.pitchSemitones / 12.0f)
        exoPlayer.playbackParameters = PlaybackParameters(current.playbackSpeed, pitchMultiplier)
    }

    private fun syncFromPlayer() {
        val currentId = exoPlayer.currentMediaItem?.mediaId
        val matchedTrack = activeQueue.firstOrNull { it.contentUri == currentId }
            ?: exoPlayer.currentMediaItem?.toFallbackTrack()
            ?: _playbackState.value.currentTrack
        val duration = exoPlayer.duration.takeIf { it > 0L }
            ?: matchedTrack?.durationMs
            ?: 0L

        _playbackState.update { state ->
            state.copy(
                currentTrack = matchedTrack,
                isPlaying = exoPlayer.isPlaying,
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                shuffleEnabled = exoPlayer.shuffleModeEnabled,
                repeatMode = exoPlayer.repeatMode,
                hasNext = exoPlayer.hasNextMediaItem(),
                hasPrevious = exoPlayer.hasPreviousMediaItem() || exoPlayer.currentPosition > 0L,
            )
        }
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            var accumulatedMs = 0L
            while (isActive) {
                if (exoPlayer.isPlaying) {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val dur = exoPlayer.duration.takeIf { it > 0L }
                        ?: _playbackState.value.durationMs
                    _playbackState.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = dur,
                            isPlaying = true,
                        )
                    }
                    accumulatedMs += 250L
                    if (accumulatedMs >= 1000L) {
                        val track = _playbackState.value.currentTrack
                        if (track != null) {
                            onListeningElapsed(track, accumulatedMs)
                        }
                        accumulatedMs = 0L
                    }
                }
                delay(250L)
            }
        }
    }

    fun release() {
        progressJob?.cancel()
        exoPlayer.removeListener(playerListener)
        exoPlayer.release()
        scope.cancel()
    }

    private fun AudioTrack.toMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .apply {
                albumArtUri?.let { setArtworkUri(Uri.parse(it)) }
            }
            .build()

        return MediaItem.Builder()
            .setMediaId(contentUri)
            .setUri(Uri.parse(contentUri))
            .setMediaMetadata(metadata)
            .build()
    }

    private fun MediaItem.toFallbackTrack(): AudioTrack? {
        val uri = localConfiguration?.uri?.toString() ?: mediaId.takeIf { it.isNotBlank() } ?: return null
        return AudioTrack(
            id = uri,
            contentUri = uri,
            title = mediaMetadata.title?.toString() ?: "Audio local",
            artist = mediaMetadata.artist?.toString() ?: "Artista desconocido",
            album = mediaMetadata.albumTitle?.toString() ?: "Álbum desconocido",
            durationMs = 0L,
            albumArtUri = mediaMetadata.artworkUri?.toString(),
        )
    }
}
