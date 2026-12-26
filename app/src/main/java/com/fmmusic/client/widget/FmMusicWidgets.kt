package com.fmmusic.client.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.fmmusic.client.MainActivity
import com.fmmusic.client.MusicApplication
import com.fmmusic.client.R
import com.fmmusic.client.playback.PlaybackService

/**
 * Compact horizontal pill widget showing artwork, track title/artist, and Prev / Play-Pause / Next.
 */
class MusicPillWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        WidgetUpdateHelper.updatePillWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        WidgetUpdateHelper.handleBroadcastActionIfNeeded(context, intent.action)
    }
}

/**
 * Expressive rounded card widget showing artwork, status label, title/artist, progress bar,
 * and Prev / Play-Pause pill / Next controls.
 */
class ExpressiveWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        WidgetUpdateHelper.updateExpressiveWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        WidgetUpdateHelper.handleBroadcastActionIfNeeded(context, intent.action)
    }
}

/**
 * Compact square disc-style widget showing centered artwork badge, title/artist,
 * and Play-Pause / Next controls.
 */
class TurntableWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        WidgetUpdateHelper.updateTurntableWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        WidgetUpdateHelper.handleBroadcastActionIfNeeded(context, intent.action)
    }
}

/**
 * Shared builder and safe updater for all FM Music home screen widgets.
 *
 * Reuses the exact action strings handled by [PlaybackService.onStartCommand].
 */
object WidgetUpdateHelper {
    const val ACTION_WIDGET_PREV = "com.fmmusic.client.CMD_PREV"
    const val ACTION_WIDGET_TOGGLE = "com.fmmusic.client.CMD_PLAY_PAUSE"
    const val ACTION_WIDGET_NEXT = "com.fmmusic.client.CMD_NEXT"

    private const val DEFAULT_TITLE = "FM Music"
    private const val DEFAULT_ARTIST = "Tap to play"

    private const val REQ_OPEN_APP = 3100
    private const val REQ_PREV = 3101
    private const val REQ_TOGGLE = 3102
    private const val REQ_NEXT = 3103

    private data class Snapshot(
        val title: String,
        val artist: String,
        val isPlaying: Boolean,
        val progressPercent: Int
    )

    /**
     * Safely updates all active instances of all 3 home screen widgets.
     * When [progressOnly] is true, only [ExpressiveWidgetProvider] is redrawn because
     * the pill and turntable widgets do not display a progress bar.
     */
    fun updateAll(
        context: Context,
        title: String,
        artist: String,
        isPlaying: Boolean,
        progressPercent: Int = 0,
        progressOnly: Boolean = false
    ) {
        runCatching {
            val appContext = context.applicationContext ?: context
            val manager = AppWidgetManager.getInstance(appContext)
            val safeTitle = title.trim().ifBlank { DEFAULT_TITLE }
            val safeArtist = artist.trim().ifBlank { DEFAULT_ARTIST }
            val safeProgress = progressPercent.coerceIn(0, 100)

            if (!progressOnly) {
                val pillIds = manager.getAppWidgetIds(
                    ComponentName(appContext, MusicPillWidgetProvider::class.java)
                )
                if (pillIds.isNotEmpty()) {
                    val views = buildPillViews(appContext, safeTitle, safeArtist, isPlaying)
                    manager.updateAppWidget(pillIds, views)
                }
            }

            val expressiveIds = manager.getAppWidgetIds(
                ComponentName(appContext, ExpressiveWidgetProvider::class.java)
            )
            if (expressiveIds.isNotEmpty()) {
                val views = buildExpressiveViews(
                    appContext,
                    safeTitle,
                    safeArtist,
                    isPlaying,
                    safeProgress
                )
                manager.updateAppWidget(expressiveIds, views)
            }

            if (!progressOnly) {
                val turntableIds = manager.getAppWidgetIds(
                    ComponentName(appContext, TurntableWidgetProvider::class.java)
                )
                if (turntableIds.isNotEmpty()) {
                    val views = buildTurntableViews(appContext, safeTitle, safeArtist, isPlaying)
                    manager.updateAppWidget(turntableIds, views)
                }
            }
        }
    }

    internal fun updatePillWidgets(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        runCatching {
            if (appWidgetIds.isEmpty()) return@runCatching
            val snap = readCurrentSnapshot(context)
            val views = buildPillViews(context, snap.title, snap.artist, snap.isPlaying)
            appWidgetManager.updateAppWidget(appWidgetIds, views)
        }
    }

    internal fun updateExpressiveWidgets(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        runCatching {
            if (appWidgetIds.isEmpty()) return@runCatching
            val snap = readCurrentSnapshot(context)
            val views = buildExpressiveViews(
                context,
                snap.title,
                snap.artist,
                snap.isPlaying,
                snap.progressPercent
            )
            appWidgetManager.updateAppWidget(appWidgetIds, views)
        }
    }

    internal fun updateTurntableWidgets(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        runCatching {
            if (appWidgetIds.isEmpty()) return@runCatching
            val snap = readCurrentSnapshot(context)
            val views = buildTurntableViews(context, snap.title, snap.artist, snap.isPlaying)
            appWidgetManager.updateAppWidget(appWidgetIds, views)
        }
    }

    internal fun handleBroadcastActionIfNeeded(context: Context, action: String?) {
        if (action != ACTION_WIDGET_PREV &&
            action != ACTION_WIDGET_TOGGLE &&
            action != ACTION_WIDGET_NEXT
        ) {
            return
        }
        runCatching {
            val serviceIntent = Intent(context, PlaybackService::class.java).apply {
                this.action = action
                putExtra(PlaybackService.EXTRA_START_FOREGROUND, true)
            }
            ContextCompat.startForegroundService(context, serviceIntent)
        }
    }

