package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.playback.PlaybackRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AxiomPlayerWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        val pendingResult = goAsync()
        widgetScope.launch {
            try {
                updateWidgetsInternal(context.applicationContext, appWidgetManager, appWidgetIds)
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action in CONTROL_ACTIONS) {
            val pendingResult = goAsync()
            val appContext = context.applicationContext
            widgetScope.launch {
                try {
                    when (action) {
                        ACTION_PLAY_PAUSE -> PlaybackRuntime.handleWidgetPlayPause(appContext)
                        ACTION_PREV -> PlaybackRuntime.handleWidgetPrevious(appContext)
                        ACTION_NEXT -> PlaybackRuntime.handleWidgetNext(appContext)
                        ACTION_TOGGLE_FAVORITE -> PlaybackRuntime.toggleCurrentTrackFavorite(appContext)
                    }
                    val manager = AppWidgetManager.getInstance(appContext)
                    val ids = manager.getAppWidgetIds(
                        ComponentName(appContext, AxiomPlayerWidgetProvider::class.java),
                    )
                    if (ids.isNotEmpty()) {
                        updateWidgetsInternal(appContext, manager, ids)
                    }
                } finally {
                    runCatching { pendingResult.finish() }
                }
            }
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "com.example.widget.ACTION_PLAY_PAUSE"
        const val ACTION_PREV = "com.example.widget.ACTION_PREV"
        const val ACTION_NEXT = "com.example.widget.ACTION_NEXT"
        const val ACTION_TOGGLE_FAVORITE = "com.example.widget.ACTION_TOGGLE_FAVORITE"

        private val CONTROL_ACTIONS = setOf(
            ACTION_PLAY_PAUSE,
            ACTION_PREV,
            ACTION_NEXT,
            ACTION_TOGGLE_FAVORITE,
        )

        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        fun requestUpdate(context: Context) {
            val appContext = context.applicationContext
            val manager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull() ?: return
            val component = ComponentName(appContext, AxiomPlayerWidgetProvider::class.java)
            val ids = runCatching { manager.getAppWidgetIds(component) }.getOrNull() ?: return
            if (ids.isEmpty()) return

            widgetScope.launch {
                updateWidgetsInternal(appContext, manager, ids)
            }
        }

        private suspend fun updateWidgetsInternal(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
        ) {
            val snapshot = PlaybackRuntime.getWidgetSnapshot(context)
            val track = snapshot.track
            val artBitmap = WidgetArtworkLoader.loadRoundedArtwork(context, track?.albumArtUri)

            val titleText = track?.title ?: context.getString(R.string.widget_no_track_title)
            val artistText = track?.artist ?: context.getString(R.string.widget_no_track_subtitle)

            val openIntent = PendingIntent.getActivity(
                context,
                100,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MainActivity.EXTRA_OPEN_PLAYER, true)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val prevIntent = controlPendingIntent(context, 101, ACTION_PREV)
            val playPauseIntent = controlPendingIntent(context, 102, ACTION_PLAY_PAUSE)
            val nextIntent = controlPendingIntent(context, 103, ACTION_NEXT)
            val favIntent = controlPendingIntent(context, 104, ACTION_TOGGLE_FAVORITE)

            for (appWidgetId in appWidgetIds) {
                val views = RemoteViews(context.packageName, R.layout.widget_axiom_player)
                views.setTextViewText(R.id.widget_track_title, titleText)
                views.setTextViewText(R.id.widget_track_artist, artistText)

                if (artBitmap != null) {
                    views.setImageViewBitmap(R.id.widget_album_art, artBitmap)
                } else {
                    views.setImageViewResource(R.id.widget_album_art, R.drawable.ic_axiom_logo)
                }

                views.setImageViewResource(
                    R.id.widget_btn_play_pause,
                    if (snapshot.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
                )
                views.setContentDescription(
                    R.id.widget_btn_play_pause,
                    context.getString(if (snapshot.isPlaying) R.string.cd_pause else R.string.cd_play),
                )

                views.setImageViewResource(
                    R.id.widget_btn_favorite,
                    if (snapshot.isFavorite) {
                        R.drawable.ic_widget_heart_filled
                    } else {
                        R.drawable.ic_notif_heart_outline
                    },
                )
                views.setContentDescription(
                    R.id.widget_btn_favorite,
                    context.getString(if (snapshot.isFavorite) R.string.cd_unfavorite else R.string.cd_favorite),
                )

                views.setOnClickPendingIntent(R.id.widget_root_container, openIntent)
                views.setOnClickPendingIntent(R.id.widget_album_art, openIntent)
                views.setOnClickPendingIntent(R.id.widget_track_info, openIntent)
                views.setOnClickPendingIntent(R.id.widget_btn_prev, prevIntent)
                views.setOnClickPendingIntent(R.id.widget_btn_play_pause, playPauseIntent)
                views.setOnClickPendingIntent(R.id.widget_btn_next, nextIntent)
                views.setOnClickPendingIntent(R.id.widget_btn_favorite, favIntent)

                runCatching {
                    appWidgetManager.updateAppWidget(appWidgetId, views)
                }
            }
        }

        private fun controlPendingIntent(
            context: Context,
            requestCode: Int,
            action: String,
        ): PendingIntent {
            val intent = Intent(context, AxiomPlayerWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
