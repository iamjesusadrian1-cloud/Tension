package com.example.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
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
    val queue: List<AudioTrack> = emptyList(),
    val currentQueueIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val pitchSemitones: Float = 0.0f,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_ALL,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
)

enum class QueueShuffleResult {
    SHUFFLED,
    RESTORED,
    UNCHANGED,
}

class PlaybackController(
    context: Context,
    private val onTrackStarted: (AudioTrack) -> Unit = {},
    private val onListeningElapsed: (AudioTrack, Long) -> Unit = { _, _ -> },
    private val onPlaybackVisualChanged: (AudioTrack?, Boolean) -> Unit = { _, _ -> },
    private val onSleepTimerEnded: () -> Unit = {},
    private val onPlaybackSessionRequested: () -> Unit = {},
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
    internal val player: ExoPlayer
        get() = exoPlayer

    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var fadeJob: Job? = null
    private var activeQueue: List<AudioTrack> = emptyList()
    private var preShuffleQueue: List<AudioTrack> = emptyList()
    private var isQueueShuffled: Boolean = false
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
                onPlaybackSessionRequested()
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

        override fun onPlayerError(error: PlaybackException) {
            progressJob?.cancel()
            if (exoPlayer.hasNextMediaItem()) {
                runCatching {
                    exoPlayer.seekToNextMediaItem()
                    exoPlayer.prepare()
                    exoPlayer.play()
                }.onFailure {
                    exoPlayer.pause()
                    syncFromPlayer()
                    onPlaybackVisualChanged(_playbackState.value.currentTrack, false)
                }
            } else {
                runCatching { exoPlayer.pause() }
                syncFromPlayer()
                onPlaybackVisualChanged(_playbackState.value.currentTrack, false)
            }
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

        @OptIn(UnstableApi::class)
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (latestEqualizerState.enabled ||
                latestEqualizerState.slowedReverbEnabled ||
                equalizerEngine.engineType.value != DspEngineType.STANDBY
            ) {
                runCatching {
                    equalizerEngine.attachToSession(audioSessionId)
                    exoPlayer.setAuxEffectInfo(equalizerEngine.getAuxEffectInfo())
                }
            }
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
                repeatMode = Player.REPEAT_MODE_ALL
                addListener(playerListener)
            }
    }

    @OptIn(UnstableApi::class)
    fun ensureAudioEffectsAttached() {
        runCatching {
            val sessionId = exoPlayer.audioSessionId
            if (sessionId != C.AUDIO_SESSION_ID_UNSET && sessionId > 0) {
                equalizerEngine.attachToSession(sessionId)
                equalizerEngine.applySettings(latestEqualizerState)
                exoPlayer.setAuxEffectInfo(equalizerEngine.getAuxEffectInfo())
            }
        }
    }

    fun playTrack(
        track: AudioTrack,
        queue: List<AudioTrack>,
        markShuffled: Boolean = false,
        originalQueue: List<AudioTrack>? = null,
    ) {
        val resolvedQueue = if (queue.any { it.contentUri == track.contentUri }) queue else listOf(track)
        activeQueue = resolvedQueue
        preShuffleQueue = (originalQueue ?: resolvedQueue).toList()
        isQueueShuffled = markShuffled
        exoPlayer.shuffleModeEnabled = false
        lastRecordedStartUri = track.contentUri
        crossfadeTriggerLockUri = null
        sleepWaitingForSongEnd = false
        onTrackStarted(track)

        val items = resolvedQueue.map { it.toMediaItem() }
        val startIndex = resolvedQueue
            .indexOfFirst { it.contentUri == track.contentUri }
            .coerceAtLeast(0)

        _playbackState.update {
            it.copy(
                currentTrack = track,
                queue = resolvedQueue,
                currentQueueIndex = startIndex,
                durationMs = track.durationMs.coerceAtLeast(0L),
                positionMs = 0L,
                shuffleEnabled = markShuffled,
            )
        }

        exoPlayer.setMediaItems(items, startIndex, 0L)
        applyStoredParameters()
        exoPlayer.volume = targetBaseVolume()
        exoPlayer.prepare()
        exoPlayer.play()
        onPlaybackSessionRequested()
        syncFromPlayer()
    }

    fun restoreSessionIfEmpty(
        track: AudioTrack,
        queue: List<AudioTrack>,
        autoPlay: Boolean = false,
    ) {
        if (activeQueue.isNotEmpty() || exoPlayer.mediaItemCount > 0) return
        val resolvedQueue = if (queue.any { it.contentUri == track.contentUri }) queue else listOf(track)
        activeQueue = resolvedQueue
        preShuffleQueue = resolvedQueue.toList()
        isQueueShuffled = false
        exoPlayer.shuffleModeEnabled = false
        val items = resolvedQueue.map { it.toMediaItem() }
        val startIndex = resolvedQueue.indexOfFirst { it.contentUri == track.contentUri }.coerceAtLeast(0)
        _playbackState.update {
            it.copy(
                currentTrack = track,
                queue = resolvedQueue,
                currentQueueIndex = startIndex,
                durationMs = track.durationMs.coerceAtLeast(0L),
                positionMs = 0L,
            )
        }
        exoPlayer.setMediaItems(items, startIndex, 0L)
        applyStoredParameters()
        exoPlayer.volume = targetBaseVolume()
        exoPlayer.prepare()
        if (autoPlay) {
            lastRecordedStartUri = track.contentUri
            onTrackStarted(track)
            exoPlayer.play()
            onPlaybackSessionRequested()
        }
        syncFromPlayer()
    }

    fun togglePlayPause() {
        val fadeMs = if (audioSettings.fadeOnPauseEnabled) {
            audioSettings.fadeOnPauseDurationMs.coerceIn(0, com.example.model.MAX_FADE_PAUSE_MS).toLong()
        } else {
            0L
        }
        if (exoPlayer.isPlaying) {
            fadeJob?.cancel()
            if (fadeMs > 0L) {
                fadeJob = scope.launch {
                    fadeVolumeSuspending(from = exoPlayer.volume, to = 0f, durationMs = fadeMs)
                    exoPlayer.pause()
                    exoPlayer.volume = targetBaseVolume()
                }
            } else {
                exoPlayer.pause()
                exoPlayer.volume = targetBaseVolume()
            }
        } else {
            fadeJob?.cancel()
            if (exoPlayer.playbackState == Player.STATE_IDLE && activeQueue.isNotEmpty()) {
                exoPlayer.prepare()
            }
            onPlaybackSessionRequested()
            val target = targetBaseVolume()
            if (fadeMs > 0L) {
                val startVol = (target * 0.12f).coerceIn(0f, target)
                exoPlayer.volume = startVol
                exoPlayer.play()
                fadeVolume(from = startVol, to = target, durationMs = fadeMs)
            } else {
                exoPlayer.volume = target
                exoPlayer.play()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        exoPlayer.seekTo(positionMs.coerceAtLeast(0L))
        _playbackState.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun skipNext() {
        val itemCount = exoPlayer.mediaItemCount
        if (itemCount <= 0) return
        if (exoPlayer.hasNextMediaItem()) {
            exoPlayer.seekToNextMediaItem()
        } else if (itemCount > 1) {
            exoPlayer.seekTo(0, 0L)
            if (exoPlayer.playbackState == Player.STATE_IDLE) {
                exoPlayer.prepare()
            }
        } else {
            exoPlayer.seekTo(0L)
        }
    }

    fun skipPrevious() {
        val itemCount = exoPlayer.mediaItemCount
        if (itemCount <= 0) return
        if (exoPlayer.hasPreviousMediaItem()) {
            exoPlayer.seekToPreviousMediaItem()
        } else if (itemCount > 1) {
            exoPlayer.seekTo(itemCount - 1, 0L)
            if (exoPlayer.playbackState == Player.STATE_IDLE) {
                exoPlayer.prepare()
            }
        } else {
            exoPlayer.seekTo(0L)
        }
    }

    fun toggleShuffle() {
        if (toggleQueueShuffle() == QueueShuffleResult.UNCHANGED && activeQueue.size <= 1) {
            exoPlayer.shuffleModeEnabled = !exoPlayer.shuffleModeEnabled
            syncFromPlayer()
        }
    }

    fun setShuffleEnabled(enabled: Boolean) {
        if (enabled) {
            if (!isQueueShuffled) {
                toggleQueueShuffle()
            }
        } else {
            if (isQueueShuffled) {
                toggleQueueShuffle()
            } else {
                exoPlayer.shuffleModeEnabled = false
                syncFromPlayer()
            }
        }
    }

    fun toggleQueueShuffle(): QueueShuffleResult {
        if (activeQueue.isEmpty()) return QueueShuffleResult.UNCHANGED
        val curIdx = exoPlayer.currentMediaItemIndex.takeIf { it in activeQueue.indices }
            ?: activeQueue.indexOfFirst { it.contentUri == _playbackState.value.currentTrack?.contentUri }
                .takeIf { it in activeQueue.indices }
            ?: 0
        val current = activeQueue.getOrNull(curIdx) ?: return QueueShuffleResult.UNCHANGED

        if (isQueueShuffled) {
            val restoredBase = preShuffleQueue.ifEmpty { activeQueue }
            exoPlayer.shuffleModeEnabled = false
            if (curIdx + 1 < exoPlayer.mediaItemCount) {
                exoPlayer.removeMediaItems(curIdx + 1, exoPlayer.mediaItemCount)
            }
            if (curIdx > 0) {
                exoPlayer.removeMediaItems(0, curIdx)
            }
            val restoredIdx = restoredBase.indexOfFirst { it.contentUri == current.contentUri }
            if (restoredIdx >= 0) {
                val before = restoredBase.subList(0, restoredIdx)
                val after = restoredBase.subList(restoredIdx + 1, restoredBase.size)
                if (before.isNotEmpty()) {
                    exoPlayer.addMediaItems(0, before.map { it.toMediaItem() })
                }
                if (after.isNotEmpty()) {
                    exoPlayer.addMediaItems(after.map { it.toMediaItem() })
                }
                activeQueue = restoredBase
            } else {
                val after = restoredBase.filter { it.contentUri != current.contentUri }
                if (after.isNotEmpty()) {
                    exoPlayer.addMediaItems(after.map { it.toMediaItem() })
                }
                activeQueue = listOf(current) + after
            }
            preShuffleQueue = activeQueue
            isQueueShuffled = false
            syncFromPlayer()
            return QueueShuffleResult.RESTORED
        }

        if (activeQueue.size <= 1) return QueueShuffleResult.UNCHANGED
        preShuffleQueue = activeQueue.toList()
        val others = activeQueue.filterIndexed { index, _ -> index != curIdx }
        var remaining = others.shuffled()
        if (remaining.size > 1 && remaining == others) {
            remaining = others.shuffled()
        }

        exoPlayer.shuffleModeEnabled = false
        if (curIdx + 1 < exoPlayer.mediaItemCount) {
            exoPlayer.removeMediaItems(curIdx + 1, exoPlayer.mediaItemCount)
        }
        if (curIdx > 0) {
            exoPlayer.removeMediaItems(0, curIdx)
        }
        exoPlayer.addMediaItems(remaining.map { it.toMediaItem() })
        activeQueue = listOf(current) + remaining
        isQueueShuffled = true
        syncFromPlayer()
        return QueueShuffleResult.SHUFFLED
    }

    fun playQueueIndex(index: Int) {
        if (index !in activeQueue.indices) return
        exoPlayer.seekTo(index, 0L)
        if (exoPlayer.playbackState == Player.STATE_IDLE) {
            exoPlayer.prepare()
        }
        exoPlayer.volume = targetBaseVolume()
        exoPlayer.play()
        onPlaybackSessionRequested()
        syncFromPlayer()
    }

    fun reloadCurrentTrackIfMatches(contentUri: String) {
        val curIdx = exoPlayer.currentMediaItemIndex
        val current = activeQueue.getOrNull(curIdx) ?: _playbackState.value.currentTrack ?: return
        if (current.contentUri != contentUri) return
        val savedPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val wasPlaying = exoPlayer.isPlaying
        if (activeQueue.isNotEmpty() && curIdx in activeQueue.indices) {
            exoPlayer.setMediaItems(activeQueue.map { it.toMediaItem() }, curIdx, savedPos)
            applyStoredParameters()
            exoPlayer.prepare()
            if (wasPlaying) exoPlayer.play() else exoPlayer.pause()
            syncFromPlayer()
        }
    }

    fun updateTrackMetadata(
        contentUri: String,
        newTitle: String,
        newArtist: String?,
        newArtworkUri: String? = null,
    ) {
        val cleanedTitle = newTitle.trim()
        val cleanedArtist = newArtist?.trim()?.takeIf { it.isNotEmpty() }
        val cleanedArtwork = newArtworkUri?.takeIf { it.isNotBlank() }
        if (cleanedTitle.isEmpty() && cleanedArtwork == null) return

        activeQueue = activeQueue.map { item ->
            if (item.contentUri == contentUri) {
                item.copy(
                    title = cleanedTitle.ifEmpty { item.title },
                    artist = cleanedArtist ?: item.artist,
                    albumArtUri = cleanedArtwork ?: item.albumArtUri,
                )
            } else {
                item
            }
        }
        preShuffleQueue = preShuffleQueue.map { item ->
            if (item.contentUri == contentUri) {
                item.copy(
                    title = cleanedTitle.ifEmpty { item.title },
                    artist = cleanedArtist ?: item.artist,
                    albumArtUri = cleanedArtwork ?: item.albumArtUri,
                )
            } else {
                item
            }
        }
        _playbackState.update { state ->
            val updatedCurrent = state.currentTrack?.let { current ->
                if (current.contentUri == contentUri) {
                    current.copy(
                        title = cleanedTitle.ifEmpty { current.title },
                        artist = cleanedArtist ?: current.artist,
                        albumArtUri = cleanedArtwork ?: current.albumArtUri,
                    )
                } else {
                    current
                }
            }
            state.copy(
                currentTrack = updatedCurrent,
                queue = activeQueue,
            )
        }
        _playbackState.value.currentTrack?.let { current ->
            onPlaybackVisualChanged(current, exoPlayer.isPlaying)
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex !in activeQueue.indices || toIndex !in activeQueue.indices || fromIndex == toIndex) {
            return
        }
        val mutable = activeQueue.toMutableList()
        val moved = mutable.removeAt(fromIndex)
        mutable.add(toIndex, moved)
        activeQueue = mutable
        if (fromIndex < exoPlayer.mediaItemCount && toIndex < exoPlayer.mediaItemCount) {
            exoPlayer.moveMediaItem(fromIndex, toIndex)
        }
        syncFromPlayer()
    }

    fun clearQueueExceptCurrent(): Boolean {
        if (activeQueue.size <= 1) return false
        val curIdx = exoPlayer.currentMediaItemIndex.takeIf { it in activeQueue.indices } ?: 0
        val current = activeQueue[curIdx]
        if (curIdx + 1 < exoPlayer.mediaItemCount) {
            exoPlayer.removeMediaItems(curIdx + 1, exoPlayer.mediaItemCount)
        }
        if (curIdx > 0) {
            exoPlayer.removeMediaItems(0, curIdx)
        }
        activeQueue = listOf(current)
        preShuffleQueue = listOf(current)
        isQueueShuffled = false
        syncFromPlayer()
        return true
    }

    fun setRepeatMode(mode: Int) {
        exoPlayer.repeatMode = mode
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

    @OptIn(UnstableApi::class)
    fun applyAudioSettings(settings: AudioSettingsState) {
        audioSettings = settings
        runCatching {
            exoPlayer.skipSilenceEnabled = settings.skipSilenceEnabled
            exoPlayer.pauseAtEndOfMediaItems = !settings.gaplessEnabled
            exoPlayer.volume = targetBaseVolume()
        }
    }

    @OptIn(UnstableApi::class)
    fun applyEqualizer(state: EqualizerState) {
        latestEqualizerState = state
        slowedReverbEnabled = state.slowedReverbEnabled
        slowedSpeed = state.slowedSpeed.coerceIn(0.65f, 0.95f)
        val shouldAttach = state.enabled ||
            state.slowedReverbEnabled ||
            equalizerEngine.engineType.value != DspEngineType.STANDBY
        if (shouldAttach) {
            runCatching {
                if (exoPlayer.audioSessionId != C.AUDIO_SESSION_ID_UNSET && exoPlayer.audioSessionId > 0) {
                    equalizerEngine.attachToSession(exoPlayer.audioSessionId)
                }
                equalizerEngine.applySettings(state)
                exoPlayer.setAuxEffectInfo(equalizerEngine.getAuxEffectInfo())
            }
        }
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
        if (durationMs <= 0L) {
            exoPlayer.volume = to.coerceIn(0f, 1f)
            return
        }
        val startAt = android.os.SystemClock.elapsedRealtime()
        val isFadeOut = to < from
        while (true) {
            val elapsed = android.os.SystemClock.elapsedRealtime() - startAt
            val rawProgress = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            // Perceptual ease: drops quickly on fade-out and rises crisply on fade-in
            val eased = if (isFadeOut) {
                val inv = 1f - rawProgress
                1f - (inv * inv)
            } else {
                rawProgress * rawProgress
            }
            exoPlayer.volume = (from + (to - from) * eased).coerceIn(0f, 1f)
            if (rawProgress >= 1f) break
            val remaining = durationMs - elapsed
            delay(remaining.coerceIn(1L, 12L))
        }
        exoPlayer.volume = to.coerceIn(0f, 1f)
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
        val playerIdx = exoPlayer.currentMediaItemIndex
        val matchedIndex = when {
            playerIdx in activeQueue.indices &&
                (currentId == null || activeQueue[playerIdx].contentUri == currentId) -> playerIdx
            currentId != null -> activeQueue.indexOfFirst { it.contentUri == currentId }
            else -> -1
        }
        val matchedTrack = activeQueue.getOrNull(matchedIndex)
            ?: activeQueue.firstOrNull { it.contentUri == currentId }
            ?: exoPlayer.currentMediaItem?.toFallbackTrack()
            ?: _playbackState.value.currentTrack
        val duration = exoPlayer.duration.takeIf { it > 0L }
            ?: matchedTrack?.durationMs
            ?: 0L

        _playbackState.update { state ->
            state.copy(
                currentTrack = matchedTrack,
                queue = activeQueue,
                currentQueueIndex = matchedIndex,
                isPlaying = exoPlayer.isPlaying,
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                shuffleEnabled = isQueueShuffled || exoPlayer.shuffleModeEnabled,
                repeatMode = exoPlayer.repeatMode,
                hasNext = exoPlayer.hasNextMediaItem() || exoPlayer.mediaItemCount > 1,
                hasPrevious = exoPlayer.hasPreviousMediaItem() || exoPlayer.mediaItemCount > 1 || exoPlayer.currentPosition > 0L,
            )
        }
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            var accumulatedMs = 0L
            var accumulatedTrack: AudioTrack? = null
            var lastTickAt = android.os.SystemClock.elapsedRealtime()
            fun flushStats() {
                val track = accumulatedTrack ?: _playbackState.value.currentTrack
                if (track != null && accumulatedMs > 0L) {
                    onListeningElapsed(track, accumulatedMs)
                }
                accumulatedMs = 0L
            }
            try {
                while (isActive) {
                    val nowAt = android.os.SystemClock.elapsedRealtime()
                    val elapsedMs = (nowAt - lastTickAt).coerceIn(0L, 1500L)
                    lastTickAt = nowAt

                    if (exoPlayer.isPlaying) {
                        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                        val dur = exoPlayer.duration.takeIf { it > 0L }
                            ?: _playbackState.value.durationMs
                        _playbackState.update {
                            if (it.positionMs == pos && it.durationMs == dur && it.isPlaying) {
                                it
                            } else {
                                it.copy(
                                    positionMs = pos,
                                    durationMs = dur,
                                    isPlaying = true,
                                )
                            }
                        }

                        // Smooth crossfade near track end when enabled
                        val crossfadeMs = audioSettings.crossfadeSeconds * 1000L
                        val currentTrack = _playbackState.value.currentTrack
                        if (
                            crossfadeMs > 0L &&
                            dur > crossfadeMs + 1500L &&
                            exoPlayer.repeatMode != Player.REPEAT_MODE_ONE &&
                            exoPlayer.mediaItemCount > 1 &&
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

                        if (currentTrack != null && accumulatedTrack != null && accumulatedTrack?.contentUri != currentTrack.contentUri) {
                            flushStats()
                        }
                        accumulatedTrack = currentTrack
                        accumulatedMs += elapsedMs
                        if (accumulatedMs >= 30_000L) {
                            flushStats()
                        }
                    } else if (accumulatedMs > 0L) {
                        flushStats()
                    }
                    delay(250L)
                }
            } finally {
                if (accumulatedMs > 0L) {
                    flushStats()
                }
            }
        }
    }

    fun clearTrackIfPlaying(contentUri: String) {
        preShuffleQueue = preShuffleQueue.filterNot { it.contentUri == contentUri }
        val current = _playbackState.value.currentTrack ?: return
        val idxInQueue = activeQueue.indexOfFirst { it.contentUri == contentUri }
        if (current.contentUri != contentUri) {
            if (idxInQueue in activeQueue.indices) {
                val mutable = activeQueue.toMutableList()
                mutable.removeAt(idxInQueue)
                activeQueue = mutable
                if (idxInQueue < exoPlayer.mediaItemCount) {
                    exoPlayer.removeMediaItem(idxInQueue)
                }
                syncFromPlayer()
            }
            return
        }
        if (exoPlayer.hasNextMediaItem()) {
            exoPlayer.seekToNextMediaItem()
            if (idxInQueue in activeQueue.indices) {
                val mutable = activeQueue.toMutableList()
                mutable.removeAt(idxInQueue)
                activeQueue = mutable
                if (idxInQueue < exoPlayer.mediaItemCount) {
                    exoPlayer.removeMediaItem(idxInQueue)
                }
                syncFromPlayer()
            }
        } else {
            progressJob?.cancel()
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            activeQueue = emptyList()
            preShuffleQueue = emptyList()
            isQueueShuffled = false
            lastRecordedStartUri = null
            _playbackState.update {
                it.copy(
                    currentTrack = null,
                    queue = emptyList(),
                    currentQueueIndex = -1,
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
            .setIsPlayable(true)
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
