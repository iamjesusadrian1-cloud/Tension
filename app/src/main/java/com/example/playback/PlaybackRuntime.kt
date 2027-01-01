package com.example.playback

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.local.EqualizerSettingsEntity
import com.example.data.repository.AudioLibraryRepository
import com.example.model.AudioSettingsState
import com.example.model.AudioTrack
import com.example.model.EQ_MAX_DB
import com.example.model.EQ_MIN_DB
import com.example.model.EqualizerPreset
import com.example.model.EqualizerState
import com.example.model.NotificationSettingsState
import com.example.model.SleepTimerState
import com.example.platform.NotificationHelper
import com.example.widget.AxiomPlayerWidgetProvider
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WidgetTrackSnapshot(
    val track: AudioTrack?,
    val isPlaying: Boolean,
    val isFavorite: Boolean,
)

object PlaybackRuntime {
    private const val PREFS_NAME = "axiom_last_playback"
    private const val KEY_URI = "last_uri"
    private const val KEY_TITLE = "last_title"
    private const val KEY_ARTIST = "last_artist"
    private const val KEY_ALBUM = "last_album"
    private const val KEY_ART_URI = "last_art_uri"
    private const val KEY_DURATION_MS = "last_duration_ms"
    private const val KEY_IS_FAV = "last_is_fav"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var repositoryInstance: AudioLibraryRepository? = null

    @Volatile
    private var controllerInstance: PlaybackController? = null

    @Volatile
    private var collectorsStarted: Boolean = false

    private val _playbackState = MutableStateFlow(PlaybackUiState())
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    private val _sleepTimerState = MutableStateFlow(SleepTimerState())
    val sleepTimerState: StateFlow<SleepTimerState> = _sleepTimerState.asStateFlow()

    private val _dspEngineType = MutableStateFlow(DspEngineType.STANDBY)
    val dspEngineType: StateFlow<DspEngineType> = _dspEngineType.asStateFlow()

    @Volatile
    private var latestNotificationSettings = NotificationSettingsState()

    @Volatile
    private var mediaControllerFuture: ListenableFuture<MediaController>? = null

    @Volatile
    private var connectedMediaController: MediaController? = null

    @Volatile
    private var isConnectingMediaController: Boolean = false

    fun getRepository(context: Context): AudioLibraryRepository {
        val existing = repositoryInstance
        if (existing != null) return existing
        return synchronized(this) {
            repositoryInstance ?: AudioLibraryRepository(context.applicationContext).also {
                repositoryInstance = it
            }
        }
    }

    fun existingControllerOrNull(): PlaybackController? = controllerInstance

    fun warmUpControllerIfNeeded(context: Context) {
        if (controllerInstance == null) {
            getController(context)
        }
    }

    fun getController(context: Context): PlaybackController {
        val existing = controllerInstance
        if (existing != null) return existing
        val appContext = context.applicationContext
        val repo = getRepository(appContext)
        val created = synchronized(this) {
            controllerInstance ?: PlaybackController(
                context = appContext,
                onTrackStarted = { track ->
                    scope.launch { repo.recordTrackStarted(track) }
                },
                onListeningElapsed = { track, deltaMs ->
                    scope.launch { repo.recordListeningProgress(track, deltaMs) }
                },
                onPlaybackVisualChanged = { _, _ ->
                    AxiomPlayerWidgetProvider.requestUpdate(appContext)
                },
                onSleepTimerEnded = {
                    if (latestNotificationSettings.notifySleepTimer) {
                        NotificationHelper.notifySleepTimerFinished(appContext)
                    }
                    AxiomPlayerWidgetProvider.requestUpdate(appContext)
                },
                onPlaybackSessionRequested = {
                    ensurePlaybackServiceConnected(appContext)
                },
            ).also { controllerInstance = it }
        }
        startObservers(appContext, repo, created)
        return created
    }

