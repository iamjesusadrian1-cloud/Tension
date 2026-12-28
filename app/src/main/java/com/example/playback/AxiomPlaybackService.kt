package com.example.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.R
import com.example.platform.NotificationHelper
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

class AxiomPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private var currentIsFavorite: Boolean = false
    private val toggleFavoriteCommand = SessionCommand(ACTION_TOGGLE_FAVORITE, Bundle.EMPTY)

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        NotificationHelper.ensureChannels(this)
        setShowNotificationForIdlePlayer(SHOW_NOTIFICATION_FOR_IDLE_PLAYER_ALWAYS)

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(NotificationHelper.CHANNEL_PLAYBACK)
            .setChannelName(R.string.notif_channel_playback_name)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_notif_axiom)
            }
        setMediaNotificationProvider(notificationProvider)

        val controller = PlaybackRuntime.getController(this)
        val favUri = controller.playbackState.value.currentTrack?.contentUri
        currentIsFavorite = favUri != null && latestIsFavorite

        val session = MediaSession.Builder(this, controller.player)
            .setSessionActivity(createOpenPlayerPendingIntent())
            .setCallback(AxiomMediaSessionCallback())
            .setMediaButtonPreferences(listOf(buildFavoriteButton(currentIsFavorite)))
            .build()
        mediaSession = session
        addSession(session)

        if (controller.player.mediaItemCount > 0) {
            triggerNotificationUpdateSafely()
        }
    }

    @OptIn(UnstableApi::class)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NotificationHelper.ensureChannels(this)
        val player = mediaSession?.player
        // Immediately satisfy Android 8+ startForegroundService() contract so switching
        // to games or heavy apps never crashes with ForegroundServiceDidNotStartInTimeException.
        if (intent?.action == ACTION_START_FOREGROUND ||
            (player != null && player.mediaItemCount > 0 && (player.isPlaying || player.playWhenReady))
        ) {
            promoteToForegroundFallback()
        }
        val result = super.onStartCommand(intent, flags, startId)
        if (player != null && player.mediaItemCount > 0) {
            triggerNotificationUpdateSafely()
        }
        return if (result == START_NOT_STICKY) START_STICKY else result
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    @OptIn(UnstableApi::class)
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        NotificationHelper.ensureChannels(this)
        val player = session.player
        val hasActiveMedia = player.mediaItemCount > 0 && (player.isPlaying || player.playWhenReady)

        // Never drop foreground protection while audio is loaded and intended to play.
        if (!PlaybackRuntime.isPlaybackNotificationEnabled() && !startInForegroundRequired && !hasActiveMedia) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            runCatching {
                NotificationManagerCompat.from(this)
                    .cancel(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID)
            }
            return
        }

        val updated = runCatching {
            super.onUpdateNotification(session, startInForegroundRequired || hasActiveMedia)
        }
        if (updated.isFailure && (startInForegroundRequired || hasActiveMedia)) {
            promoteToForegroundFallback()
        }
    }

    @OptIn(UnstableApi::class)
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        // Only tear down the service if there is truly no active queue loaded.
        // Keeping the service alive across brief pauses prevents OEMs from closing
        // the player when the user switches to games or other apps.
        if (player == null || player.mediaItemCount == 0) {
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        mediaSession?.release()
        mediaSession = null
        PlaybackRuntime.onServiceDestroyed()
        super.onDestroy()
    }

    private fun refreshFavoriteButton(isFavorite: Boolean) {
        currentIsFavorite = isFavorite
        mediaSession?.setMediaButtonPreferences(listOf(buildFavoriteButton(isFavorite)))
    }

    @OptIn(UnstableApi::class)
    private fun triggerNotificationUpdateSafely() {
        runCatching {
            triggerNotificationUpdate()
        }.onFailure {
            promoteToForegroundFallback()
        }
    }

    @OptIn(UnstableApi::class)
    private fun promoteToForegroundFallback() {
        runCatching {
            val currentTrack = PlaybackRuntime.playbackState.value.currentTrack
            val title = currentTrack?.title ?: getString(R.string.app_name)
            val subtitle = currentTrack?.artist ?: getString(R.string.notif_channel_playback_name)
            val notification = NotificationCompat.Builder(this, NotificationHelper.CHANNEL_PLAYBACK)
                .setSmallIcon(R.drawable.ic_notif_axiom)
                .setContentTitle(title)
                .setContentText(subtitle)
                .setContentIntent(createOpenPlayerPendingIntent())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID,
                notification,
                serviceType,
            )
        }
    }

    @OptIn(UnstableApi::class)
    private fun syncPlaybackNotification() {
        NotificationHelper.ensureChannels(this)
        val session = mediaSession ?: return
        if (session.player.mediaItemCount > 0) {
            triggerNotificationUpdateSafely()
        }
    }

    @OptIn(UnstableApi::class)
    private fun hideNotificationIfNotForeground() {
        val player = mediaSession?.player
        if (player?.isPlaying != true && player?.playWhenReady != true) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            runCatching {
                NotificationManagerCompat.from(this)
                    .cancel(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID)
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun buildFavoriteButton(isFavorite: Boolean): CommandButton {
        val icon = if (isFavorite) {
            CommandButton.ICON_HEART_FILLED
        } else {
            CommandButton.ICON_HEART_UNFILLED
        }
        val label = getString(
            if (isFavorite) R.string.notif_action_unfavorite else R.string.notif_action_favorite,
        )
        return CommandButton.Builder(icon)
            .setDisplayName(label)
            .setSessionCommand(toggleFavoriteCommand)
            .build()
    }

    private fun createOpenPlayerPendingIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
        }
        return PendingIntent.getActivity(
            this,
            REQUEST_OPEN_PLAYER,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private inner class AxiomMediaSessionCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                .buildUpon()
                .add(toggleFavoriteCommand)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == ACTION_TOGGLE_FAVORITE) {
                PlaybackRuntime.toggleCurrentTrackFavorite(this@AxiomPlaybackService)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }
    }

    companion object {
        const val ACTION_TOGGLE_FAVORITE = "com.example.playback.ACTION_TOGGLE_FAVORITE"
        const val ACTION_START_FOREGROUND = "com.example.playback.ACTION_START_FOREGROUND"
        private const val REQUEST_OPEN_PLAYER = 2001

        @Volatile
        private var activeInstance: AxiomPlaybackService? = null

        @Volatile
        private var latestIsFavorite: Boolean = false

        fun isServiceActive(): Boolean = activeInstance != null

        fun ensureStartedForeground(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, AxiomPlaybackService::class.java).apply {
                action = ACTION_START_FOREGROUND
            }
            runCatching {
                ContextCompat.startForegroundService(appContext, intent)
            }.onFailure {
                runCatching { appContext.startService(intent) }
            }
        }

        fun updateFavoriteIcon(isFavorite: Boolean) {
            latestIsFavorite = isFavorite
            activeInstance?.refreshFavoriteButton(isFavorite)
        }

        fun syncActiveNotification(context: Context) {
            val instance = activeInstance
            if (instance != null) {
                instance.syncPlaybackNotification()
            } else {
                PlaybackRuntime.ensurePlaybackServiceConnected(context)
            }
        }

        fun hideNotificationIfPaused() {
            activeInstance?.hideNotificationIfNotForeground()
        }
    }
}