    private fun readCurrentSnapshot(context: Context): Snapshot {
        return runCatching {
            val app = context.applicationContext as? MusicApplication
                ?: return@runCatching Snapshot(DEFAULT_TITLE, DEFAULT_ARTIST, false, 0)
            val st = app.playbackManager.state.value
            val prog = app.playbackManager.progressState.value
            val track = st.currentTrack
            val title = track?.title?.trim()?.takeIf { it.isNotBlank() } ?: DEFAULT_TITLE
            val artist = track?.artist?.trim()?.takeIf { it.isNotBlank() } ?: DEFAULT_ARTIST
            val durationMs = prog.second.takeIf { it > 0L } ?: st.durationMs
            val positionMs = prog.first.takeIf { it >= 0L } ?: st.currentPositionMs
            val progressPercent = if (durationMs > 0L) {
                ((positionMs.coerceIn(0L, durationMs) * 100L) / durationMs).toInt().coerceIn(0, 100)
            } else {
                0
            }
            Snapshot(
                title = title,
                artist = artist,
                isPlaying = st.isPlaying || st.isBuffering,
                progressPercent = progressPercent
            )
        }.getOrElse {
            Snapshot(DEFAULT_TITLE, DEFAULT_ARTIST, false, 0)
        }
    }

    private fun buildPillViews(
        context: Context,
        title: String,
        artist: String,
        isPlaying: Boolean
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_music_pill)
        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_artist, artist)
        views.setImageViewResource(
            R.id.widget_btn_play_pause,
            if (isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
        )
        views.setContentDescription(R.id.widget_btn_play_pause, if (isPlaying) "Pause" else "Play")

        views.setOnClickPendingIntent(R.id.widget_root, createOpenAppPendingIntent(context))
        views.setOnClickPendingIntent(
            R.id.widget_btn_prev,
            createServiceActionPendingIntent(context, ACTION_WIDGET_PREV, REQ_PREV)
        )
        views.setOnClickPendingIntent(
            R.id.widget_btn_play_pause,
            createServiceActionPendingIntent(context, ACTION_WIDGET_TOGGLE, REQ_TOGGLE)
        )
        views.setOnClickPendingIntent(
            R.id.widget_btn_next,
            createServiceActionPendingIntent(context, ACTION_WIDGET_NEXT, REQ_NEXT)
        )
        return views
    }

    private fun buildExpressiveViews(
        context: Context,
        title: String,
        artist: String,
        isPlaying: Boolean,
        progressPercent: Int
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_expressive)
        views.setTextViewText(
            R.id.widget_status_label,
            if (isPlaying) "NOW PLAYING" else "FM MUSIC"
        )
        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_artist, artist)
        views.setProgressBar(R.id.widget_progress, 100, progressPercent.coerceIn(0, 100), false)
        views.setImageViewResource(
            R.id.widget_play_pause_icon,
            if (isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
        )
        views.setTextViewText(R.id.widget_play_pause_label, if (isPlaying) "Pause" else "Play")
        views.setContentDescription(R.id.widget_btn_play_pause, if (isPlaying) "Pause" else "Play")
        views.setContentDescription(R.id.widget_play_pause_icon, if (isPlaying) "Pause" else "Play")

        views.setOnClickPendingIntent(R.id.widget_root, createOpenAppPendingIntent(context))
        views.setOnClickPendingIntent(
            R.id.widget_btn_prev,
            createServiceActionPendingIntent(context, ACTION_WIDGET_PREV, REQ_PREV)
        )
        views.setOnClickPendingIntent(
            R.id.widget_btn_play_pause,
            createServiceActionPendingIntent(context, ACTION_WIDGET_TOGGLE, REQ_TOGGLE)
        )
        views.setOnClickPendingIntent(
            R.id.widget_btn_next,
            createServiceActionPendingIntent(context, ACTION_WIDGET_NEXT, REQ_NEXT)
        )
        return views
    }

    private fun buildTurntableViews(
        context: Context,
        title: String,
        artist: String,
        isPlaying: Boolean
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_turntable)
        views.setTextViewText(R.id.widget_title, title)
        views.setTextViewText(R.id.widget_artist, artist)
        views.setImageViewResource(
            R.id.widget_btn_play_pause,
            if (isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
        )
        views.setContentDescription(R.id.widget_btn_play_pause, if (isPlaying) "Pause" else "Play")

        views.setOnClickPendingIntent(R.id.widget_root, createOpenAppPendingIntent(context))
        views.setOnClickPendingIntent(
            R.id.widget_btn_play_pause,
            createServiceActionPendingIntent(context, ACTION_WIDGET_TOGGLE, REQ_TOGGLE)
        )
        views.setOnClickPendingIntent(
            R.id.widget_btn_next,
            createServiceActionPendingIntent(context, ACTION_WIDGET_NEXT, REQ_NEXT)
        )
        return views
    }

    private fun createOpenAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            REQ_OPEN_APP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createServiceActionPendingIntent(
        context: Context,
        action: String,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, PlaybackService::class.java).apply {
            this.action = action
            putExtra(PlaybackService.EXTRA_START_FOREGROUND, true)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(context, requestCode, intent, flags)
        } else {
            PendingIntent.getService(context, requestCode, intent, flags)
        }
    }
}