    fun ensurePlaybackServiceConnected(context: Context) {
        val appContext = context.applicationContext
        val hasLoadedOrPlaying = _playbackState.value.currentTrack != null || _playbackState.value.isPlaying
        if (hasLoadedOrPlaying && !AxiomPlaybackService.isServiceActive()) {
            AxiomPlaybackService.ensureStartedForeground(appContext)
        }
        if (connectedMediaController?.isConnected == true) {
            if (AxiomPlaybackService.isServiceActive()) {
                if (_playbackState.value.currentTrack != null && latestNotificationSettings.notifyPlaybackStatus) {
                    AxiomPlaybackService.syncActiveNotification(appContext)
                }
                return
            }
            connectedMediaController = null
            mediaControllerFuture = null
        }
        if (isConnectingMediaController) return
        isConnectingMediaController = true
        runCatching {
            val token = SessionToken(
                appContext,
                ComponentName(appContext, AxiomPlaybackService::class.java),
            )
            val future = MediaController.Builder(appContext, token)
                .setListener(
                    object : MediaController.Listener {
                        override fun onDisconnected(controller: MediaController) {
                            connectedMediaController = null
                            mediaControllerFuture = null
                            isConnectingMediaController = false
                        }
                    },
                )
                .buildAsync()
            mediaControllerFuture = future
            future.addListener(
                {
                    isConnectingMediaController = false
                    runCatching {
                        connectedMediaController = future.get()
                        if (_playbackState.value.currentTrack != null && latestNotificationSettings.notifyPlaybackStatus) {
                            AxiomPlaybackService.syncActiveNotification(appContext)
                        }
                    }.onFailure {
                        connectedMediaController = null
                        mediaControllerFuture = null
                    }
                },
                MoreExecutors.directExecutor(),
            )
        }.onFailure {
            isConnectingMediaController = false
            connectedMediaController = null
            mediaControllerFuture = null
        }
    }

    fun onServiceDestroyed() {
        connectedMediaController = null
        mediaControllerFuture = null
        isConnectingMediaController = false
    }

    fun updateNotificationSettings(settings: NotificationSettingsState) {
        latestNotificationSettings = settings
    }

    fun isPlaybackNotificationEnabled(): Boolean = latestNotificationSettings.notifyPlaybackStatus

    fun onNotificationPermissionGranted(context: Context) {
        val appContext = context.applicationContext
        if (_playbackState.value.currentTrack != null && latestNotificationSettings.notifyPlaybackStatus) {
            AxiomPlaybackService.syncActiveNotification(appContext)
        }
    }

    fun toggleCurrentTrackFavorite(context: Context) {
        val appContext = context.applicationContext
        val repo = getRepository(appContext)
        scope.launch {
            val currentUri = controllerInstance?.playbackState?.value?.currentTrack?.contentUri
                ?: loadSavedLastTrack(appContext)?.contentUri
                ?: return@launch
            val favs = repo.favoriteUris.first()
            val nextFav = currentUri !in favs
            repo.setFavorite(currentUri, nextFav)
            AxiomPlaybackService.updateFavoriteIcon(nextFav)
            AxiomPlayerWidgetProvider.requestUpdate(appContext)
        }
    }

    suspend fun getWidgetSnapshot(context: Context): WidgetTrackSnapshot {
        val appContext = context.applicationContext
        val controller = controllerInstance
        val currentTrack = controller?.playbackState?.value?.currentTrack
            ?: loadSavedLastTrack(appContext)
        val isPlaying = controller?.playbackState?.value?.isPlaying == true
        val isFavorite = if (currentTrack != null) {
            val repo = getRepository(appContext)
            runCatching { currentTrack.contentUri in repo.favoriteUris.first() }
                .getOrDefault(loadSavedFavoriteFlag(appContext, currentTrack.contentUri))
        } else {
            false
        }
        return WidgetTrackSnapshot(
            track = currentTrack,
            isPlaying = isPlaying,
            isFavorite = isFavorite,
        )
    }

