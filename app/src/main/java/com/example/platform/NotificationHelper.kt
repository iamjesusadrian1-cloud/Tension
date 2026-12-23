package com.example.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object NotificationHelper {
    const val CHANNEL_LIBRARY = "axiom_library_updates"
    const val CHANNEL_PLAYBACK = "axiom_playback_status"
    const val CHANNEL_SLEEP_TIMER = "axiom_sleep_timer"

    private const val NOTIF_ID_NEW_SONGS = 2101
    private const val NOTIF_ID_PLAYBACK = 2102
    private const val NOTIF_ID_SLEEP_TIMER = 2103
    private const val NOTIF_ID_BACKUP = 2104

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val libraryChannel = NotificationChannel(
            CHANNEL_LIBRARY,
            context.getString(R.string.notif_channel_library_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notif_channel_library_desc)
        }

        val playbackChannel = NotificationChannel(
            CHANNEL_PLAYBACK,
            context.getString(R.string.notif_channel_playback_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notif_channel_playback_desc)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val sleepChannel = NotificationChannel(
            CHANNEL_SLEEP_TIMER,
            context.getString(R.string.notif_channel_sleep_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notif_channel_sleep_desc)
        }

        manager.createNotificationChannels(listOf(libraryChannel, playbackChannel, sleepChannel))
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun shouldAutoPromptNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (hasNotificationPermission(context)) return false
        val prefs = context.getSharedPreferences("axiom_notif_prefs", Context.MODE_PRIVATE)
        return !prefs.getBoolean("auto_prompted_post_notifications", false)
    }

    fun markNotificationPermissionPrompted(context: Context) {
        context.getSharedPreferences("axiom_notif_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("auto_prompted_post_notifications", true)
            .apply()
    }

    fun notifyNewSongsAdded(context: Context, addedCount: Int) {
        if (addedCount <= 0 || !hasNotificationPermission(context)) return
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_LIBRARY)
            .setSmallIcon(R.drawable.ic_notif_axiom)
            .setContentTitle(context.getString(R.string.notif_new_songs_title))
            .setContentText(context.getString(R.string.notif_new_songs_body, addedCount))
            .setContentIntent(mainActivityPendingIntent(context))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        postNotification(context, NOTIF_ID_NEW_SONGS, notification)
    }

    fun notifyPlaybackState(
        context: Context,
        title: String,
        artist: String,
        isPlaying: Boolean,
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val statusText = if (isPlaying) {
            context.getString(R.string.notif_playback_playing, artist)
        } else {
            context.getString(R.string.notif_playback_paused, artist)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_PLAYBACK)
            .setSmallIcon(R.drawable.ic_notif_axiom)
            .setContentTitle(title)
            .setContentText(statusText)
            .setContentIntent(mainActivityPendingIntent(context))
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        postNotification(context, NOTIF_ID_PLAYBACK, notification)
    }

    fun clearPlaybackNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(NOTIF_ID_PLAYBACK)
        }
    }

    fun notifySleepTimerFinished(context: Context) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_SLEEP_TIMER)
            .setSmallIcon(R.drawable.ic_notif_axiom)
            .setContentTitle(context.getString(R.string.notif_sleep_finished_title))
            .setContentText(context.getString(R.string.notif_sleep_finished_body))
            .setContentIntent(mainActivityPendingIntent(context))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        postNotification(context, NOTIF_ID_SLEEP_TIMER, notification)
    }

    fun notifyDriveBackupReminder(context: Context, songCount: Int) {
        if (songCount <= 0 || !hasNotificationPermission(context)) return
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_LIBRARY)
            .setSmallIcon(R.drawable.ic_notif_axiom)
            .setContentTitle(context.getString(R.string.notif_backup_reminder_title))
            .setContentText(context.getString(R.string.notif_backup_reminder_body, songCount))
            .setContentIntent(mainActivityPendingIntent(context))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        postNotification(context, NOTIF_ID_BACKUP, notification)
    }

    @SuppressLint("MissingPermission")
    private fun postNotification(
        context: Context,
        notificationId: Int,
        notification: Notification,
    ) {
        if (!hasNotificationPermission(context)) return
        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    private fun mainActivityPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
