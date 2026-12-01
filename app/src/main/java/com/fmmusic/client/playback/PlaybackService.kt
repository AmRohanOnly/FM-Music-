package com.fmmusic.client.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.fmmusic.client.MainActivity
import com.fmmusic.client.MusicApplication
import com.fmmusic.client.R
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.IdentityHashMap

/**
 * Media3 [MediaSessionService] managing background audio playback and publishing
 * a modern media notification ([Like] [Prev] [Play/Pause] [Next] [Shuffle])
 * in the notification shade, quick settings, and lock screen.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setChannelName(R.string.notification_channel_name)
            .setNotificationId(NOTIFICATION_ID)
            .build().apply {
                setSmallIcon(R.drawable.ic_notification)
            }
        setMediaNotificationProvider(notificationProvider)

        setListener(object : Listener {
            override fun onForegroundServiceStartNotAllowedException() {
                Log.w(TAG, "Foreground service start not allowed while app is backgrounded")
            }
        })

        val app = MusicApplication.instance
        val playbackManager = app.playbackManager
        val sessionPlayer = PlaybackSessionPlayer(playbackManager)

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

        val session = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(pendingIntent)
            .setCallback(PlaybackSessionCallback(app, playbackManager))
            .setMediaButtonPreferences(initialButtons)
            .build()
        session.setCustomLayout(initialButtons)
        mediaSession = session
        addSession(session)

        serviceScope.launch {
            combine(app.favorites, playbackManager.state) { favs, st ->
                val isLiked = st.currentTrack?.id?.let { it in favs } == true
                isLiked to st.isShuffled
            }
                .distinctUntilChanged()
                .collect { (isLiked, isShuffled) ->
                    val updated = buildMediaButtons(isLiked = isLiked, isShuffled = isShuffled)
                    mediaSession?.let { activeSession ->
                        activeSession.setMediaButtonPreferences(updated)
                        activeSession.setCustomLayout(updated)
                    }
                }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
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
        mediaSession?.let { session ->
            removeSession(session)
            session.release()
            mediaSession = null
        }
        super.onDestroy()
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
    ) : MediaSession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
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
                    Player.COMMAND_SET_SHUFFLE_MODE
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
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                ACTION_TOGGLE_SHUFFLE -> {
                    playbackManager.toggleShuffle()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows currently playing music and playback controls"
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private class PlaybackSessionPlayer(
        private val playbackManager: ExoPlaybackManager
    ) : ForwardingPlayer(playbackManager.exoPlayer) {
        private val listeners = IdentityHashMap<Player.Listener, Player.Listener>()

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
                Player.COMMAND_SET_SHUFFLE_MODE -> true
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

        override fun play() {
            if (mediaItemCount > 0) {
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
            val wrapped = listeners.getOrPut(listener) {
                object : Player.Listener by listener {
                    override fun onEvents(player: Player, events: Player.Events) {
                        listener.onEvents(this@PlaybackSessionPlayer, events)
                    }

                    override fun onAvailableCommandsChanged(availableCommands: Player.Commands) {
                        listener.onAvailableCommandsChanged(augmentCommands(availableCommands))
                    }
                }
            }
            super.addListener(wrapped)
        }

        override fun removeListener(listener: Player.Listener) {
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
                    Player.COMMAND_SET_SHUFFLE_MODE
                )
                .build()
        }
    }

    companion object {
        private const val TAG = "PlaybackService"
        const val CHANNEL_ID = "fm_music_playback_channel"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_TOGGLE_LIKE = "com.fmmusic.client.TOGGLE_LIKE"
        private const val ACTION_TOGGLE_SHUFFLE = "com.fmmusic.client.TOGGLE_SHUFFLE"
        private val COMMAND_TOGGLE_LIKE = SessionCommand(ACTION_TOGGLE_LIKE, Bundle.EMPTY)
        private val COMMAND_TOGGLE_SHUFFLE = SessionCommand(ACTION_TOGGLE_SHUFFLE, Bundle.EMPTY)
    }
}
