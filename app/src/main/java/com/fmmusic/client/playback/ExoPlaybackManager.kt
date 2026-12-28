package com.fmmusic.client.playback

import android.content.Context
import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.fmmusic.client.MusicApplication
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.PlaybackUiState
import com.fmmusic.client.model.RadioTunerMode
import com.fmmusic.client.model.RepeatMode
import com.fmmusic.client.network.LyricsRepository
import com.fmmusic.client.network.PlayerStreamInfo
import com.fmmusic.client.network.SponsorBlockRepository
import com.fmmusic.client.network.SponsorSkipSegment
import com.fmmusic.client.network.StreamDiagnosticsLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.pow

@OptIn(UnstableApi::class)
class ExoPlaybackManager(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val httpDataSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(DEFAULT_USER_AGENT)
        .setConnectTimeoutMs(10_000)
        .setReadTimeoutMs(15_000)
        .setAllowCrossProtocolRedirects(true)

    private val upstreamDataSourceFactory = DefaultDataSource.Factory(appContext, httpDataSourceFactory)
    private val boundedDataSourceFactory = BoundedRangeDataSourceFactory(upstreamDataSourceFactory)
    private val cacheDataSourceFactory = CacheDataSource.Factory()
        .setCache(MusicApplication.instance.mediaCache)
        .setUpstreamDataSourceFactory(boundedDataSourceFactory)
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    private val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(15_000, 50_000, 1_000, 2_500)
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()

    private val player: ExoPlayer = ExoPlayer.Builder(appContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(cacheDataSourceFactory))
        .setLoadControl(loadControl)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()
        .apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
        }

    val exoPlayer: ExoPlayer
        get() = player

    private val volumePrefs = appContext.getSharedPreferences("fm_music_prefs", Context.MODE_PRIVATE)
    private val mutableState = MutableStateFlow(
        PlaybackUiState(
            volume = volumePrefs.getFloat("pref_player_volume_v1", 1.0f).coerceIn(0f, 1f),
            isMuted = volumePrefs.getBoolean("pref_player_muted_v1", false),
            crossfadeSeconds = volumePrefs.getInt("pref_crossfade_seconds_v1", 0).coerceIn(0, 12),
            playbackSpeed = volumePrefs.getFloat("pref_playback_speed_v1", 1.0f).coerceIn(0.5f, 2.0f)
        )
    )
    val state = mutableState.asStateFlow()

    private val mutableProgressState = MutableStateFlow(0L to 0L)
    val progressState = mutableProgressState.asStateFlow()

    private var originalQueue: List<MusicTrack> = emptyList()
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var loadTrackJob: Job? = null
    private var suggestionsJob: Job? = null
    private var recordPlayJob: Job? = null
    private var prefetchJob: Job? = null
    private var lyricsPrefetchJob: Job? = null
    private var fadeInJob: Job? = null
    private var outgoingFadeJob: Job? = null
    private var outgoingPlayer: ExoPlayer? = null
    private val cacheWriterLock = Any()
    @Volatile
    private var activeCacheWriter: CacheWriter? = null
    @Volatile
    private var lastActiveMediaItem: MediaItem? = null
    @Volatile
    private var lastActiveStreamInfo: PlayerStreamInfo? = null
    @Volatile
    private var lastActiveLocalUri: Uri? = null
    @Volatile
    private var activeSponsorSegments: List<SponsorSkipSegment> = emptyList()
    @Volatile
    private var activeSponsorVideoId: String = ""
    @Volatile
    private var lastSponsorSkipAtMs: Long = 0L
    @Volatile
    private var currentLoudnessGain: Float = 1.0f
    @Volatile
    private var skipSilenceEnabled: Boolean = volumePrefs.getBoolean("pref_skip_silence_enabled_v1", false)
    @Volatile
    private var loudnessLevel: String = normalizeLoudnessLevel(
        volumePrefs.getString("pref_loudness_level_v1", "OFF") ?: "OFF"
    )
    @Volatile
    private var tempoSpeed: Float = volumePrefs.getFloat("pref_playback_speed_v1", 1.0f).coerceIn(0.5f, 2.0f)
    @Volatile
    private var pitchSemitones: Float = volumePrefs.getFloat("pref_pitch_semitones_v1", 0f).coerceIn(-12f, 12f)
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var attachedLoudnessSessionId: Int = -1
    private val failedLoudnessSessionIds = mutableSetOf<Int>()
    private var crossfadeAdvancedForTrackId: String? = null
    private var prefetchedTrackId: String? = null
    private val failedSourcesForTrack = mutableSetOf<String>()
    private var retryCountForTrack = 0
    private var consecutiveTrackFailures = 0
    private var lastAdvanceWasAutomatic = false
    private var isSeeking = false
    private var seekGeneration = 0L

    private data class PendingNetworkResume(
        val track: MusicTrack,
        val queue: List<MusicTrack>,
        val positionMs: Long,
        val isAutoAdvance: Boolean
    )

    @Volatile
    private var lastKnownActiveTrackId: String? = null
    @Volatile
    private var lastKnownActivePositionMs: Long = 0L
    @Volatile
    private var pendingInitialSeekMs: Long = 0L
    @Volatile
    private var awaitingNewMediaSource: Boolean = false
    @Volatile
    private var pendingNetworkResume: PendingNetworkResume? = null
    private var networkResumeJob: Job? = null
    private var retryDelayJob: Job? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val resolveWakeLock: PowerManager.WakeLock? by lazy {
        (appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "FM_Music:StreamResolve"
        )?.apply {
            setReferenceCounted(false)
        }
    }

    init {
        player.volume = currentBaseVolume()
        player.skipSilenceEnabled = skipSilenceEnabled
        applyPlaybackParameters()
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId > 0) {
                    runCatching {
                        com.fmmusic.client.ui.MusicEqualizerController.onAudioSessionChanged(audioSessionId)
                    }
                    syncLoudnessEnhancer(audioSessionId)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && !awaitingNewMediaSource) {
                    consecutiveTrackFailures = 0
                    pendingNetworkResume = null
                }
                mutableState.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) {
                    startProgressTracker()
                } else {
                    stopProgressTracker()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY && !awaitingNewMediaSource) {
                    if (pendingInitialSeekMs > 2000L && player.currentPosition < pendingInitialSeekMs - 3000L) {
                        player.seekTo(pendingInitialSeekMs)
                    } else if (pendingInitialSeekMs > 0L && kotlin.math.abs(player.currentPosition - pendingInitialSeekMs) <= 3000L) {
                        pendingInitialSeekMs = 0L
                    }
                    if (player.playWhenReady) {
                        consecutiveTrackFailures = 0
                        pendingNetworkResume = null
                    }
                } else if (isBuffering && !awaitingNewMediaSource) {
                    val curTrack = mutableState.value.currentTrack
                    if (curTrack != null && !isNetworkConnected() && !isLocalTrackOrOffline(curTrack) && (player.playWhenReady || mutableState.value.isPlaying)) {
                        val pos = preservedPositionMsFor(curTrack.id)
                        lastKnownActiveTrackId = curTrack.id
                        lastKnownActivePositionMs = pos
                        pendingNetworkResume = PendingNetworkResume(
                            track = curTrack,
                            queue = mutableState.value.queue,
                            positionMs = pos,
                            isAutoAdvance = lastAdvanceWasAutomatic
                        )
                        mutableState.update {
                            it.copy(
                                isBuffering = true,
                                currentPositionMs = pos,
                                errorMessage = "Connection lost — waiting to resume..."
                            )
                        }
                        return
                    }
                }
                val duration = if (player.duration > 0) player.duration else mutableState.value.durationMs
                if (playbackState == Player.STATE_READY && !awaitingNewMediaSource) {
                    runCatching {
                        com.fmmusic.client.ui.MusicEqualizerController.onAudioSessionChanged(player.audioSessionId)
                    }
                    syncLoudnessEnhancer(player.audioSessionId)
                }
                mutableState.update {
                    it.copy(
                        isBuffering = isBuffering,
                        durationMs = duration,
                        errorMessage = if (playbackState == Player.STATE_READY && !awaitingNewMediaSource && it.errorMessage == "Connection lost — waiting to resume...") null else it.errorMessage
                    )
                }

                if (playbackState == Player.STATE_ENDED && !awaitingNewMediaSource) {
                    pendingInitialSeekMs = 0L
                    pendingNetworkResume = null
                    val finishedTrack = mutableState.value.currentTrack
                    if (finishedTrack != null) {
                        MusicApplication.instance.saveResumePosition(finishedTrack, duration, duration)
                    }
                    handleTrackEnded()
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (!isSeeking && !awaitingNewMediaSource) {
                    val rawPos = newPosition.positionMs.coerceAtLeast(0L)
                    val dur = if (player.duration > 0) player.duration else mutableState.value.durationMs
                    if (rawPos == 0L && pendingInitialSeekMs > 2000L) {
                        mutableProgressState.value = pendingInitialSeekMs to dur
                        return
                    }
                    mutableProgressState.value = rawPos to dur
                    val curTrack = mutableState.value.currentTrack
                    if (rawPos > 500L && curTrack != null) {
                        lastKnownActiveTrackId = curTrack.id
                        lastKnownActivePositionMs = rawPos
                        if (pendingInitialSeekMs > 0L && kotlin.math.abs(rawPos - pendingInitialSeekMs) <= 3000L) {
                            pendingInitialSeekMs = 0L
                        }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (awaitingNewMediaSource && loadTrackJob?.isActive == true) {
                    // Ignore late teardown/stream errors coming from the outgoing track during a track switch.
                    return
                }
                val track = mutableState.value.currentTrack
                val currentPos = if (track != null) {
                    preservedPositionMsFor(track.id)
                } else {
                    player.currentPosition
                        .coerceAtLeast(mutableProgressState.value.first)
                        .coerceAtLeast(mutableState.value.currentPositionMs)
                }
                val totalDur = player.duration.takeIf { it > 0 } ?: mutableState.value.durationMs
                if (track != null) {
                    lastKnownActiveTrackId = track.id
                    lastKnownActivePositionMs = currentPos
                }
                mutableProgressState.value = currentPos to totalDur

                // If stream failed within the final 3 seconds, treat it as track completion rather than aborting.
                if (track != null && totalDur > 15_000L && currentPos >= (totalDur - 3_000L)) {
                    handleTrackEnded()
                    return
                }

                if (track != null && !isNetworkConnected() && !isLocalTrackOrOffline(track)) {
                    pendingNetworkResume = PendingNetworkResume(
                        track = track,
                        queue = mutableState.value.queue,
                        positionMs = currentPos,
                        isAutoAdvance = lastAdvanceWasAutomatic
                    )
                    mutableState.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            currentPositionMs = currentPos,
                            errorMessage = "Connection lost — waiting to resume..."
                        )
                    }
                    return
                }

                val isTransientIoError = isTransientIoErrorCode(error.errorCode)
                val failedSource = mutableState.value.streamSource
                val errVid = track?.let { it.youtubeId.ifBlank { it.id } } ?: "unknown"
                StreamDiagnosticsLog.record(
                    videoId = errVid,
                    stage = "ExoPlayer",
                    status = error.errorCodeName,
                    detail = "${failedSource ?: "unknown"} @ ${currentPos / 1000}s (retry $retryCountForTrack)"
                )
                // Only blacklist the active source after a retry or on a deterministic format/403 failure,
                // so brief cellular handoffs don't lock out working 320kbps/VISIONOS sources.
                if (!failedSource.isNullOrBlank() && shouldBlacklistStreamSource(error.errorCode, retryCountForTrack)) {
                    failedSourcesForTrack.add(failedSource)
                }

                if (retryCountForTrack < MAX_STREAM_RETRIES && track != null) {
                    retryCountForTrack++
                    val attemptNum = retryCountForTrack
                    val vid = track.youtubeId.ifBlank { track.id }
                    MusicApplication.instance.innerTubeService.invalidateStream(vid)
                    // On the final retry, allow fresh resolution from any source if all were excluded.
                    val excludedSnapshot = if (attemptNum >= MAX_STREAM_RETRIES && failedSourcesForTrack.size >= 2) {
                        emptySet()
                    } else {
                        failedSourcesForTrack.toSet()
                    }
                    retryDelayJob?.cancel()
                    retryDelayJob = scope.launch {
                        val waitMs = if (isTransientIoError) 600L * attemptNum else if (attemptNum > 1) 350L * attemptNum else 0L
                        if (waitMs > 0L) {
                            delay(waitMs)
                        }
                        if (mutableState.value.currentTrack?.id == track.id) {
                            playTrack(
                                track = track,
                                queueList = mutableState.value.queue,
                                isRetry = true,
                                forceAlternative = !isTransientIoError || attemptNum >= 2,
                                initialPositionMs = currentPos,
                                excludedSources = excludedSnapshot,
                                isAutoAdvance = lastAdvanceWasAutomatic,
                                allowForeground = false
                            )
                        }
                    }
                    return
                }

                if (track != null && currentPos > 5_000L && !lastAdvanceWasAutomatic) {
                    pendingNetworkResume = PendingNetworkResume(
                        track = track,
                        queue = mutableState.value.queue,
                        positionMs = currentPos,
                        isAutoAdvance = false
                    )
                    mutableState.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            currentPositionMs = currentPos,
                            errorMessage = "Playback interrupted (${error.errorCodeName}) — tap Retry to resume"
                        )
                    }
                    return
                }

                if (tryAdvancePastFailedTrack()) {
                    return
                }

                if (track != null) {
                    pendingNetworkResume = PendingNetworkResume(
                        track = track,
                        queue = mutableState.value.queue,
                        positionMs = currentPos,
                        isAutoAdvance = lastAdvanceWasAutomatic
                    )
                }
                mutableState.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        currentPositionMs = currentPos,
                        errorMessage = "Playback failed (${error.errorCodeName}): ${error.message ?: "Unable to stream track"}"
                    )
                }
            }
        })
        registerNetworkCallback()
    }

    private fun isNetworkConnected(): Boolean {
        return runCatching {
            val cm = connectivityManager
                ?: (appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
                    ?.also { connectivityManager = it }
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    private fun isLocalTrackOrOffline(track: MusicTrack): Boolean {
        val uriStr = track.streamUrl.trim()
        if (uriStr.startsWith("content://") || uriStr.startsWith("file://")) return true
        val src = mutableState.value.streamSource.orEmpty()
        return src.startsWith("Saved Offline", ignoreCase = true) || src.startsWith("Local Device", ignoreCase = true)
    }

    private fun preservedPositionMsFor(trackId: String): Long {
        val canReadPlayerPos = !awaitingNewMediaSource &&
            !isSeeking &&
            runCatching { player.currentMediaItem?.mediaId == trackId }.getOrDefault(false)
        val playerPos = if (canReadPlayerPos) runCatching { player.currentPosition }.getOrDefault(0L) else 0L
        val sameTrackLast = if (lastKnownActiveTrackId == trackId) lastKnownActivePositionMs else 0L
        val sameTrackPending = if (pendingNetworkResume?.track?.id == trackId) pendingNetworkResume?.positionMs ?: 0L else 0L
        val sameTrackUi = if (mutableState.value.currentTrack?.id == trackId) {
            maxOf(mutableProgressState.value.first, mutableState.value.currentPositionMs)
        } else 0L
        return maxOf(playerPos, sameTrackLast, sameTrackPending, sameTrackUi, 0L)
    }

    private fun registerNetworkCallback() {
        runCatching {
            val cm = (appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)
                ?.also { connectivityManager = it } ?: return
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    scope.launch {
                        scheduleNetworkResume()
                    }
                }

                override fun onLost(network: Network) {
                    scope.launch {
                        val cur = mutableState.value.currentTrack ?: return@launch
                        if (isLocalTrackOrOffline(cur) || isNetworkConnected()) return@launch
                        if (player.isPlaying || player.playWhenReady || mutableState.value.isBuffering) {
                            val pos = preservedPositionMsFor(cur.id)
                            lastKnownActiveTrackId = cur.id
                            lastKnownActivePositionMs = pos
                            val bufferedAheadMs = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)
                            // Avoid marking healthy buffered audio as needing teardown during brief Wi-Fi/5G switches.
                            if (!player.isPlaying || bufferedAheadMs < 4_000L) {
                                pendingNetworkResume = PendingNetworkResume(
                                    track = cur,
                                    queue = mutableState.value.queue,
                                    positionMs = pos,
                                    isAutoAdvance = lastAdvanceWasAutomatic
                                )
                            }
                        }
                    }
                }
            }
            networkCallback = cb
            cm.registerDefaultNetworkCallback(cb)
        }
    }

    private fun scheduleNetworkResume() {
        networkResumeJob?.cancel()
        networkResumeJob = scope.launch {
            delay(750L)
            if (!isNetworkConnected()) return@launch
            if (awaitingNewMediaSource && loadTrackJob?.isActive == true) return@launch
            val cur = mutableState.value.currentTrack ?: return@launch
            val hasError = !mutableState.value.errorMessage.isNullOrBlank()
            if (!player.playWhenReady && !hasError && pendingNetworkResume == null) {
                return@launch
            }
            val bufferedAheadMs = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)
            if ((player.isPlaying || (player.playWhenReady && (player.playbackState == Player.STATE_READY || bufferedAheadMs >= 2_500L))) && !hasError) {
                pendingNetworkResume = null
                return@launch
            }
            val pending = pendingNetworkResume ?: if (hasError) {
                PendingNetworkResume(
                    track = cur,
                    queue = mutableState.value.queue,
                    positionMs = preservedPositionMsFor(cur.id),
                    isAutoAdvance = lastAdvanceWasAutomatic
                )
            } else null
            if (pending == null || pending.track.id != cur.id) return@launch
            val resumePositionMs = maxOf(pending.positionMs, preservedPositionMsFor(cur.id))
            pendingNetworkResume = null
            failedSourcesForTrack.clear()
            retryCountForTrack = 0
            playTrack(
                track = pending.track,
                queueList = pending.queue,
                isRetry = true,
                forceAlternative = true,
                initialPositionMs = resumePositionMs,
                isAutoAdvance = pending.isAutoAdvance,
                allowForeground = false
            )
        }
    }

    private fun acquireResolveWakeLock() {
        try {
            val wl = resolveWakeLock ?: return
            if (!wl.isHeld) {
                wl.acquire(35_000L)
            }
        } catch (_: Exception) {}
    }

    private fun releaseResolveWakeLock() {
        try {
            val wl = resolveWakeLock ?: return
            if (wl.isHeld) {
                wl.release()
            }
        } catch (_: Exception) {}
    }

    private fun cancelActiveCacheWriter() {
        val writer = synchronized(cacheWriterLock) {
            val cur = activeCacheWriter
            activeCacheWriter = null
            cur
        }
        writer?.cancel()
    }

    fun playTrack(
        track: MusicTrack,
        queueList: List<MusicTrack>? = null,
        isRetry: Boolean = false,
        forceAlternative: Boolean = false,
        initialPositionMs: Long = 0L,
        excludedSources: Set<String> = emptySet(),
        isAutoAdvance: Boolean = false,
        keepOutgoingCrossfade: Boolean = false,
        allowForeground: Boolean = !isAutoAdvance
    ) {
        lastAdvanceWasAutomatic = isAutoAdvance
        val outgoingTrack = mutableState.value.currentTrack
        val outgoingPos = outgoingTrack?.let { preservedPositionMsFor(it.id) } ?: 0L
        val outgoingDur = player.duration.takeIf { it > 0L } ?: mutableState.value.durationMs
        if (outgoingTrack != null && outgoingTrack.id != track.id && outgoingPos > 0L) {
            MusicApplication.instance.saveResumePosition(outgoingTrack, outgoingPos, outgoingDur)
        }
        val trackDurMs = track.durationSeconds * 1000L
        val rawInitialMs = if (initialPositionMs > 0L) {
            initialPositionMs
        } else if (!isRetry) {
            MusicApplication.instance.getResumePositionMs(track.id)
        } else {
            0L
        }
        val effectiveInitialPositionMs = if (trackDurMs > 5_000L && rawInitialMs > 0L) {
            rawInitialMs.coerceIn(0L, trackDurMs - 1_500L)
        } else {
            rawInitialMs.coerceAtLeast(0L)
        }
        lastKnownActiveTrackId = track.id
        lastKnownActivePositionMs = effectiveInitialPositionMs
        pendingInitialSeekMs = effectiveInitialPositionMs
        awaitingNewMediaSource = true
        if (!isRetry) {
            pendingNetworkResume = null
            networkResumeJob?.cancel()
            retryDelayJob?.cancel()
            failedSourcesForTrack.clear()
            retryCountForTrack = 0
            if (!isAutoAdvance) {
                consecutiveTrackFailures = 0
            }
        }
        loadTrackJob?.cancel()
        cancelActiveCacheWriter()
        prefetchJob?.cancel()
        if (prefetchedTrackId != track.id) {
            lyricsPrefetchJob?.cancel()
        }
        fadeInJob?.cancel()
        if (!isAutoAdvance || !keepOutgoingCrossfade) {
            clearOutgoingCrossfadePlayer()
        }
        crossfadeAdvancedForTrackId = null
        prefetchedTrackId = null
        val shouldFadeIn = isAutoAdvance && mutableState.value.crossfadeSeconds > 0
        if (!shouldFadeIn) {
            player.volume = currentBaseVolume()
        }

        val incomingQueue = queueList ?: if (mutableState.value.queue.any { it.id == track.id }) {
            mutableState.value.queue
        } else {
            listOf(track)
        }

        if (!isRetry) {
            if (queueList != null) {
                originalQueue = queueList
            } else if (originalQueue.none { it.id == track.id }) {
                originalQueue = listOf(track)
            }
        }

        val effectiveQueue = if (!isRetry && mutableState.value.isShuffled && queueList != null && queueList.size > 1) {
            val rest = queueList.filter { it.id != track.id }.shuffled()
            listOf(track) + rest
        } else {
            incomingQueue
        }

        val trackIdx = effectiveQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)

        mutableProgressState.value = effectiveInitialPositionMs to trackDurMs
        mutableState.update {
            it.copy(
                currentTrack = track,
                queue = effectiveQueue,
                queueIndex = trackIdx,
                isBuffering = true,
                errorMessage = null,
                durationMs = trackDurMs,
                currentPositionMs = effectiveInitialPositionMs
            )
        }

        ensurePlaybackServiceStarted(allowForeground = allowForeground)

        if (!isRetry) {
            recordPlayJob?.cancel()
            recordPlayJob = scope.launch {
                delay(700L)
                if (mutableState.value.currentTrack?.id == track.id) {
                    MusicApplication.instance.recordTrackPlay(track)
                }
            }
            loadSuggestionsForTrack(track, effectiveQueue)
        }

        val metadata = buildMediaMetadata(track)
        val directLocalStreamUri = track.streamUrl.trim().takeIf {
            it.startsWith("content://") || it.startsWith("file://")
        }

        loadTrackJob = scope.launch {
            val savedDownloadUri = if (directLocalStreamUri == null) {
                withContext(Dispatchers.IO) {
                    MusicApplication.instance.getLocalTrackPlaybackUri(track.id)
                }
            } else {
                null
            }
            val playableLocalUri = directLocalStreamUri?.let { Uri.parse(it) } ?: savedDownloadUri

            if (playableLocalUri != null) {
                val (localMime, localBitrate) = withContext(Dispatchers.IO) {
                    resolveLocalAudioMetadata(playableLocalUri, track)
                }
                val mediaItem = MediaItem.Builder()
                    .setUri(playableLocalUri)
                    .setMediaId(track.id)
                    .setMediaMetadata(metadata)
                    .build()

                val localFactory = DefaultMediaSourceFactory(upstreamDataSourceFactory)
                val localSource = localFactory.createMediaSource(mediaItem)

                player.repeatMode = if (mutableState.value.repeatMode == RepeatMode.ONE) {
                    Player.REPEAT_MODE_ONE
                } else {
                    Player.REPEAT_MODE_OFF
                }
                awaitingNewMediaSource = false
                lastActiveMediaItem = mediaItem
                lastActiveLocalUri = playableLocalUri
                lastActiveStreamInfo = null
                player.skipSilenceEnabled = skipSilenceEnabled
                applyPlaybackParameters()
                if (effectiveInitialPositionMs > 0L) {
                    player.setMediaSource(localSource, effectiveInitialPositionMs)
                } else {
                    player.setMediaSource(localSource)
                }
                player.prepare()
                player.play()
                if (shouldFadeIn) {
                    startCrossfadeIn()
                } else if (fadeInJob?.isActive != true) {
                    player.volume = currentBaseVolume()
                }
                mutableState.update {
                    it.copy(
                        streamSource = if (directLocalStreamUri != null) "Local Device Audio" else "Saved Offline (Music/FM Music)",
                        streamBitrate = localBitrate,
                        streamMimeType = localMime,
                        isSignedStream = false,
                        isBuffering = false
                    )
                }
                return@launch
            }

            acquireResolveWakeLock()
            try {
                val videoId = track.youtubeId.ifBlank { track.id }
                activeSponsorSegments = emptyList()
                activeSponsorVideoId = videoId
                currentLoudnessGain = 1.0f
                if (MusicApplication.instance.sponsorBlockEnabled.value && videoId.length == 11) {
                    scope.launch(Dispatchers.IO) {
                        val segs = SponsorBlockRepository.fetchSkipSegments(videoId)
                        if (activeSponsorVideoId == videoId) {
                            activeSponsorSegments = segs
                        }
                    }
                }
                if (isRetry && retryCountForTrack >= 2) {
                    MusicApplication.instance.innerTubeService.refreshVisitorData()
                }
                val streamInfo = MusicApplication.instance.innerTubeService.extractPlayerStream(
                    videoId = videoId,
                    allowFallback = false,
                    forceAlternative = forceAlternative,
                    excludedSources = excludedSources,
                    title = track.title,
                    artist = track.artist,
                    durationSec = track.durationSeconds
                )

                val headerMap = streamInfo.headers
                val ua = headerMap.entries
                    .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                    ?.value
                    ?: DEFAULT_USER_AGENT
                val extraHeaders = headerMap.filterKeys { !it.equals("User-Agent", ignoreCase = true) }

                val streamUri = Uri.parse(streamInfo.streamUrl)
                val mediaItem = MediaItem.Builder()
                    .setUri(streamUri)
                    .setMediaId(track.id)
                    .setMediaMetadata(metadata)
                    .build()

                val trackHttpFactory = DefaultHttpDataSource.Factory()
                    .setUserAgent(ua)
                    .setConnectTimeoutMs(12_000)
                    .setReadTimeoutMs(20_000)
                    .setAllowCrossProtocolRedirects(true)
                    .setDefaultRequestProperties(extraHeaders)

                val trackUpstreamFactory = DefaultDataSource.Factory(appContext, trackHttpFactory)
                val trackBoundedFactory = BoundedRangeDataSourceFactory(trackUpstreamFactory)
                val dataSourceFactory = if (isRetry) {
                    trackBoundedFactory
                } else {
                    CacheDataSource.Factory()
                        .setCache(MusicApplication.instance.mediaCache)
                        .setUpstreamDataSourceFactory(trackBoundedFactory)
                        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                }
                val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
                val mediaSource = mediaSourceFactory.createMediaSource(mediaItem)

                player.repeatMode = if (mutableState.value.repeatMode == RepeatMode.ONE) {
                    Player.REPEAT_MODE_ONE
                } else {
                    Player.REPEAT_MODE_OFF
                }
                awaitingNewMediaSource = false
                lastActiveMediaItem = mediaItem
                lastActiveStreamInfo = streamInfo
                lastActiveLocalUri = null
                currentLoudnessGain = computeLoudnessGain(streamInfo.loudnessDb)
                player.skipSilenceEnabled = skipSilenceEnabled
                applyPlaybackParameters()
                if (fadeInJob?.isActive != true && !shouldFadeIn) {
                    player.volume = currentBaseVolume()
                }
                if (effectiveInitialPositionMs > 0L) {
                    player.setMediaSource(mediaSource, effectiveInitialPositionMs)
                } else {
                    player.setMediaSource(mediaSource)
                }
                player.prepare()
                player.play()
                if (shouldFadeIn) {
                    startCrossfadeIn()
                } else if (fadeInJob?.isActive != true) {
                    player.volume = currentBaseVolume()
                }

                mutableState.update {
                    it.copy(
                        streamSource = streamInfo.source,
                        streamBitrate = streamInfo.bitrate,
                        streamMimeType = streamInfo.mimeType,
                        isSignedStream = streamInfo.isSigned,
                        errorMessage = null
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                awaitingNewMediaSource = false
                if (!isNetworkConnected() && !isLocalTrackOrOffline(track)) {
                    pendingNetworkResume = PendingNetworkResume(
                        track = track,
                        queue = effectiveQueue,
                        positionMs = effectiveInitialPositionMs,
                        isAutoAdvance = lastAdvanceWasAutomatic
                    )
                    mutableState.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            currentPositionMs = effectiveInitialPositionMs,
                            streamSource = "Waiting for network",
                            errorMessage = "Connection lost — waiting to resume..."
                        )
                    }
                    return@launch
                }
                if (effectiveInitialPositionMs > 5_000L && !lastAdvanceWasAutomatic) {
                    pendingNetworkResume = PendingNetworkResume(
                        track = track,
                        queue = effectiveQueue,
                        positionMs = effectiveInitialPositionMs,
                        isAutoAdvance = false
                    )
                    mutableState.update {
                        it.copy(
                            isPlaying = false,
                            isBuffering = false,
                            currentPositionMs = effectiveInitialPositionMs,
                            streamSource = "Stream Extraction Failed",
                            errorMessage = e.message ?: "Unable to fetch playable audio stream."
                        )
                    }
                    return@launch
                }
                if (lastAdvanceWasAutomatic && mutableState.value.suggestedTracks.isEmpty() && suggestionsJob?.isActive == true) {
                    withTimeoutOrNull(2500L) { suggestionsJob?.join() }
                }
                if (tryAdvancePastFailedTrack()) {
                    return@launch
                }
                pendingNetworkResume = PendingNetworkResume(
                    track = track,
                    queue = effectiveQueue,
                    positionMs = effectiveInitialPositionMs,
                    isAutoAdvance = lastAdvanceWasAutomatic
                )
                mutableState.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        currentPositionMs = effectiveInitialPositionMs,
                        streamSource = "Stream Extraction Failed",
                        errorMessage = e.message ?: "Unable to fetch playable audio stream."
                    )
                }
            } finally {
                releaseResolveWakeLock()
            }
        }
    }

    private fun loadSuggestionsForTrack(seedTrack: MusicTrack, currentQueue: List<MusicTrack>) {
        suggestionsJob?.cancel()
        mutableState.update { it.copy(isLoadingSuggestions = true) }

        suggestionsJob = scope.launch {
            try {
                val vid = seedTrack.youtubeId.ifBlank { seedTrack.id }
                val queuedIds = currentQueue.mapTo(mutableSetOf()) { it.youtubeId.ifBlank { it.id } }
                val recentPlayedIds = MusicApplication.instance.listeningHistory.value
                    .take(15)
                    .mapNotNullTo(mutableSetOf()) { it.youtubeId.ifBlank { it.id }.takeIf(String::isNotBlank) }
                val excludedForSuggestions = buildSet {
                    addAll(queuedIds)
                    addAll(recentPlayedIds)
                    add(seedTrack.id)
                    if (vid.isNotBlank()) add(vid)
                }
                val fetched = MusicApplication.instance.innerTubeService.fetchUpNextSuggestions(
                    videoId = vid,
                    seedTrack = seedTrack,
                    tunerMode = mutableState.value.radioTuner,
                    excludedIds = excludedForSuggestions
                )
                val currentVid = seedTrack.youtubeId.ifBlank { seedTrack.id }
                val freshSuggestions = fetched.filter { candidate ->
                    val candVid = candidate.youtubeId.ifBlank { candidate.id }
                    candidate.id != seedTrack.id &&
                        candVid != currentVid &&
                        candVid !in queuedIds &&
                        !MusicApplication.instance.isTrackBlocked(candidate)
                }.ifEmpty {
                    fetched.filter { candidate ->
                        val candVid = candidate.youtubeId.ifBlank { candidate.id }
                        candidate.id != seedTrack.id &&
                            candVid != currentVid &&
                            !MusicApplication.instance.isTrackBlocked(candidate)
                    }
                }
                mutableState.update {
                    if (it.currentTrack?.id == seedTrack.id) {
                        it.copy(
                            suggestedTracks = freshSuggestions,
                            isLoadingSuggestions = false
                        )
                    } else {
                        it.copy(isLoadingSuggestions = false)
                    }
                }
            } catch (_: Exception) {
                mutableState.update { it.copy(isLoadingSuggestions = false) }
            }
        }
    }

    fun playSuggestedTrack(
        track: MusicTrack,
        isAutoAdvance: Boolean = false,
        keepOutgoingCrossfade: Boolean = false
    ) {
        val currentQueue = mutableState.value.queue.toMutableList()
        val existingIdx = currentQueue.indexOfFirst { it.id == track.id }
        val targetQueue = if (existingIdx >= 0) {
            currentQueue
        } else {
            val insertIdx = (mutableState.value.queueIndex + 1).coerceIn(0, currentQueue.size)
            currentQueue.add(insertIdx, track)
            currentQueue
        }
        mutableState.update { state ->
            state.copy(suggestedTracks = state.suggestedTracks.filterNot { it.id == track.id })
        }
        playTrack(
            track = track,
            queueList = targetQueue,
            isAutoAdvance = isAutoAdvance,
            keepOutgoingCrossfade = keepOutgoingCrossfade
        )
    }

    fun enqueueSuggestion(track: MusicTrack) {
        val currentQueue = mutableState.value.queue
        if (currentQueue.none { it.id == track.id }) {
            val updated = currentQueue + track
            if (originalQueue.none { it.id == track.id }) {
                originalQueue = originalQueue + track
            }
            mutableState.update { state ->
                state.copy(
                    queue = updated,
                    suggestedTracks = state.suggestedTracks.filterNot { it.id == track.id }
                )
            }
        } else {
            mutableState.update { state ->
                state.copy(suggestedTracks = state.suggestedTracks.filterNot { it.id == track.id })
            }
        }
    }

    fun setRadioTuner(tuner: RadioTunerMode) {
        if (mutableState.value.radioTuner == tuner) return
        mutableState.update { it.copy(radioTuner = tuner) }
        val current = mutableState.value.currentTrack ?: return
        if (mutableState.value.isRadioActive) {
            startRadio(current)
        } else {
            loadSuggestionsForTrack(current, mutableState.value.queue)
        }
    }

    fun toggleAutoplay() {
        mutableState.update { it.copy(autoplayEnabled = !it.autoplayEnabled) }
    }

    fun pruneBlockedSuggestions() {
        mutableState.update { st ->
            st.copy(
                suggestedTracks = st.suggestedTracks.filterNot { MusicApplication.instance.isTrackBlocked(it) }
            )
        }
    }

    fun playNext(track: MusicTrack) {
        val currentQueue = mutableState.value.queue.toMutableList()
        if (currentQueue.isEmpty()) {
            playTrack(track, listOf(track))
            return
        }
        val existingIdx = currentQueue.indexOfFirst { it.id == track.id }
        val activeIdx = mutableState.value.queueIndex.coerceIn(0, currentQueue.lastIndex)
        if (existingIdx == activeIdx) return
        if (existingIdx >= 0) {
            currentQueue.removeAt(existingIdx)
        }
        val newActiveIdx = currentQueue.indexOfFirst { it.id == mutableState.value.currentTrack?.id }
            .takeIf { it >= 0 } ?: 0
        val insertIdx = (newActiveIdx + 1).coerceIn(0, currentQueue.size)
        currentQueue.add(insertIdx, track)
        originalQueue = currentQueue
        mutableState.update {
            it.copy(
                queue = currentQueue,
                queueIndex = newActiveIdx,
                suggestedTracks = it.suggestedTracks.filterNot { s -> s.id == track.id }
            )
        }
    }

    fun enqueueTrack(track: MusicTrack) {
        if (mutableState.value.queue.isEmpty()) {
            playTrack(track, listOf(track))
            return
        }
        enqueueSuggestion(track)
    }

    fun removeFromQueue(index: Int) {
        val currentQueue = mutableState.value.queue.toMutableList()
        if (index !in currentQueue.indices) return
        val activeIdx = mutableState.value.queueIndex
        if (index == activeIdx) return
        val removed = currentQueue.removeAt(index)
        originalQueue = originalQueue.filterNot { it.id == removed.id }
        val nextActiveIdx = if (index < activeIdx) (activeIdx - 1).coerceAtLeast(0) else activeIdx
        mutableState.update {
            it.copy(queue = currentQueue, queueIndex = nextActiveIdx)
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val currentQueue = mutableState.value.queue.toMutableList()
        if (fromIndex !in currentQueue.indices || toIndex !in currentQueue.indices || fromIndex == toIndex) return
        val activeIdx = mutableState.value.queueIndex
        val activeTrackId = currentQueue.getOrNull(activeIdx)?.id
        val movedItem = currentQueue.removeAt(fromIndex)
        currentQueue.add(toIndex, movedItem)
        val nextActiveIdx = activeTrackId?.let { id ->
            currentQueue.indexOfFirst { it.id == id }.takeIf { it >= 0 }
        } ?: activeIdx
        if (!mutableState.value.isShuffled) {
            originalQueue = currentQueue.toList()
        }
        mutableState.update {
            it.copy(queue = currentQueue, queueIndex = nextActiveIdx)
        }
    }

    fun clearUpcomingQueue() {
        val currentTrack = mutableState.value.currentTrack ?: return
        originalQueue = listOf(currentTrack)
        mutableState.update {
            it.copy(queue = listOf(currentTrack), queueIndex = 0)
        }
    }

    private fun currentBaseVolume(): Float {
        val stateVal = mutableState.value
        val base = if (stateVal.isMuted) 0f else stateVal.volume.coerceIn(0f, 1f)
        val norm = if (MusicApplication.instance.loudnessNormalizationEnabled.value) currentLoudnessGain else 1f
        return (base * norm).coerceIn(0f, 1f)
    }

    fun applyAudioEnhancementPreferences() {
        skipSilenceEnabled = MusicApplication.instance.skipSilenceEnabled.value
        loudnessLevel = normalizeLoudnessLevel(MusicApplication.instance.loudnessLevel.value)
        player.skipSilenceEnabled = skipSilenceEnabled
        syncLoudnessEnhancer(player.audioSessionId)
        player.volume = currentBaseVolume()
    }

    fun setSkipSilence(enabled: Boolean) {
        skipSilenceEnabled = enabled
        volumePrefs.edit().putBoolean("pref_skip_silence_enabled_v1", enabled).apply()
        runCatching { player.skipSilenceEnabled = enabled }
    }

    fun setLoudnessLevel(level: String) {
        val clean = normalizeLoudnessLevel(level)
        loudnessLevel = clean
        volumePrefs.edit().putString("pref_loudness_level_v1", clean).apply()
        syncLoudnessEnhancer(player.audioSessionId)
    }

    fun setTempoAndPitch(speed: Float, pitchSemitones: Float) {
        val clampedSpeed = speed.coerceIn(0.5f, 2.0f)
        val clampedPitch = pitchSemitones.coerceIn(-12f, 12f)
        tempoSpeed = clampedSpeed
        this.pitchSemitones = clampedPitch
        volumePrefs.edit()
            .putFloat("pref_playback_speed_v1", clampedSpeed)
            .putFloat("pref_pitch_semitones_v1", clampedPitch)
            .apply()
        applyPlaybackParameters()
        mutableState.update { it.copy(playbackSpeed = clampedSpeed) }
    }

    private fun applyPlaybackParameters() {
        runCatching {
            player.playbackParameters = buildPlaybackParameters(tempoSpeed, pitchSemitones)
        }
    }

    @Synchronized
    private fun syncLoudnessEnhancer(sessionId: Int) {
        val normEnabled = MusicApplication.instance.loudnessNormalizationEnabled.value
        val levelGainMb = loudnessTargetGainMb(loudnessLevel)
        val totalGainMb = ((if (normEnabled) 350 else 0) + levelGainMb).coerceIn(0, 1100)
        if (totalGainMb <= 0) {
            releaseLoudnessEnhancer()
            return
        }
        if (sessionId <= 0 || sessionId == C.AUDIO_SESSION_ID_UNSET || failedLoudnessSessionIds.contains(sessionId)) {
            return
        }
        if (attachedLoudnessSessionId != sessionId || loudnessEnhancer == null) {
            releaseLoudnessEnhancer()
            runCatching {
                val enhancer = LoudnessEnhancer(sessionId).apply {
                    setTargetGain(totalGainMb)
                    enabled = true
                }
                loudnessEnhancer = enhancer
                attachedLoudnessSessionId = sessionId
            }.onFailure {
                failedLoudnessSessionIds.add(sessionId)
                releaseLoudnessEnhancer()
            }
        } else {
            runCatching {
                loudnessEnhancer?.setTargetGain(totalGainMb)
                loudnessEnhancer?.enabled = true
            }.onFailure {
                failedLoudnessSessionIds.add(sessionId)
                releaseLoudnessEnhancer()
            }
        }
    }

    @Synchronized
    private fun releaseLoudnessEnhancer() {
        runCatching {
            loudnessEnhancer?.enabled = false
            loudnessEnhancer?.release()
        }
        loudnessEnhancer = null
        attachedLoudnessSessionId = -1
    }

    private fun clearOutgoingCrossfadePlayer() {
        outgoingFadeJob?.cancel()
        outgoingFadeJob = null
        val old = outgoingPlayer
        outgoingPlayer = null
        if (old != null) {
            runCatching { old.stop() }
            runCatching { old.release() }
        }
    }

    private fun startOutgoingCrossfadeTail(posMs: Long, overlapMs: Long) {
        val mediaItem = lastActiveMediaItem ?: return
        val localUri = lastActiveLocalUri
        val streamInfo = lastActiveStreamInfo
        if (localUri == null && streamInfo == null) return

        val base = currentBaseVolume()
        if (base <= 0.01f) return

        clearOutgoingCrossfadePlayer()

        val sourceFactory = if (localUri != null) {
            DefaultMediaSourceFactory(upstreamDataSourceFactory)
        } else {
            val headerMap = streamInfo!!.headers
            val ua = headerMap.entries
                .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                ?.value
                ?: DEFAULT_USER_AGENT
            val extraHeaders = headerMap.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
            val outHttpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent(ua)
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(12_000)
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(extraHeaders)
            val outUpstreamFactory = DefaultDataSource.Factory(appContext, outHttpFactory)
            val outBoundedFactory = BoundedRangeDataSourceFactory(outUpstreamFactory)
            val outCacheFactory = CacheDataSource.Factory()
                .setCache(MusicApplication.instance.mediaCache)
                .setUpstreamDataSourceFactory(outBoundedFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            DefaultMediaSourceFactory(outCacheFactory)
        }

        val tailPlayer = runCatching {
            ExoPlayer.Builder(appContext)
                .setMediaSourceFactory(sourceFactory)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .build()
                .apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                            .build(),
                        false // Never steal AudioFocus from primary MediaSession player
                    )
                    volume = base
                    playbackParameters = buildPlaybackParameters(tempoSpeed, pitchSemitones)
                    setMediaSource(sourceFactory.createMediaSource(mediaItem), posMs.coerceAtLeast(0L))
                    prepare()
                    play()
                }
        }.getOrNull() ?: return

        outgoingPlayer = tailPlayer
        StreamDiagnosticsLog.record(
            videoId = mediaItem.mediaId.ifBlank { "track" },
            stage = "Crossfade",
            status = "OVERLAP_START",
            elapsedMs = overlapMs
        )

        outgoingFadeJob = scope.launch {
            val steps = 16
            val stepDelay = (overlapMs / steps).coerceAtLeast(45L)
            for (step in 1..steps) {
                val factor = (1f - (step.toFloat() / steps.toFloat())).coerceIn(0f, 1f)
                val targetVol = currentBaseVolume() * factor
                runCatching { tailPlayer.volume = targetVol }
                delay(stepDelay)
            }
            clearOutgoingCrossfadePlayer()
        }
    }

    private fun startCrossfadeIn() {
        fadeInJob?.cancel()
        val cfSec = mutableState.value.crossfadeSeconds
        if (cfSec <= 0) {
            player.volume = currentBaseVolume()
            return
        }
        val fadeMs = (cfSec * 1000L).coerceAtMost(4000L)
        fadeInJob = scope.launch {
            val steps = 16
            val stepDelay = (fadeMs / steps).coerceAtLeast(40L)
            for (step in 1..steps) {
                val base = currentBaseVolume()
                val factor = 0.12f + (0.88f * (step.toFloat() / steps.toFloat()))
                player.volume = base * factor
                delay(stepDelay)
            }
            player.volume = currentBaseVolume()
        }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 12)
        volumePrefs.edit().putInt("pref_crossfade_seconds_v1", clamped).apply()
        mutableState.update { it.copy(crossfadeSeconds = clamped) }
        if (clamped == 0) {
            fadeInJob?.cancel()
            clearOutgoingCrossfadePlayer()
            player.volume = currentBaseVolume()
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        setTempoAndPitch(speed, pitchSemitones)
    }

    fun setVolume(volume: Float) {
        fadeInJob?.cancel()
        val clamped = volume.coerceIn(0f, 1f)
        val muted = clamped <= 0.001f
        if (muted) {
            clearOutgoingCrossfadePlayer()
        }
        volumePrefs.edit()
            .putFloat("pref_player_volume_v1", clamped)
            .putBoolean("pref_player_muted_v1", muted)
            .apply()
        mutableState.update {
            it.copy(volume = clamped, isMuted = muted)
        }
        player.volume = currentBaseVolume()
    }

    fun toggleMute() {
        val currentlyMuted = mutableState.value.isMuted
        if (currentlyMuted) {
            val restored = mutableState.value.volume.takeIf { it > 0.02f } ?: 0.8f
            volumePrefs.edit()
                .putFloat("pref_player_volume_v1", restored)
                .putBoolean("pref_player_muted_v1", false)
                .apply()
            mutableState.update { it.copy(volume = restored, isMuted = false) }
            player.volume = currentBaseVolume()
        } else {
            clearOutgoingCrossfadePlayer()
            player.volume = 0f
            volumePrefs.edit().putBoolean("pref_player_muted_v1", true).apply()
            mutableState.update { it.copy(isMuted = true) }
        }
    }

    fun startRadio(seedTrack: MusicTrack, onComplete: ((Int) -> Unit)? = null) {
        val currentTrack = mutableState.value.currentTrack
        val keepPlayingCurrent = currentTrack != null &&
            (currentTrack.id == seedTrack.id ||
                (currentTrack.youtubeId.isNotBlank() && currentTrack.youtubeId == seedTrack.youtubeId))

        if (!keepPlayingCurrent) {
            playTrack(seedTrack, listOf(seedTrack))
        }
        mutableState.update {
            it.copy(
                autoplayEnabled = true,
                isRadioActive = true,
                isLoadingSuggestions = true
            )
        }
        suggestionsJob?.cancel()
        suggestionsJob = scope.launch {
            val recentPlayedIds = MusicApplication.instance.listeningHistory.value
                .take(15)
                .mapNotNullTo(mutableSetOf()) { it.youtubeId.ifBlank { it.id }.takeIf(String::isNotBlank) }
            val radioTracks = MusicApplication.instance.innerTubeService.fetchRadioTracks(
                seedTrack = seedTrack,
                tunerMode = mutableState.value.radioTuner,
                excludedIds = recentPlayedIds
            ).filterNot { MusicApplication.instance.isTrackBlocked(it) }
            val currentAfterFetch = mutableState.value.currentTrack
            val stillOnSeed = currentAfterFetch == null ||
                currentAfterFetch.id == seedTrack.id ||
                (seedTrack.youtubeId.isNotBlank() && currentAfterFetch.youtubeId == seedTrack.youtubeId)
            if (!stillOnSeed) {
                mutableState.update { it.copy(isLoadingSuggestions = false) }
                return@launch
            }
            val anchor = currentAfterFetch ?: seedTrack
            val updatedQueue = listOf(anchor) + radioTracks.filterNot { it.id == anchor.id }
            originalQueue = updatedQueue
            mutableState.update {
                it.copy(
                    queue = updatedQueue,
                    queueIndex = 0,
                    suggestedTracks = radioTracks,
                    isLoadingSuggestions = false,
                    isRadioActive = radioTracks.isNotEmpty()
                )
            }
            onComplete?.invoke(radioTracks.size)
        }
    }

    private fun buildMediaMetadata(track: MusicTrack): MediaMetadata {
        val safeTitle = track.title.trim().ifBlank { "FM Music" }
        val safeArtist = track.artist.trim().ifBlank { "FM Music" }
        val builder = MediaMetadata.Builder()
            .setTitle(safeTitle)
            .setArtist(safeArtist)
            .setAlbumTitle(track.album.trim())
            .setDisplayTitle(safeTitle)
            .setSubtitle(safeArtist)
            .setDescription(track.album.trim())
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        if (track.durationSeconds > 0L) {
            builder.setDurationMs(track.durationSeconds * 1000L)
        }
        val thumb = track.resolvedThumbnailUrl
        if (thumb.isNotBlank()) {
            builder.setArtworkUri(Uri.parse(thumb))
            // Avoid synchronous Bitmap.compress(JPEG) on the Main thread during track switches;
            // artworkUri + PlaybackService async IO cache handle lockscreen/notification artwork cleanly.
        }
        return builder.build()
    }

    private fun ensurePlaybackServiceStarted(allowForeground: Boolean = !lastAdvanceWasAutomatic) {
        val intent = Intent(appContext, PlaybackService::class.java).apply {
            putExtra(PlaybackService.EXTRA_START_FOREGROUND, allowForeground)
        }
        try {
            if (allowForeground) {
                ContextCompat.startForegroundService(appContext, intent)
            } else {
                appContext.startService(intent)
            }
        } catch (e: Exception) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                e is android.app.ForegroundServiceStartNotAllowedException
            ) {
                android.util.Log.w("ExoPlaybackManager", "Foreground service start denied while backgrounded", e)
            } else {
                runCatching {
                    appContext.startService(Intent(appContext, PlaybackService::class.java))
                }
            }
        }
    }

    fun retryCurrentTrack() {
        val track = mutableState.value.currentTrack ?: return
        val resumePos = preservedPositionMsFor(track.id)
        val vid = track.youtubeId.ifBlank { track.id }
        MusicApplication.instance.innerTubeService.invalidateStream(vid)
        pendingNetworkResume = null
        networkResumeJob?.cancel()
        retryDelayJob?.cancel()
        failedSourcesForTrack.clear()
        retryCountForTrack = 0
        playTrack(
            track = track,
            queueList = mutableState.value.queue,
            isRetry = true,
            forceAlternative = true,
            initialPositionMs = resumePos
        )
    }

    fun playFromQueue(index: Int) {
        val q = mutableState.value.queue
        if (index in q.indices) {
            playTrack(q[index], q)
        }
    }

    fun togglePlayPause() {
        val activelyBuffering = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
        if (player.isPlaying || activelyBuffering) {
            pendingNetworkResume = null
            networkResumeJob?.cancel()
            clearOutgoingCrossfadePlayer()
            player.pause()
        } else if (
            pendingNetworkResume == null &&
            player.mediaItemCount > 0 &&
            mutableState.value.errorMessage.isNullOrBlank()
        ) {
            ensurePlaybackServiceStarted(allowForeground = true)
            player.play()
        } else {
            retryCurrentTrack()
        }
    }

    private fun resolveLocalAudioMetadata(uri: Uri, track: MusicTrack): Pair<String, Int?> {
        var mime: String? = runCatching { appContext.contentResolver.getType(uri) }
            .getOrNull()
            ?.takeIf { it.contains("/") }
        var bitrate: Int? = null
        val retriever = android.media.MediaMetadataRetriever()
        try {
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(appContext, uri)
            }
            val mmrMime = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            if (mmrMime != null) {
                mime = mmrMime
            }
            val mmrBitrate = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull()
                ?.takeIf { it > 0 }
            if (mmrBitrate != null) {
                bitrate = mmrBitrate
            }
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }
        val resolvedMime = mime ?: run {
            val lower = (uri.lastPathSegment ?: track.title).lowercase()
            when {
                lower.endsWith(".m4a") || lower.endsWith(".mp4") -> "audio/mp4"
                lower.endsWith(".webm") -> "audio/webm"
                lower.endsWith(".flac") -> "audio/flac"
                lower.endsWith(".wav") -> "audio/wav"
                lower.endsWith(".ogg") -> "audio/ogg"
                lower.endsWith(".opus") -> "audio/opus"
                lower.endsWith(".aac") -> "audio/aac"
                else -> "audio/mpeg"
            }
        }
        return resolvedMime to bitrate
    }

    fun seekTo(positionMs: Long) {
        clearOutgoingCrossfadePlayer()
        val maxDur = if (player.duration > 0) player.duration else mutableState.value.durationMs
        val clamped = positionMs.coerceIn(0L, maxDur.coerceAtLeast(0L))
        val seekToken = ++seekGeneration
        isSeeking = true
        pendingInitialSeekMs = if (
            awaitingNewMediaSource ||
            player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_ENDED
        ) {
            clamped
        } else {
            0L
        }
        mutableState.value.currentTrack?.let { cur ->
            lastKnownActiveTrackId = cur.id
            lastKnownActivePositionMs = clamped
            if (pendingNetworkResume?.track?.id == cur.id) {
                pendingNetworkResume = pendingNetworkResume?.copy(positionMs = clamped)
            }
        }
        mutableProgressState.value = clamped to maxDur
        mutableState.update { it.copy(currentPositionMs = clamped) }
        if (player.mediaItemCount > 0) {
            player.seekTo(clamped)
        }
        scope.launch {
            delay(500L)
            if (seekGeneration == seekToken) {
                isSeeking = false
            }
        }
    }

    fun next(fromAutoAdvance: Boolean = false, keepOutgoingCrossfade: Boolean = false) {
        val stateVal = mutableState.value
        val q = stateVal.queue
        if (q.isEmpty()) {
            val firstSug = stateVal.suggestedTracks.firstOrNull { !MusicApplication.instance.isTrackBlocked(it) }
            if (firstSug != null) {
                playSuggestedTrack(firstSug, isAutoAdvance = fromAutoAdvance, keepOutgoingCrossfade = keepOutgoingCrossfade)
            } else if (stateVal.autoplayEnabled) {
                advanceWithAutoplayAsync(isAutoAdvance = fromAutoAdvance)
            }
            return
        }
        if (stateVal.queueIndex in 0 until q.lastIndex) {
            playTrack(q[stateVal.queueIndex + 1], isAutoAdvance = fromAutoAdvance, keepOutgoingCrossfade = keepOutgoingCrossfade)
            return
        }
        if (stateVal.autoplayEnabled && stateVal.repeatMode != RepeatMode.ALL) {
            val firstSug = stateVal.suggestedTracks.firstOrNull { !MusicApplication.instance.isTrackBlocked(it) }
            if (firstSug != null) {
                playSuggestedTrack(firstSug, isAutoAdvance = fromAutoAdvance, keepOutgoingCrossfade = keepOutgoingCrossfade)
            } else {
                advanceWithAutoplayAsync(isAutoAdvance = fromAutoAdvance)
            }
            return
        }
        if (q.size == 1 && stateVal.repeatMode == RepeatMode.ALL) {
            seekTo(0L)
            player.play()
            return
        }
        val nextIdx = (stateVal.queueIndex + 1) % q.size
        playTrack(q[nextIdx], isAutoAdvance = fromAutoAdvance, keepOutgoingCrossfade = keepOutgoingCrossfade)
    }

    fun prev() {
        val q = mutableState.value.queue
        if (q.isEmpty()) return
        if (player.currentPosition > 3000L) {
            seekTo(0L)
            return
        }
        val prevIdx = (mutableState.value.queueIndex - 1 + q.size) % q.size
        playTrack(q[prevIdx])
    }

    fun toggleRepeat() {
        val nextMode = when (mutableState.value.repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        player.repeatMode = if (nextMode == RepeatMode.ONE) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        mutableState.update { it.copy(repeatMode = nextMode) }
    }

    fun cycleRepeatMode() = toggleRepeat()

    fun toggleShuffle(forceEnable: Boolean? = null) {
        val enableShuffle = forceEnable ?: !mutableState.value.isShuffled
        val curTrack = mutableState.value.currentTrack
        val currentQueue = mutableState.value.queue

        if (enableShuffle) {
            if (originalQueue.isEmpty() || originalQueue.size < currentQueue.size) {
                originalQueue = currentQueue
            }
            val rest = currentQueue.filter { it.id != curTrack?.id }.shuffled()
            val shuffledQueue = if (curTrack != null) listOf(curTrack) + rest else rest
            mutableState.update {
                it.copy(
                    isShuffled = true,
                    queue = shuffledQueue,
                    queueIndex = if (curTrack != null) 0 else -1
                )
            }
        } else {
            val restored = if (originalQueue.isNotEmpty()) originalQueue else currentQueue
            val restoredIdx = if (curTrack != null) {
                restored.indexOfFirst { it.id == curTrack.id }.coerceAtLeast(0)
            } else {
                -1
            }
            mutableState.update {
                it.copy(
                    isShuffled = false,
                    queue = restored,
                    queueIndex = restoredIdx
                )
            }
        }
    }

    fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        if (minutes == null || minutes <= 0) {
            mutableState.update { it.copy(sleepTimerMinutesRemaining = null, sleepAtEndOfTrack = false) }
            return
        }

        mutableState.update { it.copy(sleepTimerMinutesRemaining = minutes, sleepAtEndOfTrack = false) }
        sleepTimerJob = scope.launch {
            var remaining = minutes
            while (remaining > 0 && isActive) {
                delay(60_000L)
                remaining--
                mutableState.update { it.copy(sleepTimerMinutesRemaining = remaining) }
            }
            if (isActive) {
                player.pause()
                mutableState.update { it.copy(sleepTimerMinutesRemaining = null, sleepAtEndOfTrack = false) }
            }
        }
    }

    fun setSleepAtEndOfTrack(enabled: Boolean) {
        sleepTimerJob?.cancel()
        mutableState.update {
            it.copy(
                sleepTimerMinutesRemaining = null,
                sleepAtEndOfTrack = enabled
            )
        }
    }

    fun cancelSleepTimer() = setSleepTimer(null)

    private fun nextCandidateTrack(stateVal: PlaybackUiState): MusicTrack? {
        val q = stateVal.queue
        if (stateVal.queueIndex in 0 until q.lastIndex) {
            return q[stateVal.queueIndex + 1]
        }
        if (stateVal.autoplayEnabled && stateVal.suggestedTracks.isNotEmpty() && stateVal.repeatMode != RepeatMode.ALL) {
            stateVal.suggestedTracks.firstOrNull { !MusicApplication.instance.isTrackBlocked(it) }?.let { return it }
        }
        if (q.size > 1 && stateVal.repeatMode == RepeatMode.ALL) {
            val nextIdx = (stateVal.queueIndex + 1) % q.size
            return q.getOrNull(nextIdx)
        }
        return null
    }

    private fun tryAdvancePastFailedTrack(): Boolean {
        if (consecutiveTrackFailures >= MAX_CONSECUTIVE_TRACK_SKIPS) {
            return false
        }
        val stateVal = mutableState.value
        val canAutoAdvance = lastAdvanceWasAutomatic ||
            stateVal.queueIndex in 0 until stateVal.queue.lastIndex ||
            (stateVal.autoplayEnabled && stateVal.suggestedTracks.isNotEmpty())
        if (!canAutoAdvance) {
            return false
        }

        val q = stateVal.queue
        if (stateVal.queueIndex in 0 until q.lastIndex) {
            consecutiveTrackFailures++
            playTrack(q[stateVal.queueIndex + 1], isAutoAdvance = true)
            return true
        }
        if (stateVal.autoplayEnabled && stateVal.suggestedTracks.isNotEmpty()) {
            val nextAllowed = stateVal.suggestedTracks.firstOrNull { !MusicApplication.instance.isTrackBlocked(it) }
            if (nextAllowed != null) {
                consecutiveTrackFailures++
                playSuggestedTrack(nextAllowed, isAutoAdvance = true)
                return true
            }
        }
        return false
    }

    private fun advanceWithAutoplayAsync(isAutoAdvance: Boolean) {
        val cur = mutableState.value.currentTrack
        loadTrackJob?.cancel()
        loadTrackJob = scope.launch {
            acquireResolveWakeLock()
            try {
                mutableState.update { it.copy(isBuffering = true, errorMessage = null) }
                withTimeoutOrNull(4500L) {
                    suggestionsJob?.join()
                }
                val fromState = mutableState.value.suggestedTracks.firstOrNull {
                    it.id != cur?.id && !MusicApplication.instance.isTrackBlocked(it)
                }
                val picked = fromState ?: run {
                    val vid = cur?.youtubeId?.ifBlank { cur.id }.orEmpty()
                    val fetched = if (vid.isNotBlank()) {
                        MusicApplication.instance.innerTubeService.fetchUpNextSuggestions(
                            videoId = vid,
                            seedTrack = cur
                        )
                    } else {
                        emptyList()
                    }
                    fetched.firstOrNull { it.id != cur?.id && !MusicApplication.instance.isTrackBlocked(it) }
                        ?: MusicApplication.instance.listeningHistory.value.firstOrNull { it.id != cur?.id && !MusicApplication.instance.isTrackBlocked(it) }
                }
                if (picked != null) {
                    playSuggestedTrack(picked, isAutoAdvance = isAutoAdvance)
                } else {
                    player.pause()
                    player.seekTo(0L)
                    mutableState.update { it.copy(isPlaying = false, isBuffering = false, currentPositionMs = 0L) }
                }
            } finally {
                releaseResolveWakeLock()
            }
        }
    }

    private fun maybePrefetchNextTrack(posMs: Long, durMs: Long) {
        if (durMs <= 20_000L || posMs < 8_000L || (durMs - posMs) !in 3_000L..22_000L) {
            return
        }
        val upcoming = nextCandidateTrack(mutableState.value) ?: return
        if (prefetchedTrackId == upcoming.id) return

        lyricsPrefetchJob?.cancel()
        lyricsPrefetchJob = scope.launch(Dispatchers.IO) {
            try {
                LyricsRepository.prefetchLyrics(upcoming, upcoming.durationSeconds * 1000L)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }

        val vid = upcoming.youtubeId.ifBlank { upcoming.id }.trim()
        if (vid.isBlank() || MusicApplication.instance.innerTubeService.hasValidCachedStream(vid)) {
            prefetchedTrackId = upcoming.id
            return
        }

        prefetchedTrackId = upcoming.id
        cancelActiveCacheWriter()
        prefetchJob?.cancel()
        prefetchJob = scope.launch(Dispatchers.IO) {
            if (MusicApplication.instance.hasLocalDownload(upcoming.id)) return@launch
            val info = MusicApplication.instance.innerTubeService.prefetchStream(
                videoId = vid,
                title = upcoming.title,
                artist = upcoming.artist,
                durationSec = upcoming.durationSeconds
            ) ?: return@launch
            if (!isActive || !info.streamUrl.startsWith("https://")) return@launch
            val tPre = System.currentTimeMillis()
            val headerMap = info.headers
            val ua = headerMap.entries
                .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                ?.value
                ?: DEFAULT_USER_AGENT
            val extraHeaders = headerMap.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
            val preHttpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent(ua)
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(12_000)
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(extraHeaders)
            val preUpstreamFactory = DefaultDataSource.Factory(appContext, preHttpFactory)
            val preBoundedFactory = BoundedRangeDataSourceFactory(preUpstreamFactory)
            val preCacheDataSource = CacheDataSource.Factory()
                .setCache(MusicApplication.instance.mediaCache)
                .setUpstreamDataSourceFactory(preBoundedFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
            val preSpec = DataSpec.Builder()
                .setUri(Uri.parse(info.streamUrl))
                .setPosition(0L)
                .setLength(PREFETCH_AUDIO_BYTES)
                .build()
            val writer = CacheWriter(preCacheDataSource, preSpec, null, null)
            val registered = synchronized(cacheWriterLock) {
                if (!isActive) {
                    false
                } else {
                    activeCacheWriter = writer
                    true
                }
            }
            if (!registered) return@launch
            try {
                writer.cache()
                if (isActive) {
                    StreamDiagnosticsLog.record(
                        videoId = vid,
                        stage = "Prefetch",
                        status = "OK",
                        elapsedMs = System.currentTimeMillis() - tPre,
                        detail = "${PREFETCH_AUDIO_BYTES / 1024}KB warmed"
                    )
                }
            } catch (e: Exception) {
                if (isActive) {
                    StreamDiagnosticsLog.record(
                        videoId = vid,
                        stage = "Prefetch",
                        status = "ERR",
                        elapsedMs = System.currentTimeMillis() - tPre,
                        detail = e.javaClass.simpleName
                    )
                }
            } finally {
                synchronized(cacheWriterLock) {
                    if (activeCacheWriter === writer) {
                        activeCacheWriter = null
                    }
                }
            }
        }
    }

    private fun handleTrackEnded() {
        val stateVal = mutableState.value
        if (stateVal.sleepAtEndOfTrack) {
            player.pause()
            player.seekTo(0L)
            mutableProgressState.value = 0L to mutableState.value.durationMs
            mutableState.update {
                it.copy(
                    isPlaying = false,
                    currentPositionMs = 0L,
                    sleepAtEndOfTrack = false,
                    sleepTimerMinutesRemaining = null
                )
            }
            return
        }
        when (stateVal.repeatMode) {
            RepeatMode.ONE -> {
                seekTo(0L)
                player.play()
            }
            RepeatMode.ALL -> {
                next(fromAutoAdvance = true)
            }
            RepeatMode.OFF -> {
                val q = stateVal.queue
                if (stateVal.queueIndex in 0 until q.lastIndex) {
                    next(fromAutoAdvance = true)
                } else if (stateVal.autoplayEnabled) {
                    val firstSug = stateVal.suggestedTracks.firstOrNull { !MusicApplication.instance.isTrackBlocked(it) }
                    if (firstSug != null) {
                        playSuggestedTrack(firstSug, isAutoAdvance = true)
                    } else {
                        advanceWithAutoplayAsync(isAutoAdvance = true)
                    }
                } else {
                    player.pause()
                    player.seekTo(0L)
                    mutableProgressState.value = 0L to mutableState.value.durationMs
                    mutableState.update { it.copy(isPlaying = false, currentPositionMs = 0L) }
                }
            }
        }
    }

    private var lastResumePersistAtMs = 0L

    private fun startProgressTracker() {
        stopProgressTracker()
        progressJob = scope.launch {
            while (isActive) {
                if (!isSeeking && player.isPlaying) {
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    val dur = if (player.duration > 0) player.duration else mutableState.value.durationMs
                    if (awaitingNewMediaSource || (pendingInitialSeekMs > 2000L && pos < pendingInitialSeekMs - 3000L)) {
                        mutableProgressState.value = (if (pendingInitialSeekMs > 0L) pendingInitialSeekMs else pos) to dur
                    } else {
                        mutableProgressState.value = pos to dur
                        if (pos > 500L) {
                            mutableState.value.currentTrack?.let { cur ->
                                lastKnownActiveTrackId = cur.id
                                lastKnownActivePositionMs = pos
                            }
                        }
                    }
                    if (dur > 0L && dur != mutableState.value.durationMs) {
                        mutableState.update { it.copy(durationMs = dur) }
                    }
                    val now = System.currentTimeMillis()
                    if (now - lastResumePersistAtMs >= 5_000L) {
                        lastResumePersistAtMs = now
                        mutableState.value.currentTrack?.let { cur ->
                            MusicApplication.instance.saveResumePosition(cur, pos, dur)
                        }
                    }
                    maybePrefetchNextTrack(pos, dur)
                    evaluateCrossfadeWindow(pos, dur)
                    maybeSkipSponsorSegment(pos, dur)
                }
                delay(250L)
            }
        }
    }

    private fun maybeSkipSponsorSegment(posMs: Long, durMs: Long) {
        if (!MusicApplication.instance.sponsorBlockEnabled.value) return
        val segs = activeSponsorSegments
        if (segs.isEmpty() || isSeeking || awaitingNewMediaSource) return
        val now = System.currentTimeMillis()
        if (now - lastSponsorSkipAtMs < 1800L) return
        val target = SponsorBlockRepository.findSkipTargetMs(segs, posMs, durMs)
        if (target != null && target > posMs + 500L) {
            lastSponsorSkipAtMs = now
            seekTo(target)
        }
    }

    private fun evaluateCrossfadeWindow(posMs: Long, durMs: Long) {
        val stateVal = mutableState.value
        val cfSec = stateVal.crossfadeSeconds
        if (cfSec <= 0 || stateVal.repeatMode == RepeatMode.ONE) return
        val cfMs = cfSec * 1000L
        if (durMs <= cfMs + 5_000L || posMs < 3_000L) return

        val remaining = durMs - posMs
        val curId = stateVal.currentTrack?.id ?: return
        val base = currentBaseVolume()

        if (remaining in 1L..cfMs) {
            val canOverlap = nextCandidateTrack(stateVal) != null && lastActiveMediaItem != null &&
                (lastActiveLocalUri != null || lastActiveStreamInfo != null)
            if (canOverlap && crossfadeAdvancedForTrackId != curId) {
                crossfadeAdvancedForTrackId = curId
                val overlapMs = remaining.coerceIn(800L, cfMs)
                startOutgoingCrossfadeTail(posMs, overlapMs)
                next(fromAutoAdvance = true, keepOutgoingCrossfade = true)
                return
            }
            fadeInJob?.cancel()
            val factor = (remaining.toFloat() / cfMs.toFloat()).coerceIn(0.08f, 1.0f)
            player.volume = base * factor
            if (remaining <= 450L && crossfadeAdvancedForTrackId != curId) {
                crossfadeAdvancedForTrackId = curId
                next(fromAutoAdvance = true)
            }
        } else if (fadeInJob?.isActive != true && kotlin.math.abs(player.volume - base) > 0.02f) {
            player.volume = base
        }
    }

    private fun stopProgressTracker() {
        val track = mutableState.value.currentTrack
        val pos = if (track != null) preservedPositionMsFor(track.id) else player.currentPosition.coerceAtLeast(mutableProgressState.value.first)
        val dur = player.duration.takeIf { it > 0L } ?: mutableState.value.durationMs
        if (track != null && pos > 0L) {
            MusicApplication.instance.saveResumePosition(track, pos, dur)
        }
        progressJob?.cancel()
        progressJob = null
    }

    fun release() {
        runCatching {
            val cb = networkCallback
            if (cb != null) {
                connectivityManager?.unregisterNetworkCallback(cb)
            }
        }
        networkCallback = null
        networkResumeJob?.cancel()
        retryDelayJob?.cancel()
        loadTrackJob?.cancel()
        suggestionsJob?.cancel()
        recordPlayJob?.cancel()
        cancelActiveCacheWriter()
        prefetchJob?.cancel()
        lyricsPrefetchJob?.cancel()
        fadeInJob?.cancel()
        clearOutgoingCrossfadePlayer()
        stopProgressTracker()
        sleepTimerJob?.cancel()
        releaseResolveWakeLock()
        releaseLoudnessEnhancer()
        com.fmmusic.client.ui.MusicEqualizerController.release()
        scope.cancel()
        player.release()
    }

    companion object {
        private const val MAX_STREAM_RETRIES = 4
        private const val MAX_CONSECUTIVE_TRACK_SKIPS = 3
        private const val PREFETCH_AUDIO_BYTES = 768L * 1024L
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15"

        internal fun isTransientIoErrorCode(errorCode: Int): Boolean {
            return errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                errorCode == PlaybackException.ERROR_CODE_TIMEOUT
        }

        internal fun shouldBlacklistStreamSource(errorCode: Int, retryCount: Int): Boolean {
            return !isTransientIoErrorCode(errorCode) || retryCount >= 1
        }

        internal fun computeLoudnessGain(loudnessDb: Double?): Float {
            if (loudnessDb == null || !loudnessDb.isFinite()) return 1.0f
            val linear = Math.pow(10.0, (-14.0 - loudnessDb) / 20.0).toFloat()
            return linear.coerceIn(0.45f, 1.0f)
        }

        internal fun normalizeLoudnessLevel(level: String): String = when (level.trim().uppercase()) {
            "BALANCED" -> "BALANCED"
            "AGGRESSIVE" -> "AGGRESSIVE"
            else -> "OFF"
        }

        internal fun loudnessTargetGainMb(level: String): Int = when (normalizeLoudnessLevel(level)) {
            "BALANCED" -> 600
            "AGGRESSIVE" -> 1100
            else -> 0
        }

        internal fun buildPlaybackParameters(speed: Float, pitchSemitones: Float): PlaybackParameters {
            val clampedSpeed = speed.coerceIn(0.5f, 2.0f)
            val clampedPitch = pitchSemitones.coerceIn(-12f, 12f)
            val pitchFactor = 2.0.pow((clampedPitch / 12f).toDouble()).toFloat()
            return PlaybackParameters(clampedSpeed, pitchFactor)
        }
    }
}