    suspend fun handleWidgetPlayPause(context: Context) {
        val appContext = context.applicationContext
        withContext(Dispatchers.Main.immediate) {
            val controller = getController(appContext)
            if (controller.playbackState.value.currentTrack != null) {
                controller.togglePlayPause()
                return@withContext
            }
            val restored = loadAvailableQueueAndTarget(appContext)
            if (restored != null) {
                val (target, queue) = restored
                controller.playTrack(target, queue)
            }
        }
    }

    suspend fun handleWidgetNext(context: Context) {
        val appContext = context.applicationContext
        withContext(Dispatchers.Main.immediate) {
            val controller = getController(appContext)
            if (controller.playbackState.value.queue.isNotEmpty()) {
                controller.skipNext()
                return@withContext
            }
            val restored = loadAvailableQueueAndTarget(appContext)
            if (restored != null) {
                val (target, queue) = restored
                val idx = queue.indexOfFirst { it.contentUri == target.contentUri }.coerceAtLeast(0)
                val next = queue.getOrNull(idx + 1) ?: queue.first()
                controller.playTrack(next, queue)
            }
        }
    }

    suspend fun handleWidgetPrevious(context: Context) {
        val appContext = context.applicationContext
        withContext(Dispatchers.Main.immediate) {
            val controller = getController(appContext)
            if (controller.playbackState.value.queue.isNotEmpty()) {
                controller.skipPrevious()
                return@withContext
            }
            val restored = loadAvailableQueueAndTarget(appContext)
            if (restored != null) {
                val (target, queue) = restored
                val idx = queue.indexOfFirst { it.contentUri == target.contentUri }.coerceAtLeast(0)
                val prev = if (idx > 0) queue[idx - 1] else queue.last()
                controller.playTrack(prev, queue)
            }
        }
    }

    private suspend fun loadAvailableQueueAndTarget(context: Context): Pair<AudioTrack, List<AudioTrack>>? {
        val repo = getRepository(context)
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val hasPerm = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        var tracks = repo.allTracks.first()
        if (tracks.isEmpty() && hasPerm) {
            repo.refreshMediaStore()
            tracks = repo.allTracks.first()
        }
        val saved = loadSavedLastTrack(context)
        return when {
            tracks.isNotEmpty() && saved != null -> {
                val matched = tracks.firstOrNull { it.contentUri == saved.contentUri } ?: tracks.first()
                matched to tracks
            }
            tracks.isNotEmpty() -> tracks.first() to tracks
            saved != null -> saved to listOf(saved)
            else -> null
        }
    }

    private fun startObservers(
        appContext: Context,
        repo: AudioLibraryRepository,
        controller: PlaybackController,
    ) {
        if (collectorsStarted) return
        synchronized(this) {
            if (collectorsStarted) return
            collectorsStarted = true
        }

        scope.launch(Dispatchers.IO) {
            NotificationHelper.ensureChannels(appContext)
            NotificationHelper.clearPlaybackNotification(appContext)
        }

        scope.launch {
            controller.playbackState.collect { _playbackState.value = it }
        }

        scope.launch {
            controller.sleepTimerState.collect { _sleepTimerState.value = it }
        }

        scope.launch {
            controller.dspEngineType.collect { _dspEngineType.value = it }
        }

        scope.launch {
            val prefs = repo.userPreferences.first()
            controller.setSpeedAndPitch(prefs.playbackSpeed, prefs.pitchSemitones)
        }

        scope.launch {
            repo.userPreferences.collect { prefs ->
                latestNotificationSettings = NotificationSettingsState(
                    notifyNewSongs = prefs.notifyNewSongs,
                    notifyPlaybackStatus = prefs.notifyPlaybackStatus,
                    notifySleepTimer = prefs.notifySleepTimer,
                    notifyBackupReminder = prefs.notifyBackupReminder,
                )
                controller.applyAudioSettings(
                    AudioSettingsState(
                        crossfadeSeconds = prefs.crossfadeSeconds.coerceIn(0, 12),
                        gaplessEnabled = prefs.gaplessEnabled,
                        volumeNormalization = prefs.volumeNormalization,
                        skipSilenceEnabled = prefs.skipSilenceEnabled,
                        fadeOnPauseEnabled = prefs.fadeOnPauseEnabled,
                        fadeOnPauseDurationMs = prefs.fadeOnPauseDurationMs.coerceIn(
                            0,
                            com.example.model.MAX_FADE_PAUSE_MS,
                        ),
                    ),
                )
            }
        }

        scope.launch {
            repo.equalizerSettings.collect { entity ->
                controller.applyEqualizer(entity.toModel())
            }
        }

        scope.launch {
            val trackAndPlayingFlow = controller.playbackState
                .map { it.currentTrack to it.isPlaying }
                .distinctUntilChanged()
            combine(
                trackAndPlayingFlow,
                repo.favoriteUris,
            ) { (track, isPlaying), favs ->
                Triple(track, isPlaying, track != null && track.contentUri in favs)
            }
                .distinctUntilChanged()
                .collect { (track, _, isFavorite) ->
                    if (track != null) {
                        saveLastTrackSnapshot(appContext, track, isFavorite)
                        if (latestNotificationSettings.notifyPlaybackStatus) {
                            AxiomPlaybackService.syncActiveNotification(appContext)
                        }
                    }
                    AxiomPlaybackService.updateFavoriteIcon(isFavorite)
                    AxiomPlayerWidgetProvider.requestUpdate(appContext)
                }
        }
    }

