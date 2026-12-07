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
import com.example.model.AudioSettingsState
import com.example.model.AudioTrack
import com.example.model.EqualizerState
import com.example.model.SleepTimerState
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
    private val onPlaybackVisualChanged: (AudioTrack?, Boolean) -> Unit = { _, _ -> },
    private val onSleepTimerEnded: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _playbackState = MutableStateFlow(PlaybackUiState())
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    private val _sleepTimerState = MutableStateFlow(SleepTimerState())
    val sleepTimerState: StateFlow<SleepTimerState> = _sleepTimerState.asStateFlow()

    private val equalizerEngine = EqualizerEngine()
    val dspEngineType: StateFlow<DspEngineType> = equalizerEngine.engineType

    private val exoPlayer: ExoPlayer
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var fadeJob: Job? = null
    private var activeQueue: List<AudioTrack> = emptyList()
    private var lastRecordedStartUri: String? = null
    private var slowedReverbEnabled: Boolean = false
    private var slowedSpeed: Float = 0.84f
    private var latestEqualizerState: EqualizerState = EqualizerState()
    private var audioSettings: AudioSettingsState = AudioSettingsState()
    private var crossfadeTriggerLockUri: String? = null
    private var sleepWaitingForSongEnd: Boolean = false

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            syncFromPlayer()
            onPlaybackVisualChanged(_playbackState.value.currentTrack, isPlaying)
            if (isPlaying) {
                startProgressTicker()
            } else {
                progressJob?.cancel()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (sleepWaitingForSongEnd) {
                sleepWaitingForSongEnd = false
                exoPlayer.pause()
                exoPlayer.volume = targetBaseVolume()
                clearSleepTimerInternal(notifyEnded = true)
                syncFromPlayer()
                return
            }

            crossfadeTriggerLockUri = null
            syncFromPlayer()
            val current = _playbackState.value.currentTrack
            if (current != null && current.contentUri != lastRecordedStartUri) {
                lastRecordedStartUri = current.contentUri
                onTrackStarted(current)
            }
            onPlaybackVisualChanged(current, exoPlayer.isPlaying)
            if (audioSettings.crossfadeSeconds > 0 && exoPlayer.isPlaying) {
                fadeVolume(from = 0.08f, to = targetBaseVolume(), durationMs = (audioSettings.crossfadeSeconds * 450L).coerceAtMost(2400L))
            } else {
                exoPlayer.volume = targetBaseVolume()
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
            // Keep UI speed separate when slowed+reverb scales actual rate
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            equalizerEngine.attachToSession(audioSessionId)
            exoPlayer.setAuxEffectInfo(equalizerEngine.getAuxEffectInfo())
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

        val initialSessionId = exoPlayer.audioSessionId
        if (initialSessionId != C.AUDIO_SESSION_ID_UNSET && initialSessionId > 0) {
            equalizerEngine.attachToSession(initialSessionId)
            exoPlayer.setAuxEffectInfo(equalizerEngine.getAuxEffectInfo())
        }
    }

    fun playTrack(track: AudioTrack, queue: List<AudioTrack>) {
        val resolvedQueue = if (queue.any { it.contentUri == track.contentUri }) queue else listOf(track)
        activeQueue = resolvedQueue
        lastRecordedStartUri = track.contentUri
        crossfadeTriggerLockUri = null
        sleepWaitingForSongEnd = false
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
        exoPlayer.volume = targetBaseVolume()
        exoPlayer.prepare()
        exoPlayer.play()
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) {
            if (audioSettings.fadeOnPauseEnabled) {
                fadeJob?.cancel()
                fadeJob = scope.launch {
                    fadeVolumeSuspending(from = exoPlayer.volume, to = 0f, durationMs = 200L)
                    exoPlayer.pause()
                    exoPlayer.volume = targetBaseVolume()
                }
            } else {
                exoPlayer.pause()
            }
        } else {
            if (exoPlayer.playbackState == Player.STATE_IDLE && activeQueue.isNotEmpty()) {
                exoPlayer.prepare()
            }
            if (audioSettings.fadeOnPauseEnabled) {
                exoPlayer.volume = 0.05f
                exoPlayer.play()
                fadeVolume(from = 0.05f, to = targetBaseVolume(), durationMs = 220L)
            } else {
                exoPlayer.volume = targetBaseVolume()
                exoPlayer.play()
            }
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

    fun setShuffleEnabled(enabled: Boolean) {
        if (exoPlayer.shuffleModeEnabled != enabled) {
            exoPlayer.shuffleModeEnabled = enabled
            syncFromPlayer()
        }
    }

    fun cycleRepeatMode() {
        exoPlayer.repeatMode = when (exoPlayer.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        syncFromPlayer()
    }

    fun applyAudioSettings(settings: AudioSettingsState) {
        audioSettings = settings
        exoPlayer.skipSilenceEnabled = settings.skipSilenceEnabled
        exoPlayer.pauseAtEndOfMediaItems = !settings.gaplessEnabled
        exoPlayer.volume = targetBaseVolume()
    }

    fun applyEqualizer(state: EqualizerState) {
        latestEqualizerState = state
        slowedReverbEnabled = state.slowedReverbEnabled
        slowedSpeed = state.slowedSpeed.coerceIn(0.65f, 0.95f)
        if (exoPlayer.audioSessionId != C.AUDIO_SESSION_ID_UNSET && exoPlayer.audioSessionId > 0) {
            equalizerEngine.attachToSession(exoPlayer.audioSessionId)
        }
        equalizerEngine.applySettings(state)
        exoPlayer.setAuxEffectInfo(equalizerEngine.getAuxEffectInfo())
        applyStoredParameters()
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

    fun startSleepTimer(
        minutes: Int,
        fadeOutBeforeStop: Boolean,
        finishCurrentSong: Boolean,
    ) {
        val clamped = minutes.coerceIn(1, 240)
        sleepTimerJob?.cancel()
        sleepWaitingForSongEnd = false
        val totalMs = clamped * 60_000L
        _sleepTimerState.value = SleepTimerState(
            isActive = true,
            totalMinutes = clamped,
            remainingMs = totalMs,
            fadeOutBeforeStop = fadeOutBeforeStop,
            finishCurrentSong = finishCurrentSong,
        )

        sleepTimerJob = scope.launch {
            var remaining = totalMs
            while (remaining > 0L && isActive) {
                delay(1000L)
                remaining = (remaining - 1000L).coerceAtLeast(0L)
                _sleepTimerState.update { it.copy(remainingMs = remaining) }

                if (fadeOutBeforeStop && !finishCurrentSong && remaining in 1L..5000L && exoPlayer.isPlaying) {
                    val ratio = (remaining / 5000f).coerceIn(0.08f, 1f)
                    exoPlayer.volume = targetBaseVolume() * ratio
                }
            }
            if (!isActive) return@launch

            if (finishCurrentSong && exoPlayer.isPlaying) {
                sleepWaitingForSongEnd = true
                _sleepTimerState.update { it.copy(remainingMs = 0L) }
            } else {
                exoPlayer.pause()
                exoPlayer.volume = targetBaseVolume()
                clearSleepTimerInternal(notifyEnded = true)
            }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepWaitingForSongEnd = false
        exoPlayer.volume = targetBaseVolume()
        _sleepTimerState.update {
            it.copy(
                isActive = false,
                totalMinutes = 0,
                remainingMs = 0L,
            )
        }
    }

    private fun clearSleepTimerInternal(notifyEnded: Boolean) {
        sleepTimerJob?.cancel()
        sleepWaitingForSongEnd = false
        _sleepTimerState.update {
            it.copy(
                isActive = false,
                totalMinutes = 0,
                remainingMs = 0L,
            )
        }
        if (notifyEnded) {
            onSleepTimerEnded()
        }
    }

    private fun targetBaseVolume(): Float {
        return if (audioSettings.volumeNormalization) 0.88f else 1.0f
    }

    private fun fadeVolume(from: Float, to: Float, durationMs: Long) {
        fadeJob?.cancel()
        fadeJob = scope.launch {
            fadeVolumeSuspending(from, to, durationMs)
        }
    }

    private suspend fun fadeVolumeSuspending(from: Float, to: Float, durationMs: Long) {
        val steps = 10
        val stepDelay = (durationMs / steps).coerceAtLeast(15L)
        for (i in 1..steps) {
            val fraction = i / steps.toFloat()
            exoPlayer.volume = (from + (to - from) * fraction).coerceIn(0f, 1f)
            delay(stepDelay)
        }
    }

    private fun applyStoredParameters() {
        val current = _playbackState.value
        val manualPitch = 2.0f.pow(current.pitchSemitones / 12.0f)
        val effectiveSpeed = if (slowedReverbEnabled) {
            (current.playbackSpeed * slowedSpeed).coerceIn(0.45f, 1.25f)
        } else {
            current.playbackSpeed
        }
        val effectivePitch = if (slowedReverbEnabled) {
            (manualPitch * slowedSpeed).coerceIn(0.50f, 1.25f)
        } else {
            manualPitch
        }
        exoPlayer.playbackParameters = PlaybackParameters(effectiveSpeed, effectivePitch)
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

                    // Smooth crossfade near track end when enabled
                    val crossfadeMs = audioSettings.crossfadeSeconds * 1000L
                    val currentTrack = _playbackState.value.currentTrack
                    if (
                        crossfadeMs > 0L &&
                        dur > crossfadeMs + 1500L &&
                        exoPlayer.repeatMode != Player.REPEAT_MODE_ONE &&
                        exoPlayer.hasNextMediaItem() &&
                        currentTrack != null &&
                        crossfadeTriggerLockUri != currentTrack.contentUri
                    ) {
                        val remaining = dur - pos
                        if (remaining in 1L..crossfadeMs) {
                            val halfFade = (crossfadeMs / 2L).coerceAtLeast(800L)
                            if (remaining <= halfFade) {
                                crossfadeTriggerLockUri = currentTrack.contentUri
                                exoPlayer.seekToNextMediaItem()
                            } else {
                                val fadeWindow = (crossfadeMs - halfFade).coerceAtLeast(500L)
                                val frac = ((remaining - halfFade).toFloat() / fadeWindow.toFloat()).coerceIn(0.08f, 1f)
                                exoPlayer.volume = targetBaseVolume() * frac
                            }
                        }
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

    fun clearTrackIfPlaying(contentUri: String) {
        val current = _playbackState.value.currentTrack ?: return
        if (current.contentUri != contentUri) return
        if (exoPlayer.hasNextMediaItem()) {
            exoPlayer.seekToNextMediaItem()
        } else {
            progressJob?.cancel()
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            activeQueue = emptyList()
            lastRecordedStartUri = null
            _playbackState.update {
                it.copy(
                    currentTrack = null,
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    hasNext = false,
                    hasPrevious = false,
                )
            }
            onPlaybackVisualChanged(null, false)
        }
    }

    fun clearIfDemo() {
        val current = _playbackState.value.currentTrack
        if (current?.isDemo == true) {
            progressJob?.cancel()
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            activeQueue = emptyList()
            lastRecordedStartUri = null
            _playbackState.update {
                it.copy(
                    currentTrack = null,
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    hasNext = false,
                    hasPrevious = false,
                )
            }
            onPlaybackVisualChanged(null, false)
        }
    }

    fun release() {
        progressJob?.cancel()
        sleepTimerJob?.cancel()
        fadeJob?.cancel()
        equalizerEngine.release()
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
