package com.fmmusic.client.playback

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.fmmusic.client.MainActivity
import com.fmmusic.client.MusicApplication
import com.fmmusic.client.R
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.ui.ArtworkPaletteCache
import com.fmmusic.client.widget.WidgetUpdateHelper
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.IdentityHashMap
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Media3 [MediaLibraryService] managing background audio playback, Android Auto browse roots,
 * publishing a modern MediaStyle notification ([Like] [Prev] [Play/Pause] [Next] [Shuffle])
 * compatible with system media panels / lock screens / Live Alerts, and driving the Floating Dynamic Island pill.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaLibrarySession? = null
    private lateinit var dynamicIslandManager: FloatingDynamicIslandManager

    private var cachedArtworkUrl: String? = null
    private var cachedArtworkBitmap: Bitmap? = null
    private var cachedArtworkBytes: ByteArray? = null
    private var loadingArtworkUrl: String? = null
    private var sessionPlayerRef: PlaybackSessionPlayer? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel(this)

        val app = MusicApplication.instance
        val playbackManager = app.playbackManager
        dynamicIslandManager = FloatingDynamicIslandManager(this, playbackManager)
        val sessionPlayer = PlaybackSessionPlayer(playbackManager)
        sessionPlayerRef = sessionPlayer

        setMediaNotificationProvider(FmMediaNotificationProvider(app, playbackManager))

        setListener(object : Listener {
            override fun onForegroundServiceStartNotAllowedException() {
                Log.w(TAG, "Foreground service start not allowed while app is backgrounded")
            }
        })

        val activityIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            activityIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val initialState = playbackManager.state.value
        val initialLiked = initialState.currentTrack?.id?.let { it in app.favorites.value } == true
        val initialButtons = buildMediaButtons(
            isLiked = initialLiked,
            isShuffled = initialState.isShuffled
        )

        val session = MediaLibrarySession.Builder(
            this,
            sessionPlayer,
            PlaybackSessionCallback(app, playbackManager)
        )
            .setSessionActivity(pendingIntent)
            .setBitmapLoader(FmBitmapLoader())
            .setMediaButtonPreferences(initialButtons)
            .build()
        session.setCustomLayout(initialButtons)
        mediaSession = session
        addSession(session)

        // Preload artwork off Main thread whenever active track thumbnail changes
        serviceScope.launch {
            playbackManager.state
                .map { it.currentTrack?.resolvedThumbnailUrl.orEmpty() }
                .distinctUntilChanged()
                .collect { thumbUrl ->
                    if (thumbUrl.isNotBlank()) {
                        ensureArtworkLoaded(thumbUrl)
                    } else {
                        cachedArtworkUrl = null
                        cachedArtworkBitmap = null
                        cachedArtworkBytes = null
                    }
                }
        }

        // Sync Dynamic Island capsule smoothly (progress updates ONLY when enabled & every ~1s)
        serviceScope.launch {
            var wasEnabled = false
            app.dynamicIslandEnabled.collectLatest { islandEnabled ->
                if (!islandEnabled) {
                    if (wasEnabled) {
                        wasEnabled = false
                        dynamicIslandManager.hide()
                    }
                    return@collectLatest
                }
                wasEnabled = true
                var lastIslandPosSec = -1L
                var lastIslandTrackId: String? = null
                var lastIslandPlaying: Boolean? = null
                var lastIslandLiked: Boolean? = null
                var lastIslandShuffled: Boolean? = null
                combine(
                    app.favorites,
                    playbackManager.state,
                    playbackManager.progressState
                ) { favs, st, prog ->
                    Triple(favs, st, prog)
                }.collect { (favs, st, prog) ->
                    val track = st.currentTrack
                    val thumbUrl = track?.resolvedThumbnailUrl.orEmpty()
                    val isLiked = track?.id?.let { it in favs } == true
                    val posSec = prog.first / 1000L
                    val sameMeta = track?.id == lastIslandTrackId &&
                        st.isPlaying == lastIslandPlaying &&
                        isLiked == lastIslandLiked &&
                        st.isShuffled == lastIslandShuffled
                    if (sameMeta && posSec == lastIslandPosSec) {
                        return@collect
                    }
                    lastIslandTrackId = track?.id
                    lastIslandPlaying = st.isPlaying
                    lastIslandLiked = isLiked
                    lastIslandShuffled = st.isShuffled
                    lastIslandPosSec = posSec

                    val artworkBmp = if (thumbUrl == cachedArtworkUrl) cachedArtworkBitmap else null
                    dynamicIslandManager.update(
                        enabled = true,
                        state = st.copy(
                            currentPositionMs = prog.first,
                            durationMs = prog.second.takeIf { it > 0L } ?: st.durationMs
                        ),
                        isFavorite = isLiked,
                        artworkBitmap = artworkBmp
                    )
                }
            }
        }

        serviceScope.launch {
            combine(app.favorites, playbackManager.state) { favs, st ->
                val track = st.currentTrack
                val isLiked = track?.id?.let { it in favs } == true
                listOf(
                    track?.id,
                    track?.title,
                    track?.artist,
                    track?.album,
                    track?.resolvedThumbnailUrl,
                    st.durationMs,
                    isLiked,
                    st.isPlaying,
                    st.isBuffering,
                    st.isShuffled
                )
            }
                .distinctUntilChanged()
                .collect {
                    val st = playbackManager.state.value
                    val isLiked = st.currentTrack?.id?.let { it in app.favorites.value } == true
                    val buttonsKey = isLiked to st.isShuffled
                    if (lastButtonsKey != buttonsKey) {
                        lastButtonsKey = buttonsKey
                        val updated = buildMediaButtons(isLiked = isLiked, isShuffled = st.isShuffled)
                        mediaSession?.let { activeSession ->
                            activeSession.setMediaButtonPreferences(updated)
                            activeSession.setCustomLayout(updated)
                        }
                    }
                    if (st.hasMedia) {
                        scheduleNotificationSync(notifyMetadata = true)
                    }
                }
        }

        // Sync home screen widgets only when trackId, isPlaying, or integer progress percent changes
        serviceScope.launch {
            var lastWidgetTrackId: String? = null
            var lastWidgetIsPlaying: Boolean? = null
            var lastWidgetProgressPercent = -1
            combine(
                playbackManager.state,
                playbackManager.progressState
            ) { st, prog ->
                val track = st.currentTrack
                val durationMs = prog.second.takeIf { it > 0L } ?: st.durationMs
                val positionMs = prog.first.takeIf { it >= 0L } ?: st.currentPositionMs
                val progressPercent = if (durationMs > 0L) {
                    ((positionMs.coerceIn(0L, durationMs) * 100L) / durationMs).toInt().coerceIn(0, 100)
                } else {
                    0
                }
                val isPlaying = st.isPlaying || st.isBuffering
                Triple(track, isPlaying, progressPercent)
            }.collect { (track, isPlaying, progressPercent) ->
                val trackId = track?.id
                if (trackId == lastWidgetTrackId &&
                    isPlaying == lastWidgetIsPlaying &&
                    progressPercent == lastWidgetProgressPercent
                ) {
                    return@collect
                }
                val progressOnly = trackId == lastWidgetTrackId && isPlaying == lastWidgetIsPlaying
                lastWidgetTrackId = trackId
                lastWidgetIsPlaying = isPlaying
                lastWidgetProgressPercent = progressPercent
                runCatching {
                    WidgetUpdateHelper.updateAll(
                        context = this@PlaybackService,
                        title = track?.title.orEmpty(),
                        artist = track?.artist.orEmpty(),
                        isPlaying = isPlaying,
                        progressPercent = progressPercent,
                        progressOnly = progressOnly
                    )
                }
            }
        }

        // Notify connected Android Auto / MediaBrowser clients whenever library folders change
        serviceScope.launch {
            var lastLiked = -1
            var lastRecent = -1
            var lastPlaylists = -1
            var lastDownloads = -1
            combine(
                app.favoriteTracks,
                app.listeningHistory,
                app.playlists,
                app.downloadedTracksMap
            ) { favs, hist, pls, dls ->
                listOf(favs.size, hist.size, pls.size, dls.size)
            }
                .distinctUntilChanged()
                .collect { (likedCount, recentCount, plCount, dlCount) ->
                    val s = mediaSession ?: return@collect
                    var rootDirty = false
                    if (lastLiked != likedCount) {
                        if (lastLiked >= 0) {
                            runCatching { s.notifyChildrenChanged(AUTO_LIKED_ID, likedCount, null) }
                            rootDirty = true
                        }
                        lastLiked = likedCount
                    }
                    if (lastRecent != recentCount) {
                        if (lastRecent >= 0) {
                            runCatching { s.notifyChildrenChanged(AUTO_RECENT_ID, recentCount, null) }
                            rootDirty = true
                        }
                        lastRecent = recentCount
                    }
                    if (lastPlaylists != plCount) {
                        if (lastPlaylists >= 0) {
                            runCatching { s.notifyChildrenChanged(AUTO_PLAYLISTS_ID, plCount, null) }
                            rootDirty = true
                        }
                        lastPlaylists = plCount
                    }
                    if (lastDownloads != dlCount) {
                        if (lastDownloads >= 0) {
                            runCatching { s.notifyChildrenChanged(AUTO_DOWNLOADS_ID, dlCount, null) }
                            rootDirty = true
                        }
                        lastDownloads = dlCount
                    }
                    if (rootDirty) {
                        runCatching { s.notifyChildrenChanged(AUTO_ROOT_ID, 4, null) }
                    }
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel(this)
        val app = MusicApplication.instance
        when (intent?.action) {
            ACTION_CMD_PREV -> app.playbackManager.prev()
            ACTION_CMD_PLAY_PAUSE -> app.playbackManager.togglePlayPause()
            ACTION_CMD_NEXT -> app.playbackManager.next()
        }
        val requestForeground = intent?.getBooleanExtra(EXTRA_START_FOREGROUND, false) == true
        val st = app.playbackManager.state.value
        if (requestForeground || st.hasMedia || st.isPlaying || st.isBuffering) {
            val promoted = promoteToForegroundImmediately()
            if (requestForeground && !promoted) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        if (st.hasMedia) {
            scheduleNotificationSync(notifyMetadata = requestForeground)
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val state = MusicApplication.instance.playbackManager.state.value
        val player = mediaSession?.player
        val keepRunning = state.isPlaying || state.isBuffering ||
            (player != null && player.playWhenReady && player.mediaItemCount > 0 && player.playbackState != Player.STATE_ENDED)
        if (!keepRunning) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        if (::dynamicIslandManager.isInitialized) {
            dynamicIslandManager.hide()
        }
        mediaSession?.let { session ->
            removeSession(session)
            session.release()
            mediaSession = null
        }
        super.onDestroy()
    }

    private fun buildServiceActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, PlaybackService::class.java).apply {
            this.action = action
            putExtra(EXTRA_START_FOREGROUND, true)
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, requestCode, intent, flags)
        } else {
            PendingIntent.getService(this, requestCode, intent, flags)
        }
    }

    private fun promoteToForegroundImmediately(): Boolean {
        val session = mediaSession ?: return false
        val app = MusicApplication.instance
        val st = app.playbackManager.state.value
        val track = st.currentTrack
        val title = track?.title?.takeIf { it.isNotBlank() } ?: "FM Music"
        val artist = track?.artist?.takeIf { it.isNotBlank() } ?: "Preparing playback..."
        val thumbUrl = track?.resolvedThumbnailUrl.orEmpty()
        val artwork = if (thumbUrl.isNotBlank()) {
            ArtworkPaletteCache.getCached(thumbUrl)?.androidBitmap
                ?: if (thumbUrl == cachedArtworkUrl) cachedArtworkBitmap else null
        } else {
            null
        }
        val showPause = st.isPlaying || st.isBuffering || session.player.playWhenReady

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(artist)
            .setSubText(track?.album?.takeIf { it.isNotBlank() } ?: "FM Music")
            .setContentIntent(session.sessionActivity)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(showPause)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(
                R.drawable.ic_notif_prev,
                "Previous",
                buildServiceActionPendingIntent(ACTION_CMD_PREV, 201)
            )
            .addAction(
                if (showPause) R.drawable.ic_notif_pause else R.drawable.ic_notif_play,
                if (showPause) "Pause" else "Play",
                buildServiceActionPendingIntent(ACTION_CMD_PLAY_PAUSE, 202)
            )
            .addAction(
                R.drawable.ic_notif_next,
                "Next",
                buildServiceActionPendingIntent(ACTION_CMD_NEXT, 203)
            )
            .setStyle(
                MediaStyleNotificationHelper.MediaStyle(session)
                    .setShowActionsInCompactView(0, 1, 2)
            )

        if (artwork != null) {
            builder.setLargeIcon(artwork)
        }

        return try {
            val notification = builder.build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                Log.w(TAG, "Foreground promotion denied by OS", e)
            } else {
                Log.w(TAG, "Foreground promotion failed", e)
            }
            false
        }
    }

    private fun compressBitmapToJpeg(bmp: Bitmap): ByteArray? {
        return runCatching {
            val maxDim = 512
            val targetBmp = if (bmp.width > maxDim || bmp.height > maxDim) {
                val scale = maxDim.toFloat() / maxOf(bmp.width, bmp.height).toFloat()
                Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * scale).toInt().coerceAtLeast(1),
                    (bmp.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                bmp
            }
            ByteArrayOutputStream().use { out ->
                targetBmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
                out.toByteArray()
            }
        }.getOrNull()
    }

    private var compressingArtworkUrl: String? = null
    private var lastButtonsKey: Pair<Boolean, Boolean>? = null
    private var notificationSyncJob: Job? = null
    private var pendingNotifyMetadata = false

    private fun scheduleNotificationSync(notifyMetadata: Boolean = false) {
        if (notifyMetadata) {
            pendingNotifyMetadata = true
        }
        notificationSyncJob?.cancel()
        notificationSyncJob = serviceScope.launch {
            delay(80L)
            val shouldNotifyMeta = pendingNotifyMetadata
            pendingNotifyMetadata = false
            if (shouldNotifyMeta) {
                sessionPlayerRef?.notifyMetadataChanged()
            }
            if (MusicApplication.instance.playbackManager.state.value.hasMedia) {
                runCatching { triggerNotificationUpdate() }
            }
        }
    }

    private fun ensureArtworkLoaded(thumbUrl: String) {
        if (thumbUrl.isBlank()) return
        val cached = ArtworkPaletteCache.getCached(thumbUrl)
        if (cached != null) {
            val changed = cachedArtworkUrl != thumbUrl || cachedArtworkBitmap !== cached.androidBitmap
            cachedArtworkUrl = thumbUrl
            cachedArtworkBitmap = cached.androidBitmap
            if ((changed || cachedArtworkBytes == null) && compressingArtworkUrl != thumbUrl) {
                compressingArtworkUrl = thumbUrl
                if (changed) {
                    cachedArtworkBytes = null
                }
                val bmp = cached.androidBitmap
                serviceScope.launch {
                    val bytes = withContext(Dispatchers.IO) { compressBitmapToJpeg(bmp) }
                    if (compressingArtworkUrl == thumbUrl) {
                        compressingArtworkUrl = null
                    }
                    if (MusicApplication.instance.playbackManager.state.value.currentTrack?.resolvedThumbnailUrl == thumbUrl) {
                        cachedArtworkUrl = thumbUrl
                        cachedArtworkBitmap = bmp
                        cachedArtworkBytes = bytes
                        scheduleNotificationSync(notifyMetadata = true)
                    }
                }
            }
            return
        }
        if (loadingArtworkUrl == thumbUrl) return
        loadingArtworkUrl = thumbUrl
        serviceScope.launch {
            val entry = ArtworkPaletteCache.loadOrFetch(thumbUrl, maxDimPx = 512)
            if (loadingArtworkUrl == thumbUrl) {
                loadingArtworkUrl = null
            }
            if (entry != null) {
                val bytes = withContext(Dispatchers.IO) { compressBitmapToJpeg(entry.androidBitmap) }
                val app = MusicApplication.instance
                val st = app.playbackManager.state.value
                if (st.currentTrack?.resolvedThumbnailUrl == thumbUrl) {
                    cachedArtworkUrl = thumbUrl
                    cachedArtworkBitmap = entry.androidBitmap
                    cachedArtworkBytes = bytes
                    if (app.dynamicIslandEnabled.value) {
                        val isLiked = st.currentTrack?.id?.let { it in app.favorites.value } == true
                        val prog = app.playbackManager.progressState.value
                        val livePos = prog.first.takeIf { it > 0L }
                            ?: app.playbackManager.exoPlayer.currentPosition.coerceAtLeast(0L)
                        val liveDur = prog.second.takeIf { it > 0L } ?: st.durationMs
                        dynamicIslandManager.update(
                            enabled = true,
                            state = st.copy(
                                currentPositionMs = livePos,
                                durationMs = liveDur
                            ),
                            isFavorite = isLiked,
                            artworkBitmap = entry.androidBitmap
                        )
                    }
                    scheduleNotificationSync(notifyMetadata = true)
                }
            }
        }
    }

    private inner class FmMediaNotificationProvider(
        private val app: MusicApplication,
        private val playbackManager: ExoPlaybackManager
    ) : MediaNotification.Provider {

        override fun getNotificationChannelInfo(): MediaNotification.Provider.NotificationChannelInfo {
            return MediaNotification.Provider.NotificationChannelInfo(
                CHANNEL_ID,
                "FM Music Playback"
            )
        }

        override fun createNotification(
            mediaSession: MediaSession,
            customLayout: ImmutableList<CommandButton>,
            actionFactory: MediaNotification.ActionFactory,
            onNotificationChangedCallback: MediaNotification.Provider.Callback
        ): MediaNotification {
            ensureNotificationChannel(this@PlaybackService)

            val st = playbackManager.state.value
            val track = st.currentTrack
            val player = mediaSession.player
            val metadata = player.mediaMetadata

            val title = metadata.title?.toString()?.takeIf { it.isNotBlank() }
                ?: track?.title?.takeIf { it.isNotBlank() }
                ?: "FM Music"
            val artist = metadata.artist?.toString()?.takeIf { it.isNotBlank() }
                ?: track?.artist?.takeIf { it.isNotBlank() }
                ?: "FM Music"
            val thumbUrl = track?.resolvedThumbnailUrl.orEmpty()

            if (thumbUrl.isNotBlank()) {
                ensureArtworkLoaded(thumbUrl)
            }
            val artworkBitmap = if (thumbUrl.isNotBlank()) {
                ArtworkPaletteCache.getCached(thumbUrl)?.androidBitmap
                    ?: if (thumbUrl == cachedArtworkUrl) cachedArtworkBitmap else null
            } else {
                null
            }

            val isLiked = track?.id?.let { it in app.favorites.value } == true
            val isShuffled = st.isShuffled
            val showPause = player.playWhenReady || st.isPlaying || st.isBuffering

            val likeAction = actionFactory.createCustomAction(
                mediaSession,
                IconCompat.createWithResource(
                    this@PlaybackService,
                    if (isLiked) R.drawable.ic_notif_heart_filled else R.drawable.ic_notif_heart_outline
                ),
                if (isLiked) "Remove favorite" else "Favorite",
                ACTION_TOGGLE_LIKE,
                Bundle.EMPTY
            )

            val prevAction = actionFactory.createMediaAction(
                mediaSession,
                IconCompat.createWithResource(this@PlaybackService, R.drawable.ic_notif_prev),
                "Previous",
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
            )

            val playPauseAction = actionFactory.createMediaAction(
                mediaSession,
                IconCompat.createWithResource(
                    this@PlaybackService,
                    if (showPause) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
                ),
                if (showPause) "Pause" else "Play",
                Player.COMMAND_PLAY_PAUSE
            )

            val nextAction = actionFactory.createMediaAction(
                mediaSession,
                IconCompat.createWithResource(this@PlaybackService, R.drawable.ic_notif_next),
                "Next",
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            )

            val shuffleAction = actionFactory.createCustomAction(
                mediaSession,
                IconCompat.createWithResource(
                    this@PlaybackService,
                    if (isShuffled) R.drawable.ic_notif_shuffle_on else R.drawable.ic_notif_shuffle_off
                ),
                if (isShuffled) "Shuffle on" else "Shuffle off",
                ACTION_TOGGLE_SHUFFLE,
                Bundle.EMPTY
            )

            val builder = NotificationCompat.Builder(this@PlaybackService, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(artist)
                .setSubText(track?.album?.takeIf { it.isNotBlank() } ?: "FM Music")
                .setContentIntent(mediaSession.sessionActivity)
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setOngoing(showPause)
                .setShowWhen(false)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .addAction(likeAction)
                .addAction(prevAction)
                .addAction(playPauseAction)
                .addAction(nextAction)
                .addAction(shuffleAction)
                .setStyle(
                    MediaStyleNotificationHelper.MediaStyle(mediaSession)
                        .setShowActionsInCompactView(1, 2, 3)
                )

            if (artworkBitmap != null) {
                builder.setLargeIcon(artworkBitmap)
            }

            return MediaNotification(NOTIFICATION_ID, builder.build())
        }

        override fun handleCustomCommand(
            session: MediaSession,
            action: String,
            extras: Bundle
        ): Boolean {
            when (action) {
                ACTION_TOGGLE_LIKE -> {
                    playbackManager.state.value.currentTrack?.let { app.toggleFavorite(it) }
                    runCatching { triggerNotificationUpdate() }
                    return true
                }
                ACTION_TOGGLE_SHUFFLE -> {
                    playbackManager.toggleShuffle()
                    runCatching { triggerNotificationUpdate() }
                    return true
                }
            }
            return false
        }
    }

    private fun buildMediaButtons(
        isLiked: Boolean,
        isShuffled: Boolean
    ): ImmutableList<CommandButton> {
        val likeButton = CommandButton.Builder(
            if (isLiked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED
        )
            .setDisplayName(if (isLiked) "Remove favorite" else "Favorite")
            .setSessionCommand(COMMAND_TOGGLE_LIKE)
            .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build()

        val shuffleButton = CommandButton.Builder(
            if (isShuffled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF
        )
            .setDisplayName(if (isShuffled) "Shuffle on" else "Shuffle off")
            .setSessionCommand(COMMAND_TOGGLE_SHUFFLE)
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build()

        return ImmutableList.of(likeButton, shuffleButton)
    }

    private inner class PlaybackSessionCallback(
        private val app: MusicApplication,
        private val playbackManager: ExoPlaybackManager
    ) : MediaLibrarySession.Callback {

        private fun buildBrowsableFolder(
            id: String,
            title: String,
            subtitle: String,
            mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
        ): MediaItem {
            return MediaItem.Builder()
                .setMediaId(id)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(title)
                        .setDisplayTitle(title)
                        .setSubtitle(subtitle)
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(mediaType)
                        .build()
                )
                .build()
        }

        private fun buildPlayableMediaItem(track: MusicTrack, parentId: String): MediaItem {
            val mdBuilder = MediaMetadata.Builder()
                .setTitle(track.title.ifBlank { "FM Music" })
                .setDisplayTitle(track.title.ifBlank { "FM Music" })
                .setArtist(track.artist.ifBlank { "FM Music" })
                .setSubtitle(track.artist.ifBlank { "FM Music" })
                .setAlbumTitle(track.album.ifBlank { "FM Music" })
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            if (track.durationSeconds > 0L) {
                mdBuilder.setDurationMs(track.durationSeconds * 1000L)
            }
            if (track.resolvedThumbnailUrl.isNotBlank()) {
                mdBuilder.setArtworkUri(Uri.parse(track.resolvedThumbnailUrl))
            }
            return MediaItem.Builder()
                .setMediaId("$AUTO_TRACK_PREFIX$parentId::${track.id}")
                .setMediaMetadata(mdBuilder.build())
                .build()
        }

        private fun tracksForParent(parentId: String): List<MusicTrack> {
            return when {
                parentId == AUTO_LIKED_ID -> app.favoriteTracks.value.values.toList()
                parentId == AUTO_RECENT_ID -> app.listeningHistory.value
                parentId == AUTO_DOWNLOADS_ID -> app.downloadedTracksMap.value.values.toList()
                parentId.startsWith(AUTO_PLAYLIST_PREFIX) -> {
                    val plId = parentId.removePrefix(AUTO_PLAYLIST_PREFIX)
                    app.playlists.value.firstOrNull { it.id == plId }?.tracks.orEmpty()
                }
                else -> emptyList()
            }
        }

        private fun allLocalLibraryTracks(): List<MusicTrack> {
            val seen = LinkedHashMap<String, MusicTrack>()
            app.listeningHistory.value.forEach { seen.putIfAbsent(it.id, it) }
            app.favoriteTracks.value.values.forEach { seen.putIfAbsent(it.id, it) }
            app.downloadedTracksMap.value.values.forEach { seen.putIfAbsent(it.id, it) }
            app.playlists.value.forEach { pl ->
                pl.tracks.forEach { seen.putIfAbsent(it.id, it) }
            }
            return seen.values.toList()
        }

        private fun paginate(items: List<MediaItem>, page: Int, pageSize: Int): ImmutableList<MediaItem> {
            if (items.isEmpty()) return ImmutableList.of()
            val safeSize = if (pageSize <= 0) items.size else pageSize
            val start = (page.coerceAtLeast(0) * safeSize).coerceAtMost(items.size)
            val end = (start + safeSize).coerceAtMost(items.size)
            return if (start >= end) ImmutableList.of() else ImmutableList.copyOf(items.subList(start, end))
        }

        private fun searchLibraryTracks(query: String): List<MusicTrack> {
            val q = query.trim().lowercase()
            if (q.isBlank()) return emptyList()
            return allLocalLibraryTracks().filter { t ->
                t.title.lowercase().contains(q) ||
                    t.artist.lowercase().contains(q) ||
                    t.album.lowercase().contains(q)
            }
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = buildBrowsableFolder(
                id = AUTO_ROOT_ID,
                title = "FM Music",
                subtitle = "Your library",
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
            )
            val extras = Bundle().apply {
                params?.extras?.let { putAll(it) }
                putBoolean(AUTO_CONTENT_STYLE_SUPPORTED, true)
                putInt(AUTO_CONTENT_STYLE_BROWSABLE_HINT, AUTO_CONTENT_STYLE_LIST_ITEM)
                putInt(AUTO_CONTENT_STYLE_PLAYABLE_HINT, AUTO_CONTENT_STYLE_LIST_ITEM)
            }
            val rootParams = LibraryParams.Builder()
                .setExtras(extras)
                .setRecent(params?.isRecent == true)
                .setOffline(params?.isOffline == true)
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, rootParams))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val children: List<MediaItem> = when {
                parentId == AUTO_ROOT_ID -> listOf(
                    buildBrowsableFolder(
                        AUTO_LIKED_ID,
                        "Liked Songs",
                        "${app.favoriteTracks.value.size} songs",
                        MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
                    ),
                    buildBrowsableFolder(
                        AUTO_RECENT_ID,
                        "Recently Played",
                        "${app.listeningHistory.value.size} tracks",
                        MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
                    ),
                    buildBrowsableFolder(
                        AUTO_PLAYLISTS_ID,
                        "Playlists",
                        "${app.playlists.value.size} playlists",
                        MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
                    ),
                    buildBrowsableFolder(
                        AUTO_DOWNLOADS_ID,
                        "Offline Downloads",
                        "${app.downloadedTracksMap.value.size} saved",
                        MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS
                    )
                )
                parentId == AUTO_PLAYLISTS_ID -> app.playlists.value.map { pl ->
                    buildBrowsableFolder(
                        "$AUTO_PLAYLIST_PREFIX${pl.id}",
                        pl.name,
                        "${pl.tracks.size} songs",
                        MediaMetadata.MEDIA_TYPE_PLAYLIST
                    )
                }
                parentId == AUTO_LIKED_ID ||
                    parentId == AUTO_RECENT_ID ||
                    parentId == AUTO_DOWNLOADS_ID ||
                    parentId.startsWith(AUTO_PLAYLIST_PREFIX) -> {
                    tracksForParent(parentId).map { buildPlayableMediaItem(it, parentId) }
                }
                else -> return Futures.immediateFuture(
                    LibraryResult.ofError(SessionError(SessionError.ERROR_BAD_VALUE, "Unknown browse node"))
                )
            }
            return Futures.immediateFuture(LibraryResult.ofItemList(paginate(children, page, pageSize), params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val item: MediaItem? = when {
                mediaId == AUTO_ROOT_ID -> buildBrowsableFolder(AUTO_ROOT_ID, "FM Music", "Your library")
                mediaId == AUTO_LIKED_ID -> buildBrowsableFolder(AUTO_LIKED_ID, "Liked Songs", "${app.favoriteTracks.value.size} songs")
                mediaId == AUTO_RECENT_ID -> buildBrowsableFolder(AUTO_RECENT_ID, "Recently Played", "${app.listeningHistory.value.size} tracks")
                mediaId == AUTO_PLAYLISTS_ID -> buildBrowsableFolder(AUTO_PLAYLISTS_ID, "Playlists", "${app.playlists.value.size} playlists")
                mediaId == AUTO_DOWNLOADS_ID -> buildBrowsableFolder(AUTO_DOWNLOADS_ID, "Offline Downloads", "${app.downloadedTracksMap.value.size} saved")
                mediaId.startsWith(AUTO_PLAYLIST_PREFIX) -> {
                    val plId = mediaId.removePrefix(AUTO_PLAYLIST_PREFIX)
                    app.playlists.value.firstOrNull { it.id == plId }?.let { pl ->
                        buildBrowsableFolder(mediaId, pl.name, "${pl.tracks.size} songs", MediaMetadata.MEDIA_TYPE_PLAYLIST)
                    }
                }
                mediaId.startsWith(AUTO_TRACK_PREFIX) -> {
                    val rest = mediaId.removePrefix(AUTO_TRACK_PREFIX)
                    val parentId = rest.substringBefore("::")
                    val trackId = rest.substringAfter("::", "")
                    val track = tracksForParent(parentId).firstOrNull { it.id == trackId }
                        ?: allLocalLibraryTracks().firstOrNull { it.id == trackId }
                    track?.let { buildPlayableMediaItem(it, parentId) }
                }
                else -> allLocalLibraryTracks().firstOrNull { it.id == mediaId }?.let {
                    buildPlayableMediaItem(it, AUTO_RECENT_ID)
                }
            }
            return if (item != null) {
                Futures.immediateFuture(LibraryResult.ofItem(item, null))
            } else {
                Futures.immediateFuture(
                    LibraryResult.ofError(SessionError(SessionError.ERROR_BAD_VALUE, "Item not found"))
                )
            }
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            val count = searchLibraryTracks(query).size
            session.notifySearchResultChanged(browser, query, count, params)
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val matches = searchLibraryTracks(query).map { buildPlayableMediaItem(it, AUTO_RECENT_ID) }
            return Futures.immediateFuture(LibraryResult.ofItemList(paginate(matches, page, pageSize), params))
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val first = mediaItems.getOrNull(startIndex.coerceAtLeast(0)) ?: mediaItems.firstOrNull()
            if (first != null) {
                val query = first.requestMetadata.searchQuery
                if (!query.isNullOrBlank()) {
                    val matches = searchLibraryTracks(query)
                    if (matches.isNotEmpty()) {
                        playbackManager.playTrack(matches.first(), matches)
                        val resolved = listOf(buildPlayableMediaItem(matches.first(), AUTO_RECENT_ID))
                        return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(resolved, 0, 0L))
                    }
                }
                val id = first.mediaId
                if (id.startsWith(AUTO_TRACK_PREFIX)) {
                    val rest = id.removePrefix(AUTO_TRACK_PREFIX)
                    val parentId = rest.substringBefore("::")
                    val trackId = rest.substringAfter("::", "")
                    val queue = tracksForParent(parentId).ifEmpty { allLocalLibraryTracks() }
                    val selected = queue.firstOrNull { it.id == trackId }
                        ?: allLocalLibraryTracks().firstOrNull { it.id == trackId }
                    if (selected != null) {
                        val effectiveQueue = if (queue.any { it.id == selected.id }) queue else listOf(selected)
                        playbackManager.playTrack(selected, effectiveQueue, initialPositionMs = startPositionMs.coerceAtLeast(0L))
                        return Futures.immediateFuture(
                            MediaSession.MediaItemsWithStartPosition(
                                listOf(buildPlayableMediaItem(selected, parentId)),
                                0,
                                startPositionMs.coerceAtLeast(0L)
                            )
                        )
                    }
                }
            }
            return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            val resolved: List<MediaItem> = mediaItems.map { item ->
                val q = item.requestMetadata.searchQuery
                val matchTrack = when {
                    !q.isNullOrBlank() -> searchLibraryTracks(q).firstOrNull()
                    item.mediaId.startsWith(AUTO_TRACK_PREFIX) -> {
                        val rest = item.mediaId.removePrefix(AUTO_TRACK_PREFIX)
                        val parentId = rest.substringBefore("::")
                        val trackId = rest.substringAfter("::", "")
                        tracksForParent(parentId).firstOrNull { it.id == trackId }
                            ?: allLocalLibraryTracks().firstOrNull { it.id == trackId }
                    }
                    else -> allLocalLibraryTracks().firstOrNull { it.id == item.mediaId }
                }
                if (matchTrack != null) buildPlayableMediaItem(matchTrack, AUTO_RECENT_ID) else item
            }
            return Futures.immediateFuture(resolved)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val resumeEntry = app.continueListening.value.firstOrNull { !app.isTrackBlocked(it.track) }
            val candidateTrack = playbackManager.state.value.currentTrack
                ?: resumeEntry?.track
                ?: app.listeningHistory.value.firstOrNull { !app.isTrackBlocked(it) }
                ?: app.favoriteTracks.value.values.firstOrNull { !app.isTrackBlocked(it) }
            if (candidateTrack == null) {
                return super.onPlaybackResumption(mediaSession, controller, isForPlayback)
            }
            val startPosMs = when {
                !isForPlayback -> C.TIME_UNSET
                resumeEntry != null && resumeEntry.track.id == candidateTrack.id -> resumeEntry.positionMs
                else -> 0L
            }
            if (isForPlayback) {
                val queue = app.listeningHistory.value.ifEmpty { listOf(candidateTrack) }
                playbackManager.playTrack(candidateTrack, queue, initialPositionMs = startPosMs.coerceAtLeast(0L))
            }
            val item = buildPlayableMediaItem(candidateTrack, AUTO_RECENT_ID)
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(listOf(item), 0, startPosMs)
            )
        }

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(COMMAND_TOGGLE_LIKE)
                .add(COMMAND_TOGGLE_SHUFFLE)
                .build()

            val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                .addAll(
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SET_SHUFFLE_MODE,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_METADATA,
                    Player.COMMAND_GET_TIMELINE,
                    Player.COMMAND_GET_TEXT
                )
                .build()

            val currentState = playbackManager.state.value
            val isLiked = currentState.currentTrack?.id?.let { it in app.favorites.value } == true
            val buttons = buildMediaButtons(isLiked = isLiked, isShuffled = currentState.isShuffled)

            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .setAvailablePlayerCommands(playerCommands)
                .setCustomLayout(buttons)
                .setMediaButtonPreferences(buttons)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ACTION_TOGGLE_LIKE -> {
                    playbackManager.state.value.currentTrack?.let { track ->
                        app.toggleFavorite(track)
                    }
                    runCatching { triggerNotificationUpdate() }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                ACTION_TOGGLE_SHUFFLE -> {
                    playbackManager.toggleShuffle()
                    runCatching { triggerNotificationUpdate() }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }
    }

    private inner class FmBitmapLoader : BitmapLoader {
        override fun supportsMimeType(mimeType: String): Boolean {
            return mimeType.startsWith("image/", ignoreCase = true)
        }

        override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
            val future = SettableFuture.create<Bitmap>()
            serviceScope.launch(Dispatchers.IO) {
                try {
                    val bmp = BitmapFactory.decodeByteArray(data, 0, data.size)
                    if (bmp != null) {
                        future.set(bmp)
                    } else {
                        future.setException(IllegalStateException("Failed to decode artwork bytes"))
                    }
                } catch (t: Throwable) {
                    future.setException(t)
                }
            }
            return future
        }

        override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
            val url = uri.toString()
            val cached = ArtworkPaletteCache.getCached(url)?.androidBitmap
                ?: if (url == cachedArtworkUrl) cachedArtworkBitmap else null
            if (cached != null) {
                return Futures.immediateFuture(cached)
            }
            val future = SettableFuture.create<Bitmap>()
            serviceScope.launch {
                try {
                    val entry = ArtworkPaletteCache.loadOrFetch(url)
                    if (entry != null) {
                        future.set(entry.androidBitmap)
                    } else {
                        future.setException(IllegalStateException("Artwork load returned null"))
                    }
                } catch (t: Throwable) {
                    future.setException(t)
                }
            }
            return future
        }
    }

    private inner class PlaybackSessionPlayer(
        private val playbackManager: ExoPlaybackManager
    ) : ForwardingPlayer(playbackManager.exoPlayer) {
        private val listeners = IdentityHashMap<Player.Listener, Player.Listener>()
        private val sessionListeners = CopyOnWriteArraySet<Player.Listener>()

        private fun buildEffectiveMediaMetadata(base: MediaMetadata): MediaMetadata {
            val st = playbackManager.state.value
            val track = st.currentTrack ?: return base

            val safeTitle = track.title.trim()
                .ifBlank { base.title?.toString().orEmpty().trim() }
                .ifBlank { "FM Music" }
            val safeArtist = track.artist.trim()
                .ifBlank { base.artist?.toString().orEmpty().trim() }
                .ifBlank { "FM Music" }
            val safeAlbum = track.album.trim()
                .ifBlank { base.albumTitle?.toString().orEmpty().trim() }
            val durMs = super.getDuration().takeIf { it > 0L && it != C.TIME_UNSET }
                ?: st.durationMs.takeIf { it > 0L }
                ?: track.durationSeconds.takeIf { it > 0L }?.times(1000L)
            val thumbUrl = track.resolvedThumbnailUrl

            val builder = base.buildUpon()
                .setTitle(safeTitle)
                .setDisplayTitle(safeTitle)
                .setArtist(safeArtist)
                .setSubtitle(safeArtist)
                .setAlbumTitle(safeAlbum)
                .setDescription(safeAlbum)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setIsPlayable(true)

            if (durMs != null && durMs > 0L) {
                builder.setDurationMs(durMs)
            }

            if (thumbUrl.isNotBlank()) {
                builder.setArtworkUri(Uri.parse(thumbUrl))
                val artBytes = if (thumbUrl == cachedArtworkUrl) cachedArtworkBytes else null
                if (artBytes != null) {
                    builder.setArtworkData(artBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                }
            }
            return builder.build()
        }

        override fun getMediaMetadata(): MediaMetadata {
            return buildEffectiveMediaMetadata(super.getMediaMetadata())
        }

        override fun getPlaylistMetadata(): MediaMetadata {
            return buildEffectiveMediaMetadata(super.getPlaylistMetadata())
        }

        override fun getCurrentMediaItem(): MediaItem? {
            val baseItem = super.getCurrentMediaItem()
            val track = playbackManager.state.value.currentTrack
            if (baseItem != null) {
                return baseItem.buildUpon()
                    .setMediaMetadata(buildEffectiveMediaMetadata(baseItem.mediaMetadata))
                    .build()
            }
            if (track == null) return null
            return MediaItem.Builder()
                .setMediaId(track.id)
                .setMediaMetadata(buildEffectiveMediaMetadata(MediaMetadata.EMPTY))
                .build()
        }

        override fun getCurrentTimeline(): Timeline {
            val baseTimeline = super.getCurrentTimeline()
            if (!baseTimeline.isEmpty || !playbackManager.state.value.hasMedia) {
                return baseTimeline
            }
            val item = currentMediaItem ?: MediaItem.EMPTY
            val durMs = duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: C.TIME_UNSET
            val durUs = if (durMs != C.TIME_UNSET) durMs * 1000L else C.TIME_UNSET
            return object : Timeline() {
                override fun getWindowCount(): Int = 1

                override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window {
                    return window.set(
                        Window.SINGLE_WINDOW_UID,
                        item,
                        null,
                        C.TIME_UNSET,
                        C.TIME_UNSET,
                        C.TIME_UNSET,
                        true,
                        false,
                        null,
                        0L,
                        durUs,
                        0,
                        0,
                        0L
                    )
                }

                override fun getPeriodCount(): Int = 1

                override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period {
                    return period.set(0, 0, 0, durUs, 0L)
                }

                override fun getIndexOfPeriod(uid: Any): Int = if (uid == 0) 0 else C.INDEX_UNSET

                override fun getUidOfPeriod(periodIndex: Int): Any = 0
            }
        }

        override fun getCurrentMediaItemIndex(): Int {
            val baseTimeline = super.getCurrentTimeline()
            if (baseTimeline.isEmpty && playbackManager.state.value.hasMedia) {
                return 0
            }
            return super.getCurrentMediaItemIndex()
        }

        override fun getMediaItemCount(): Int {
            val count = super.getMediaItemCount()
            return if (count > 0) count else if (playbackManager.state.value.hasMedia) 1 else 0
        }

        override fun getMediaItemAt(index: Int): MediaItem {
            val count = super.getMediaItemCount()
            if (count > 0 && index in 0 until count) {
                val item = super.getMediaItemAt(index)
                return if (index == currentMediaItemIndex) {
                    item.buildUpon()
                        .setMediaMetadata(buildEffectiveMediaMetadata(item.mediaMetadata))
                        .build()
                } else {
                    item
                }
            }
            return currentMediaItem ?: MediaItem.EMPTY
        }

        private val isPreparingTrack: Boolean
            get() {
                val st = playbackManager.state.value
                val baseState = super.getPlaybackState()
                return st.hasMedia &&
                    (st.isBuffering || st.isPlaying) &&
                    (baseState == Player.STATE_IDLE || baseState == Player.STATE_ENDED || super.getMediaItemCount() == 0)
            }

        override fun getPlaybackState(): Int {
            return if (isPreparingTrack) Player.STATE_BUFFERING else super.getPlaybackState()
        }

        override fun getPlayWhenReady(): Boolean {
            return if (isPreparingTrack) true else super.getPlayWhenReady()
        }

        override fun getDuration(): Long {
            val playerDur = super.getDuration()
            if (playerDur > 0L && playerDur != C.TIME_UNSET) {
                return playerDur
            }
            val st = playbackManager.state.value
            val fallbackDur = st.durationMs.takeIf { it > 0L }
                ?: st.currentTrack?.durationSeconds?.takeIf { it > 0L }?.times(1000L)
            return fallbackDur ?: C.TIME_UNSET
        }

        override fun getCurrentPosition(): Long {
            return if (super.getMediaItemCount() > 0) {
                super.getCurrentPosition().coerceAtLeast(0L)
            } else {
                playbackManager.state.value.currentPositionMs.coerceAtLeast(0L)
            }
        }

        fun notifyMetadataChanged() {
            val md = mediaMetadata
            val item = currentMediaItem
            val cmds = availableCommands
            val stateVal = playbackState
            val readyVal = playWhenReady
            val events = Player.Events(
                FlagSet.Builder()
                    .addAll(
                        Player.EVENT_AVAILABLE_COMMANDS_CHANGED,
                        Player.EVENT_MEDIA_METADATA_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_PLAYBACK_STATE_CHANGED,
                        Player.EVENT_PLAY_WHEN_READY_CHANGED
                    )
                    .build()
            )
            sessionListeners.forEach { l ->
                runCatching {
                    l.onAvailableCommandsChanged(cmds)
                    l.onMediaMetadataChanged(md)
                    l.onPlaybackStateChanged(stateVal)
                    l.onPlayWhenReadyChanged(readyVal, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                    if (item != null) {
                        l.onMediaItemTransition(item, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
                    }
                    l.onEvents(this, events)
                }
            }
        }

        override fun getAvailableCommands(): Player.Commands {
            return augmentCommands(super.getAvailableCommands())
        }

        override fun isCommandAvailable(command: Int): Boolean {
            return when (command) {
                Player.COMMAND_PLAY_PAUSE,
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SET_SHUFFLE_MODE,
                Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                Player.COMMAND_GET_METADATA,
                Player.COMMAND_GET_TIMELINE,
                Player.COMMAND_GET_TEXT -> true
                else -> super.isCommandAvailable(command)
            }
        }

        override fun hasNextMediaItem(): Boolean {
            val st = playbackManager.state.value
            return st.queue.size > 1 || st.suggestedTracks.isNotEmpty() || st.autoplayEnabled || super.hasNextMediaItem()
        }

        override fun hasPreviousMediaItem(): Boolean {
            val st = playbackManager.state.value
            return st.hasMedia || st.queue.isNotEmpty() || super.hasPreviousMediaItem()
        }

        override fun getShuffleModeEnabled(): Boolean {
            return playbackManager.state.value.isShuffled
        }

        override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {
            playbackManager.toggleShuffle(shuffleModeEnabled)
        }

        private fun isVirtualMediaItem(item: MediaItem): Boolean {
            return item.localConfiguration == null
        }

        private fun handleVirtualMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long): Boolean {
            if (mediaItems.isEmpty() || !mediaItems.all(::isVirtualMediaItem)) {
                return false
            }
            // onSetMediaItems / onPlaybackResumption already initiated playbackManager.playTrack(...)
            // asynchronously; avoid overwriting ExoPlayer with URI-less MediaItems.
            val target = mediaItems.getOrNull(startIndex.coerceAtLeast(0)) ?: mediaItems.firstOrNull()
            if (target != null && playbackManager.state.value.currentTrack == null) {
                val rawId = target.mediaId
                val trackId = if (rawId.startsWith(AUTO_TRACK_PREFIX)) {
                    rawId.removePrefix(AUTO_TRACK_PREFIX).substringAfter("::", "")
                } else {
                    rawId
                }
                val app = MusicApplication.instance
                val found = app.listeningHistory.value.firstOrNull { it.id == trackId }
                    ?: app.favoriteTracks.value[trackId]
                    ?: app.downloadedTracksMap.value[trackId]
                    ?: app.playlists.value.asSequence().flatMap { it.tracks.asSequence() }.firstOrNull { it.id == trackId }
                if (found != null) {
                    playbackManager.playTrack(
                        track = found,
                        initialPositionMs = startPositionMs.coerceAtLeast(0L)
                    )
                }
            }
            notifyMetadataChanged()
            return true
        }

        override fun setMediaItem(mediaItem: MediaItem) {
            if (handleVirtualMediaItems(listOf(mediaItem), 0, 0L)) return
            super.setMediaItem(mediaItem)
        }

        override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) {
            if (handleVirtualMediaItems(listOf(mediaItem), 0, startPositionMs)) return
            super.setMediaItem(mediaItem, startPositionMs)
        }

        override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) {
            if (handleVirtualMediaItems(listOf(mediaItem), 0, 0L)) return
            super.setMediaItem(mediaItem, resetPosition)
        }

        override fun setMediaItems(mediaItems: List<MediaItem>) {
            if (handleVirtualMediaItems(mediaItems, 0, 0L)) return
            super.setMediaItems(mediaItems)
        }

        override fun setMediaItems(mediaItems: List<MediaItem>, resetPosition: Boolean) {
            if (handleVirtualMediaItems(mediaItems, 0, 0L)) return
            super.setMediaItems(mediaItems, resetPosition)
        }

        override fun setMediaItems(mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long) {
            if (handleVirtualMediaItems(mediaItems, startIndex, startPositionMs)) return
            super.setMediaItems(mediaItems, startIndex, startPositionMs)
        }

        override fun addMediaItem(mediaItem: MediaItem) {
            if (isVirtualMediaItem(mediaItem)) {
                notifyMetadataChanged()
                return
            }
            super.addMediaItem(mediaItem)
        }

        override fun addMediaItem(index: Int, mediaItem: MediaItem) {
            if (isVirtualMediaItem(mediaItem)) {
                notifyMetadataChanged()
                return
            }
            super.addMediaItem(index, mediaItem)
        }

        override fun addMediaItems(mediaItems: List<MediaItem>) {
            val playable = mediaItems.filterNot(::isVirtualMediaItem)
            if (playable.isEmpty()) {
                notifyMetadataChanged()
                return
            }
            super.addMediaItems(playable)
        }

        override fun addMediaItems(index: Int, mediaItems: List<MediaItem>) {
            val playable = mediaItems.filterNot(::isVirtualMediaItem)
            if (playable.isEmpty()) {
                notifyMetadataChanged()
                return
            }
            super.addMediaItems(index, playable)
        }

        override fun prepare() {
            if (super.getMediaItemCount() == 0 && playbackManager.state.value.hasMedia) {
                notifyMetadataChanged()
                return
            }
            super.prepare()
        }

        override fun play() {
            if (playbackManager.state.value.errorMessage.isNullOrBlank() && super.getMediaItemCount() > 0) {
                super.play()
            } else {
                playbackManager.retryCurrentTrack()
            }
        }

        override fun seekTo(positionMs: Long) {
            playbackManager.seekTo(positionMs)
        }

        override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
            if (mediaItemIndex == currentMediaItemIndex) {
                playbackManager.seekTo(positionMs)
            } else {
                super.seekTo(mediaItemIndex, positionMs)
            }
        }

        override fun seekToNext() {
            playbackManager.next()
        }

        override fun seekToNextMediaItem() {
            playbackManager.next()
        }

        override fun seekToPrevious() {
            playbackManager.prev()
        }

        override fun seekToPreviousMediaItem() {
            playbackManager.prev()
        }

        override fun addListener(listener: Player.Listener) {
            sessionListeners.add(listener)
            val wrapped = listeners.getOrPut(listener) {
                object : Player.Listener by listener {
                    override fun onEvents(player: Player, events: Player.Events) {
                        listener.onEvents(this@PlaybackSessionPlayer, events)
                    }

                    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                        listener.onMediaMetadataChanged(buildEffectiveMediaMetadata(mediaMetadata))
                    }

                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        val safeItem = mediaItem?.let {
                            it.buildUpon()
                                .setMediaMetadata(buildEffectiveMediaMetadata(it.mediaMetadata))
                                .build()
                        } ?: currentMediaItem
                        listener.onMediaItemTransition(safeItem, reason)
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        listener.onPlaybackStateChanged(getPlaybackState())
                    }

                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        listener.onPlayWhenReadyChanged(getPlayWhenReady(), reason)
                    }

                    override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                        listener.onAvailableCommandsChanged(augmentCommands(availableCommands))
                    }
                }
            }
            super.addListener(wrapped)
        }

        override fun removeListener(listener: Player.Listener) {
            sessionListeners.remove(listener)
            val wrapped = listeners.remove(listener) ?: listener
            super.removeListener(wrapped)
        }

        private fun augmentCommands(base: Player.Commands): Player.Commands {
            return base.buildUpon()
                .addAll(
                    Player.COMMAND_PLAY_PAUSE,
                    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                    Player.COMMAND_SET_SHUFFLE_MODE,
                    Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
                    Player.COMMAND_GET_METADATA,
                    Player.COMMAND_GET_TIMELINE,
                    Player.COMMAND_GET_TEXT
                )
                .build()
        }
    }

    companion object {
        private const val TAG = "PlaybackService"
        const val CHANNEL_ID = "fm_music_media_playback_v3"
        private const val LEGACY_CHANNEL_ID = "fm_music_playback_channel_v2"
        const val EXTRA_START_FOREGROUND = "extra_start_foreground"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_CMD_PREV = "com.fmmusic.client.CMD_PREV"
        private const val ACTION_CMD_PLAY_PAUSE = "com.fmmusic.client.CMD_PLAY_PAUSE"
        private const val ACTION_CMD_NEXT = "com.fmmusic.client.CMD_NEXT"
        private const val ACTION_TOGGLE_LIKE = "com.fmmusic.client.TOGGLE_LIKE"
        private const val ACTION_TOGGLE_SHUFFLE = "com.fmmusic.client.TOGGLE_SHUFFLE"
        private val COMMAND_TOGGLE_LIKE = SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY)
        private val COMMAND_TOGGLE_SHUFFLE = SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY)
        private const val AUTO_ROOT_ID = "fm_root"
        private const val AUTO_LIKED_ID = "fm_liked"
        private const val AUTO_RECENT_ID = "fm_recent"
        private const val AUTO_PLAYLISTS_ID = "fm_playlists"
        private const val AUTO_DOWNLOADS_ID = "fm_downloads"
        private const val AUTO_PLAYLIST_PREFIX = "fm_pl:"
        private const val AUTO_TRACK_PREFIX = "fm_track:"
        private const val AUTO_CONTENT_STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
        private const val AUTO_CONTENT_STYLE_BROWSABLE_HINT = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
        private const val AUTO_CONTENT_STYLE_PLAYABLE_HINT = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
        private const val AUTO_CONTENT_STYLE_LIST_ITEM = 1

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                runCatching {
                    if (manager.getNotificationChannel(LEGACY_CHANNEL_ID) != null) {
                        manager.deleteNotificationChannel(LEGACY_CHANNEL_ID)
                    }
                }
                val existing = manager.getNotificationChannel(CHANNEL_ID)
                if (existing == null || existing.importance < NotificationManager.IMPORTANCE_LOW) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.notification_channel_name),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Shows active music playback controls on lock screen & shade"
                        setShowBadge(false)
                        setSound(null, null)
                        enableVibration(false)
                        enableLights(false)
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    }
                    manager.createNotificationChannel(channel)
                }
            }
        }
    }
}
