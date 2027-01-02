package com.fmmusic.client

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import com.fmmusic.client.data.LocalMusicRepository
import com.fmmusic.client.model.AppFontOption
import com.fmmusic.client.model.DensityScalePref
import com.fmmusic.client.model.LyricsAnimPref
import com.fmmusic.client.model.MiniPlayerTypePref
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.PaletteStylePref
import com.fmmusic.client.model.PlayerBackgroundPref
import com.fmmusic.client.model.PlayerTypePref
import com.fmmusic.client.model.ResumeProgressEntry
import com.fmmusic.client.model.ThemeModePref
import com.fmmusic.client.model.ThumbnailStylePref
import com.fmmusic.client.model.UserPlaylist
import com.fmmusic.client.network.InnerTubeClientService
import com.fmmusic.client.playback.ExoPlaybackManager
import com.fmmusic.client.playback.PlaybackService
import com.fmmusic.client.update.AppUpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache

@Immutable
data class EqSavedProfile(
    val id: String,
    val name: String,
    val bandLevelsMb: List<Int>,
    val bassBoost: Int = 0,
    val virtualizer: Int = 0
)

data class DownloadErrorInfo(
    val track: MusicTrack,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@OptIn(UnstableApi::class)
class MusicApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefsMutex = Mutex()
    private val prefsLock = Any()
    private val resumeLock = Any()

    val mediaCache: SimpleCache by lazy {
        val databaseProvider = StandaloneDatabaseProvider(this)
        val cacheFolder = File(cacheDir, "media_cache")
        if (!cacheFolder.exists()) {
            cacheFolder.mkdirs()
        }
        SimpleCache(cacheFolder, LeastRecentlyUsedCacheEvictor(256 * 1024 * 1024L), databaseProvider)
    }

    lateinit var playbackManager: ExoPlaybackManager
        private set

    lateinit var innerTubeService: InnerTubeClientService
        private set

    lateinit var updateManager: AppUpdateManager
        private set

    private lateinit var prefs: SharedPreferences
    private val customLyricsPrefs: SharedPreferences by lazy {
        getSharedPreferences(PREFS_CUSTOM_LYRICS, Context.MODE_PRIVATE)
    }

    private val mutableFavorites = MutableStateFlow<Set<String>>(emptySet())
    val favorites = mutableFavorites.asStateFlow()

    private val mutableFavoriteTracks = MutableStateFlow<Map<String, MusicTrack>>(emptyMap())
    val favoriteTracks = mutableFavoriteTracks.asStateFlow()

    private val mutablePlaylists = MutableStateFlow<List<UserPlaylist>>(emptyList())
    val playlists = mutablePlaylists.asStateFlow()

    private val mutableDownloads = MutableStateFlow<Set<String>>(emptySet())
    val downloads = mutableDownloads.asStateFlow()

    private val mutableDownloadedTracksMap = MutableStateFlow<Map<String, MusicTrack>>(emptyMap())
    val downloadedTracksMap = mutableDownloadedTracksMap.asStateFlow()

    private val savedDownloadUris = ConcurrentHashMap<String, String>()

    private val mutableLocalTracks = MutableStateFlow<List<MusicTrack>>(emptyList())
    val localTracks = mutableLocalTracks.asStateFlow()

    private val mutableDiscoveredLocalFolders = MutableStateFlow<List<String>>(emptyList())
    val discoveredLocalFolders = mutableDiscoveredLocalFolders.asStateFlow()

    private val mutableSelectedMediaFolders = MutableStateFlow<Set<String>>(emptySet())
    val selectedMediaFolders = mutableSelectedMediaFolders.asStateFlow()

    private val mutableSelectedTreeUris = MutableStateFlow<List<String>>(emptyList())
    val selectedTreeUris = mutableSelectedTreeUris.asStateFlow()

    private val mutableHasLocalAudioPermission = MutableStateFlow(false)
    val hasLocalAudioPermission = mutableHasLocalAudioPermission.asStateFlow()

    private val mutableIsScanningLocal = MutableStateFlow(false)
    val isScanningLocal = mutableIsScanningLocal.asStateFlow()

    private val mutableDownloading = MutableStateFlow<Set<String>>(emptySet())
    val downloading = mutableDownloading.asStateFlow()

    private val mutableFailedDownloads = MutableStateFlow<Map<String, DownloadErrorInfo>>(emptyMap())
    val failedDownloads = mutableFailedDownloads.asStateFlow()

    private val mutableLastDownloadError = MutableStateFlow<DownloadErrorInfo?>(null)
    val lastDownloadError = mutableLastDownloadError.asStateFlow()

    private val mutableThemeId = MutableStateFlow("SOFT_CHARCOAL")
    val currentThemeId = mutableThemeId.asStateFlow()

    private val mutableThemeMode = MutableStateFlow(ThemeModePref.DARK.name)
    val themeMode = mutableThemeMode.asStateFlow()

    private val mutablePaletteStyle = MutableStateFlow(PaletteStylePref.TONAL_SPOT.name)
    val paletteStyle = mutablePaletteStyle.asStateFlow()

    private val mutablePlayerType = MutableStateFlow(PlayerTypePref.MODERN.name)
    val playerType = mutablePlayerType.asStateFlow()

    private val mutablePlayerBgStyle = MutableStateFlow(PlayerBackgroundPref.LIQUID.name)
    val playerBgStyle = mutablePlayerBgStyle.asStateFlow()

    private val mutableThumbnailStyle = MutableStateFlow(ThumbnailStylePref.FULLSCREEN.name)
    val thumbnailStyle = mutableThumbnailStyle.asStateFlow()

    private val mutableMiniPlayerType = MutableStateFlow(MiniPlayerTypePref.EXPRESSIVE.name)
    val miniPlayerType = mutableMiniPlayerType.asStateFlow()

    private val mutableSliderStyle = MutableStateFlow("SQUIGGLY")
    val sliderStyle = mutableSliderStyle.asStateFlow()

    private val mutableSliderThickness = MutableStateFlow(4f)
    val sliderThickness = mutableSliderThickness.asStateFlow()

    private val mutableLyricsAnimStyle = MutableStateFlow(LyricsAnimPref.APPLE.name)
    val lyricsAnimStyle = mutableLyricsAnimStyle.asStateFlow()

    private val mutableFloatingBottomNav = MutableStateFlow(true)
    val floatingBottomNav = mutableFloatingBottomNav.asStateFlow()

    private val mutableSlimBottomNav = MutableStateFlow(false)
    val slimBottomNav = mutableSlimBottomNav.asStateFlow()

    private val mutableFloatingTopBar = MutableStateFlow(true)
    val floatingTopBar = mutableFloatingTopBar.asStateFlow()

    private val mutableSwipeSongGesture = MutableStateFlow(true)
    val swipeSongGesture = mutableSwipeSongGesture.asStateFlow()

    private val mutablePlayerActionsAtBottom = MutableStateFlow(true)
    val playerActionsAtBottom = mutablePlayerActionsAtBottom.asStateFlow()

    private val mutableDensityScale = MutableStateFlow(DensityScalePref.NATIVE.name)
    val densityScale = mutableDensityScale.asStateFlow()

    private val mutableAppFont = MutableStateFlow(AppFontOption.GOOGLE_SANS.name)
    val appFont = mutableAppFont.asStateFlow()

    private val mutableAccentHex = MutableStateFlow("#F5F5F7")
    val currentAccentHex = mutableAccentHex.asStateFlow()

    private val mutableHistory = MutableStateFlow<List<MusicTrack>>(emptyList())
    val listeningHistory = mutableHistory.asStateFlow()

    private val mutablePlayCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val playCounts = mutablePlayCounts.asStateFlow()

    private val mutableDynamicColorEnabled = MutableStateFlow(true)
    val dynamicColorEnabled = mutableDynamicColorEnabled.asStateFlow()

    private val mutableLyricsThemeId = MutableStateFlow("AMOLED")
    val lyricsThemeId = mutableLyricsThemeId.asStateFlow()

    private val mutableLyricsLanguageId = MutableStateFlow("ORIGINAL")
    val lyricsLanguageId = mutableLyricsLanguageId.asStateFlow()

    private val mutableDynamicIslandEnabled = MutableStateFlow(false)
    val dynamicIslandEnabled = mutableDynamicIslandEnabled.asStateFlow()

    private val mutableCrossfadeSeconds = MutableStateFlow(0)
    val crossfadeSeconds = mutableCrossfadeSeconds.asStateFlow()

    private val mutableMixTransitionPreset = MutableStateFlow("BLEND")
    val mixTransitionPreset = mutableMixTransitionPreset.asStateFlow()

    private val mutableMixTransitionSeconds = MutableStateFlow(8)
    val mixTransitionSeconds = mutableMixTransitionSeconds.asStateFlow()

    private val mutablePlaybackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed = mutablePlaybackSpeed.asStateFlow()

    private val mutableTempoSpeed = MutableStateFlow(1.0f)
    val tempoSpeed = mutableTempoSpeed.asStateFlow()

    private val mutablePitchSemitones = MutableStateFlow(0f)
    val pitchSemitones = mutablePitchSemitones.asStateFlow()

    private val mutableLoudnessLevel = MutableStateFlow("OFF")
    val loudnessLevel = mutableLoudnessLevel.asStateFlow()

    private val mutableEqSavedProfiles = MutableStateFlow<List<EqSavedProfile>>(emptyList())
    val eqSavedProfiles = mutableEqSavedProfiles.asStateFlow()

    private val mutableLyricsOffsetMs = MutableStateFlow(0L)
    val lyricsOffsetMs = mutableLyricsOffsetMs.asStateFlow()

    private val mutableChartsRegion = MutableStateFlow("ZZ")
    val chartsRegion = mutableChartsRegion.asStateFlow()

    private val mutableSponsorBlockEnabled = MutableStateFlow(true)
    val sponsorBlockEnabled = mutableSponsorBlockEnabled.asStateFlow()

    private val mutableSkipSilenceEnabled = MutableStateFlow(false)
    val skipSilenceEnabled = mutableSkipSilenceEnabled.asStateFlow()

    private val mutableLoudnessNormEnabled = MutableStateFlow(true)
    val loudnessNormalizationEnabled = mutableLoudnessNormEnabled.asStateFlow()

    private val mutableAutoSyncWifiOnly = MutableStateFlow(true)
    val autoSyncWifiOnly = mutableAutoSyncWifiOnly.asStateFlow()

    private val mutableFollowedArtists = MutableStateFlow<Set<String>>(emptySet())
    val followedArtists = mutableFollowedArtists.asStateFlow()

    private val mutableBlockedTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val blockedTrackIds = mutableBlockedTrackIds.asStateFlow()

    private val mutableDislikedTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val dislikedTrackIds = mutableDislikedTrackIds.asStateFlow()

    private val mutableBlockedArtists = MutableStateFlow<Set<String>>(emptySet())
    val blockedArtists = mutableBlockedArtists.asStateFlow()

    private val mutableContinueListening = MutableStateFlow<List<ResumeProgressEntry>>(emptyList())
    val continueListening = mutableContinueListening.asStateFlow()

    private val mutableHandoffPeerUrl = MutableStateFlow("")
    val handoffPeerUrl = mutableHandoffPeerUrl.asStateFlow()

    private val mutableArtworkStyle = MutableStateFlow("CARD")
    val artworkStyle = mutableArtworkStyle.asStateFlow()

    private val mutableArtworkShape = MutableStateFlow("ROUNDED_SQUARE")
    val artworkShape = mutableArtworkShape.asStateFlow()

    private val mutableFontScaleMode = MutableStateFlow("DEFAULT")
    val fontScaleMode = mutableFontScaleMode.asStateFlow()

    private val mutableRecentSearches = MutableStateFlow<List<String>>(emptyList())
    val recentSearches = mutableRecentSearches.asStateFlow()

    private val mutableRecentSearchedTracks = MutableStateFlow<List<MusicTrack>>(emptyList())
    val recentSearchedTracks = mutableRecentSearchedTracks.asStateFlow()

    private val mutableWifiOnlyDownloads = MutableStateFlow(false)
    val wifiOnlyDownloads = mutableWifiOnlyDownloads.asStateFlow()

    private val mutableSmartWifiCacheEnabled = MutableStateFlow(false)
    val smartWifiCacheEnabled = mutableSmartWifiCacheEnabled.asStateFlow()
    private val smartWifiPreCacheRunning = AtomicBoolean(false)

    private val mutableStreamingQuality = MutableStateFlow("HIGH")
    val streamingQuality = mutableStreamingQuality.asStateFlow()

    private val mutableDownloadQuality = MutableStateFlow("VERY_HIGH")
    val downloadQuality = mutableDownloadQuality.asStateFlow()

    private val mutableResumeOnLaunch = MutableStateFlow(true)
    val resumeOnLaunch = mutableResumeOnLaunch.asStateFlow()

    private val mutableKeepScreenAwake = MutableStateFlow(false)
    val keepScreenAwake = mutableKeepScreenAwake.asStateFlow()

    private val mutableHapticFeedbackEnabled = MutableStateFlow(true)
    val hapticFeedbackEnabled = mutableHapticFeedbackEnabled.asStateFlow()
    val hapticsEnabled = mutableHapticFeedbackEnabled.asStateFlow()

    private val mutableLyricsFontScale = MutableStateFlow("LARGE")
    val lyricsFontScale = mutableLyricsFontScale.asStateFlow()

    private val mutableLyricsAlign = MutableStateFlow("CENTER")
    val lyricsAlign = mutableLyricsAlign.asStateFlow()

    private val mutableStartupTab = MutableStateFlow("HOME")
    val startupTab = mutableStartupTab.asStateFlow()

    private val mutableShowContinueListening = MutableStateFlow(true)
    val showContinueListening = mutableShowContinueListening.asStateFlow()

    private val mutableShowPersonalMixes = MutableStateFlow(true)
    val showPersonalMixes = mutableShowPersonalMixes.asStateFlow()

    private val mutableShowRegionalCharts = MutableStateFlow(true)
    val showRegionalCharts = mutableShowRegionalCharts.asStateFlow()

    private val mutableShowMoodTiles = MutableStateFlow(true)
    val showMoodTiles = mutableShowMoodTiles.asStateFlow()

    private val mutableShowSearchTopArtists = MutableStateFlow(true)
    val showSearchTopArtists = mutableShowSearchTopArtists.asStateFlow()

    private val mutableSearchTopArtistsCount = MutableStateFlow(5)
    val searchTopArtistsCount = mutableSearchTopArtistsCount.asStateFlow()

    @Volatile
    private var lastLocalScanMs: Long = 0L
    @Volatile
    private var lastKnownAudioPermission: Boolean = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = getSharedPreferences("fm_music_prefs", Context.MODE_PRIVATE)

        loadPreferences()
        com.fmmusic.client.ui.MusicEqualizerController.initFromPrefs(this)
        PlaybackService.ensureNotificationChannel(this)

        playbackManager = ExoPlaybackManager(this)
        innerTubeService = InnerTubeClientService(appScope)
        updateManager = AppUpdateManager(this, appScope)
        updateManager.checkForUpdates(forceManual = false)
        appScope.launch(Dispatchers.IO) {
            scanExistingDownloads()
        }
        refreshLocalMusic()
    }

    private fun loadPreferences() {
        val migratedNeutralV47 = runCatching {
            prefs.getBoolean(PREF_CLEAN_SLATE_V47, false)
        }.getOrDefault(false)

        val migratedSoftThemes = runCatching {
            prefs.getBoolean(PREF_SOFT_THEMES_V1, false)
        }.getOrDefault(false)

        // Load scalar preferences safely per-key so one corrupt value never aborts others
        runCatching {
            val rawSavedTheme = prefs.getString(PREF_THEME_ID, null).orEmpty()
            val resolvedTheme = if (rawSavedTheme.isBlank() || rawSavedTheme == "YT_DARK") {
                "SOFT_CHARCOAL"
            } else {
                com.fmmusic.client.ui.resolveLegacyThemeId(rawSavedTheme)
            }
            mutableThemeId.value = resolvedTheme
            if (!migratedSoftThemes || resolvedTheme != rawSavedTheme) {
                prefs.edit()
                    .putString(PREF_THEME_ID, resolvedTheme)
                    .putBoolean(PREF_SOFT_THEMES_V1, true)
                    .apply()
            }
        }
        runCatching {
            val saved = prefs.getString(PREF_THEME_MODE, ThemeModePref.DARK.name)
            mutableThemeMode.value = ThemeModePref.entries.firstOrNull { it.name == saved }?.name ?: ThemeModePref.DARK.name
        }
        runCatching {
            val saved = prefs.getString(PREF_PALETTE_STYLE, PaletteStylePref.TONAL_SPOT.name)
            mutablePaletteStyle.value = PaletteStylePref.entries.firstOrNull { it.name == saved }?.name ?: PaletteStylePref.TONAL_SPOT.name
        }
        runCatching {
            val saved = prefs.getString(PREF_PLAYER_TYPE, PlayerTypePref.MODERN.name)
            mutablePlayerType.value = PlayerTypePref.entries.firstOrNull { it.name == saved }?.name ?: PlayerTypePref.MODERN.name
        }
        runCatching {
            val saved = prefs.getString(PREF_PLAYER_BG_STYLE, PlayerBackgroundPref.LIQUID.name)
            mutablePlayerBgStyle.value = PlayerBackgroundPref.entries.firstOrNull { it.name == saved }?.name ?: PlayerBackgroundPref.LIQUID.name
        }
        runCatching {
            val saved = prefs.getString(PREF_THUMBNAIL_STYLE, ThumbnailStylePref.FULLSCREEN.name)
            mutableThumbnailStyle.value = ThumbnailStylePref.entries.firstOrNull { it.name == saved }?.name ?: ThumbnailStylePref.FULLSCREEN.name
        }
        runCatching {
            val saved = prefs.getString(PREF_MINI_PLAYER_TYPE, MiniPlayerTypePref.EXPRESSIVE.name)
            mutableMiniPlayerType.value = MiniPlayerTypePref.entries.firstOrNull { it.name == saved }?.name ?: MiniPlayerTypePref.EXPRESSIVE.name
        }
        runCatching {
            val saved = prefs.getString(PREF_SLIDER_STYLE, "SQUIGGLY")
            mutableSliderStyle.value = saved?.takeIf { it in VALID_SLIDER_STYLES } ?: "SQUIGGLY"
        }
        runCatching { mutableSliderThickness.value = prefs.getFloat(PREF_SLIDER_THICKNESS, 4f).coerceIn(2f, 10f) }
        runCatching {
            val saved = prefs.getString(PREF_LYRICS_ANIM_STYLE, LyricsAnimPref.APPLE.name)
            mutableLyricsAnimStyle.value = LyricsAnimPref.entries.firstOrNull { it.name == saved }?.name ?: LyricsAnimPref.APPLE.name
        }
        runCatching { mutableFloatingBottomNav.value = prefs.getBoolean(PREF_FLOATING_BOTTOM_NAV, true) }
        runCatching { mutableSlimBottomNav.value = prefs.getBoolean(PREF_SLIM_BOTTOM_NAV, false) }
        runCatching { mutableFloatingTopBar.value = prefs.getBoolean(PREF_FLOATING_TOP_BAR, true) }
        runCatching { mutableSwipeSongGesture.value = prefs.getBoolean(PREF_SWIPE_SONG_GESTURE, true) }
        runCatching { mutablePlayerActionsAtBottom.value = prefs.getBoolean(PREF_PLAYER_ACTIONS_AT_BOTTOM, true) }
        runCatching {
            val saved = prefs.getString(PREF_DENSITY_SCALE, DensityScalePref.NATIVE.name)
            mutableDensityScale.value = DensityScalePref.entries.firstOrNull { it.name == saved }?.name ?: DensityScalePref.NATIVE.name
        }
        runCatching {
            val saved = prefs.getString(PREF_APP_FONT, AppFontOption.GOOGLE_SANS.name)
            mutableAppFont.value = AppFontOption.entries.firstOrNull { it.name == saved }?.name ?: AppFontOption.GOOGLE_SANS.name
        }
        runCatching {
            val savedAccent = prefs.getString(PREF_ACCENT_HEX, "#F5F5F7") ?: "#F5F5F7"
            mutableAccentHex.value = when {
                savedAccent.equals("#FF0000", ignoreCase = true) -> "#F5F5F7"
                !migratedNeutralV47 && savedAccent.equals("#B8C4FF", ignoreCase = true) -> "#F5F5F7"
                else -> savedAccent
            }
        }
        runCatching { mutableDynamicColorEnabled.value = prefs.getBoolean(PREF_DYNAMIC_COLOR, true) }
        runCatching {
            val rawLyricsTheme = prefs.getString(PREF_LYRICS_THEME, null)
            val resolvedLyricsTheme = when {
                rawLyricsTheme.isNullOrBlank() -> "AMOLED"
                rawLyricsTheme == "LIQUID_GLASS" -> "CHARCOAL"
                else -> rawLyricsTheme
            }
            mutableLyricsThemeId.value = resolvedLyricsTheme
            if (rawLyricsTheme == "LIQUID_GLASS") {
                prefs.edit().putString(PREF_LYRICS_THEME, resolvedLyricsTheme).apply()
            }
        }
        runCatching { mutableLyricsLanguageId.value = prefs.getString(PREF_LYRICS_LANG, "ORIGINAL") ?: "ORIGINAL" }
        runCatching { mutableDynamicIslandEnabled.value = prefs.getBoolean(PREF_DYNAMIC_ISLAND, false) }
        runCatching { mutableCrossfadeSeconds.value = prefs.getInt(PREF_CROSSFADE_SECONDS, 0).coerceIn(0, 12) }
        runCatching {
            val savedPreset = prefs.getString(PREF_MIX_TRANSITION_PRESET, "BLEND") ?: "BLEND"
            mutableMixTransitionPreset.value = savedPreset.trim().uppercase()
                .takeIf { it in VALID_MIX_TRANSITION_PRESETS } ?: "BLEND"
        }
        runCatching {
            val rawMixSec = prefs.getInt(PREF_MIX_TRANSITION_SECONDS, 8)
            mutableMixTransitionSeconds.value = if (mutableMixTransitionPreset.value == "NONE") {
                rawMixSec.coerceIn(0, 12)
            } else {
                rawMixSec.coerceIn(2, 12)
            }
        }
        runCatching {
            val savedSpeed = prefs.getFloat(PREF_PLAYBACK_SPEED, 1.0f).coerceIn(0.5f, 2.0f)
            mutablePlaybackSpeed.value = savedSpeed
            mutableTempoSpeed.value = savedSpeed
        }
        runCatching { mutablePitchSemitones.value = prefs.getFloat(PREF_PITCH_SEMITONES, 0f).coerceIn(-12f, 12f) }
        runCatching {
            val savedLevel = prefs.getString(PREF_LOUDNESS_LEVEL, "OFF") ?: "OFF"
            mutableLoudnessLevel.value = savedLevel.trim().uppercase().takeIf { it in VALID_LOUDNESS_LEVELS } ?: "OFF"
        }
        runCatching {
            val rawProfiles = prefs.getString(PREF_EQ_SAVED_PROFILES, null)
            if (!rawProfiles.isNullOrBlank()) {
                mutableEqSavedProfiles.value = parseEqSavedProfilesJson(JSONArray(rawProfiles))
            }
        }
        runCatching { mutableLyricsOffsetMs.value = prefs.getLong(PREF_LYRICS_OFFSET_MS, 0L).coerceIn(-5000L, 5000L) }
        runCatching { mutableChartsRegion.value = prefs.getString(PREF_CHARTS_REGION, "ZZ") ?: "ZZ" }
        runCatching { mutableHandoffPeerUrl.value = prefs.getString(PREF_HANDOFF_PEER_URL, "") ?: "" }
        runCatching { mutableArtworkStyle.value = prefs.getString(PREF_ARTWORK_STYLE, "CARD") ?: "CARD" }
        runCatching { mutableArtworkShape.value = prefs.getString(PREF_ARTWORK_SHAPE, "ROUNDED_SQUARE") ?: "ROUNDED_SQUARE" }
        runCatching { mutableFontScaleMode.value = prefs.getString(PREF_FONT_SCALE_MODE, "DEFAULT") ?: "DEFAULT" }
        runCatching { mutableWifiOnlyDownloads.value = prefs.getBoolean(PREF_WIFI_ONLY_DOWNLOADS, false) }
        runCatching { mutableSmartWifiCacheEnabled.value = prefs.getBoolean(PREF_SMART_WIFI_CACHE, false) }
        runCatching { mutableStreamingQuality.value = prefs.getString(PREF_STREAMING_QUALITY, "HIGH") ?: "HIGH" }
        runCatching { mutableDownloadQuality.value = prefs.getString(PREF_DOWNLOAD_QUALITY, "VERY_HIGH") ?: "VERY_HIGH" }
        runCatching { mutableResumeOnLaunch.value = prefs.getBoolean(PREF_RESUME_ON_LAUNCH, true) }
        runCatching { mutableKeepScreenAwake.value = prefs.getBoolean(PREF_KEEP_SCREEN_AWAKE, false) }
        runCatching {
            val rawRecent = prefs.getString(PREF_RECENT_SEARCHES, null)
            if (!rawRecent.isNullOrBlank()) {
                val arr = JSONArray(rawRecent)
                val seen = mutableSetOf<String>()
                mutableRecentSearches.value = buildList {
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i, "").trim()
                        if (s.length >= 2 && s.any { it.isLetterOrDigit() } && seen.add(s.lowercase())) {
                            add(s)
                        }
                    }
                }.take(10)
            }
        }
        runCatching {
            val rawRecentTracks = prefs.getString(PREF_RECENT_SEARCHED_TRACKS, null)
            if (!rawRecentTracks.isNullOrBlank()) {
                val arr = JSONArray(rawRecentTracks)
                val seenIds = mutableSetOf<String>()
                val list = mutableListOf<MusicTrack>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val track = parseTrackFromJson(obj, defaultIsFavorite = false)
                    if (track.id.isNotBlank() && seenIds.add(track.id)) {
                        list.add(track)
                    }
                    if (list.size >= 15) break
                }
                mutableRecentSearchedTracks.value = list
            }
        }
        runCatching { mutableHapticFeedbackEnabled.value = prefs.getBoolean(PREF_HAPTIC_FEEDBACK, true) }
        runCatching { mutableLyricsFontScale.value = prefs.getString(PREF_LYRICS_FONT_SCALE, "LARGE") ?: "LARGE" }
        runCatching { mutableLyricsAlign.value = prefs.getString(PREF_LYRICS_ALIGN, "CENTER") ?: "CENTER" }
        runCatching { mutableStartupTab.value = prefs.getString(PREF_STARTUP_TAB, "HOME") ?: "HOME" }
        runCatching { mutableShowContinueListening.value = prefs.getBoolean(PREF_SHOW_CONTINUE_LISTENING, true) }
        runCatching { mutableShowPersonalMixes.value = prefs.getBoolean(PREF_SHOW_PERSONAL_MIXES, true) }
        runCatching { mutableShowRegionalCharts.value = prefs.getBoolean(PREF_SHOW_REGIONAL_CHARTS, true) }
        runCatching { mutableShowMoodTiles.value = prefs.getBoolean(PREF_SHOW_MOOD_TILES, true) }
        runCatching { mutableShowSearchTopArtists.value = prefs.getBoolean(PREF_SHOW_SEARCH_TOP_ARTISTS, true) }
        runCatching { mutableSearchTopArtistsCount.value = prefs.getInt(PREF_SEARCH_TOP_ARTISTS_COUNT, 5).coerceIn(1, 10) }
        runCatching { mutableSponsorBlockEnabled.value = prefs.getBoolean(PREF_SPONSORBLOCK_ENABLED, true) }
        runCatching { mutableSkipSilenceEnabled.value = prefs.getBoolean(PREF_SKIP_SILENCE_ENABLED, false) }
        runCatching { mutableLoudnessNormEnabled.value = prefs.getBoolean(PREF_LOUDNESS_NORM_ENABLED, true) }
        runCatching { mutableAutoSyncWifiOnly.value = prefs.getBoolean(PREF_AUTOSYNC_WIFI_ONLY, true) }
        runCatching {
            val raw = prefs.getString(PREF_FOLLOWED_ARTISTS, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                val out = linkedSetOf<String>()
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotBlank() }?.let(out::add)
                }
                mutableFollowedArtists.value = out
            }
        }
        runCatching {
            val raw = prefs.getString(PREF_BLOCKED_TRACK_IDS, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                val out = linkedSetOf<String>()
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotBlank() }?.let(out::add)
                }
                mutableBlockedTrackIds.value = out
            }
        }
        runCatching {
            val raw = prefs.getString(PREF_DISLIKED_TRACK_IDS, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                val out = linkedSetOf<String>()
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotBlank() }?.let(out::add)
                }
                mutableDislikedTrackIds.value = out
            }
        }
        runCatching {
            val raw = prefs.getString(PREF_BLOCKED_ARTISTS, null)
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                val out = linkedSetOf<String>()
                for (i in 0 until arr.length()) {
                    arr.optString(i).trim().takeIf { it.isNotBlank() }?.let(out::add)
                }
                mutableBlockedArtists.value = out
            }
        }

        // Isolate each JSON preference key so one corrupt JSON field never aborts loading favorites/playlists/downloads
        runCatching {
            val resumeJson = prefs.getString(PREF_RESUME_POSITIONS, null)
            if (!resumeJson.isNullOrBlank()) {
                val arr = JSONArray(resumeJson)
                val entries = mutableListOf<ResumeProgressEntry>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val tObj = obj.optJSONObject("track") ?: continue
                    val posMs = obj.optLong("positionMs", 0L)
                    val durMs = obj.optLong("durationMs", 0L)
                    val upd = obj.optLong("updatedAt", 0L)
                    if (posMs > 10_000L) {
                        val parsedTrack = parseTrackFromJson(tObj)
                        if (parsedTrack.id.isNotBlank()) {
                            entries.add(ResumeProgressEntry(parsedTrack, posMs, durMs, upd))
                        }
                    }
                }
                mutableContinueListening.value = entries.sortedByDescending { it.updatedAt }.take(15)
            }
        }

        // Load listening history
        runCatching {
            val historyJson = prefs.getString(PREF_HISTORY, null)
            if (!historyJson.isNullOrBlank()) {
                val arr = JSONArray(historyJson)
                val list = mutableListOf<MusicTrack>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val track = parseTrackFromJson(obj, defaultIsFavorite = false).copy(isFavorite = false)
                    if (track.id.isNotBlank()) {
                        list.add(track)
                    }
                }
                mutableHistory.value = list
            }
        }

        // Load play counts
        runCatching {
            val countsJson = prefs.getString(PREF_PLAY_COUNTS, null)
            if (!countsJson.isNullOrBlank()) {
                val obj = JSONObject(countsJson)
                val counts = mutableMapOf<String, Int>()
                obj.keys().forEach { key ->
                    counts[key] = obj.optInt(key, 0)
                }
                mutablePlayCounts.value = counts
            }
        }

        // Load favorites (brand new users start with 0 liked tracks — no hardcoded defaults)
        runCatching {
            val favsJson = prefs.getString(PREF_FAVORITES, null)
            if (!favsJson.isNullOrBlank()) {
                val jsonArr = JSONArray(favsJson)
                val favIds = mutableSetOf<String>()
                val favMap = mutableMapOf<String, MusicTrack>()
                for (i in 0 until jsonArr.length()) {
                    val obj = jsonArr.optJSONObject(i) ?: continue
                    val track = parseTrackFromJson(obj, defaultIsFavorite = true).copy(isFavorite = true)
                    if (track.id.isNotBlank()) {
                        favIds.add(track.id)
                        favMap[track.id] = track
                    }
                }
                val legacySeedFavIds = setOf("hindi-1", "hindi-2", "hindi-3", "pop-1")
                if (!migratedNeutralV47 &&
                    mutableHistory.value.isEmpty() &&
                    favIds.isNotEmpty() &&
                    favIds.all { it in legacySeedFavIds }
                ) {
                    mutableFavorites.value = emptySet()
                    mutableFavoriteTracks.value = emptyMap()
                    saveFavorites()
                } else {
                    mutableFavorites.value = favIds
                    mutableFavoriteTracks.value = favMap
                }
            } else {
                mutableFavorites.value = emptySet()
                mutableFavoriteTracks.value = emptyMap()
            }
        }

        // Load user playlists (brand new users start clean — no pre-seeded "Vibes & Favorites")
        runCatching {
            val playlistsJson = prefs.getString(PREF_PLAYLISTS, null)
            if (!playlistsJson.isNullOrBlank()) {
                val jsonArr = JSONArray(playlistsJson)
                val loaded = mutableListOf<UserPlaylist>()
                for (i in 0 until jsonArr.length()) {
                    val pObj = jsonArr.optJSONObject(i) ?: continue
                    val pId = pObj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() }
                    val pName = pObj.optString("name", "My Playlist").ifBlank { "My Playlist" }
                    val pCreated = pObj.optLong("createdAt", System.currentTimeMillis())
                    val tArr = pObj.optJSONArray("tracks") ?: JSONArray()
                    val tracksList = mutableListOf<MusicTrack>()
                    for (j in 0 until tArr.length()) {
                        val tObj = tArr.optJSONObject(j) ?: continue
                        val t = parseTrackFromJson(tObj, defaultIsFavorite = false)
                        if (t.id.isNotBlank()) {
                            tracksList.add(t)
                        }
                    }
                    loaded.add(UserPlaylist(id = pId, name = pName, tracks = tracksList, createdAt = pCreated))
                }
                val legacySeedPlaylistIds = listOf("hindi-1", "hindi-2", "hindi-3", "pop-1", "pop-2")
                val cleaned = if (!migratedNeutralV47) {
                    loaded.filterNot { pl ->
                        pl.id == "pl-vibes-1" &&
                            pl.name == "Vibes & Favorites" &&
                            pl.tracks.map { it.id } == legacySeedPlaylistIds
                    }
                } else {
                    loaded
                }
                mutablePlaylists.value = cleaned
                if (cleaned.size != loaded.size) {
                    savePlaylists()
                }
            } else {
                mutablePlaylists.value = emptyList()
            }
        }

        // Load local folder selections
        runCatching {
            val mediaFoldersRaw = prefs.getString(PREF_LOCAL_MEDIA_FOLDERS, null)
            if (!mediaFoldersRaw.isNullOrBlank()) {
                val arr = JSONArray(mediaFoldersRaw)
                val set = linkedSetOf<String>()
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i, "").trim()
                    if (item.isNotBlank()) set.add(item)
                }
                mutableSelectedMediaFolders.value = set
            }
        }

        runCatching {
            val treeUrisRaw = prefs.getString(PREF_LOCAL_TREE_URIS, null)
            if (!treeUrisRaw.isNullOrBlank()) {
                val arr = JSONArray(treeUrisRaw)
                val list = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i, "").trim()
                    if (item.isNotBlank()) list.add(item)
                }
                mutableSelectedTreeUris.value = list
            }
        }

        // Load persisted download URIs and metadata
        runCatching {
            val dlUrisRaw = prefs.getString(PREF_DOWNLOAD_URIS, null)
            if (!dlUrisRaw.isNullOrBlank()) {
                val obj = JSONObject(dlUrisRaw)
                obj.keys().forEach { k ->
                    val v = obj.optString(k, "").trim()
                    if (v.isNotBlank()) savedDownloadUris[k] = v
                }
            }
        }

        runCatching {
            val dlTracksRaw = prefs.getString(PREF_DOWNLOADED_TRACKS, null)
            if (!dlTracksRaw.isNullOrBlank()) {
                val arr = JSONArray(dlTracksRaw)
                val map = linkedMapOf<String, MusicTrack>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val tr = parseTrackFromJson(obj, defaultIsFavorite = false).copy(isDownloaded = true)
                    if (tr.id.isNotBlank()) map[tr.id] = tr
                }
                mutableDownloadedTracksMap.value = map
            }
        }

        if (!migratedNeutralV47) {
            runCatching {
                synchronized(prefsLock) {
                    prefs.edit()
                        .putBoolean(PREF_CLEAN_SLATE_V47, true)
                        .putString(PREF_ACCENT_HEX, mutableAccentHex.value)
                        .apply()
                }
            }
        }
    }

    private fun saveDownloadMetadata() {
        appScope.launch(Dispatchers.IO) {
            prefsMutex.withLock {
                try {
                    val uriSnapshot = savedDownloadUris.toMap()
                    val tracksSnapshot = mutableDownloadedTracksMap.value.values.toList()
                    val uriObj = JSONObject()
                    uriSnapshot.forEach { (k, v) -> uriObj.put(k, v) }
                    val tracksArr = JSONArray()
                    tracksSnapshot.forEach { t -> tracksArr.put(trackToJson(t)) }
                    synchronized(prefsLock) {
                        prefs.edit()
                            .putString(PREF_DOWNLOAD_URIS, uriObj.toString())
                            .putString(PREF_DOWNLOADED_TRACKS, tracksArr.toString())
                            .apply()
                    }
                } catch (_: Exception) {}
            }
        }
    }

    private fun saveLocalFolderFilters() {
        appScope.launch(Dispatchers.IO) {
            prefsMutex.withLock {
                try {
                    val mfArr = JSONArray()
                    mutableSelectedMediaFolders.value.forEach { mfArr.put(it) }
                    val trArr = JSONArray()
                    mutableSelectedTreeUris.value.forEach { trArr.put(it) }
                    synchronized(prefsLock) {
                        prefs.edit()
                            .putString(PREF_LOCAL_MEDIA_FOLDERS, mfArr.toString())
                            .putString(PREF_LOCAL_TREE_URIS, trArr.toString())
                            .apply()
                    }
                } catch (_: Exception) {}
            }
        }
    }

    fun refreshLocalMusicIfNeeded(minIntervalMs: Long = 60_000L) {
        val permNow = LocalMusicRepository.hasAudioReadPermission(this)
        val elapsed = android.os.SystemClock.elapsedRealtime() - lastLocalScanMs
        if (lastLocalScanMs == 0L || (permNow && !lastKnownAudioPermission) || elapsed >= minIntervalMs) {
            refreshLocalMusic()
        }
    }

    fun refreshLocalMusic() {
        val mediaFolders = mutableSelectedMediaFolders.value
        val treeUris = mutableSelectedTreeUris.value
        appScope.launch {
            mutableIsScanningLocal.value = true
            try {
                val res = LocalMusicRepository.scanDeviceAudio(
                    context = this@MusicApplication,
                    selectedMediaFolders = mediaFolders,
                    customTreeUris = treeUris
                )
                lastLocalScanMs = android.os.SystemClock.elapsedRealtime()
                lastKnownAudioPermission = res.hasPermission
                mutableHasLocalAudioPermission.value = res.hasPermission
                mutableLocalTracks.value = res.tracks
                if (res.discoveredFolders.isNotEmpty()) {
                    mutableDiscoveredLocalFolders.value = res.discoveredFolders
                }
            } finally {
                mutableIsScanningLocal.value = false
            }
        }
    }

    fun toggleMediaFolderFilter(folder: String) {
        mutableSelectedMediaFolders.update { cur ->
            if (folder in cur) cur - folder else cur + folder
        }
        saveLocalFolderFilters()
        refreshLocalMusic()
    }

    fun clearAllFolderFilters() {
        mutableSelectedMediaFolders.value = emptySet()
        mutableSelectedTreeUris.value = emptyList()
        saveLocalFolderFilters()
        refreshLocalMusic()
    }

    fun addCustomLocalFolderUri(treeUri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val uriStr = treeUri.toString()
        mutableSelectedTreeUris.update { cur ->
            if (uriStr in cur) cur else cur + uriStr
        }
        saveLocalFolderFilters()
        refreshLocalMusic()
    }

    fun removeCustomLocalFolderUri(treeUriStr: String) {
        runCatching {
            contentResolver.releasePersistableUriPermission(
                Uri.parse(treeUriStr),
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        mutableSelectedTreeUris.update { cur -> cur.filterNot { it == treeUriStr } }
        saveLocalFolderFilters()
        refreshLocalMusic()
    }

    private fun parseTrackFromJson(obj: JSONObject, defaultIsFavorite: Boolean = false): MusicTrack {
        val dur = if (obj.has("durationSeconds")) {
            obj.optLong("durationSeconds", 210L)
        } else {
            obj.optLong("duration", 210L)
        }.coerceAtLeast(0L)
        val thumb = obj.optString("thumbnailUrl", "").ifBlank { obj.optString("thumbnail", "") }
        return MusicTrack(
            id = obj.optString("id", ""),
            title = obj.optString("title", "Unknown Title"),
            artist = obj.optString("artist", "Unknown Artist"),
            album = obj.optString("album", "FM Music"),
            durationSeconds = dur,
            vibe = obj.optString("vibe", "Top hits"),
            youtubeId = obj.optString("youtubeId", obj.optString("id", "")),
            streamUrl = obj.optString("streamUrl", ""),
            lyrics = emptyList(),
            isFavorite = if (obj.has("isFavorite")) obj.optBoolean("isFavorite", defaultIsFavorite) else defaultIsFavorite,
            isDownloaded = obj.optBoolean("isDownloaded", false),
            thumbnailUrl = thumb,
            isPodcast = obj.optBoolean("isPodcast", false)
        )
    }

    private fun trackToJson(track: MusicTrack): JSONObject {
        return JSONObject().apply {
            put("id", track.id)
            put("title", track.title)
            put("artist", track.artist)
            put("album", track.album)
            put("durationSeconds", track.durationSeconds)
            put("vibe", track.vibe)
            put("youtubeId", track.youtubeId.ifBlank { track.id })
            put("streamUrl", track.streamUrl)
            put("isFavorite", track.isFavorite)
            put("isDownloaded", track.isDownloaded)
            put("thumbnailUrl", track.resolvedThumbnailUrl)
            put("isPodcast", track.isPodcast)
        }
    }

    private fun saveFavorites() {
        appScope.launch(Dispatchers.IO) {
            prefsMutex.withLock {
                try {
                    val favSnapshot = mutableFavoriteTracks.value.values.toList()
                    val arr = JSONArray()
                    favSnapshot.forEach { track ->
                        arr.put(trackToJson(track))
                    }
                    synchronized(prefsLock) {
                        prefs.edit().putString(PREF_FAVORITES, arr.toString()).apply()
                    }
                } catch (_: Exception) {}
            }
        }
    }

    private fun savePlaylists() {
        appScope.launch(Dispatchers.IO) {
            prefsMutex.withLock {
                try {
                    val playlistSnapshot = mutablePlaylists.value
                    val arr = JSONArray()
                    playlistSnapshot.forEach { pl ->
                        val pObj = JSONObject().apply {
                            put("id", pl.id)
                            put("name", pl.name)
                            put("createdAt", pl.createdAt)
                            val tArr = JSONArray()
                            pl.tracks.forEach { t -> tArr.put(trackToJson(t)) }
                            put("tracks", tArr)
                        }
                        arr.put(pObj)
                    }
                    synchronized(prefsLock) {
                        prefs.edit().putString(PREF_PLAYLISTS, arr.toString()).apply()
                    }
                } catch (_: Exception) {}
            }
        }
    }

    fun setTheme(themeId: String) {
        val spec = com.fmmusic.client.ui.findThemeSpec(themeId)
        val syncedMode = when {
            spec.isLight -> ThemeModePref.LIGHT.name
            mutableThemeMode.value == ThemeModePref.PURE_BLACK.name -> ThemeModePref.PURE_BLACK.name
            else -> ThemeModePref.DARK.name
        }
        mutableThemeId.value = spec.id
        mutableThemeMode.value = syncedMode
        prefs.edit()
            .putString(PREF_THEME_ID, spec.id)
            .putString(PREF_THEME_MODE, syncedMode)
            .putBoolean(PREF_SOFT_THEMES_V1, true)
            .apply()
    }

    fun setThemeMode(mode: String) {
        val clean = ThemeModePref.entries.firstOrNull { it.name == mode }?.name ?: ThemeModePref.DARK.name
        mutableThemeMode.value = clean
        prefs.edit().putString(PREF_THEME_MODE, clean).apply()
    }

    fun setPaletteStyle(style: String) {
        val clean = PaletteStylePref.entries.firstOrNull { it.name == style }?.name ?: PaletteStylePref.TONAL_SPOT.name
        mutablePaletteStyle.value = clean
        prefs.edit().putString(PREF_PALETTE_STYLE, clean).apply()
    }

    fun setPlayerType(type: String) {
        val clean = PlayerTypePref.entries.firstOrNull { it.name == type }?.name ?: PlayerTypePref.MODERN.name
        mutablePlayerType.value = clean
        prefs.edit().putString(PREF_PLAYER_TYPE, clean).apply()
    }

    fun setPlayerBgStyle(style: String) {
        val clean = PlayerBackgroundPref.entries.firstOrNull { it.name == style }?.name ?: PlayerBackgroundPref.LIQUID.name
        mutablePlayerBgStyle.value = clean
        prefs.edit().putString(PREF_PLAYER_BG_STYLE, clean).apply()
    }

    fun setThumbnailStyle(style: String) {
        val clean = ThumbnailStylePref.entries.firstOrNull { it.name == style }?.name ?: ThumbnailStylePref.FULLSCREEN.name
        mutableThumbnailStyle.value = clean
        prefs.edit().putString(PREF_THUMBNAIL_STYLE, clean).apply()
    }

    fun setMiniPlayerType(type: String) {
        val clean = MiniPlayerTypePref.entries.firstOrNull { it.name == type }?.name ?: MiniPlayerTypePref.EXPRESSIVE.name
        mutableMiniPlayerType.value = clean
        prefs.edit().putString(PREF_MINI_PLAYER_TYPE, clean).apply()
    }

    fun setSliderStyle(style: String) {
        val clean = style.takeIf { it in VALID_SLIDER_STYLES } ?: "SQUIGGLY"
        mutableSliderStyle.value = clean
        prefs.edit().putString(PREF_SLIDER_STYLE, clean).apply()
    }

    fun setSliderThickness(thicknessDp: Float) {
        val clamped = thicknessDp.coerceIn(2f, 10f)
        mutableSliderThickness.value = clamped
        prefs.edit().putFloat(PREF_SLIDER_THICKNESS, clamped).apply()
    }

    fun setLyricsAnimStyle(style: String) {
        val clean = LyricsAnimPref.entries.firstOrNull { it.name == style }?.name ?: LyricsAnimPref.APPLE.name
        mutableLyricsAnimStyle.value = clean
        prefs.edit().putString(PREF_LYRICS_ANIM_STYLE, clean).apply()
    }

    fun setFloatingBottomNav(enabled: Boolean) {
        mutableFloatingBottomNav.value = enabled
        prefs.edit().putBoolean(PREF_FLOATING_BOTTOM_NAV, enabled).apply()
    }

    fun setSlimBottomNav(enabled: Boolean) {
        mutableSlimBottomNav.value = enabled
        prefs.edit().putBoolean(PREF_SLIM_BOTTOM_NAV, enabled).apply()
    }

    fun setFloatingTopBar(enabled: Boolean) {
        mutableFloatingTopBar.value = enabled
        prefs.edit().putBoolean(PREF_FLOATING_TOP_BAR, enabled).apply()
    }

    fun setSwipeSongGesture(enabled: Boolean) {
        mutableSwipeSongGesture.value = enabled
        prefs.edit().putBoolean(PREF_SWIPE_SONG_GESTURE, enabled).apply()
    }

    fun setPlayerActionsAtBottom(enabled: Boolean) {
        mutablePlayerActionsAtBottom.value = enabled
        prefs.edit().putBoolean(PREF_PLAYER_ACTIONS_AT_BOTTOM, enabled).apply()
    }

    fun setDensityScale(scale: String) {
        val clean = DensityScalePref.entries.firstOrNull { it.name == scale }?.name ?: DensityScalePref.NATIVE.name
        mutableDensityScale.value = clean
        prefs.edit().putString(PREF_DENSITY_SCALE, clean).apply()
    }

    fun setAppFont(font: String) {
        val clean = AppFontOption.entries.firstOrNull { it.name == font }?.name ?: AppFontOption.GOOGLE_SANS.name
        mutableAppFont.value = clean
        prefs.edit().putString(PREF_APP_FONT, clean).apply()
    }

    fun setSponsorBlockEnabled(enabled: Boolean) {
        mutableSponsorBlockEnabled.value = enabled
        prefs.edit().putBoolean(PREF_SPONSORBLOCK_ENABLED, enabled).apply()
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        mutableSkipSilenceEnabled.value = enabled
        prefs.edit().putBoolean(PREF_SKIP_SILENCE_ENABLED, enabled).apply()
        if (::playbackManager.isInitialized) {
            playbackManager.setSkipSilence(enabled)
        }
    }

    fun setLoudnessLevel(level: String) {
        val clean = level.trim().uppercase().takeIf { it in VALID_LOUDNESS_LEVELS } ?: "OFF"
        mutableLoudnessLevel.value = clean
        prefs.edit().putString(PREF_LOUDNESS_LEVEL, clean).apply()
        if (::playbackManager.isInitialized) {
            playbackManager.setLoudnessLevel(clean)
        }
    }

    fun setTempoSpeed(speed: Float) {
        setTempoAndPitch(speed, mutablePitchSemitones.value)
    }

    fun setPitchSemitones(semitones: Float) {
        setTempoAndPitch(mutableTempoSpeed.value, semitones)
    }

    fun setTempoAndPitch(speed: Float, semitones: Float) {
        val clampedSpeed = speed.coerceIn(0.5f, 2.0f)
        val clampedPitch = semitones.coerceIn(-12f, 12f)
        mutableTempoSpeed.value = clampedSpeed
        mutablePlaybackSpeed.value = clampedSpeed
        mutablePitchSemitones.value = clampedPitch
        prefs.edit()
            .putFloat(PREF_PLAYBACK_SPEED, clampedSpeed)
            .putFloat(PREF_PITCH_SEMITONES, clampedPitch)
            .apply()
        if (::playbackManager.isInitialized) {
            playbackManager.setTempoAndPitch(clampedSpeed, clampedPitch)
        }
    }

    private fun parseEqSavedProfilesJson(arr: JSONArray): List<EqSavedProfile> {
        val out = mutableListOf<EqSavedProfile>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name", "").trim()
            if (name.isBlank()) continue
            val id = obj.optString("id", "").trim().ifBlank { UUID.randomUUID().toString() }
            val bandsArr = obj.optJSONArray("bandLevelsMb") ?: continue
            val bands = List(bandsArr.length()) { idx ->
                bandsArr.optInt(idx, 0).coerceIn(-1200, 1200)
            }
            val bass = obj.optInt("bassBoost", 0).coerceIn(0, 1000)
            val virt = obj.optInt("virtualizer", 0).coerceIn(0, 1000)
            out.add(
                EqSavedProfile(
                    id = id,
                    name = name,
                    bandLevelsMb = bands,
                    bassBoost = bass,
                    virtualizer = virt
                )
            )
        }
        return out
    }

    private fun eqSavedProfilesToJson(profiles: List<EqSavedProfile>): JSONArray {
        return JSONArray().apply {
            profiles.forEach { profile ->
                put(JSONObject().apply {
                    put("id", profile.id)
                    put("name", profile.name)
                    put("bandLevelsMb", JSONArray().apply {
                        profile.bandLevelsMb.forEach { put(it) }
                    })
                    put("bassBoost", profile.bassBoost)
                    put("virtualizer", profile.virtualizer)
                })
            }
        }
    }

    private fun persistEqSavedProfiles(profiles: List<EqSavedProfile>) {
        val encoded = eqSavedProfilesToJson(profiles).toString()
        synchronized(prefsLock) {
            prefs.edit().putString(PREF_EQ_SAVED_PROFILES, encoded).apply()
        }
    }

    fun saveEqProfile(
        name: String,
        bandLevelsMb: List<Int>,
        bassBoost: Int,
        virtualizer: Int
    ) {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return
        val cleanBands = bandLevelsMb.map { it.coerceIn(-1200, 1200) }
        val cleanBass = bassBoost.coerceIn(0, 1000)
        val cleanVirt = virtualizer.coerceIn(0, 1000)
        val updated = mutableEqSavedProfiles.value.toMutableList()
        val existingIdx = updated.indexOfFirst { it.name.equals(cleanName, ignoreCase = true) }
        val profile = if (existingIdx >= 0) {
            EqSavedProfile(
                id = updated[existingIdx].id,
                name = cleanName,
                bandLevelsMb = cleanBands,
                bassBoost = cleanBass,
                virtualizer = cleanVirt
            ).also { updated[existingIdx] = it }
        } else {
            EqSavedProfile(
                id = UUID.randomUUID().toString(),
                name = cleanName,
                bandLevelsMb = cleanBands,
                bassBoost = cleanBass,
                virtualizer = cleanVirt
            ).also { updated.add(it) }
        }
        mutableEqSavedProfiles.value = updated
        persistEqSavedProfiles(updated)
    }

    fun deleteEqProfile(id: String) {
        val cleanId = id.trim()
        if (cleanId.isBlank()) return
        val updated = mutableEqSavedProfiles.value.filterNot { it.id == cleanId }
        if (updated.size != mutableEqSavedProfiles.value.size) {
            mutableEqSavedProfiles.value = updated
            persistEqSavedProfiles(updated)
        }
    }

    fun computeEqPeakReductionDb(bandLevelsMb: List<Int>, bassBoost: Int): Float {
        val maxBandDb = (bandLevelsMb.maxOrNull() ?: 0).coerceAtLeast(0) / 100f
        val bassDb = (bassBoost.coerceIn(0, 1000) / 1000f) * 3.0f
        val total = maxBandDb + bassDb
        return if (total <= 0f) 0f else total
    }

    fun getCustomLyrics(trackId: String): String? {
        val key = trackId.trim()
        if (key.isBlank()) return null
        return customLyricsPrefs.getString(key, null)?.takeIf { it.isNotBlank() }
    }

    fun saveCustomLyrics(trackId: String, lrcText: String) {
        val key = trackId.trim()
        if (key.isBlank()) return
        if (lrcText.isBlank()) {
            customLyricsPrefs.edit().remove(key).apply()
        } else {
            customLyricsPrefs.edit().putString(key, lrcText).apply()
        }
    }

    fun clearCustomLyrics(trackId: String) {
        val key = trackId.trim()
        if (key.isBlank()) return
        customLyricsPrefs.edit().remove(key).apply()
    }

    fun setLoudnessNormalizationEnabled(enabled: Boolean) {
        mutableLoudnessNormEnabled.value = enabled
        prefs.edit().putBoolean(PREF_LOUDNESS_NORM_ENABLED, enabled).apply()
        runCatching {
            com.fmmusic.client.ui.MusicEqualizerController.setLoudnessNormalization(enabled)
        }
        if (::playbackManager.isInitialized) {
            playbackManager.applyAudioEnhancementPreferences()
        }
    }

    fun setAutoSyncWifiOnly(wifiOnly: Boolean) {
        mutableAutoSyncWifiOnly.value = wifiOnly
        prefs.edit().putBoolean(PREF_AUTOSYNC_WIFI_ONLY, wifiOnly).apply()
    }

    private fun persistStringSetPref(key: String, values: Set<String>) {
        val arr = JSONArray()
        values.forEach { arr.put(it) }
        prefs.edit().putString(key, arr.toString()).apply()
    }

    fun isArtistFollowed(artist: String): Boolean {
        val target = com.fmmusic.client.model.normalizeArtistKey(artist)
        if (target.isBlank()) return false
        return mutableFollowedArtists.value.any {
            com.fmmusic.client.model.normalizeArtistKey(it) == target
        }
    }

    fun toggleFollowArtist(artist: String): Boolean {
        val clean = artist.trim()
        val key = com.fmmusic.client.model.normalizeArtistKey(clean)
        if (key.isBlank()) return false
        val current = mutableFollowedArtists.value.toMutableSet()
        val existing = current.firstOrNull { com.fmmusic.client.model.normalizeArtistKey(it) == key }
        val nowFollowing = if (existing != null) {
            current.remove(existing)
            false
        } else {
            current.add(clean)
            true
        }
        mutableFollowedArtists.value = current
        persistStringSetPref(PREF_FOLLOWED_ARTISTS, current)
        return nowFollowing
    }

    fun blockTrack(trackId: String) {
        val clean = trackId.trim()
        if (clean.isBlank()) return
        val updated = mutableBlockedTrackIds.value + clean
        mutableBlockedTrackIds.value = updated
        persistStringSetPref(PREF_BLOCKED_TRACK_IDS, updated)
    }

    fun unblockTrack(trackId: String) {
        val clean = trackId.trim()
        if (clean.isBlank()) return
        val updated = mutableBlockedTrackIds.value - clean
        mutableBlockedTrackIds.value = updated
        persistStringSetPref(PREF_BLOCKED_TRACK_IDS, updated)
    }

    fun blockArtist(artist: String) {
        val clean = artist.trim()
        val key = com.fmmusic.client.model.normalizeArtistKey(clean)
        if (key.isBlank()) return
        val updated = mutableBlockedArtists.value + key
        mutableBlockedArtists.value = updated
        persistStringSetPref(PREF_BLOCKED_ARTISTS, updated)
    }

    fun unblockArtist(artist: String) {
        val key = com.fmmusic.client.model.normalizeArtistKey(artist)
        if (key.isBlank()) return
        val updated = mutableBlockedArtists.value - key
        mutableBlockedArtists.value = updated
        persistStringSetPref(PREF_BLOCKED_ARTISTS, updated)
    }

    fun clearAllBlockedTaste() {
        mutableBlockedTrackIds.value = emptySet()
        mutableBlockedArtists.value = emptySet()
        persistStringSetPref(PREF_BLOCKED_TRACK_IDS, emptySet())
        persistStringSetPref(PREF_BLOCKED_ARTISTS, emptySet())
    }

    fun toggleDislikeTrack(trackId: String): Boolean {
        val clean = trackId.trim()
        if (clean.isBlank()) return false
        var nowDisliked = false
        mutableDislikedTrackIds.update { current ->
            if (clean in current) {
                nowDisliked = false
                current - clean
            } else {
                nowDisliked = true
                current + clean
            }
        }
        persistStringSetPref(PREF_DISLIKED_TRACK_IDS, mutableDislikedTrackIds.value)
        return nowDisliked
    }

    fun isTrackDisliked(trackId: String): Boolean {
        val clean = trackId.trim()
        if (clean.isBlank()) return false
        return clean in mutableDislikedTrackIds.value
    }

    fun isTrackBlocked(track: MusicTrack): Boolean {
        val disliked = mutableDislikedTrackIds.value
        if (track.id in disliked || (track.youtubeId.isNotBlank() && track.youtubeId in disliked)) {
            return true
        }
        return com.fmmusic.client.model.isTrackBlocked(
            track = track,
            blockedTrackIds = mutableBlockedTrackIds.value,
            blockedArtists = mutableBlockedArtists.value
        )
    }

    fun setAccent(accentHex: String) {
        mutableAccentHex.value = accentHex
        prefs.edit().putString(PREF_ACCENT_HEX, accentHex).apply()
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        mutableDynamicColorEnabled.value = enabled
        prefs.edit().putBoolean(PREF_DYNAMIC_COLOR, enabled).apply()
    }

    fun setLyricsTheme(themeId: String) {
        mutableLyricsThemeId.value = themeId
        prefs.edit().putString(PREF_LYRICS_THEME, themeId).apply()
    }

    fun setLyricsLanguageId(langId: String) {
        mutableLyricsLanguageId.value = langId
        prefs.edit().putString(PREF_LYRICS_LANG, langId).apply()
    }

    fun setDynamicIslandEnabled(enabled: Boolean) {
        mutableDynamicIslandEnabled.value = enabled
        prefs.edit().putBoolean(PREF_DYNAMIC_ISLAND, enabled).apply()
    }

    fun setCrossfadeSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(0, 12)
        mutableCrossfadeSeconds.value = clamped
        val editor = prefs.edit().putInt(PREF_CROSSFADE_SECONDS, clamped)
        if (clamped == 0) {
            mutableMixTransitionPreset.value = "NONE"
            mutableMixTransitionSeconds.value = 0
            editor.putString(PREF_MIX_TRANSITION_PRESET, "NONE")
                .putInt(PREF_MIX_TRANSITION_SECONDS, 0)
        } else {
            if (mutableMixTransitionPreset.value == "NONE") {
                mutableMixTransitionPreset.value = "BLEND"
                editor.putString(PREF_MIX_TRANSITION_PRESET, "BLEND")
            }
            mutableMixTransitionSeconds.value = clamped
            editor.putInt(PREF_MIX_TRANSITION_SECONDS, clamped)
        }
        editor.apply()
        if (::playbackManager.isInitialized) {
            playbackManager.setCrossfadeSeconds(clamped)
        }
    }

    fun setMixTransitionPreset(presetId: String) {
        val clean = presetId.trim().uppercase()
            .takeIf { it in VALID_MIX_TRANSITION_PRESETS } ?: "BLEND"
        mutableMixTransitionPreset.value = clean
        prefs.edit().putString(PREF_MIX_TRANSITION_PRESET, clean).apply()
        if (clean == "NONE") {
            setCrossfadeSeconds(0)
        } else if (mutableCrossfadeSeconds.value == 0) {
            val targetSec = mutableMixTransitionSeconds.value.takeIf { it in 2..12 } ?: 8
            setCrossfadeSeconds(targetSec)
        }
    }

    fun setMixTransitionSeconds(seconds: Int) {
        if (mutableMixTransitionPreset.value == "NONE") {
            val clamped = seconds.coerceIn(0, 12)
            mutableMixTransitionSeconds.value = clamped
            prefs.edit().putInt(PREF_MIX_TRANSITION_SECONDS, clamped).apply()
            return
        }
        val clamped = seconds.coerceIn(2, 12)
        mutableMixTransitionSeconds.value = clamped
        prefs.edit().putInt(PREF_MIX_TRANSITION_SECONDS, clamped).apply()
        setCrossfadeSeconds(clamped)
    }

    fun setPlaybackSpeed(speed: Float) {
        setTempoAndPitch(speed, mutablePitchSemitones.value)
    }

    fun setLyricsOffsetMs(offsetMs: Long) {
        val clamped = offsetMs.coerceIn(-5000L, 5000L)
        mutableLyricsOffsetMs.value = clamped
        prefs.edit().putLong(PREF_LYRICS_OFFSET_MS, clamped).apply()
    }

    fun setChartsRegion(region: String) {
        val clean = if (region in listOf("ZZ", "IN", "US", "GB")) region else "ZZ"
        mutableChartsRegion.value = clean
        prefs.edit().putString(PREF_CHARTS_REGION, clean).apply()
    }

    fun setHandoffPeerUrl(url: String) {
        val clean = url.trim().trimEnd('/')
        mutableHandoffPeerUrl.value = clean
        prefs.edit().putString(PREF_HANDOFF_PEER_URL, clean).apply()
    }

    fun setArtworkStyle(style: String) {
        val clean = if (style in listOf("CARD", "VINYL", "GLOW")) style else "CARD"
        mutableArtworkStyle.value = clean
        prefs.edit().putString(PREF_ARTWORK_STYLE, clean).apply()
    }

    fun setArtworkShape(shape: String) {
        val clean = if (shape in listOf("ROUNDED_SQUARE", "SQUARE", "ROUNDED_RECT", "CIRCLE")) shape else "ROUNDED_SQUARE"
        mutableArtworkShape.value = clean
        prefs.edit().putString(PREF_ARTWORK_SHAPE, clean).apply()
    }

    fun setFontScaleMode(mode: String) {
        val clean = if (mode in listOf("SMALL", "DEFAULT", "LARGE")) mode else "DEFAULT"
        mutableFontScaleMode.value = clean
        prefs.edit().putString(PREF_FONT_SCALE_MODE, clean).apply()
    }

    fun recordRecentSearch(raw: String) {
        val clean = raw.trim()
        if (clean.length < 2 || !clean.any { it.isLetterOrDigit() }) return
        val next = (listOf(clean) + mutableRecentSearches.value.filterNot { it.equals(clean, ignoreCase = true) }).take(8)
        mutableRecentSearches.value = next
        val arr = JSONArray().apply { next.forEach { put(it) } }
        prefs.edit().putString(PREF_RECENT_SEARCHES, arr.toString()).apply()
    }

    fun recordRecentSearchTrack(track: MusicTrack) {
        if (track.id.isBlank()) return
        mutableRecentSearchedTracks.update { current ->
            (listOf(track) + current.filterNot { it.id == track.id }).take(15)
        }
        persistRecentSearchedTracks()
    }

    fun clearRecentSearchTracks() {
        mutableRecentSearchedTracks.value = emptyList()
        appScope.launch(Dispatchers.IO) {
            prefsMutex.withLock {
                synchronized(prefsLock) {
                    prefs.edit().remove(PREF_RECENT_SEARCHED_TRACKS).apply()
                }
            }
        }
    }

    private fun persistRecentSearchedTracks() {
        appScope.launch(Dispatchers.IO) {
            prefsMutex.withLock {
                runCatching {
                    val snapshot = mutableRecentSearchedTracks.value
                    val arr = JSONArray()
                    snapshot.forEach { t -> arr.put(trackToJson(t)) }
                    synchronized(prefsLock) {
                        prefs.edit().putString(PREF_RECENT_SEARCHED_TRACKS, arr.toString()).apply()
                    }
                }
            }
        }
    }

    fun removeRecentSearch(query: String) {
        val next = mutableRecentSearches.value.filterNot { it.equals(query, ignoreCase = true) }
        mutableRecentSearches.value = next
        val arr = JSONArray().apply { next.forEach { put(it) } }
        prefs.edit().putString(PREF_RECENT_SEARCHES, arr.toString()).apply()
    }

    fun clearRecentSearches() {
        mutableRecentSearches.value = emptyList()
        prefs.edit().remove(PREF_RECENT_SEARCHES).apply()
    }

    fun setWifiOnlyDownloads(enabled: Boolean) {
        mutableWifiOnlyDownloads.value = enabled
        prefs.edit().putBoolean(PREF_WIFI_ONLY_DOWNLOADS, enabled).apply()
    }

    fun setSmartWifiCacheEnabled(enabled: Boolean) {
        mutableSmartWifiCacheEnabled.value = enabled
        prefs.edit().putBoolean(PREF_SMART_WIFI_CACHE, enabled).apply()
        if (enabled) {
            runSmartWifiPreCacheIfEligible()
        }
    }

    fun runSmartWifiPreCacheIfEligible() {
        if (!mutableSmartWifiCacheEnabled.value) return
        if (!smartWifiPreCacheRunning.compareAndSet(false, true)) return
        appScope.launch(Dispatchers.IO) {
            try {
                if (!mutableSmartWifiCacheEnabled.value || !isOnUnmeteredNetwork()) return@launch
                val targets = (favoriteTracks.value.values + listeningHistory.value)
                    .distinctBy { it.id }
                    .filter { it.id.isNotBlank() && !hasLocalDownload(it.id) }
                    .take(20)
                if (targets.isNotEmpty()) {
                    downloadAllTracks(targets)
                }
            } catch (_: Exception) {
            } finally {
                smartWifiPreCacheRunning.set(false)
            }
        }
    }

    fun setStreamingQuality(quality: String) {
        val clean = if (quality in listOf("LOW", "NORMAL", "HIGH", "VERY_HIGH")) quality else "HIGH"
        mutableStreamingQuality.value = clean
        prefs.edit().putString(PREF_STREAMING_QUALITY, clean).apply()
    }

    fun setDownloadQuality(quality: String) {
        val clean = if (quality in listOf("LOW", "NORMAL", "HIGH", "VERY_HIGH")) quality else "VERY_HIGH"
        mutableDownloadQuality.value = clean
        prefs.edit().putString(PREF_DOWNLOAD_QUALITY, clean).apply()
    }

    fun setResumeOnLaunch(enabled: Boolean) {
        mutableResumeOnLaunch.value = enabled
        prefs.edit().putBoolean(PREF_RESUME_ON_LAUNCH, enabled).apply()
    }

    fun setKeepScreenAwake(enabled: Boolean) {
        mutableKeepScreenAwake.value = enabled
        prefs.edit().putBoolean(PREF_KEEP_SCREEN_AWAKE, enabled).apply()
    }

    fun setHapticFeedbackEnabled(enabled: Boolean) {
        mutableHapticFeedbackEnabled.value = enabled
        prefs.edit().putBoolean(PREF_HAPTIC_FEEDBACK, enabled).apply()
    }

    fun setHapticsEnabled(enabled: Boolean) {
        setHapticFeedbackEnabled(enabled)
    }

    fun setLyricsFontScale(scale: String) {
        val clean = if (scale in listOf("COMPACT", "LARGE", "XLARGE")) scale else "LARGE"
        mutableLyricsFontScale.value = clean
        prefs.edit().putString(PREF_LYRICS_FONT_SCALE, clean).apply()
    }

    fun setLyricsAlign(align: String) {
        val clean = if (align in listOf("LEFT", "CENTER")) align else "CENTER"
        mutableLyricsAlign.value = clean
        prefs.edit().putString(PREF_LYRICS_ALIGN, clean).apply()
    }

    fun setStartupTab(tab: String) {
        val clean = if (tab in listOf("HOME", "SEARCH", "LIBRARY")) tab else "HOME"
        mutableStartupTab.value = clean
        prefs.edit().putString(PREF_STARTUP_TAB, clean).apply()
    }

    fun setHomeSectionVisibility(
        continueListening: Boolean? = null,
        personalMixes: Boolean? = null,
        regionalCharts: Boolean? = null,
        moodTiles: Boolean? = null
    ) {
        val editor = prefs.edit()
        continueListening?.let {
            mutableShowContinueListening.value = it
            editor.putBoolean(PREF_SHOW_CONTINUE_LISTENING, it)
        }
        personalMixes?.let {
            mutableShowPersonalMixes.value = it
            editor.putBoolean(PREF_SHOW_PERSONAL_MIXES, it)
        }
        regionalCharts?.let {
            mutableShowRegionalCharts.value = it
            editor.putBoolean(PREF_SHOW_REGIONAL_CHARTS, it)
        }
        moodTiles?.let {
            mutableShowMoodTiles.value = it
            editor.putBoolean(PREF_SHOW_MOOD_TILES, it)
        }
        editor.apply()
    }

    fun setSearchTopArtistsEnabled(enabled: Boolean) {
        mutableShowSearchTopArtists.value = enabled
        prefs.edit().putBoolean(PREF_SHOW_SEARCH_TOP_ARTISTS, enabled).apply()
    }

    fun setSearchTopArtistsCount(count: Int) {
        val safe = count.coerceIn(1, 10)
        mutableSearchTopArtistsCount.value = safe
        prefs.edit().putInt(PREF_SEARCH_TOP_ARTISTS_COUNT, safe).apply()
    }

    fun getResumePositionMs(trackId: String): Long {
        return mutableContinueListening.value.firstOrNull { it.track.id == trackId }?.positionMs ?: 0L
    }

    fun dismissContinueListening(trackId: String) {
        synchronized(resumeLock) {
            val updated = mutableContinueListening.value.filterNot { it.track.id == trackId }
            mutableContinueListening.value = updated
        }
        persistResumeList()
    }

    fun clearContinueListening() {
        synchronized(resumeLock) {
            mutableContinueListening.value = emptyList()
        }
        persistResumeList()
    }

    fun saveResumePosition(track: MusicTrack, positionMs: Long, durationMs: Long) {
        val effectiveDur = maxOf(durationMs, track.durationSeconds * 1000L)
        if (!(effectiveDur >= 600_000L || track.isPodcast)) return
        var shouldPersist = false
        synchronized(resumeLock) {
            val existing = mutableContinueListening.value.toMutableList()
            if (effectiveDur > 0L && positionMs >= effectiveDur - 15_000L) {
                if (existing.removeAll { it.track.id == track.id }) {
                    mutableContinueListening.value = existing
                    shouldPersist = true
                }
            } else if (positionMs >= 12_000L) {
                existing.removeAll { it.track.id == track.id }
                existing.add(
                    0,
                    ResumeProgressEntry(
                        track = track,
                        positionMs = positionMs,
                        durationMs = effectiveDur,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                mutableContinueListening.value = existing.take(15)
                shouldPersist = true
            }
        }
        if (shouldPersist) {
            persistResumeList()
        }
    }

    private fun persistResumeList() {
        appScope.launch(Dispatchers.IO) {
            prefsMutex.withLock {
                try {
                    val snapshot = synchronized(resumeLock) { mutableContinueListening.value }
                    val arr = JSONArray()
                    snapshot.forEach { e ->
                        arr.put(JSONObject().apply {
                            put("positionMs", e.positionMs)
                            put("durationMs", e.durationMs)
                            put("updatedAt", e.updatedAt)
                            put("track", trackToJson(e.track))
                        })
                    }
                    synchronized(prefsLock) {
                        prefs.edit().putString(PREF_RESUME_POSITIONS, arr.toString()).apply()
                    }
                } catch (_: Exception) {}
            }
        }
    }

    fun mergeIncomingPlaylists(incoming: List<UserPlaylist>): Int {
        if (incoming.isEmpty()) return 0
        val current = mutablePlaylists.value.toMutableList()
        val byName = current.associateBy { it.name.lowercase() }.toMutableMap()
        var addedCount = 0
        for (pl in incoming) {
            val match = current.firstOrNull { it.id == pl.id || it.name.equals(pl.name, ignoreCase = true) }
            if (match != null) {
                val mergedTracks = (match.tracks + pl.tracks).distinctBy { it.id }
                val idx = current.indexOfFirst { it.id == match.id }
                if (idx >= 0) current[idx] = match.copy(tracks = mergedTracks)
            } else if (!byName.containsKey(pl.name.lowercase())) {
                current.add(pl)
                byName[pl.name.lowercase()] = pl
                addedCount++
            }
        }
        mutablePlaylists.value = current
        savePlaylists()
        return addedCount
    }

    private fun mapBackupThemeId(raw: String): String? {
        val normalized = raw.trim().lowercase()
        return when (normalized) {
            "metrolist-expressive", "metrolist_expressive", "expressive",
            "apple-liquid-glass", "liquid_glass",
            "midnight-tonal", "midnight_tonal", "yt-dark", "yt_dark",
            "deep-obsidian", "deep_obsidian", "ios-glass-dark", "ios_glass_dark",
            "soft-charcoal", "soft_charcoal" -> "SOFT_CHARCOAL"
            "oled-dynamic", "oled_dynamic", "amoled-soft", "amoled_soft" -> "AMOLED_SOFT"
            "ios-glass-light", "ios_glass_light",
            "editorial-cream", "editorial_cream",
            "soft-cream", "soft_cream" -> "SOFT_CREAM"
            else -> com.fmmusic.client.ui.AppThemes.firstOrNull {
                it.id.equals(raw.trim(), ignoreCase = true)
            }?.id
        }
    }

    private fun mapBackupAccentPresetHex(presetId: String): String? {
        return when (presetId.trim().lowercase()) {
            "platinum" -> "#F5F5F7"
            "periwinkle" -> "#D4D4D8"
            "soft-lavender" -> "#CFBDFE"
            "rose-quartz" -> "#FFB4C8"
            "sage-mint" -> "#9FE2BF"
            "yt-red" -> "#FF0000"
            "electric-lime" -> "#B9F36A"
            "apple-azure" -> "#007AFF"
            "emerald-mint" -> "#10B981"
            "glacier-cyan" -> "#06B6D4"
            "royal-purple" -> "#8B5CF6"
            "sunset-orange" -> "#F97316"
            "velvet-rose" -> "#FB7185"
            "amber-gold" -> "#FBBF24"
            else -> null
        }
    }

    private fun saveHistoryAndPlayCounts() {
        appScope.launch(Dispatchers.IO) {
            prefsMutex.withLock {
                try {
                    val hSnap = mutableHistory.value
                    val cSnap = mutablePlayCounts.value
                    val hArr = JSONArray()
                    hSnap.forEach { hArr.put(trackToJson(it)) }
                    val cObj = JSONObject()
                    cSnap.forEach { (k, v) -> cObj.put(k, v) }
                    synchronized(prefsLock) {
                        prefs.edit()
                            .putString(PREF_HISTORY, hArr.toString())
                            .putString(PREF_PLAY_COUNTS, cObj.toString())
                            .apply()
                    }
                } catch (_: Exception) {}
            }
        }
    }

    fun clearListeningHistory() {
        mutableHistory.value = emptyList()
        mutablePlayCounts.value = emptyMap()
        saveHistoryAndPlayCounts()
    }

    suspend fun clearMediaCache(): Long = withContext(Dispatchers.IO) {
        runCatching {
            val keys = mediaCache.keys.toList()
            keys.forEach { key ->
                runCatching { mediaCache.removeResource(key) }
            }
            mediaCache.cacheSpace
        }.getOrDefault(0L)
    }

    fun exportBackupJson(): String {
        val likedArr = JSONArray()
        mutableFavoriteTracks.value.values.forEach { likedArr.put(trackToJson(it)) }

        val playlistsArr = JSONArray()
        mutablePlaylists.value.forEach { pl ->
            playlistsArr.put(JSONObject().apply {
                put("id", pl.id)
                put("name", pl.name)
                put("createdAt", pl.createdAt)
                val tArr = JSONArray()
                pl.tracks.forEach { tArr.put(trackToJson(it)) }
                put("tracks", tArr)
            })
        }

        val historyArr = JSONArray()
        mutableHistory.value.forEach { historyArr.put(trackToJson(it)) }

        val dislikedArr = JSONArray()
        mutableDislikedTrackIds.value.forEach { dislikedArr.put(it) }

        val recentSearchedArr = JSONArray()
        mutableRecentSearchedTracks.value.take(15).forEach { recentSearchedArr.put(trackToJson(it)) }

        val countsObj = JSONObject()
        mutablePlayCounts.value.forEach { (k, v) -> countsObj.put(k, v) }

        val resumeObj = JSONObject()
        synchronized(resumeLock) { mutableContinueListening.value }.forEach { entry ->
            resumeObj.put(entry.track.id, JSONObject().apply {
                put("track", trackToJson(entry.track))
                put("positionSec", (entry.positionMs / 1000L).toInt())
                put("durationSec", (entry.durationMs / 1000L).toInt())
                put("positionMs", entry.positionMs)
                put("durationMs", entry.durationMs)
                put("updatedAt", entry.updatedAt)
            })
        }

        val eqCustomArr = JSONArray().apply {
            com.fmmusic.client.ui.MusicEqualizerController.customPresets.forEach { preset ->
                put(JSONObject().apply {
                    put("name", preset.name)
                    put("bands", JSONArray().apply { preset.bandsDb.forEach { put(it.toDouble()) } })
                })
            }
        }
        val eqObj = JSONObject().apply {
            put("enabled", com.fmmusic.client.ui.MusicEqualizerController.isEnabled)
            put("selectedPresetName", com.fmmusic.client.ui.MusicEqualizerController.selectedPresetName)
            put("bandsDb", JSONArray().apply {
                com.fmmusic.client.ui.MusicEqualizerController.bandGainsDb.forEach { put(it.toDouble()) }
            })
            put("customPresets", eqCustomArr)
        }

        val settingsObj = JSONObject().apply {
            put("theme", mutableThemeId.value)
            put("themeId", mutableThemeId.value)
            put("themeMode", mutableThemeMode.value)
            put("paletteStyle", mutablePaletteStyle.value)
            put("playerType", mutablePlayerType.value)
            put("playerBgStyle", mutablePlayerBgStyle.value)
            put("thumbnailStyle", mutableThumbnailStyle.value)
            put("miniPlayerType", mutableMiniPlayerType.value)
            put("sliderStyle", mutableSliderStyle.value)
            put("sliderThickness", mutableSliderThickness.value.toDouble())
            put("lyricsAnimStyle", mutableLyricsAnimStyle.value)
            put("floatingBottomNav", mutableFloatingBottomNav.value)
            put("slimBottomNav", mutableSlimBottomNav.value)
            put("floatingTopBar", mutableFloatingTopBar.value)
            put("swipeSongGesture", mutableSwipeSongGesture.value)
            put("smartWifiCacheEnabled", mutableSmartWifiCacheEnabled.value)
            put("playerActionsAtBottom", mutablePlayerActionsAtBottom.value)
            put("densityScale", mutableDensityScale.value)
            put("appFont", mutableAppFont.value)
            put("skipSilenceEnabled", mutableSkipSilenceEnabled.value)
            put("loudnessLevel", mutableLoudnessLevel.value)
            put("tempoSpeed", mutableTempoSpeed.value.toDouble())
            put("pitchSemitones", mutablePitchSemitones.value.toDouble())
            put("eqSavedProfiles", eqSavedProfilesToJson(mutableEqSavedProfiles.value))
            put("accentHex", mutableAccentHex.value)
            put("dynamicColorEnabled", mutableDynamicColorEnabled.value)
            put("crossfadeSeconds", mutableCrossfadeSeconds.value)
            put("mixTransitionPreset", mutableMixTransitionPreset.value)
            put("mixTransitionSeconds", mutableMixTransitionSeconds.value)
            put("playbackSpeed", mutablePlaybackSpeed.value.toDouble())
            put("artworkStyle", mutableArtworkStyle.value)
            put("hapticFeedbackEnabled", mutableHapticFeedbackEnabled.value)
            put("hapticsEnabled", mutableHapticFeedbackEnabled.value)
            put("loudnessNormalization", mutableLoudnessNormEnabled.value)
            put("chartsRegion", mutableChartsRegion.value)
            put("startupTab", mutableStartupTab.value)
            put("showContinueListening", mutableShowContinueListening.value)
            put("showPersonalMixes", mutableShowPersonalMixes.value)
            put("showRegionalCharts", mutableShowRegionalCharts.value)
            put("showMoodTiles", mutableShowMoodTiles.value)
            put("lyricsTheme", mutableLyricsThemeId.value)
            put("lyricsLanguage", mutableLyricsLanguageId.value)
            put("lyricsFontScale", mutableLyricsFontScale.value)
            put("lyricsAlign", mutableLyricsAlign.value)
            put("lyricsOffsetMs", mutableLyricsOffsetMs.value)
            put("equalizer", eqObj)
        }

        val exportedAt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }.format(java.util.Date())

        return JSONObject().apply {
            put("version", 1)
            put("app", "FM Music")
            put("platform", "android")
            put("exportedAt", exportedAt)
            put("likedTracks", likedArr)
            put("playlists", playlistsArr)
            put("listeningHistory", historyArr)
            put("dislikedTrackIds", dislikedArr)
            put("recentSearchedTracks", recentSearchedArr)
            put("playCounts", countsObj)
            put("resumePositions", resumeObj)
            put("settings", settingsObj)
        }.toString(2)
    }

    fun exportFullBackupJson(): String = exportBackupJson()

    fun importFullBackupJson(json: String): Result<String> {
        return runCatching {
            val trimmed = json.trim()
            if (trimmed.isBlank()) {
                throw IllegalArgumentException("Backup JSON is empty.")
            }
            val root = JSONObject(trimmed)
            val eqProfilesCount = (
                root.optJSONObject("settings")?.optJSONArray("eqSavedProfiles")
                    ?: root.optJSONArray("eqSavedProfiles")
                )?.let { parseEqSavedProfilesJson(it).size } ?: 0
            val (importedLikes, importedPlaylists) = importBackupJson(trimmed, replaceExisting = false)
            val hasSettings = root.has("settings")
            buildString {
                append("Restored ")
                append(importedLikes)
                append(if (importedLikes == 1) " like, " else " likes, ")
                append(importedPlaylists)
                append(if (importedPlaylists == 1) " playlist" else " playlists")
                if (eqProfilesCount > 0) {
                    append(", ")
                    append(eqProfilesCount)
                    append(if (eqProfilesCount == 1) " EQ profile" else " EQ profiles")
                }
                if (hasSettings) {
                    append(", and settings")
                }
                append(".")
            }
        }
    }

    fun importBackupJson(rawJson: String, replaceExisting: Boolean = false): Pair<Int, Int> {
        val root = JSONObject(rawJson)
        val hasKnownData = root.has("likedTracks") ||
            root.has("playlists") ||
            root.has("downloadedTracks") ||
            root.has("listeningHistory") ||
            root.has("dislikedTrackIds") ||
            root.has("recentSearchedTracks") ||
            root.has("resumePositions") ||
            root.has("settings") ||
            root.has("eqSavedProfiles")
        if (!hasKnownData) {
            throw IllegalArgumentException("Backup does not contain recognized FM Music data.")
        }

        // Pre-parse all collections before mutating state so malformed JSON never wipes user data.
        val parsedLikes = mutableListOf<MusicTrack>()
        root.optJSONArray("likedTracks")?.let { likedArr ->
            for (i in 0 until likedArr.length()) {
                val obj = likedArr.optJSONObject(i) ?: continue
                val t = parseTrackFromJson(obj, defaultIsFavorite = true).copy(isFavorite = true)
                if (t.id.isNotBlank()) parsedLikes.add(t)
            }
        }

        val parsedPlaylists = mutableListOf<UserPlaylist>()
        root.optJSONArray("playlists")?.let { plArr ->
            for (i in 0 until plArr.length()) {
                val pObj = plArr.optJSONObject(i) ?: continue
                val pId = pObj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() }
                val pName = pObj.optString("name", "Imported Playlist").ifBlank { "Imported Playlist" }
                val createdAt = pObj.optLong("createdAt", System.currentTimeMillis())
                val tArr = pObj.optJSONArray("tracks") ?: JSONArray()
                val tracks = mutableListOf<MusicTrack>()
                for (j in 0 until tArr.length()) {
                    val tObj = tArr.optJSONObject(j) ?: continue
                    val t = parseTrackFromJson(tObj, defaultIsFavorite = false)
                    if (t.id.isNotBlank()) tracks.add(t)
                }
                parsedPlaylists.add(
                    UserPlaylist(
                        id = pId,
                        name = pName,
                        tracks = tracks.distinctBy { it.id },
                        createdAt = createdAt
                    )
                )
            }
        }

        val parsedHistory: List<MusicTrack>? = root.optJSONArray("listeningHistory")?.let { hArr ->
            buildList {
                for (i in 0 until hArr.length()) {
                    val obj = hArr.optJSONObject(i) ?: continue
                    val t = parseTrackFromJson(obj, defaultIsFavorite = false).copy(isFavorite = false)
                    if (t.id.isNotBlank()) add(t)
                }
            }
        }

        val parsedDislikedIds: Set<String>? = root.optJSONArray("dislikedTrackIds")?.let { arr ->
            val out = linkedSetOf<String>()
            for (i in 0 until arr.length()) {
                val id = (arr.opt(i) as? String)?.trim().orEmpty()
                if (id.isNotBlank()) out.add(id)
            }
            if (arr.length() > 0 && out.isEmpty()) null else out
        }

        val parsedRecentSearchedTracks: List<MusicTrack>? = root.optJSONArray("recentSearchedTracks")?.let { arr ->
            val seenIds = mutableSetOf<String>()
            val out = mutableListOf<MusicTrack>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val t = parseTrackFromJson(obj, defaultIsFavorite = false)
                if (t.id.isNotBlank() && seenIds.add(t.id)) {
                    out.add(t)
                }
                if (out.size >= 15) break
            }
            if (arr.length() > 0 && out.isEmpty()) null else out
        }

        val parsedCounts: Map<String, Int>? = root.optJSONObject("playCounts")?.let { cObj ->
            buildMap {
                cObj.keys().forEach { key ->
                    val count = cObj.optInt(key, 0).coerceAtLeast(0)
                    if (key.isNotBlank() && count > 0) {
                        put(key, count)
                    }
                }
            }
        }

        val restoredResumes = mutableListOf<ResumeProgressEntry>()
        fun parseResumeObj(obj: JSONObject?) {
            if (obj == null) return
            val tObj = obj.optJSONObject("track") ?: return
            val track = parseTrackFromJson(tObj, defaultIsFavorite = false)
            if (track.id.isBlank()) return
            val posMs = when {
                obj.has("positionMs") -> obj.optLong("positionMs", 0L)
                obj.has("positionSec") -> obj.optLong("positionSec", 0L) * 1000L
                else -> 0L
            }
            val durMs = when {
                obj.has("durationMs") -> obj.optLong("durationMs", 0L)
                obj.has("durationSec") -> obj.optLong("durationSec", 0L) * 1000L
                else -> track.durationSeconds * 1000L
            }
            val upd = obj.optLong("updatedAt", System.currentTimeMillis())
            if (posMs > 10_000L) {
                restoredResumes.add(ResumeProgressEntry(track, posMs, durMs, upd))
            }
        }
        root.optJSONObject("resumePositions")?.let { rMap ->
            rMap.keys().forEach { k -> parseResumeObj(rMap.optJSONObject(k)) }
        }
        root.optJSONArray("resumePositions")?.let { rArr ->
            for (i in 0 until rArr.length()) parseResumeObj(rArr.optJSONObject(i))
        }

        val settingsObj = root.optJSONObject("settings")
        val parsedEqProfiles: List<EqSavedProfile>? = (
            settingsObj?.optJSONArray("eqSavedProfiles") ?: root.optJSONArray("eqSavedProfiles")
            )?.let { parseEqSavedProfilesJson(it) }

        val newFavMap = if (replaceExisting) mutableMapOf() else mutableFavoriteTracks.value.toMutableMap()
        val newFavIds = if (replaceExisting) mutableSetOf() else mutableFavorites.value.toMutableSet()
        var importedLikes = 0
        for (t in parsedLikes) {
            if (replaceExisting || !newFavIds.contains(t.id)) {
                newFavIds.add(t.id)
                newFavMap[t.id] = t
                importedLikes++
            }
        }
        if (root.has("likedTracks")) {
            mutableFavoriteTracks.value = newFavMap
            mutableFavorites.value = newFavIds
            saveFavorites()
        }

        val currentPlaylists = if (replaceExisting) mutableListOf() else mutablePlaylists.value.toMutableList()
        var importedPlaylists = 0
        for (pl in parsedPlaylists) {
            val matchIdx = currentPlaylists.indexOfFirst {
                it.id == pl.id || it.name.equals(pl.name, ignoreCase = true)
            }
            if (matchIdx >= 0) {
                if (!replaceExisting) {
                    val existingPl = currentPlaylists[matchIdx]
                    val mergedTracks = (existingPl.tracks + pl.tracks).distinctBy { it.id }
                    if (mergedTracks.size > existingPl.tracks.size) {
                        currentPlaylists[matchIdx] = existingPl.copy(tracks = mergedTracks)
                        importedPlaylists++
                    }
                }
            } else {
                currentPlaylists.add(pl)
                importedPlaylists++
            }
        }
        if (root.has("playlists")) {
            mutablePlaylists.value = currentPlaylists
            savePlaylists()
        }

        // Restore listening history & play counts if present
        var historyChanged = false
        if (parsedHistory != null) {
            mutableHistory.value = if (replaceExisting) {
                parsedHistory.distinctBy { it.id }.take(50)
            } else {
                (mutableHistory.value + parsedHistory).distinctBy { it.id }.take(50)
            }
            historyChanged = true
        }

        if (parsedCounts != null) {
            val mergedCounts = if (replaceExisting) {
                mutableMapOf()
            } else {
                mutablePlayCounts.value.toMutableMap()
            }
            parsedCounts.forEach { (key, count) ->
                mergedCounts[key] = maxOf(mergedCounts[key] ?: 0, count)
            }
            mutablePlayCounts.value = mergedCounts
            historyChanged = true
        }
        if (historyChanged) {
            saveHistoryAndPlayCounts()
        }

        if (parsedDislikedIds != null) {
            mutableDislikedTrackIds.value = if (replaceExisting) {
                parsedDislikedIds
            } else {
                mutableDislikedTrackIds.value + parsedDislikedIds
            }
            persistStringSetPref(PREF_DISLIKED_TRACK_IDS, mutableDislikedTrackIds.value)
        }

        if (parsedRecentSearchedTracks != null) {
            mutableRecentSearchedTracks.value = if (replaceExisting) {
                parsedRecentSearchedTracks.distinctBy { it.id }.take(15)
            } else {
                (mutableRecentSearchedTracks.value + parsedRecentSearchedTracks)
                    .distinctBy { it.id }
                    .take(15)
            }
            persistRecentSearchedTracks()
        }

        // Restore Continue Listening / resume positions (supports both Web object-map and Android array)
        if (restoredResumes.isNotEmpty() || (replaceExisting && root.has("resumePositions"))) {
            synchronized(resumeLock) {
                val combined = if (replaceExisting) {
                    restoredResumes
                } else {
                    (restoredResumes + mutableContinueListening.value)
                }
                val deduped = linkedMapOf<String, ResumeProgressEntry>()
                combined.sortedByDescending { it.updatedAt }.forEach { entry ->
                    deduped.putIfAbsent(entry.track.id, entry)
                }
                mutableContinueListening.value = deduped.values.take(15)
            }
            persistResumeList()
        }

        // Restore saved EQ profiles
        if (parsedEqProfiles != null) {
            val mergedProfiles = if (replaceExisting) {
                mutableListOf()
            } else {
                mutableEqSavedProfiles.value.toMutableList()
            }
            parsedEqProfiles.forEach { incoming ->
                val matchIdx = mergedProfiles.indexOfFirst {
                    it.id == incoming.id || it.name.equals(incoming.name, ignoreCase = true)
                }
                if (matchIdx >= 0) {
                    mergedProfiles[matchIdx] = incoming
                } else {
                    mergedProfiles.add(incoming)
                }
            }
            mutableEqSavedProfiles.value = mergedProfiles
            persistEqSavedProfiles(mergedProfiles)
        }

        settingsObj?.let { s ->
            val cust = s.optJSONObject("customization") ?: s
            val rawTheme = s.optString("themeId", "").ifBlank { s.optString("theme", "") }
            if (rawTheme.isNotBlank()) {
                mapBackupThemeId(rawTheme)?.let { setTheme(it) }
            }
            if (s.has("themeMode")) {
                setThemeMode(s.optString("themeMode", mutableThemeMode.value))
            }
            if (s.has("paletteStyle")) {
                setPaletteStyle(s.optString("paletteStyle", mutablePaletteStyle.value))
            }
            if (s.has("playerType")) {
                setPlayerType(s.optString("playerType", mutablePlayerType.value))
            }
            if (s.has("playerBgStyle")) {
                setPlayerBgStyle(s.optString("playerBgStyle", mutablePlayerBgStyle.value))
            }
            if (s.has("thumbnailStyle")) {
                setThumbnailStyle(s.optString("thumbnailStyle", mutableThumbnailStyle.value))
            }
            if (s.has("miniPlayerType")) {
                setMiniPlayerType(s.optString("miniPlayerType", mutableMiniPlayerType.value))
            }
            if (s.has("sliderStyle")) {
                setSliderStyle(s.optString("sliderStyle", mutableSliderStyle.value))
            }
            if (s.has("sliderThickness")) {
                val t = s.optDouble("sliderThickness", mutableSliderThickness.value.toDouble())
                if (t.isFinite()) setSliderThickness(t.toFloat())
            }
            if (s.has("lyricsAnimStyle")) {
                setLyricsAnimStyle(s.optString("lyricsAnimStyle", mutableLyricsAnimStyle.value))
            }
            if (s.has("floatingBottomNav")) {
                setFloatingBottomNav(s.optBoolean("floatingBottomNav", mutableFloatingBottomNav.value))
            }
            if (s.has("slimBottomNav")) {
                setSlimBottomNav(s.optBoolean("slimBottomNav", mutableSlimBottomNav.value))
            }
            if (s.has("floatingTopBar")) {
                setFloatingTopBar(s.optBoolean("floatingTopBar", mutableFloatingTopBar.value))
            }
            if (s.has("swipeSongGesture")) {
                setSwipeSongGesture(s.optBoolean("swipeSongGesture", mutableSwipeSongGesture.value))
            }
            if (s.has("smartWifiCacheEnabled")) {
                setSmartWifiCacheEnabled(s.optBoolean("smartWifiCacheEnabled", mutableSmartWifiCacheEnabled.value))
            }
            if (s.has("playerActionsAtBottom")) {
                setPlayerActionsAtBottom(s.optBoolean("playerActionsAtBottom", mutablePlayerActionsAtBottom.value))
            }
            if (s.has("densityScale")) {
                setDensityScale(s.optString("densityScale", mutableDensityScale.value))
            }
            if (s.has("appFont")) {
                setAppFont(s.optString("appFont", mutableAppFont.value))
            }
            if (s.has("skipSilenceEnabled")) {
                setSkipSilenceEnabled(s.optBoolean("skipSilenceEnabled", mutableSkipSilenceEnabled.value))
            }
            if (s.has("loudnessLevel")) {
                setLoudnessLevel(s.optString("loudnessLevel", mutableLoudnessLevel.value))
            }
            val rawAccentHex = s.optString("accentHex", "").trim()
            if (rawAccentHex.matches(Regex("^#[0-9A-Fa-f]{6}$"))) {
                setAccent(rawAccentHex.uppercase())
            } else {
                s.optJSONObject("accent")?.let { acc ->
                    val mode = acc.optString("mode", "")
                    val customHex = acc.optString("customHex", "").trim()
                    val presetHex = mapBackupAccentPresetHex(acc.optString("presetId", ""))
                    if (mode == "dynamic") {
                        setDynamicColorEnabled(true)
                    } else if (customHex.matches(Regex("^#[0-9A-Fa-f]{6}$"))) {
                        setAccent(customHex.uppercase())
                    } else if (presetHex != null) {
                        setAccent(presetHex)
                    }
                }
            }
            // Restore mix transition metadata directly without clobbering crossfadeSeconds, then apply crossfadeSeconds last.
            if (s.has("mixTransitionPreset")) {
                val cleanPreset = s.optString("mixTransitionPreset", mutableMixTransitionPreset.value)
                    .trim().uppercase()
                    .takeIf { it in VALID_MIX_TRANSITION_PRESETS } ?: "BLEND"
                mutableMixTransitionPreset.value = cleanPreset
                prefs.edit().putString(PREF_MIX_TRANSITION_PRESET, cleanPreset).apply()
            }
            if (s.has("mixTransitionSeconds")) {
                val rawSec = s.optInt("mixTransitionSeconds", mutableMixTransitionSeconds.value)
                val cleanSec = if (mutableMixTransitionPreset.value == "NONE") rawSec.coerceIn(0, 12) else rawSec.coerceIn(2, 12)
                mutableMixTransitionSeconds.value = cleanSec
                prefs.edit().putInt(PREF_MIX_TRANSITION_SECONDS, cleanSec).apply()
            }
            if (cust.has("crossfadeSeconds")) {
                val cf = cust.optInt("crossfadeSeconds", mutableCrossfadeSeconds.value).coerceIn(0, 12)
                val savedPreset = mutableMixTransitionPreset.value
                mutableCrossfadeSeconds.value = cf
                prefs.edit().putInt(PREF_CROSSFADE_SECONDS, cf).apply()
                if (cf == 0) {
                    mutableMixTransitionPreset.value = "NONE"
                    mutableMixTransitionSeconds.value = 0
                    prefs.edit()
                        .putString(PREF_MIX_TRANSITION_PRESET, "NONE")
                        .putInt(PREF_MIX_TRANSITION_SECONDS, 0)
                        .apply()
                } else if (savedPreset == "NONE") {
                    mutableMixTransitionPreset.value = "BLEND"
                    mutableMixTransitionSeconds.value = cf
                    prefs.edit()
                        .putString(PREF_MIX_TRANSITION_PRESET, "BLEND")
                        .putInt(PREF_MIX_TRANSITION_SECONDS, cf)
                        .apply()
                }
                if (::playbackManager.isInitialized) {
                    playbackManager.setCrossfadeSeconds(cf)
                }
            }
            val restoredSpeed = when {
                s.has("tempoSpeed") -> s.optDouble("tempoSpeed", mutableTempoSpeed.value.toDouble())
                cust.has("playbackSpeed") -> cust.optDouble("playbackSpeed", mutablePlaybackSpeed.value.toDouble())
                cust.has("playbackRate") -> cust.optDouble("playbackRate", mutablePlaybackSpeed.value.toDouble())
                else -> Double.NaN
            }
            val restoredPitch = if (s.has("pitchSemitones")) {
                s.optDouble("pitchSemitones", mutablePitchSemitones.value.toDouble())
            } else {
                Double.NaN
            }
            if (restoredSpeed.isFinite() || restoredPitch.isFinite()) {
                setTempoAndPitch(
                    speed = if (restoredSpeed.isFinite()) restoredSpeed.toFloat() else mutableTempoSpeed.value,
                    semitones = if (restoredPitch.isFinite()) restoredPitch.toFloat() else mutablePitchSemitones.value
                )
            }
            if (cust.has("dynamicColorEnabled")) {
                setDynamicColorEnabled(cust.optBoolean("dynamicColorEnabled", true))
            }
            if (cust.has("artworkStyle")) {
                val art = cust.optString("artworkStyle", "").trim().uppercase()
                if (art in listOf("CARD", "VINYL", "GLOW")) {
                    setArtworkStyle(art)
                }
            }
            if (cust.has("loudnessNormalization")) {
                val enabled = cust.optBoolean("loudnessNormalization", true)
                setLoudnessNormalizationEnabled(enabled)
            }
            if (s.has("hapticsEnabled")) {
                setHapticFeedbackEnabled(s.optBoolean("hapticsEnabled", mutableHapticFeedbackEnabled.value))
            } else if (cust.has("hapticFeedbackEnabled")) {
                setHapticFeedbackEnabled(cust.optBoolean("hapticFeedbackEnabled", true))
            }
            if (cust.has("chartsRegion")) {
                setChartsRegion(cust.optString("chartsRegion", mutableChartsRegion.value).uppercase())
            }
            if (cust.has("startupTab")) {
                setStartupTab(cust.optString("startupTab", mutableStartupTab.value).uppercase())
            }
            setHomeSectionVisibility(
                continueListening = if (cust.has("showContinueListening")) cust.optBoolean("showContinueListening", true) else null,
                personalMixes = if (cust.has("showPersonalMixes")) cust.optBoolean("showPersonalMixes", true) else null,
                regionalCharts = if (cust.has("showRegionalCharts")) cust.optBoolean("showRegionalCharts", true) else null,
                moodTiles = if (cust.has("showMoodTiles")) cust.optBoolean("showMoodTiles", true) else null
            )
            if (s.has("lyricsTheme")) {
                val lt = s.optString("lyricsTheme", "").trim()
                if (lt.isNotBlank()) setLyricsTheme(if (lt == "LIQUID_GLASS") "CHARCOAL" else lt)
            }
            if (s.has("lyricsLanguage")) {
                val ll = s.optString("lyricsLanguage", "").trim()
                if (ll.isNotBlank()) setLyricsLanguageId(ll)
            }
            if (s.has("lyricsFontScale")) {
                setLyricsFontScale(s.optString("lyricsFontScale", mutableLyricsFontScale.value))
            }
            if (s.has("lyricsAlign")) {
                setLyricsAlign(s.optString("lyricsAlign", mutableLyricsAlign.value))
            }
            if (s.has("lyricsOffsetMs")) {
                setLyricsOffsetMs(s.optLong("lyricsOffsetMs", mutableLyricsOffsetMs.value))
            }
            s.optJSONObject("equalizer")?.let { eq ->
                eq.optJSONArray("customPresets")?.let { customArr ->
                    val restored = mutableListOf<com.fmmusic.client.ui.EqPresetSpec>()
                    for (i in 0 until customArr.length()) {
                        val pObj = customArr.optJSONObject(i) ?: continue
                        val pName = pObj.optString("name", "").trim()
                        val bArr = pObj.optJSONArray("bands") ?: continue
                        if (pName.isNotBlank() && bArr.length() == com.fmmusic.client.ui.MusicEqualizerController.bandLabels.size) {
                            val bands = List(bArr.length()) { idx ->
                                bArr.optDouble(idx, 0.0).toFloat().coerceIn(-12f, 12f)
                            }
                            restored.add(com.fmmusic.client.ui.EqPresetSpec(pName, bands))
                        }
                    }
                    if (restored.isNotEmpty()) {
                        com.fmmusic.client.ui.MusicEqualizerController.restoreCustomPresets(restored)
                    }
                }
                eq.optJSONArray("bandsDb")?.let { bArr ->
                    for (idx in 0 until minOf(bArr.length(), com.fmmusic.client.ui.MusicEqualizerController.bandLabels.size)) {
                        com.fmmusic.client.ui.MusicEqualizerController.setBandGainDb(
                            idx,
                            bArr.optDouble(idx, 0.0).toFloat()
                        )
                    }
                }
                val presetName = eq.optString("selectedPresetName", "")
                if (presetName.isNotBlank()) {
                    val found = (com.fmmusic.client.ui.EqualizerPresets +
                        com.fmmusic.client.ui.MusicEqualizerController.customPresets)
                        .firstOrNull { it.name.equals(presetName, ignoreCase = true) }
                    if (found != null) {
                        com.fmmusic.client.ui.MusicEqualizerController.selectPreset(found)
                    }
                }
                if (eq.has("enabled")) {
                    com.fmmusic.client.ui.MusicEqualizerController.setEqEnabled(eq.optBoolean("enabled", true))
                }
            }
        }

        return importedLikes to importedPlaylists
    }

    fun hasOverlayPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)
    }

    fun recordTrackPlay(track: MusicTrack) {
        val updatedHistory = (listOf(track) + mutableHistory.value.filterNot { it.id == track.id }).take(50)
        mutableHistory.value = updatedHistory
        val updatedCounts = mutablePlayCounts.value.let { counts ->
            counts + (track.id to ((counts[track.id] ?: 0) + 1))
        }
        mutablePlayCounts.value = updatedCounts
        saveHistoryAndPlayCounts()
    }

    fun isFavorite(trackId: String): Boolean {
        return mutableFavorites.value.contains(trackId)
    }

    fun toggleFavorite(track: MusicTrack) {
        val trackId = track.id
        val currentlyFav = mutableFavorites.value.contains(trackId)
        if (currentlyFav) {
            mutableFavorites.update { it - trackId }
            mutableFavoriteTracks.update { it - trackId }
        } else {
            mutableFavorites.update { it + trackId }
            mutableFavoriteTracks.update { it + (trackId to track.copy(isFavorite = true)) }
        }
        saveFavorites()
    }

    fun createPlaylist(name: String): UserPlaylist {
        val trimmed = name.trim().ifBlank { "New Playlist" }
        val newPl = UserPlaylist(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            tracks = emptyList(),
            createdAt = System.currentTimeMillis()
        )
        mutablePlaylists.update { it + newPl }
        savePlaylists()
        return newPl
    }

    fun createPlaylistWithTracks(name: String, tracks: List<MusicTrack>): UserPlaylist {
        val trimmed = name.trim().ifBlank { "Imported Playlist" }
        val newPl = UserPlaylist(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            tracks = tracks.distinctBy { it.id },
            createdAt = System.currentTimeMillis()
        )
        mutablePlaylists.update { listOf(newPl) + it }
        savePlaylists()
        return newPl
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        val trimmed = newName.trim().ifBlank { "Playlist" }
        mutablePlaylists.update { list ->
            list.map { if (it.id == playlistId) it.copy(name = trimmed) else it }
        }
        savePlaylists()
    }

    fun deletePlaylist(playlistId: String) {
        mutablePlaylists.update { list ->
            list.filter { it.id != playlistId }
        }
        savePlaylists()
    }

    fun addTrackToPlaylist(playlistId: String, track: MusicTrack) {
        mutablePlaylists.update { list ->
            list.map { pl ->
                if (pl.id == playlistId) {
                    if (pl.tracks.any { it.id == track.id }) pl
                    else pl.copy(tracks = pl.tracks + track)
                } else pl
            }
        }
        savePlaylists()
    }

    fun removeTrackFromPlaylist(playlistId: String, trackId: String) {
        mutablePlaylists.update { list ->
            list.map { pl ->
                if (pl.id == playlistId) {
                    pl.copy(tracks = pl.tracks.filter { it.id != trackId })
                } else pl
            }
        }
        savePlaylists()
    }

    private fun scanExistingDownloads() {
        try {
            val activeIds = mutableSetOf<String>()
            val legacyDir = getDownloadDir()
            legacyDir.listFiles()?.forEach { f ->
                if (f.isFile && f.length() > 0) {
                    activeIds.add(f.name.substringBeforeLast("."))
                }
            }

            val staleIds = mutableListOf<String>()
            val downloadSnapshot = savedDownloadUris.toMap()
            downloadSnapshot.forEach { (trackId, rawUri) ->
                if (isUriAccessible(rawUri)) {
                    activeIds.add(trackId)
                } else {
                    staleIds.add(trackId)
                }
            }
            if (staleIds.isNotEmpty()) {
                staleIds.forEach { id ->
                    savedDownloadUris.remove(id)
                }
                mutableDownloadedTracksMap.update { cur -> cur - staleIds.toSet() }
                saveDownloadMetadata()
            }
            if (activeIds.isNotEmpty()) {
                mutableDownloads.update { cur -> cur + activeIds }
            }
        } catch (_: Exception) {}
    }

    private fun isUriAccessible(rawUri: String): Boolean {
        return runCatching {
            if (rawUri.startsWith("content://")) {
                contentResolver.openAssetFileDescriptor(Uri.parse(rawUri), "r")?.use { true } ?: false
            } else {
                val path = rawUri.removePrefix("file://")
                val f = File(path)
                f.exists() && f.length() > 0L
            }
        }.getOrDefault(false)
    }

    private fun getDownloadDir(): File {
        val dir = File(filesDir, "downloads")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun getStagingDir(): File {
        val dir = File(filesDir, "download_staging")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun getPublicMusicDownloadFolder(): File {
        val publicMusic = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        val fmDir = File(publicMusic, "FM Music")
        if (!fmDir.exists()) {
            runCatching { fmDir.mkdirs() }
        }
        if (fmDir.exists() && fmDir.canWrite()) {
            return fmDir
        }
        val appExternalMusic = getExternalFilesDir(Environment.DIRECTORY_MUSIC)
        if (appExternalMusic != null) {
            val fallbackDir = File(appExternalMusic, "FM Music")
            if (!fallbackDir.exists()) fallbackDir.mkdirs()
            return fallbackDir
        }
        return getDownloadDir()
    }

    fun hasLocalDownload(trackId: String): Boolean {
        val storedUri = savedDownloadUris[trackId]
        if (!storedUri.isNullOrBlank() && isUriAccessible(storedUri)) {
            return true
        }
        return getLocalTrackFile(trackId) != null
    }

    fun getLocalTrackPlaybackUri(trackId: String): Uri? {
        val storedUri = savedDownloadUris[trackId]
        if (!storedUri.isNullOrBlank() && isUriAccessible(storedUri)) {
            return if (storedUri.startsWith("content://") || storedUri.startsWith("file://")) {
                Uri.parse(storedUri)
            } else {
                Uri.fromFile(File(storedUri))
            }
        }
        val legacyFile = getLocalTrackFile(trackId)
        return legacyFile?.let { Uri.fromFile(it) }
    }

    fun getLocalTrackFile(trackId: String): File? {
        val stored = savedDownloadUris[trackId]
        if (!stored.isNullOrBlank() && !stored.startsWith("content://")) {
            val f = File(stored.removePrefix("file://"))
            if (f.exists() && f.length() > 0) return f
        }
        val dlDir = getDownloadDir()
        for (ext in listOf("m4a", "mp3", "webm", "opus", "ogg")) {
            val legacy = File(dlDir, "$trackId.$ext")
            if (legacy.exists() && legacy.length() > 0) return legacy
        }
        return null
    }

    fun clearLastDownloadError() {
        mutableLastDownloadError.value = null
    }

    fun clearFailedDownload(trackId: String) {
        mutableFailedDownloads.update { it - trackId }
        if (mutableLastDownloadError.value?.track?.id == trackId) {
            mutableLastDownloadError.value = null
        }
    }

    fun retryDownload(track: MusicTrack) {
        clearFailedDownload(track.id)
        triggerDownload(track)
    }

    fun retryAllFailedDownloads() {
        val failedList = mutableFailedDownloads.value.values.map { it.track }
        if (failedList.isEmpty()) return
        mutableFailedDownloads.value = emptyMap()
        mutableLastDownloadError.value = null
        downloadAllTracks(failedList)
    }

    fun toggleDownload(track: MusicTrack) {
        val trackId = track.id
        clearFailedDownload(trackId)
        if (mutableDownloads.value.contains(trackId)) {
            runCatching {
                val stored = savedDownloadUris.remove(trackId)
                if (!stored.isNullOrBlank()) {
                    if (stored.startsWith("content://")) {
                        contentResolver.delete(Uri.parse(stored), null, null)
                    } else {
                        val f = File(stored.removePrefix("file://"))
                        if (f.exists()) f.delete()
                    }
                }
                val dlDir = getDownloadDir()
                for (ext in listOf("m4a", "mp3", "webm", "opus", "ogg")) {
                    val legacy = File(dlDir, "$trackId.$ext")
                    if (legacy.exists()) legacy.delete()
                }
            }
            mutableDownloads.update { it - trackId }
            mutableDownloadedTracksMap.update { it - trackId }
            saveDownloadMetadata()
        } else {
            triggerDownload(track)
        }
    }

    private fun sanitizeFileComponent(raw: String, fallback: String): String {
        val cleaned = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(72)
        return cleaned.ifBlank { fallback }
    }

    private fun isOnUnmeteredNetwork(): Boolean {
        return runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
                ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }.getOrDefault(true)
    }

    private fun blockForWifiOnlyIfNeeded(track: MusicTrack): Boolean {
        if (!mutableWifiOnlyDownloads.value || isOnUnmeteredNetwork()) return false
        val msg = "Wi-Fi only downloads enabled. Connect to Wi-Fi or turn it off in Settings."
        val errInfo = DownloadErrorInfo(track = track, message = msg)
        mutableFailedDownloads.update { it + (track.id to errInfo) }
        mutableLastDownloadError.value = errInfo
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching {
                android.widget.Toast.makeText(this@MusicApplication, msg, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        return true
    }

    fun downloadAllTracks(tracks: List<MusicTrack>) {
        val pending = tracks
            .distinctBy { it.id }
            .filter { !mutableDownloads.value.contains(it.id) && !mutableDownloading.value.contains(it.id) }
        if (pending.isEmpty()) return
        if (blockForWifiOnlyIfNeeded(pending.first())) return
        appScope.launch {
            for (track in pending) {
                if (mutableWifiOnlyDownloads.value && !isOnUnmeteredNetwork()) {
                    blockForWifiOnlyIfNeeded(track)
                    break
                }
                if (!mutableDownloads.value.contains(track.id)) {
                    performDownload(track)
                }
            }
        }
    }

    private fun triggerDownload(track: MusicTrack) {
        val trackId = track.id
        if (mutableDownloading.value.contains(trackId)) return
        if (blockForWifiOnlyIfNeeded(track)) return
        appScope.launch {
            performDownload(track)
        }
    }

    private suspend fun performDownload(track: MusicTrack) = withContext(Dispatchers.IO) {
        val trackId = track.id
        if (mutableDownloading.value.contains(trackId)) return@withContext
        if (blockForWifiOnlyIfNeeded(track)) return@withContext
        clearFailedDownload(trackId)
        mutableDownloading.update { it + trackId }
        val stagingFile = File(getStagingDir(), "${trackId}_${System.currentTimeMillis()}.tmp")
        var failureReason: String? = null
        try {
            val excludedSources = mutableSetOf<String>()
            var resolvedExt = "m4a"
            var resolvedMime = "audio/mp4"
            var downloadCompleted = false

            for (attempt in 0 until 3) {
                if (stagingFile.exists()) {
                    runCatching { stagingFile.delete() }
                }
                val streamResult = runCatching {
                    innerTubeService.extractPlayerStream(
                        videoId = track.youtubeId.ifBlank { track.id },
                        allowFallback = true,
                        forceAlternative = attempt > 0,
                        excludedSources = excludedSources.toSet(),
                        title = track.title,
                        artist = track.artist,
                        durationSec = track.durationSeconds
                    )
                }
                val streamInfo = streamResult.getOrElse { err ->
                    failureReason = err.message?.takeIf { it.isNotBlank() }
                        ?: "No ad-free audio stream found for this track."
                    null
                }
                if (streamInfo == null) {
                    if (failureReason == null) {
                        failureReason = "No ad-free audio stream found for this track."
                    }
                    break
                }

                val streamUrl = streamInfo.streamUrl
                if (!streamUrl.startsWith("http")) {
                    failureReason = "Invalid stream URL returned."
                    if (streamInfo.source.isNotBlank()) {
                        excludedSources.add(streamInfo.source)
                    }
                    continue
                }

                val isGoogleVideo = streamUrl.contains("googlevideo.com")
                val userAgent = streamInfo.headers.entries
                    .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                    ?.value
                    ?: "com.google.android.youtube/20.01.35 (Linux; U; Android 11) gzip"
                val extraHeaders = streamInfo.headers.filterKeys { !it.equals("User-Agent", ignoreCase = true) }

                val mimeLower = streamInfo.mimeType.lowercase()
                resolvedExt = when {
                    mimeLower.contains("webm") -> "webm"
                    mimeLower.contains("mpeg") || mimeLower.contains("mp3") -> "mp3"
                    else -> "m4a"
                }
                resolvedMime = when (resolvedExt) {
                    "mp3" -> "audio/mpeg"
                    "webm" -> "audio/webm"
                    else -> "audio/mp4"
                }

                val attemptResult = runCatching {
                    if (!isGoogleVideo) {
                        val conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 15000
                            readTimeout = 20000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", userAgent)
                            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
                            connect()
                        }
                        try {
                            val code = conn.responseCode
                            if (code !in 200..299) {
                                throw IllegalStateException("Download failed (HTTP $code)")
                            }
                            val respType = conn.contentType.orEmpty().lowercase()
                            if (respType.contains("text/html") || respType.contains("application/json")) {
                                throw IllegalStateException("Server returned non-audio response ($respType)")
                            }
                            val expectedLen = conn.contentLengthLong
                            val copied = conn.inputStream.use { input ->
                                FileOutputStream(stagingFile).use { output ->
                                    input.copyTo(output)
                                }
                            }
                            if (expectedLen > 0L && copied < expectedLen) {
                                throw IllegalStateException("Incomplete download ($copied / $expectedLen bytes)")
                            }
                        } finally {
                            conn.disconnect()
                        }
                    } else {
                        val chunkSize = 512 * 1024L
                        var startByte = 0L
                        var totalLength = streamInfo.contentLength

                        FileOutputStream(stagingFile).use { output ->
                            var hasMore = true
                            while (hasMore) {
                                val endByte = if (totalLength > 0L) {
                                    minOf(startByte + chunkSize - 1, totalLength - 1)
                                } else {
                                    startByte + chunkSize - 1
                                }

                                val conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
                                    connectTimeout = 15000
                                    readTimeout = 20000
                                    instanceFollowRedirects = true
                                    setRequestProperty("User-Agent", userAgent)
                                    extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
                                    setRequestProperty("Range", "bytes=$startByte-$endByte")
                                    connect()
                                }

                                try {
                                    val code = conn.responseCode
                                    if (code !in 200..299) {
                                        throw IllegalStateException("Download chunk failed (HTTP $code)")
                                    }
                                    if (totalLength <= 0L) {
                                        val cr = conn.getHeaderField("Content-Range")
                                        if (!cr.isNullOrBlank() && cr.contains("/")) {
                                            totalLength = cr.substringAfter("/").trim().toLongOrNull() ?: 0L
                                        }
                                    }
                                    val bytesCopied = conn.inputStream.use { input ->
                                        input.copyTo(output)
                                    }
                                    if (bytesCopied <= 0) {
                                        hasMore = false
                                    } else {
                                        startByte += bytesCopied
                                        if (totalLength > 0L && startByte >= totalLength) {
                                            hasMore = false
                                        }
                                    }
                                } finally {
                                    conn.disconnect()
                                }
                            }
                        }
                        if (totalLength > 0L && startByte < totalLength) {
                            throw IllegalStateException("Incomplete chunked download ($startByte / $totalLength bytes)")
                        }
                    }
                    if (!stagingFile.exists() || stagingFile.length() <= 4096L) {
                        throw IllegalStateException("Downloaded audio file was empty or truncated.")
                    }
                    true
                }

                val attemptOk = attemptResult.getOrElse { err ->
                    failureReason = err.message?.takeIf { it.isNotBlank() } ?: "Audio download failed."
                    false
                }

                if (attemptOk) {
                    downloadCompleted = true
                    break
                }
                if (streamInfo.source.isNotBlank()) {
                    excludedSources.add(streamInfo.source)
                } else {
                    break
                }
            }

            if (downloadCompleted && stagingFile.exists() && stagingFile.length() > 4096L) {
                val safeTitle = sanitizeFileComponent(track.title, trackId)
                val safeArtist = sanitizeFileComponent(track.artist, "FM Music")
                val fileName = "$safeTitle - $safeArtist.$resolvedExt"

                var savedLocation: String? = null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Audio.Media.MIME_TYPE, resolvedMime)
                        put(MediaStore.Audio.Media.TITLE, track.title)
                        put(MediaStore.Audio.Media.ARTIST, track.artist)
                        put(MediaStore.Audio.Media.ALBUM, track.album.ifBlank { "FM Music" })
                        put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/FM Music")
                        put(MediaStore.Audio.Media.IS_MUSIC, 1)
                        put(MediaStore.Audio.Media.IS_PENDING, 1)
                    }
                    val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val itemUri = runCatching { contentResolver.insert(collection, values) }.getOrNull()
                    if (itemUri != null) {
                        val wrote = runCatching {
                            contentResolver.openOutputStream(itemUri)?.use { out ->
                                stagingFile.inputStream().use { input -> input.copyTo(out) }
                                true
                            } ?: false
                        }.getOrDefault(false)
                        if (wrote) {
                            val doneValues = ContentValues().apply {
                                put(MediaStore.Audio.Media.IS_PENDING, 0)
                            }
                            runCatching { contentResolver.update(itemUri, doneValues, null, null) }
                            savedLocation = itemUri.toString()
                        } else {
                            runCatching { contentResolver.delete(itemUri, null, null) }
                        }
                    }
                }

                if (savedLocation == null) {
                    val destDir = getPublicMusicDownloadFolder()
                    var destFile = File(destDir, fileName)
                    if (destFile.exists()) {
                        val suffix = trackId.replace(Regex("[^A-Za-z0-9_-]"), "").take(6).ifBlank { "dl" }
                        destFile = File(destDir, "$safeTitle - $safeArtist [$suffix].$resolvedExt")
                    }
                    val copiedOk = runCatching {
                        stagingFile.inputStream().use { input ->
                            FileOutputStream(destFile).use { output -> input.copyTo(output) }
                        }
                        true
                    }.getOrDefault(false)
                    if (!copiedOk) {
                        runCatching { if (destFile.exists()) destFile.delete() }
                    }
                    if (copiedOk && destFile.exists() && destFile.length() > 0L) {
                        MediaScannerConnection.scanFile(
                            this@MusicApplication,
                            arrayOf(destFile.absolutePath),
                            arrayOf(resolvedMime),
                            null
                        )
                        savedLocation = destFile.absolutePath
                    }
                }

                if (!savedLocation.isNullOrBlank()) {
                    savedDownloadUris[trackId] = savedLocation
                    mutableDownloads.update { it + trackId }
                    mutableDownloadedTracksMap.update { cur ->
                        cur + (trackId to track.copy(isDownloaded = true))
                    }
                    clearFailedDownload(trackId)
                    saveDownloadMetadata()
                } else {
                    val errInfo = DownloadErrorInfo(
                        track = track,
                        message = failureReason ?: "Could not save audio file to Music/FM Music."
                    )
                    mutableFailedDownloads.update { it + (trackId to errInfo) }
                    mutableLastDownloadError.value = errInfo
                }
            } else {
                val errInfo = DownloadErrorInfo(
                    track = track,
                    message = failureReason ?: "No ad-free downloadable stream found for this track."
                )
                mutableFailedDownloads.update { it + (trackId to errInfo) }
                mutableLastDownloadError.value = errInfo
            }
        } catch (e: Exception) {
            val errInfo = DownloadErrorInfo(
                track = track,
                message = e.message?.takeIf { it.isNotBlank() } ?: "Download failed unexpectedly."
            )
            mutableFailedDownloads.update { it + (trackId to errInfo) }
            mutableLastDownloadError.value = errInfo
        } finally {
            if (stagingFile.exists()) {
                runCatching { stagingFile.delete() }
            }
            mutableDownloading.update { it - trackId }
        }
    }

    fun getNotificationPromptCount(): Int {
        return prefs.getInt(PREF_NOTIF_PROMPT_COUNT, 0)
    }

    fun incrementNotificationPromptCount() {
        val next = prefs.getInt(PREF_NOTIF_PROMPT_COUNT, 0) + 1
        prefs.edit().putInt(PREF_NOTIF_PROMPT_COUNT, next).apply()
    }

    override fun onTerminate() {
        innerTubeService.close()
        com.fmmusic.client.network.SharedNetworkClient.close()
        playbackManager.release()
        super.onTerminate()
    }

    companion object {
        private const val PREF_FAVORITES = "pref_favorites_v2"
        private const val PREF_PLAYLISTS = "pref_playlists_v2"
        private const val PREF_THEME_ID = "pref_theme_id"
        private const val PREF_ACCENT_HEX = "pref_accent_hex"
        private const val PREF_DYNAMIC_COLOR = "pref_dynamic_color"
        private const val PREF_LYRICS_THEME = "pref_lyrics_theme_v1"
        private const val PREF_LYRICS_LANG = "pref_lyrics_lang_v1"
        private const val PREF_DYNAMIC_ISLAND = "pref_dynamic_island_v1"
        private const val PREF_CROSSFADE_SECONDS = "pref_crossfade_seconds_v1"
        private const val PREF_MIX_TRANSITION_PRESET = "pref_mix_transition_preset_v1"
        private const val PREF_MIX_TRANSITION_SECONDS = "pref_mix_transition_seconds_v1"
        private val VALID_MIX_TRANSITION_PRESETS = setOf(
            "NONE", "FADE", "BLEND", "DISSOLVE", "MELT",
            "RISE", "SLAM", "SURGE", "WAVE", "AFTERGLOW"
        )
        private const val PREF_PLAYBACK_SPEED = "pref_playback_speed_v1"
        private const val PREF_PITCH_SEMITONES = "pref_pitch_semitones_v1"
        private const val PREF_LOUDNESS_LEVEL = "pref_loudness_level_v1"
        private const val PREF_EQ_SAVED_PROFILES = "pref_eq_saved_profiles_v1"
        private const val PREFS_CUSTOM_LYRICS = "fm_custom_lyrics"
        private val VALID_LOUDNESS_LEVELS = setOf("OFF", "BALANCED", "AGGRESSIVE")
        private const val PREF_LYRICS_OFFSET_MS = "pref_lyrics_offset_ms_v1"
        private const val PREF_CHARTS_REGION = "pref_charts_region_v1"
        private const val PREF_RESUME_POSITIONS = "pref_resume_positions_v1"
        private const val PREF_HANDOFF_PEER_URL = "pref_handoff_peer_url_v1"
        private const val PREF_ARTWORK_STYLE = "pref_artwork_style_v1"
        private const val PREF_HAPTIC_FEEDBACK = "pref_haptic_feedback_v1"
        private const val PREF_LYRICS_FONT_SCALE = "pref_lyrics_font_scale_v1"
        private const val PREF_LYRICS_ALIGN = "pref_lyrics_align_v1"
        private const val PREF_STARTUP_TAB = "pref_startup_tab_v1"
        private const val PREF_SHOW_CONTINUE_LISTENING = "pref_show_continue_listening_v1"
        private const val PREF_SHOW_PERSONAL_MIXES = "pref_show_personal_mixes_v1"
        private const val PREF_SHOW_REGIONAL_CHARTS = "pref_show_regional_charts_v1"
        private const val PREF_SHOW_MOOD_TILES = "pref_show_mood_tiles_v1"
        private const val PREF_SHOW_SEARCH_TOP_ARTISTS = "pref_show_search_top_artists_v1"
        private const val PREF_SEARCH_TOP_ARTISTS_COUNT = "pref_search_top_artists_count_v1"
        private const val PREF_NOTIF_PROMPT_COUNT = "pref_notif_prompt_count_v1"
        private const val PREF_HISTORY = "pref_history_v1"
        private const val PREF_PLAY_COUNTS = "pref_play_counts_v1"
        private const val PREF_CLEAN_SLATE_V47 = "pref_clean_slate_v47"
        private const val PREF_SOFT_THEMES_V1 = "pref_soft_themes_v1"
        private const val PREF_THEME_MODE = "pref_theme_mode_v1"
        private const val PREF_PALETTE_STYLE = "pref_palette_style_v1"
        private const val PREF_PLAYER_TYPE = "pref_player_type_v1"
        private const val PREF_PLAYER_BG_STYLE = "pref_player_bg_style_v1"
        private const val PREF_THUMBNAIL_STYLE = "pref_thumbnail_style_v1"
        private const val PREF_MINI_PLAYER_TYPE = "pref_mini_player_type_v1"
        private const val PREF_SLIDER_STYLE = "pref_slider_style_v1"
        private const val PREF_SLIDER_THICKNESS = "pref_slider_thickness_v1"
        private const val PREF_LYRICS_ANIM_STYLE = "pref_lyrics_anim_style_v1"
        private const val PREF_FLOATING_BOTTOM_NAV = "pref_floating_bottom_nav_v1"
        private const val PREF_SLIM_BOTTOM_NAV = "pref_slim_bottom_nav_v1"
        private const val PREF_FLOATING_TOP_BAR = "pref_floating_top_bar_v1"
        private const val PREF_SWIPE_SONG_GESTURE = "pref_swipe_song_gesture_v1"
        private const val PREF_PLAYER_ACTIONS_AT_BOTTOM = "pref_player_actions_at_bottom_v1"
        private const val PREF_DENSITY_SCALE = "pref_density_scale_v1"
        private const val PREF_APP_FONT = "pref_app_font_v1"
        private val VALID_SLIDER_STYLES = setOf(
            "DEFAULT", "DEFAULT_BUFFERED", "LINEAR", "LINEAR_WAVY",
            "METRO", "SLIM", "SQUIGGLY", "WAVY"
        )
        private const val PREF_ARTWORK_SHAPE = "pref_artwork_shape_v1"
        private const val PREF_FONT_SCALE_MODE = "pref_font_scale_mode_v1"
        private const val PREF_RECENT_SEARCHES = "pref_recent_searches_v1"
        private const val PREF_RECENT_SEARCHED_TRACKS = "pref_recent_searched_tracks_v1"
        private const val PREF_WIFI_ONLY_DOWNLOADS = "pref_wifi_only_downloads_v1"
        private const val PREF_SMART_WIFI_CACHE = "pref_smart_wifi_cache_v1"
        private const val PREF_STREAMING_QUALITY = "pref_streaming_quality_v1"
        private const val PREF_DOWNLOAD_QUALITY = "pref_download_quality_v1"
        private const val PREF_RESUME_ON_LAUNCH = "pref_resume_on_launch_v1"
        private const val PREF_KEEP_SCREEN_AWAKE = "pref_keep_screen_awake_v1"
        private const val PREF_SPONSORBLOCK_ENABLED = "pref_sponsorblock_enabled_v1"
        private const val PREF_SKIP_SILENCE_ENABLED = "pref_skip_silence_enabled_v1"
        private const val PREF_LOUDNESS_NORM_ENABLED = "pref_loudness_norm_enabled_v1"
        private const val PREF_AUTOSYNC_WIFI_ONLY = "pref_autosync_wifi_only_v1"
        private const val PREF_FOLLOWED_ARTISTS = "pref_followed_artists_v1"
        private const val PREF_BLOCKED_TRACK_IDS = "pref_blocked_track_ids_v1"
        private const val PREF_DISLIKED_TRACK_IDS = "pref_disliked_track_ids_v1"
        private const val PREF_BLOCKED_ARTISTS = "pref_blocked_artists_v1"
        private const val PREF_DOWNLOAD_URIS = "pref_download_uris_v1"
        private const val PREF_DOWNLOADED_TRACKS = "pref_downloaded_tracks_v1"
        private const val PREF_LOCAL_MEDIA_FOLDERS = "pref_local_media_folders_v1"
        private const val PREF_LOCAL_TREE_URIS = "pref_local_tree_uris_v1"

        const val PUBLIC_DOWNLOAD_FOLDER_DISPLAY = "Internal Storage / Music / FM Music"

        lateinit var instance: MusicApplication
            private set
    }
}
