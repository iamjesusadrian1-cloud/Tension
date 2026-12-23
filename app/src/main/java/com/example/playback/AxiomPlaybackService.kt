package com.example.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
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
            triggerNotificationUpdate()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    @OptIn(UnstableApi::class)
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        NotificationHelper.ensureChannels(this)
        if (!PlaybackRuntime.isPlaybackNotificationEnabled() && !startInForegroundRequired) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            runCatching {
                NotificationManagerCompat.from(this)
                    .cancel(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID)
            }
            return
        }
        super.onUpdateNotification(session, startInForegroundRequired)
    }

    @OptIn(UnstableApi::class)
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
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
    private fun syncPlaybackNotification() {
        NotificationHelper.ensureChannels(this)
        val session = mediaSession ?: return
        if (session.player.mediaItemCount > 0) {
            triggerNotificationUpdate()
        }
    }

    @OptIn(UnstableApi::class)
    private fun hideNotificationIfNotForeground() {
        val player = mediaSession?.player
        if (player?.isPlaying != true) {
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
        private const val REQUEST_OPEN_PLAYER = 2001

        @Volatile
        private var activeInstance: AxiomPlaybackService? = null

        @Volatile
        private var latestIsFavorite: Boolean = false

        fun isServiceActive(): Boolean = activeInstance != null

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