    private fun saveLastTrackSnapshot(
        context: Context,
        track: AudioTrack,
        isFavorite: Boolean,
    ) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_URI, track.contentUri)
            .putString(KEY_TITLE, track.title)
            .putString(KEY_ARTIST, track.artist)
            .putString(KEY_ALBUM, track.album)
            .putString(KEY_ART_URI, track.albumArtUri)
            .putLong(KEY_DURATION_MS, track.durationMs)
            .putBoolean(KEY_IS_FAV, isFavorite)
            .apply()
    }

    private fun loadSavedLastTrack(context: Context): AudioTrack? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uri = prefs.getString(KEY_URI, null)?.takeIf { it.isNotBlank() } ?: return null
        return AudioTrack(
            id = "saved_${uri.hashCode()}",
            contentUri = uri,
            title = prefs.getString(KEY_TITLE, null) ?: "SoundDeck",
            artist = prefs.getString(KEY_ARTIST, null) ?: "Artista desconocido",
            album = prefs.getString(KEY_ALBUM, null) ?: "Álbum desconocido",
            durationMs = prefs.getLong(KEY_DURATION_MS, 0L),
            albumArtUri = prefs.getString(KEY_ART_URI, null),
        )
    }

    private fun loadSavedFavoriteFlag(context: Context, uri: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_URI, null) == uri && prefs.getBoolean(KEY_IS_FAV, false)
    }

    private fun EqualizerSettingsEntity.toModel(): EqualizerState {
        val preset = runCatching { EqualizerPreset.valueOf(presetName) }
            .getOrDefault(EqualizerPreset.FLAT)
        val parsedBands = bandGainsCsv
            .split(',')
            .mapNotNull { it.trim().toFloatOrNull() }
            .let { list ->
                List(10) { idx -> (list.getOrNull(idx) ?: 0f).coerceIn(EQ_MIN_DB, EQ_MAX_DB) }
            }
        return EqualizerState(
            enabled = enabled,
            preset = preset,
            bandGainsDb = parsedBands,
            bassBoost = bassBoost.coerceIn(0f, 1f),
            virtualizer = virtualizer.coerceIn(0f, 1f),
            preAmpDb = preAmpDb.coerceIn(-10f, 12f),
            limiterEnabled = limiterEnabled,
            slowedReverbEnabled = slowedReverbEnabled,
            slowedSpeed = slowedSpeed.coerceIn(0.65f, 0.95f),
            reverbLevel = reverbLevel.coerceIn(0f, 1f),
        )
    }
}
