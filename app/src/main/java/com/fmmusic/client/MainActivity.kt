package com.fmmusic.client

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import com.fmmusic.client.data.LocalMusicRepository
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.PlaybackUiState
import com.fmmusic.client.model.SearchMode
import com.fmmusic.client.model.UserPlaylist
import com.fmmusic.client.playback.ExoPlaybackManager
import com.fmmusic.client.playback.PlaybackService
import com.fmmusic.client.ui.AddToPlaylistDialog
import com.fmmusic.client.ui.AppUpdateSettingsDialog
import com.fmmusic.client.ui.AutoUpdatePromptDialog
import com.fmmusic.client.ui.CommunitySocialSheet
import com.fmmusic.client.ui.CreatePlaylistDialog
import com.fmmusic.client.ui.ImportPlaylistDialog
import com.fmmusic.client.ui.MusicNoteLogo
import com.fmmusic.client.model.buildPersonalMixes
import com.fmmusic.client.model.computeSoundCapsuleSummary
import com.fmmusic.client.model.isTrackBlocked
import com.fmmusic.client.ui.ArtistAlbumBrowseSheet
import com.fmmusic.client.ui.BrowseSheetTarget
import com.fmmusic.client.ui.ConnectedTrackMoreSheet
import com.fmmusic.client.ui.ArtworkPaletteCache
import com.fmmusic.client.ui.CloseIcon
import com.fmmusic.client.ui.SoundCapsuleSheet
import com.fmmusic.client.ui.WifiHandoffSheet
import com.fmmusic.client.ui.DynamicThemeProvider
import com.fmmusic.client.ui.EqualizerSheet
import com.fmmusic.client.ui.HapticEvent
import com.fmmusic.client.ui.HeartIcon
import com.fmmusic.client.ui.HomeIcon
import com.fmmusic.client.ui.HomeScreen
import com.fmmusic.client.ui.LibraryIcon
import com.fmmusic.client.ui.LibraryScreen
import com.fmmusic.client.ui.ListeningHistorySheet
import com.fmmusic.client.ui.LocalAppHaptics
import com.fmmusic.client.ui.LocalAppPalette
import com.fmmusic.client.ui.LocalDynamicPalette
import com.fmmusic.client.ui.MetrolistLiquidBackground
import com.fmmusic.client.ui.MorphSafeRoundedCornerShape
import com.fmmusic.client.ui.MusicEqualizerController
import com.fmmusic.client.ui.NowPlayingExpandedSheet
import com.fmmusic.client.ui.PauseIcon
import com.fmmusic.client.ui.PlayIcon
import com.fmmusic.client.ui.ProfileSettingsSheet
import com.fmmusic.client.ui.QueueMusicIcon
import com.fmmusic.client.ui.RenamePlaylistDialog
import com.fmmusic.client.ui.SearchIcon
import com.fmmusic.client.ui.SearchScreen
import com.fmmusic.client.ui.SleepTimerDialog
import com.fmmusic.client.ui.SubtleFilmGrainOverlay
import com.fmmusic.client.ui.ThemeCustomizationDialog
import com.fmmusic.client.ui.TrackArtworkImage
import com.fmmusic.client.ui.UpNextQueueSheet
import com.fmmusic.client.ui.WrappedStatsModalSheet
import com.fmmusic.client.ui.shareLyricsBitmapIntent
import com.fmmusic.client.ui.FmSnappySpringFloat
import com.fmmusic.client.ui.FmSnappySpringIntOffset
import com.fmmusic.client.ui.LocalArtworkShapeMode
import com.fmmusic.client.ui.NextIcon
import com.fmmusic.client.ui.rememberAppHaptics
import com.fmmusic.client.ui.resolveAppFontFamily
import com.fmmusic.client.ui.resolveAppFontScaleFactor
import com.fmmusic.client.ui.resolveDensityMultiplier
import com.fmmusic.client.ui.springClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class NavigationTab(val label: String) {
    HOME("Home"),
    SEARCH("Search"),
    LIBRARY("Library")
}

class MainActivity : ComponentActivity() {
    private val notificationPermissionGranted = mutableStateOf(true)
    private val overlayPermissionGranted = mutableStateOf(true)
    private var promptedNotificationOnLaunch = false
    private var promptedNotificationOnPlay = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationPermissionGranted.value = granted && isNotificationPermissionGranted()
        if (notificationPermissionGranted.value && (application as MusicApplication).playbackManager.state.value.hasMedia) {
            try {
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, PlaybackService::class.java).apply {
                        putExtra(PlaybackService.EXTRA_START_FOREGROUND, true)
                    }
                )
            } catch (_: Exception) {}
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as MusicApplication
        val playbackManager = app.playbackManager
        PlaybackService.ensureNotificationChannel(this)

        notificationPermissionGranted.value = isNotificationPermissionGranted()
        overlayPermissionGranted.value = app.hasOverlayPermission()
        window.decorView.post { enableHighRefreshRate() }

        setContent {
            val themeId by app.currentThemeId.collectAsState()
            val accentHex by app.currentAccentHex.collectAsState()
            val dynamicColorEnabled by app.dynamicColorEnabled.collectAsState()
            val themeMode by app.themeMode.collectAsState()
            val paletteStyle by app.paletteStyle.collectAsState()
            val artworkShape by app.artworkShape.collectAsState()
            val fontScaleMode by app.fontScaleMode.collectAsState()
            val densityScale by app.densityScale.collectAsState()
            val appFont by app.appFont.collectAsState()
            val hapticsEnabled by app.hapticsEnabled.collectAsState()
            val activeArtworkUrl by remember {
                playbackManager.state
                    .map { it.currentTrack?.resolvedThumbnailUrl }
                    .distinctUntilChanged()
            }.collectAsState(initial = null)
            val hasMedia by remember {
                playbackManager.state
                    .map { it.hasMedia }
                    .distinctUntilChanged()
            }.collectAsState(initial = false)
            val currentTrackId by remember {
                playbackManager.state
                    .map { it.currentTrack?.id }
                    .distinctUntilChanged()
            }.collectAsState(initial = null)
            val notificationsAllowed by notificationPermissionGranted
            val overlayAllowed by overlayPermissionGranted

            LaunchedEffect(hasMedia, currentTrackId, notificationsAllowed) {
                if (hasMedia &&
                    !notificationsAllowed &&
                    !promptedNotificationOnPlay &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ) {
                    promptedNotificationOnPlay = true
                    requestNotificationPermissionSmart(allowSettingsFallback = false)
                }
            }

            DynamicThemeProvider(
                themeId = themeId,
                manualAccentHex = accentHex,
                dynamicColorEnabled = dynamicColorEnabled,
                activeArtworkUrl = activeArtworkUrl,
                themeMode = themeMode,
                paletteStyle = paletteStyle
            ) {
                val appPalette = LocalDynamicPalette.current
                val themeSpec = appPalette.theme
                val primaryCol = appPalette.accent
                val onPrimaryCol = appPalette.onAccent
                val view = LocalView.current
                SideEffect {
                    val window = (view.context as? Activity)?.window ?: return@SideEffect
                    @Suppress("DEPRECATION")
                    window.statusBarColor = appPalette.background.toArgb()
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = appPalette.background.toArgb()
                    WindowCompat.getInsetsController(window, view).apply {
                        isAppearanceLightStatusBars = appPalette.isLight
                        isAppearanceLightNavigationBars = appPalette.isLight
                    }
                }
                val colorScheme = remember(appPalette) {
                    if (appPalette.isLight) {
                        val errCol = Color(0xFFB3261E)
                        val onErrCol = Color(0xFFFFFFFF)
                        lightColorScheme(
                            background = appPalette.background,
                            surface = appPalette.surfaceCard,
                            surfaceContainer = appPalette.surfaceCard,
                            surfaceContainerLow = appPalette.surfaceLow,
                            surfaceContainerHigh = appPalette.surfaceElevated,
                            surfaceContainerHighest = appPalette.surfaceElevated,
                            surfaceContainerLowest = appPalette.background,
                            surfaceVariant = appPalette.surfaceCard,
                            surfaceTint = Color.Transparent,
                            primary = primaryCol,
                            onPrimary = onPrimaryCol,
                            primaryContainer = appPalette.accentContainer,
                            onPrimaryContainer = appPalette.textPrimary,
                            secondary = primaryCol,
                            onSecondary = onPrimaryCol,
                            secondaryContainer = appPalette.surfaceElevated,
                            onSecondaryContainer = appPalette.textPrimary,
                            onBackground = appPalette.textPrimary,
                            onSurface = appPalette.textPrimary,
                            onSurfaceVariant = appPalette.textSecondary,
                            outline = appPalette.borderSubtle,
                            outlineVariant = appPalette.borderSubtle.copy(alpha = 0.6f),
                            error = errCol,
                            onError = onErrCol,
                            inverseSurface = appPalette.textPrimary,
                            inverseOnSurface = appPalette.background
                        )
                    } else {
                        val errCol = Color(0xFFFF8A80)
                        val onErrCol = Color(0xFF1A0E0E)
                        darkColorScheme(
                            background = appPalette.background,
                            surface = appPalette.surfaceCard,
                            surfaceContainer = appPalette.surfaceCard,
                            surfaceContainerLow = appPalette.surfaceLow,
                            surfaceContainerHigh = appPalette.surfaceElevated,
                            surfaceContainerHighest = appPalette.surfaceElevated,
                            surfaceContainerLowest = appPalette.background,
                            surfaceVariant = appPalette.surfaceCard,
                            surfaceTint = Color.Transparent,
                            primary = primaryCol,
                            onPrimary = onPrimaryCol,
                            primaryContainer = appPalette.accentContainer,
                            onPrimaryContainer = appPalette.textPrimary,
                            secondary = primaryCol,
                            onSecondary = onPrimaryCol,
                            secondaryContainer = appPalette.surfaceElevated,
                            onSecondaryContainer = appPalette.textPrimary,
                            onBackground = appPalette.textPrimary,
                            onSurface = appPalette.textPrimary,
                            onSurfaceVariant = appPalette.textSecondary,
                            outline = appPalette.borderSubtle,
                            outlineVariant = appPalette.borderSubtle.copy(alpha = 0.6f),
                            error = errCol,
                            onError = onErrCol,
                            inverseSurface = appPalette.textPrimary,
                            inverseOnSurface = appPalette.background
                        )
                    }
                }

                val rootContext = LocalContext.current
                val appFontFamily = remember(appFont, rootContext) {
                    resolveAppFontFamily(appFont, rootContext)
                }
                val appTypography = remember(appFontFamily) {
                    Typography(
                        displayLarge = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.Bold, fontSize = 57.sp, lineHeight = 64.sp, letterSpacing = (-0.25).sp),
                        displayMedium = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.Bold, fontSize = 45.sp, lineHeight = 52.sp),
                        displaySmall = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 44.sp),
                        headlineLarge = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 40.sp),
                        headlineMedium = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp),
                        headlineSmall = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
                        titleLarge = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
                        titleMedium = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
                        titleSmall = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
                        bodyLarge = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
                        bodyMedium = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
                        bodySmall = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
                        labelLarge = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
                        labelMedium = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
                        labelSmall = TextStyle(fontFamily = appFontFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 16.sp)
                    )
                }

                val baseDensity = LocalDensity.current
                val scaledDensity = remember(baseDensity, fontScaleMode, densityScale) {
                    val fontMult = resolveAppFontScaleFactor(fontScaleMode)
                    val densityMult = resolveDensityMultiplier(densityScale).coerceAtLeast(0.5f)
                    Density(
                        density = baseDensity.density * densityMult,
                        fontScale = baseDensity.fontScale * (fontMult / densityMult)
                    )
                }
                val appHaptics = rememberAppHaptics(hapticsEnabled)

                CompositionLocalProvider(
                    LocalArtworkShapeMode provides artworkShape,
                    LocalDensity provides scaledDensity,
                    LocalAppHaptics provides appHaptics
                ) {
                MaterialTheme(
                    colorScheme = colorScheme,
                    typography = appTypography
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = themeSpec.background
                    ) {
                        ModernMusicAppRoot(
                            playbackManager = playbackManager,
                            notificationsAllowed = notificationsAllowed,
                            overlayAllowed = overlayAllowed,
                            onEnableNotifications = {
                                requestNotificationPermissionSmart(allowSettingsFallback = true)
                            },
                            onToggleDynamicIsland = { enabled ->
                                app.setDynamicIslandEnabled(enabled)
                                if (enabled && !app.hasOverlayPermission()) {
                                    openOverlayPermissionSettings()
                                }
                            }
                        )
                    }
                }
                }
            }
        }
    }

    private fun enableHighRefreshRate() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        runCatching {
            @Suppress("DEPRECATION")
            val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                this.display ?: windowManager.defaultDisplay
            } else {
                windowManager.defaultDisplay
            } ?: return
            val currentMode = display.mode
            val bestMode = display.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
            if (bestMode != null && bestMode.modeId != currentMode.modeId) {
                window.attributes = window.attributes.apply {
                    preferredDisplayModeId = bestMode.modeId
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        notificationPermissionGranted.value = isNotificationPermissionGranted()
        overlayPermissionGranted.value = (application as MusicApplication).hasOverlayPermission()
    }

    override fun onResume() {
        super.onResume()
        notificationPermissionGranted.value = isNotificationPermissionGranted()
        overlayPermissionGranted.value = (application as MusicApplication).hasOverlayPermission()
        (application as MusicApplication).refreshLocalMusicIfNeeded()

        val app = application as MusicApplication
        if (!notificationPermissionGranted.value &&
            !promptedNotificationOnLaunch &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            app.getNotificationPromptCount() == 0
        ) {
            promptedNotificationOnLaunch = true
            window.decorView.postDelayed({
                if (!isFinishing && !isDestroyed && !isNotificationPermissionGranted()) {
                    if (hasWindowFocus()) {
                        requestNotificationPermissionSmart(allowSettingsFallback = false)
                    } else {
                        promptedNotificationOnLaunch = false
                    }
                }
            }, 450L)
        }
    }

    private fun requestNotificationPermissionSmart(allowSettingsFallback: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionGranted.value = isNotificationPermissionGranted()
            if (!notificationPermissionGranted.value && allowSettingsFallback) {
                openAppNotificationSettings()
            }
            return
        }
        val runtimeGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (runtimeGranted) {
            val managerEnabled = runCatching {
                NotificationManagerCompat.from(this).areNotificationsEnabled()
            }.getOrDefault(true)
            notificationPermissionGranted.value = managerEnabled
            if (!managerEnabled && allowSettingsFallback) {
                openAppNotificationSettings()
            }
            return
        }
        val app = application as MusicApplication
        val attempts = app.getNotificationPromptCount()
        if (attempts < 2 || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            app.incrementNotificationPromptCount()
            runCatching {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }.onFailure {
                if (allowSettingsFallback) openAppNotificationSettings()
            }
        } else if (allowSettingsFallback) {
            openAppNotificationSettings()
        }
    }

    private fun isNotificationPermissionGranted(): Boolean {
        val enabledInManager = runCatching {
            NotificationManagerCompat.from(this).areNotificationsEnabled()
        }.getOrDefault(true)
        if (!enabledInManager) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun openOverlayPermissionSettings() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.fromParts("package", packageName, null)
                )
                startActivity(intent)
            }
        } catch (_: Exception) {
            openAppNotificationSettings()
        }
    }

    private fun openAppNotificationSettings() {
        try {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                }
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                }
            }
            startActivity(intent)
        } catch (_: Exception) {}
    }
}

@Composable
private fun ModernMusicAppRoot(
    playbackManager: ExoPlaybackManager,
    notificationsAllowed: Boolean,
    overlayAllowed: Boolean,
    onEnableNotifications: () -> Unit,
    onToggleDynamicIsland: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val app = MusicApplication.instance

    val hasMedia by remember(playbackManager) {
        playbackManager.state.map { it.hasMedia }.distinctUntilChanged()
    }.collectAsState(initial = playbackManager.state.value.hasMedia)
    val activeTrackId by remember(playbackManager) {
        playbackManager.state.map { it.currentTrack?.id }.distinctUntilChanged()
    }.collectAsState(initial = playbackManager.state.value.currentTrack?.id)
    val autoplayEnabled by remember(playbackManager) {
        playbackManager.state.map { it.autoplayEnabled }.distinctUntilChanged()
    }.collectAsState(initial = playbackManager.state.value.autoplayEnabled)
    val suggestedTracks by remember(playbackManager) {
        playbackManager.state.map { it.suggestedTracks }.distinctUntilChanged()
    }.collectAsState(initial = playbackManager.state.value.suggestedTracks)
    val favorites by app.favorites.collectAsState()
    val favoriteTracksMap by app.favoriteTracks.collectAsState()
    val playlists by app.playlists.collectAsState()
    val downloads by app.downloads.collectAsState()
    val downloadedTracksMap by app.downloadedTracksMap.collectAsState()
    val downloading by app.downloading.collectAsState()
    val lastDownloadError by app.lastDownloadError.collectAsState()
    val localTracks by app.localTracks.collectAsState()
    val discoveredLocalFolders by app.discoveredLocalFolders.collectAsState()
    val selectedMediaFolders by app.selectedMediaFolders.collectAsState()
    val selectedTreeUris by app.selectedTreeUris.collectAsState()
    val hasLocalAudioPermission by app.hasLocalAudioPermission.collectAsState()
    val isScanningLocal by app.isScanningLocal.collectAsState()
    val listeningHistory by app.listeningHistory.collectAsState()
    val playCounts by app.playCounts.collectAsState()
    val dynamicColorEnabled by app.dynamicColorEnabled.collectAsState()
    val dynamicIslandEnabled by app.dynamicIslandEnabled.collectAsState()
    val themeId by app.currentThemeId.collectAsState()
    val themeSpec = LocalAppPalette.current.theme
    val accentHex by app.currentAccentHex.collectAsState()
    val playerType by app.playerType.collectAsState()
    val playerBgStyle by app.playerBgStyle.collectAsState()
    val thumbnailStyle by app.thumbnailStyle.collectAsState()
    val miniPlayerType by app.miniPlayerType.collectAsState()
    val sliderStyle by app.sliderStyle.collectAsState()
    val sliderThickness by app.sliderThickness.collectAsState()
    val lyricsAnimStyle by app.lyricsAnimStyle.collectAsState()
    val playerActionsAtBottom by app.playerActionsAtBottom.collectAsState()
    val floatingBottomNav by app.floatingBottomNav.collectAsState()
    val slimBottomNav by app.slimBottomNav.collectAsState()
    val floatingTopBar by app.floatingTopBar.collectAsState()
    val swipeSongGesture by app.swipeSongGesture.collectAsState()
    val sessionState by app.innerTubeService.sessionState.collectAsState()
    val chartsRegion by app.chartsRegion.collectAsState()
    val continueListening by app.continueListening.collectAsState()
    val savedHandoffPeerUrl by app.handoffPeerUrl.collectAsState()
    val showContinueListening by app.showContinueListening.collectAsState()
    val showPersonalMixes by app.showPersonalMixes.collectAsState()
    val showRegionalCharts by app.showRegionalCharts.collectAsState()
    val showMoodTiles by app.showMoodTiles.collectAsState()
    val showSearchTopArtists by app.showSearchTopArtists.collectAsState()
    val searchTopArtistsCount by app.searchTopArtistsCount.collectAsState()
    val followedArtists by app.followedArtists.collectAsState()
    val blockedTrackIds by app.blockedTrackIds.collectAsState()
    val blockedArtists by app.blockedArtists.collectAsState()

    val updateManager = app.updateManager
    val updateState by updateManager.state.collectAsState()

    var currentTab by remember {
        mutableStateOf(
            when (app.startupTab.value) {
                "SEARCH" -> NavigationTab.SEARCH
                "LIBRARY" -> NavigationTab.LIBRARY
                else -> NavigationTab.HOME
            }
        )
    }
    var selectedMood by remember { mutableStateOf<String?>(null) }
    var moodTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var isLoadingMood by remember { mutableStateOf(false) }

    var homeDiscoveryTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var isLoadingHomeDiscovery by remember { mutableStateOf(true) }
    var regionalCharts by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var isLoadingCharts by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var searchMode by remember { mutableStateOf(SearchMode.SONGS) }
    var searchResults by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var searchSuggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var suppressSuggestionsForQuery by remember { mutableStateOf<String?>(null) }
    var isSearching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    var spotifySuggestions by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var isGenuineSpotifySuggestions by remember { mutableStateOf(false) }
    var spotifyPlaylistLabel by remember { mutableStateOf<String?>(null) }
    var lastSpotifySeedKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        isLoadingHomeDiscovery = true
        val liveTracks = runCatching { app.innerTubeService.fetchHomeDiscoveryTracks() }
            .getOrDefault(emptyList())
        homeDiscoveryTracks = liveTracks
        if (searchQuery.isBlank() && liveTracks.isNotEmpty()) {
            searchResults = liveTracks
        }
        isLoadingHomeDiscovery = false
    }

    LaunchedEffect(Unit) {
        app.runSmartWifiPreCacheIfEligible()
    }

    var showNowPlayingSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var showCommunitySheet by remember { mutableStateOf(false) }
    var showProfileSheet by remember { mutableStateOf(false) }
    var showEqualizerSheet by remember { mutableStateOf(false) }
    var showCustomizationDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var showImportPlaylistDialog by remember { mutableStateOf(false) }
    var playlistToRename by remember { mutableStateOf<UserPlaylist?>(null) }
    var addToPlaylistTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var optionsSheetTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var moreSheetTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var songDetailsTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var showTempoPitchDialog by remember { mutableStateOf(false) }
    var isRefreshingHome by remember { mutableStateOf(false) }
    val homeRefreshScope = rememberCoroutineScope()
    var browseTarget by remember { mutableStateOf<BrowseSheetTarget?>(null) }
    var showSoundCapsuleSheet by remember { mutableStateOf(false) }
    var showWrappedSheet by remember { mutableStateOf(false) }
    var showHandoffSheet by remember { mutableStateOf(false) }

    val tabBackStack = remember { mutableStateListOf<NavigationTab>() }
    var lastBackPressAtMs by remember { mutableLongStateOf(0L) }
    var bottomPillMessage by remember { mutableStateOf<String?>(null) }
    var openLocalTrigger by remember { mutableStateOf(0) }
    val rootContext = LocalContext.current

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            app.refreshLocalMusic()
            bottomPillMessage = "Scanning local device music..."
        } else {
            bottomPillMessage = "Audio permission denied — use + Add Folder"
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            app.addCustomLocalFolderUri(uri)
            bottomPillMessage = "Added folder: ${LocalMusicRepository.formatTreeUriDisplayName(uri.toString())}"
        }
    }

    val navigateToTab: (NavigationTab) -> Unit = remember {
        { target ->
            if (target != currentTab) {
                if (tabBackStack.lastOrNull() != currentTab) {
                    tabBackStack.add(currentTab)
                }
                if (tabBackStack.size > 16) {
                    tabBackStack.removeAt(0)
                }
                currentTab = target
            }
        }
    }

    LaunchedEffect(bottomPillMessage) {
        if (bottomPillMessage != null) {
            delay(2200L)
            bottomPillMessage = null
            lastBackPressAtMs = 0L
        }
    }

    LaunchedEffect(lastDownloadError) {
        if (lastDownloadError != null) {
            bottomPillMessage = null
            delay(7000L)
            app.clearLastDownloadError()
        }
    }

    BackHandler(enabled = true) {
        when {
            showImportPlaylistDialog -> showImportPlaylistDialog = false
            showCustomizationDialog -> showCustomizationDialog = false
            showUpdateDialog -> showUpdateDialog = false
            addToPlaylistTrack != null -> addToPlaylistTrack = null
            playlistToRename != null -> playlistToRename = null
            showNewPlaylistDialog -> showNewPlaylistDialog = false
            showSleepTimerDialog -> showSleepTimerDialog = false
            showEqualizerSheet -> showEqualizerSheet = false
            showQueueSheet -> showQueueSheet = false
            showTempoPitchDialog -> showTempoPitchDialog = false
            songDetailsTrack != null -> songDetailsTrack = null
            moreSheetTrack != null -> moreSheetTrack = null
            optionsSheetTrack != null -> optionsSheetTrack = null
            browseTarget != null -> browseTarget = null
            showHandoffSheet -> showHandoffSheet = false
            showSoundCapsuleSheet -> showSoundCapsuleSheet = false
            showProfileSheet -> showProfileSheet = false
            showCommunitySheet -> showCommunitySheet = false
            showHistorySheet -> showHistorySheet = false
            showNowPlayingSheet -> showNowPlayingSheet = false
            currentTab == NavigationTab.SEARCH && searchQuery.isNotBlank() -> searchQuery = ""
            currentTab == NavigationTab.HOME && selectedMood != null -> selectedMood = null
            tabBackStack.isNotEmpty() -> {
                currentTab = tabBackStack.removeAt(tabBackStack.lastIndex)
            }
            currentTab != NavigationTab.HOME -> {
                currentTab = NavigationTab.HOME
            }
            else -> {
                val now = System.currentTimeMillis()
                if (lastBackPressAtMs > 0L && now - lastBackPressAtMs <= 2200L) {
                    (rootContext as? Activity)?.finish()
                } else {
                    lastBackPressAtMs = now
                    bottomPillMessage = "Press back again to exit"
                }
            }
        }
    }

    // Notify equalizer controller of active audio session without blocking Main or attaching on Flat preset
    LaunchedEffect(hasMedia) {
        if (!hasMedia) showNowPlayingSheet = false
    }
    LaunchedEffect(hasMedia, activeTrackId) {
        if (hasMedia) {
            delay(450L)
            MusicEqualizerController.onAudioSessionChanged(playbackManager.exoPlayer.audioSessionId)
        }
    }

    // Live regional charts fetch when region changes
    LaunchedEffect(chartsRegion) {
        isLoadingCharts = true
        regionalCharts = runCatching {
            app.innerTubeService.fetchRegionalCharts(chartsRegion)
        }.getOrDefault(emptyList())
        isLoadingCharts = false
    }

    // Mood filter live discovery via InnerTube
    LaunchedEffect(selectedMood) {
        val mood = selectedMood
        if (mood == null) {
            moodTracks = emptyList()
            isLoadingMood = false
        } else {
            isLoadingMood = true
            val moodQuery = when (mood) {
                "Podcasts" -> "trending music podcast conversation"
                "Feel good" -> "feel good upbeat pop hits"
                "Chill", "Relax" -> "chill relax acoustic lofi"
                "Lo-Fi" -> "lofi chill beats study songs"
                "Workout", "Energize" -> "workout high energy hits"
                "Focus" -> "deep focus ambient instrumental music"
                "Romance" -> "romantic Hindi melodies"
                "Commute" -> "drive commute playlist mix"
                "Gaming" -> "gaming electronic phonk bass"
                "Party" -> "party dance club anthems"
                else -> "$mood music"
            }
            moodTracks = emptyList()
            try {
                val remote = app.innerTubeService.searchTracks(moodQuery)
                if (remote.isNotEmpty()) {
                    moodTracks = remote
                }
            } catch (_: Exception) {}
            isLoadingMood = false
        }
    }

    // Search autocomplete suggestions via InnerTube
    LaunchedEffect(searchQuery, suppressSuggestionsForQuery) {
        val trimmed = searchQuery.trim()
        if (trimmed.length < 2 || trimmed == suppressSuggestionsForQuery) {
            searchSuggestions = emptyList()
        } else {
            delay(170)
            searchSuggestions = runCatching {
                app.innerTubeService.fetchSearchSuggestions(trimmed)
            }.getOrDefault(emptyList())
        }
    }

    // Search query live discovery via InnerTube (re-runs immediately when searchMode toggles)
    LaunchedEffect(homeDiscoveryTracks) {
        if (searchQuery.trim().isEmpty()) {
            searchResults = homeDiscoveryTracks
            isSearching = false
            searchError = null
        }
    }

    LaunchedEffect(searchQuery, searchMode) {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) {
            searchResults = homeDiscoveryTracks
            isSearching = false
            searchError = null
        } else {
            isSearching = true
            searchError = null
            searchResults = emptyList()
            delay(320)
            try {
                val remote = app.innerTubeService.searchTracks(trimmed, searchMode)
                searchResults = remote
            } catch (e: Exception) {
                searchError = e.message ?: "Unable to fetch remote results right now."
            }
            isSearching = false
        }
    }

    // Optional Spotify suggestions relay (gracefully empty/unlabeled if unavailable)
    LaunchedEffect(activeTrackId, currentTab == NavigationTab.HOME || currentTab == NavigationTab.SEARCH) {
        if (currentTab != NavigationTab.HOME && currentTab != NavigationTab.SEARCH) return@LaunchedEffect
        val current = playbackManager.state.value.currentTrack
        val seedKey = current?.youtubeId?.ifBlank { current.id }.orEmpty().ifBlank { "__default__" }
        if (seedKey == lastSpotifySeedKey) return@LaunchedEffect
        lastSpotifySeedKey = seedKey
        val result = runCatching {
            app.innerTubeService.fetchSpotifySuggestions(
                videoId = current?.youtubeId?.ifBlank { current.id }.orEmpty(),
                seedTrack = current,
                limit = 12
            )
        }.getOrNull()
        spotifySuggestions = if (result?.isGenuineSpotify == true) result.tracks else emptyList()
        isGenuineSpotifySuggestions = result?.isGenuineSpotify == true
        spotifyPlaylistLabel = if (result?.isGenuineSpotify == true) result.spotifyPlaylist else null
    }

    var libraryAllKnownTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var libraryDownloadedTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    val isLibraryTabActive = currentTab == NavigationTab.LIBRARY
    LaunchedEffect(
        isLibraryTabActive,
        listeningHistory,
        favoriteTracksMap,
        playlists,
        downloadedTracksMap,
        localTracks,
        downloads
    ) {
        if (isLibraryTabActive) {
            val (known, downloaded) = withContext(Dispatchers.Default) {
                val playlistTracks = playlists.flatMap { it.tracks }
                val knownList = (listeningHistory + favoriteTracksMap.values + downloadedTracksMap.values + playlistTracks + localTracks)
                    .distinctBy { it.id }
                val dlList = (downloadedTracksMap.values + knownList)
                    .distinctBy { it.id }
                    .filter { downloads.contains(it.id) }
                knownList to dlList
            }
            libraryAllKnownTracks = known
            libraryDownloadedTracks = downloaded
        }
    }

    val favoriteTracksList = remember(favoriteTracksMap) {
        favoriteTracksMap.values.toList()
    }

    var cachedSizeBytes by remember { mutableLongStateOf(0L) }
    LaunchedEffect(currentTab == NavigationTab.LIBRARY, showProfileSheet) {
        if (currentTab == NavigationTab.LIBRARY || showProfileSheet) {
            cachedSizeBytes = withContext(Dispatchers.IO) {
                runCatching { app.mediaCache.cacheSpace }.getOrDefault(0L)
            }
        }
    }

    NextTrackArtworkPrefetcher(playbackManager = playbackManager)

    val homeListState = rememberLazyListState()
    val searchListState = rememberLazyListState()
    val libraryListState = rememberLazyListState()

    val visitedTabs = remember { HashSet<NavigationTab>(3).apply { add(currentTab) } }
    visitedTabs.add(currentTab)
    val onPlayTrack = remember(playbackManager) {
        { track: MusicTrack, queue: List<MusicTrack> -> playbackManager.playTrack(track, queue) }
    }
    val onEnqueueTrack = remember(playbackManager) {
        { track: MusicTrack ->
            if (playbackManager.state.value.queue.isEmpty()) {
                playbackManager.playTrack(track)
            } else {
                playbackManager.enqueueSuggestion(track)
            }
        }
    }
    val onToggleFavorite = remember(app) {
        { track: MusicTrack -> app.toggleFavorite(track) }
    }
    val onToggleCurrentFavorite = remember(app, playbackManager) {
        {
            playbackManager.state.value.currentTrack?.let { app.toggleFavorite(it) }
            Unit
        }
    }
    val onOpenTrackOptions = remember { { track: MusicTrack -> optionsSheetTrack = track } }
    val onShuffleMix = remember(playbackManager, homeDiscoveryTracks) {
        { pool: List<MusicTrack> ->
            val mix = pool.ifEmpty { homeDiscoveryTracks }.shuffled()
            if (mix.isNotEmpty()) {
                playbackManager.toggleShuffle(true)
                playbackManager.playTrack(mix.first(), mix)
            } else {
                navigateToTab(NavigationTab.SEARCH)
            }
        }
    }
    val onToggleMediaFolder = remember(app) { { folder: String -> app.toggleMediaFolderFilter(folder) } }
    val onClearFolderFilters = remember(app) { { app.clearAllFolderFilters() } }
    val onAddCustomFolderClick = remember(folderPickerLauncher) { { folderPickerLauncher.launch(null) } }
    val onRemoveCustomFolder = remember(app) { { uri: String -> app.removeCustomLocalFolderUri(uri) } }
    val onRescanLocalClick = remember(app) { { app.refreshLocalMusic() } }
    val onDeletePlaylistClick = remember(app) { { pl: com.fmmusic.client.model.UserPlaylist -> app.deletePlaylist(pl.id) } }
    val onExpandMiniPlayer = remember { { showNowPlayingSheet = true } }
    val onDismissNowPlaying = remember { { showNowPlayingSheet = false } }
    val onOpenQueue = remember { { showQueueSheet = true } }
    val onSelectMoodCb = remember { { mood: String? -> selectedMood = mood } }
    val onOpenHistoryCb = remember { { showHistorySheet = true } }
    val onOpenCommunityCb = remember { { showCommunitySheet = true } }
    val onOpenProfileCb = remember { { showProfileSheet = true } }
    val onOpenImportPlaylistCb = remember { { showImportPlaylistDialog = true } }
    val onFocusSearchCb = remember(navigateToTab) { { navigateToTab(NavigationTab.SEARCH) } }
    val onRunMoodSearchCb = remember(navigateToTab) {
        { query: String ->
            searchQuery = query
            navigateToTab(NavigationTab.SEARCH)
        }
    }
    val onQueryChangeCb = remember { { q: String -> searchQuery = q } }
    val onClearQueryCb = remember { { searchQuery = "" } }
    val onCreatePlaylistCb = remember { { showNewPlaylistDialog = true } }
    val onRequestAudioPermissionCb = remember(audioPermissionLauncher) {
        {
            val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            audioPermissionLauncher.launch(perm)
        }
    }
    val onExportPlaylistCb = remember(rootContext) {
        { pl: UserPlaylist ->
            val exportLines = buildString {
                appendLine("#EXTM3U")
                appendLine("#PLAYLIST:${pl.name}")
                pl.tracks.forEach { t ->
                    appendLine("#EXTINF:${t.durationSeconds},${t.artist} - ${t.title}")
                    if (t.youtubeId.isNotBlank()) {
                        appendLine("https://music.youtube.com/watch?v=${t.youtubeId}")
                    } else {
                        appendLine("${t.title} - ${t.artist}")
                    }
                }
            }.trim()
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "${pl.name} - FM Music Playlist")
                putExtra(Intent.EXTRA_TEXT, exportLines)
            }
            runCatching {
                rootContext.startActivity(
                    Intent.createChooser(shareIntent, "Export Playlist (${pl.name})")
                )
            }
            Unit
        }
    }
    val onRenamePlaylistCb = remember { { pl: UserPlaylist -> playlistToRename = pl } }
    val onOpenEqualizerCb = remember { { showEqualizerSheet = true } }
    val onToggleShuffleCb = remember(playbackManager) { { playbackManager.toggleShuffle() } }
    val onStartRadioCb = remember(playbackManager) {
        {
            playbackManager.state.value.currentTrack?.let { tr ->
                playbackManager.startRadio(tr) { count ->
                    bottomPillMessage = if (count > 0) {
                        "Radio started • $count related tracks"
                    } else {
                        "No related tracks found"
                    }
                }
            }
            Unit
        }
    }
    val onToggleCurFavoriteCb = remember(app, playbackManager) {
        {
            playbackManager.state.value.currentTrack?.let { app.toggleFavorite(it) }
            Unit
        }
    }
    val onShareTrackCb = remember(context) { { track: MusicTrack -> shareTrackIntent(context, track) } }

    val showLiquidBackdrop = playerBgStyle == "LIQUID" && !themeSpec.isLight && hasMedia
    val isFloatingChrome = floatingBottomNav
    val useTransparentScaffold = showLiquidBackdrop

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(themeSpec.background)
    ) {
        AmbientBackdropHost(
            playbackManager = playbackManager,
            playerBgStyle = playerBgStyle
        )

        Scaffold(
            containerColor = if (useTransparentScaffold) Color.Transparent else themeSpec.background,
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isFloatingChrome || showLiquidBackdrop) {
                                Color.Transparent
                            } else {
                                themeSpec.background
                            }
                        )
                ) {
                    if (hasMedia) {
                        MiniPlayerHost(
                            playbackManager = playbackManager,
                            favorites = favorites,
                            miniPlayerType = miniPlayerType,
                            onExpand = onExpandMiniPlayer,
                            onOpenQueue = onOpenQueue,
                            onToggleFavorite = onToggleCurrentFavorite
                        )
                    }

                    MaterialBottomNavBar(
                        currentTab = currentTab,
                        floatingBottomNav = floatingBottomNav,
                        slimBottomNav = slimBottomNav,
                        onSelectTab = navigateToTab
                    )
                }
            }
        ) { paddingValues ->
            val floatingBottomPad = if (isFloatingChrome) {
                paddingValues.calculateBottomPadding() + 6.dp
            } else {
                16.dp
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (isFloatingChrome) {
                            Modifier.padding(top = paddingValues.calculateTopPadding())
                        } else {
                            Modifier.padding(paddingValues)
                        }
                    )
            ) {
                if (NavigationTab.HOME in visitedTabs) {
                    KeepAliveTab(visible = currentTab == NavigationTab.HOME) {
                        val favoriteTracksVal = favoriteTracksList
                        val personalMixes = remember(listeningHistory, playCounts, favoriteTracksVal) {
                            buildPersonalMixes(listeningHistory, playCounts, favoriteTracksVal)
                        }
                        val dailyMixes = remember(
                            listeningHistory,
                            favoriteTracksVal,
                            homeDiscoveryTracks,
                            followedArtists,
                            blockedTrackIds,
                            blockedArtists
                        ) {
                            com.fmmusic.client.model.buildTasteDailyMixes(
                                history = listeningHistory,
                                likedTracks = favoriteTracksVal,
                                catalog = homeDiscoveryTracks,
                                followedArtists = followedArtists,
                                blockedTrackIds = blockedTrackIds,
                                blockedArtists = blockedArtists
                            )
                        }
                        HomeScreen(
                            catalogTracks = homeDiscoveryTracks,
                            localTracks = localTracks,
                            isLoadingHome = isLoadingHomeDiscovery,
                            favoriteTracks = favoriteTracksList,
                            listeningHistory = listeningHistory,
                            suggestedTracks = suggestedTracks,
                            spotifySuggestions = spotifySuggestions,
                            isGenuineSpotifySuggestions = isGenuineSpotifySuggestions,
                            spotifyPlaylistLabel = spotifyPlaylistLabel,
                            continueListening = continueListening,
                            onRepeatTracks = personalMixes.onRepeat,
                            forgottenFavorites = personalMixes.forgottenFavorites,
                            dailyMixes = dailyMixes,
                            followedArtists = followedArtists,
                            blockedTrackIds = blockedTrackIds,
                            blockedArtists = blockedArtists,
                            chartsRegion = chartsRegion,
                            regionalCharts = regionalCharts,
                            isLoadingCharts = isLoadingCharts,
                            showContinueListening = showContinueListening,
                            showPersonalMixes = showPersonalMixes,
                            showRegionalCharts = showRegionalCharts,
                            showMoodTiles = showMoodTiles,
                            onSelectChartsRegion = { app.setChartsRegion(it) },
                            onResumeTrack = { entry ->
                                playbackManager.playTrack(
                                    track = entry.track,
                                    queueList = listOf(entry.track),
                                    initialPositionMs = entry.positionMs
                                )
                            },
                            onDismissContinue = { app.dismissContinueListening(it) },
                            onOpenArtist = { artist -> browseTarget = BrowseSheetTarget.Artist(artist) },
                            activeTrackId = activeTrackId,
                            autoplayEnabled = autoplayEnabled,
                            isTabVisible = currentTab == NavigationTab.HOME,
                            listState = homeListState,
                            selectedMood = selectedMood,
                            moodTracks = moodTracks,
                            isLoadingMood = isLoadingMood,
                            updateAvailable = updateState.availableUpdate != null,
                            notificationsAllowed = notificationsAllowed,
                            onEnableNotifications = onEnableNotifications,
                            bottomContentPadding = floatingBottomPad,
                            onSelectMood = onSelectMoodCb,
                            onPlayTrack = onPlayTrack,
                            onEnqueueTrack = onEnqueueTrack,
                            onToggleAutoplay = playbackManager::toggleAutoplay,
                            onShuffleMix = onShuffleMix,
                            onOpenTrackOptions = onOpenTrackOptions,
                            onOpenHistory = onOpenHistoryCb,
                            onOpenCommunity = onOpenCommunityCb,
                            onOpenProfile = onOpenProfileCb,
                            onOpenImportPlaylist = onOpenImportPlaylistCb,
                            onOpenLocalLibrary = {
                                openLocalTrigger++
                                navigateToTab(NavigationTab.LIBRARY)
                            },
                            onFocusSearch = onFocusSearchCb,
                            onRunMoodSearch = onRunMoodSearchCb,
                            floatingTopBar = floatingTopBar,
                            onOpenWrapped = { showWrappedSheet = true },
                            isRefreshing = isRefreshingHome,
                            onRefresh = {
                                if (!isRefreshingHome) {
                                    isRefreshingHome = true
                                    homeRefreshScope.launch {
                                        val refreshed = runCatching { app.innerTubeService.fetchHomeDiscoveryTracks() }
                                            .getOrDefault(emptyList())
                                        if (refreshed.isNotEmpty()) {
                                            homeDiscoveryTracks = refreshed
                                        }
                                        isRefreshingHome = false
                                    }
                                }
                            },
                            swipeSongGesture = swipeSongGesture,
                            onPlayNext = { t ->
                                playbackManager.playNext(t)
                                bottomPillMessage = "Playing \"${t.title}\" next"
                            }
                        )
                    }
                }

                if (NavigationTab.SEARCH in visitedTabs) {
                    KeepAliveTab(visible = currentTab == NavigationTab.SEARCH) {
                        val visibleSearchResults = remember(searchResults, blockedTrackIds, blockedArtists) {
                            searchResults.filterNot { isTrackBlocked(it, blockedTrackIds, blockedArtists) }
                        }
                        val topSearchArtists = remember(
                            listeningHistory,
                            playCounts,
                            favoriteTracksList,
                            blockedArtists,
                            searchTopArtistsCount
                        ) {
                            com.fmmusic.client.model.computeTopListenedArtists(
                                history = listeningHistory,
                                playCounts = playCounts,
                                likedTracks = favoriteTracksList,
                                blockedArtists = blockedArtists,
                                limit = searchTopArtistsCount
                            )
                        }
                        val recentSearchesList by app.recentSearches.collectAsState()
                        val recentSearchedTracksList by app.recentSearchedTracks.collectAsState()
                        SearchScreen(
                            query = searchQuery,
                            searchMode = searchMode,
                            isSearching = isSearching,
                            searchError = searchError,
                            results = visibleSearchResults,
                            favorites = favorites,
                            activeTrackId = if (currentTab == NavigationTab.SEARCH) activeTrackId else null,
                            suggestions = if (searchQuery.trim() == suppressSuggestionsForQuery) emptyList() else searchSuggestions,
                            recentSearches = recentSearchesList,
                            recentSearchedTracks = recentSearchedTracksList,
                            topArtistChips = topSearchArtists,
                            showTopArtistChips = showSearchTopArtists,
                            spotifySuggestions = spotifySuggestions,
                            isGenuineSpotifySuggestions = isGenuineSpotifySuggestions,
                            spotifyPlaylistLabel = spotifyPlaylistLabel,
                            isTabVisible = currentTab == NavigationTab.SEARCH,
                            listState = searchListState,
                            bottomContentPadding = floatingBottomPad,
                            onQueryChange = {
                                suppressSuggestionsForQuery = null
                                onQueryChangeCb(it)
                            },
                            onSearchModeChange = { searchMode = it },
                            onSubmitSearch = {
                                suppressSuggestionsForQuery = it.trim()
                                searchSuggestions = emptyList()
                                app.recordRecentSearch(it)
                                onQueryChangeCb(it)
                            },
                            onSelectSuggestion = {
                                suppressSuggestionsForQuery = it.trim()
                                searchSuggestions = emptyList()
                                app.recordRecentSearch(it)
                                onQueryChangeCb(it)
                            },
                            onRemoveRecentSearch = { app.removeRecentSearch(it) },
                            onClearRecentSearches = { app.clearRecentSearches() },
                            onClearRecentSearchTracks = { app.clearRecentSearchTracks() },
                            onRecordRecentSearchTrack = { app.recordRecentSearchTrack(it) },
                            onClearQuery = {
                                suppressSuggestionsForQuery = null
                                searchSuggestions = emptyList()
                                onClearQueryCb()
                            },
                            onPlayTrack = onPlayTrack,
                            onToggleFavorite = onToggleFavorite,
                            onOpenTrackOptions = onOpenTrackOptions,
                            floatingTopBar = floatingTopBar,
                            swipeSongGesture = swipeSongGesture,
                            onPlayNext = { t ->
                                playbackManager.playNext(t)
                                bottomPillMessage = "Playing \"${t.title}\" next"
                            }
                        )
                    }
                }

                if (NavigationTab.LIBRARY in visitedTabs) {
                    KeepAliveTab(visible = currentTab == NavigationTab.LIBRARY) {
                        LibraryScreen(
                            allKnownTracks = libraryAllKnownTracks,
                            favoriteTracks = favoriteTracksList,
                            downloadedTracks = libraryDownloadedTracks,
                            listeningHistory = listeningHistory,
                            localTracks = localTracks,
                            discoveredLocalFolders = discoveredLocalFolders,
                            selectedMediaFolders = selectedMediaFolders,
                            selectedTreeUris = selectedTreeUris,
                            hasLocalAudioPermission = hasLocalAudioPermission,
                            isScanningLocal = isScanningLocal,
                            playCounts = playCounts,
                            cachedSizeBytes = cachedSizeBytes,
                            userPlaylists = playlists,
                            activeTrackId = if (currentTab == NavigationTab.LIBRARY) activeTrackId else null,
                            downloadedIds = downloads,
                            downloadingIds = downloading,
                            openLocalTrigger = openLocalTrigger,
                            isTabVisible = currentTab == NavigationTab.LIBRARY,
                            listState = libraryListState,
                            bottomContentPadding = floatingBottomPad,
                            onPlayTrack = onPlayTrack,
                            onOpenTrackOptions = onOpenTrackOptions,
                            onCreatePlaylistClick = onCreatePlaylistCb,
                            onImportPlaylistClick = onOpenImportPlaylistCb,
                            onRequestAudioPermission = onRequestAudioPermissionCb,
                            onToggleMediaFolder = onToggleMediaFolder,
                            onClearFolderFilters = onClearFolderFilters,
                            onAddCustomFolderClick = onAddCustomFolderClick,
                            onRemoveCustomFolder = onRemoveCustomFolder,
                            onRescanLocalClick = onRescanLocalClick,
                            onExportPlaylistClick = onExportPlaylistCb,
                            onRenamePlaylistClick = onRenamePlaylistCb,
                            onDeletePlaylistClick = onDeletePlaylistClick,
                            onOpenSettingsClick = onOpenProfileCb,
                            onDownloadAllTracks = { tracks ->
                                val pending = tracks.distinctBy { it.id }.count { !downloads.contains(it.id) }
                                app.downloadAllTracks(tracks)
                                bottomPillMessage = if (pending > 0) {
                                    "Downloading $pending track(s) offline..."
                                } else {
                                    "All tracks are already offline"
                                }
                            },
                            floatingTopBar = floatingTopBar,
                            onOpenWrapped = { showWrappedSheet = true },
                            swipeSongGesture = swipeSongGesture,
                            onPlayNext = { t ->
                                playbackManager.playNext(t)
                                bottomPillMessage = "Playing \"${t.title}\" next"
                            }
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = bottomPillMessage != null && lastDownloadError == null,
            enter = fadeIn(animationSpec = tween(180)) + slideInVertically { it / 2 },
            exit = fadeOut(animationSpec = tween(180)) + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, bottom = if (hasMedia) 158.dp else 88.dp)
        ) {
            val toastPalette = LocalDynamicPalette.current
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = toastPalette.surfaceElevated,
                border = BorderStroke(1.dp, toastPalette.borderSubtle),
                shadowElevation = if (toastPalette.isLight) 4.dp else 0.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(toastPalette.accent.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        MusicNoteLogo(
                            modifier = Modifier.size(14.dp),
                            tint = toastPalette.accent
                        )
                    }
                    Text(
                        text = bottomPillMessage.orEmpty(),
                        color = toastPalette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = lastDownloadError != null,
            enter = fadeIn(animationSpec = tween(180)) + slideInVertically { it / 2 },
            exit = fadeOut(animationSpec = tween(180)) + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 18.dp, end = 18.dp, bottom = if (hasMedia) 158.dp else 88.dp)
        ) {
            lastDownloadError?.let { dlErr ->
                val toastPalette = LocalDynamicPalette.current
                val errorColor = MaterialTheme.colorScheme.error
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = toastPalette.surfaceElevated,
                    border = BorderStroke(1.dp, errorColor.copy(alpha = 0.42f)),
                    shadowElevation = if (toastPalette.isLight) 4.dp else 0.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Download failed: ${dlErr.track.title}",
                                color = toastPalette.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = dlErr.message,
                                color = errorColor,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(toastPalette.accent)
                                .clickable {
                                    app.retryDownload(dlErr.track)
                                    bottomPillMessage = "Retrying \"${dlErr.track.title}\"..."
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Retry",
                                color = toastPalette.onAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .clickable { app.clearLastDownloadError() },
                            contentAlignment = Alignment.Center
                        ) {
                            CloseIcon(modifier = Modifier.size(13.dp), tint = toastPalette.textSecondary)
                        }
                    }
                }
            }
        }
    }

    // Full-Screen Now Playing Sheet (snappy spring slide transition)
    AnimatedVisibility(
        visible = showNowPlayingSheet && hasMedia,
        enter = slideInVertically(animationSpec = FmSnappySpringIntOffset) { it },
        exit = slideOutVertically(animationSpec = FmSnappySpringIntOffset) { it }
    ) {
        val playbackState by playbackManager.state.collectAsState()
        NowPlayingExpandedSheet(
            state = playbackState,
            isFavorite = favorites.contains(playbackState.currentTrack?.id.orEmpty()),
            onDismiss = onDismissNowPlaying,
            onTogglePlay = playbackManager::togglePlayPause,
            onSeek = playbackManager::seekTo,
            onNext = playbackManager::next,
            onPrev = playbackManager::prev,
            onToggleShuffle = onToggleShuffleCb,
            onCycleRepeat = playbackManager::cycleRepeatMode,
            onStartRadio = onStartRadioCb,
            onVolumeChange = playbackManager::setVolume,
            onToggleMute = playbackManager::toggleMute,
            onOpenEqualizer = onOpenEqualizerCb,
            onOpenQueue = onOpenQueue,
            onOpenSleepTimer = { showSleepTimerDialog = true },
            onToggleFavorite = onToggleCurFavoriteCb,
            onShareTrack = onShareTrackCb,
            onOpenOverflowMenu = { trk -> moreSheetTrack = trk },
            onOpenArtist = { artist -> browseTarget = BrowseSheetTarget.Artist(artist) },
            onRetryTrack = playbackManager::retryCurrentTrack,
            playerType = playerType,
            playerBgStyle = playerBgStyle,
            thumbnailStyle = thumbnailStyle,
            sliderStyle = sliderStyle,
            sliderThickness = sliderThickness,
            lyricsAnimStyle = lyricsAnimStyle,
            playerActionsAtBottom = playerActionsAtBottom
        )
    }

    if (showQueueSheet) {
        val playbackState by playbackManager.state.collectAsState()
        UpNextQueueSheet(
            state = playbackState,
            onPlayQueueIndex = { idx -> playbackManager.playFromQueue(idx) },
            onPlaySuggestion = { playbackManager.playSuggestedTrack(it) },
            onEnqueueSuggestion = { playbackManager.enqueueSuggestion(it) },
            onRemoveQueueIndex = { playbackManager.removeFromQueue(it) },
            onMoveQueueItem = { from, to -> playbackManager.moveQueueItem(from, to) },
            onSelectRadioTuner = { tuner -> playbackManager.setRadioTuner(tuner) },
            onClearUpcoming = { playbackManager.clearUpcomingQueue() },
            onToggleAutoplay = playbackManager::toggleAutoplay,
            onDismiss = { showQueueSheet = false }
        )
    }

    if (showHistorySheet) {
        ListeningHistorySheet(
            historyTracks = listeningHistory,
            playCounts = playCounts,
            onPlayTrack = { t, q -> playbackManager.playTrack(t, q) },
            onOpenTrackOptions = { optionsSheetTrack = it },
            onOpenSoundCapsule = { showSoundCapsuleSheet = true },
            onDismiss = { showHistorySheet = false }
        )
    }

    if (showCommunitySheet) {
        val currentTrack by remember(playbackManager) {
            playbackManager.state.map { it.currentTrack }.distinctUntilChanged()
        }.collectAsState(initial = playbackManager.state.value.currentTrack)
        val communityTracks = remember(suggestedTracks, homeDiscoveryTracks, listeningHistory, blockedTrackIds, blockedArtists) {
            (suggestedTracks + homeDiscoveryTracks + listeningHistory)
                .distinctBy { it.id }
                .filterNot { isTrackBlocked(it, blockedTrackIds, blockedArtists) }
        }
        CommunitySocialSheet(
            curatedCommunityTracks = communityTracks,
            currentTrack = currentTrack,
            sessionState = sessionState,
            onPlayTrack = { t, q -> playbackManager.playTrack(t, q) },
            onShareCurrentTrack = { shareTrackIntent(context, it) },
            onDismiss = { showCommunitySheet = false }
        )
    }

    if (showProfileSheet) {
        ProfileSettingsSheet(
            onOpenImportPlaylist = { showImportPlaylistDialog = true },
            onOpenLocalSongs = {
                openLocalTrigger++
                navigateToTab(NavigationTab.LIBRARY)
            },
            onOpenSleepTimer = { showSleepTimerDialog = true },
            onOpenSoundCapsule = { showSoundCapsuleSheet = true },
            onOpenHandoff = { showHandoffSheet = true },
            sessionState = sessionState,
            historyCount = listeningHistory.size,
            totalPlays = playCounts.values.sum(),
            favoriteCount = favorites.size,
            downloadCount = downloads.size,
            dynamicColorEnabled = dynamicColorEnabled,
            notificationsAllowed = notificationsAllowed,
            dynamicIslandEnabled = dynamicIslandEnabled,
            overlayAllowed = overlayAllowed,
            updateState = updateState,
            onToggleDynamicColor = { app.setDynamicColorEnabled(it) },
            onOpenThemePicker = { showCustomizationDialog = true },
            onOpenEqualizer = { showEqualizerSheet = true },
            onEnableNotifications = onEnableNotifications,
            onToggleDynamicIsland = onToggleDynamicIsland,
            onOpenUpdatesDialog = { showUpdateDialog = true },
            cachedSizeBytes = cachedSizeBytes,
            onOpenWrapped = {
                showProfileSheet = false
                showWrappedSheet = true
            },
            onDismiss = { showProfileSheet = false }
        )
    }

    if (showEqualizerSheet) {
        EqualizerSheet(onDismiss = { showEqualizerSheet = false })
    }

    moreSheetTrack?.let { selectedTrack ->
        val dislikedIds by app.dislikedTrackIds.collectAsState()
        val liveVolume by remember(playbackManager) {
            playbackManager.state.map { it.volume }.distinctUntilChanged()
        }.collectAsState(initial = playbackManager.state.value.volume)
        ConnectedTrackMoreSheet(
            track = selectedTrack,
            isDownloaded = downloads.contains(selectedTrack.id),
            isDisliked = dislikedIds.contains(selectedTrack.id),
            volumeFraction = liveVolume,
            onVolumeChange = playbackManager::setVolume,
            onStartRadio = {
                moreSheetTrack = null
                playbackManager.startRadio(selectedTrack) { count ->
                    bottomPillMessage = if (count > 0) {
                        "Radio started • $count related tracks"
                    } else {
                        "No related tracks found"
                    }
                }
            },
            onAddToPlaylist = {
                moreSheetTrack = null
                addToPlaylistTrack = selectedTrack
            },
            onShare = {
                moreSheetTrack = null
                shareTrackIntent(context, selectedTrack)
            },
            onViewArtist = {
                moreSheetTrack = null
                if (selectedTrack.artist.isNotBlank()) {
                    browseTarget = BrowseSheetTarget.Artist(selectedTrack.artist)
                }
            },
            onViewAlbum = {
                moreSheetTrack = null
                if (selectedTrack.album.isNotBlank()) {
                    browseTarget = BrowseSheetTarget.Album(selectedTrack.album, selectedTrack.artist)
                } else {
                    bottomPillMessage = "Album info unavailable"
                }
            },
            onSongDetails = {
                moreSheetTrack = null
                songDetailsTrack = selectedTrack
            },
            onDownload = {
                when {
                    downloading.contains(selectedTrack.id) -> {
                        bottomPillMessage = "Already downloading \"${selectedTrack.title}\"..."
                    }
                    downloads.contains(selectedTrack.id) -> {
                        app.toggleDownload(selectedTrack)
                        bottomPillMessage = "Removed from downloads"
                    }
                    else -> {
                        app.toggleDownload(selectedTrack)
                        bottomPillMessage = "Saving offline..."
                    }
                }
            },
            onToggleDislike = {
                val nowDisliked = app.toggleDislikeTrack(selectedTrack.id)
                playbackManager.pruneBlockedSuggestions()
                bottomPillMessage = if (nowDisliked) {
                    "Disliked \"${selectedTrack.title}\""
                } else {
                    "Removed dislike"
                }
            },
            onBlockArtist = {
                moreSheetTrack = null
                if (selectedTrack.artist.isNotBlank()) {
                    app.blockArtist(selectedTrack.artist)
                    playbackManager.pruneBlockedSuggestions()
                    bottomPillMessage = "Won't recommend ${selectedTrack.artist} anymore"
                }
            },
            onOpenEqualizer = {
                moreSheetTrack = null
                showEqualizerSheet = true
            },
            onOpenTempoPitch = {
                moreSheetTrack = null
                showTempoPitchDialog = true
            },
            onOpenSleepTimer = {
                moreSheetTrack = null
                showSleepTimerDialog = true
            },
            onDismiss = { moreSheetTrack = null }
        )
    }

    songDetailsTrack?.let { detailTrack ->
        val p = LocalAppPalette.current
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { songDetailsTrack = null },
            containerColor = p.surfaceCard,
            titleContentColor = p.textPrimary,
            textContentColor = p.textSecondary,
            title = { Text("Song details", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Title: ${detailTrack.title}", color = p.textPrimary, style = MaterialTheme.typography.bodyMedium)
                    Text("Artist: ${detailTrack.artist.ifBlank { "Unknown" }}", style = MaterialTheme.typography.bodySmall)
                    if (detailTrack.album.isNotBlank()) {
                        Text("Album: ${detailTrack.album}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (detailTrack.durationFormatted.isNotBlank()) {
                        Text("Duration: ${detailTrack.durationFormatted}", style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        if (downloads.contains(detailTrack.id)) "Offline: Downloaded" else "Offline: Streaming",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { songDetailsTrack = null }) {
                    Text("Close", color = p.accent)
                }
            }
        )
    }

    if (showTempoPitchDialog) {
        val p = LocalAppPalette.current
        val curSpeed by app.tempoSpeed.collectAsState()
        val curPitch by app.pitchSemitones.collectAsState()
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showTempoPitchDialog = false },
            containerColor = p.surfaceCard,
            titleContentColor = p.textPrimary,
            textContentColor = p.textSecondary,
            title = { Text("Tempo & pitch", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Speed: ${"%.2f".format(curSpeed)}×", color = p.textPrimary, style = MaterialTheme.typography.bodyMedium)
                    androidx.compose.material3.Slider(
                        value = curSpeed,
                        onValueChange = { app.setTempoAndPitch(it, curPitch) },
                        valueRange = 0.5f..2.0f
                    )
                    Text("Pitch: ${if (curPitch > 0f) "+" else ""}${"%.0f".format(curPitch)} st", color = p.textPrimary, style = MaterialTheme.typography.bodyMedium)
                    androidx.compose.material3.Slider(
                        value = curPitch,
                        onValueChange = { app.setTempoAndPitch(curSpeed, it) },
                        valueRange = -12f..12f
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            Triple("Normal", 1.0f, 0f),
                            Triple("Nightcore", 1.25f, 3f),
                            Triple("Slowed", 0.85f, -2f)
                        ).forEach { (label, s, pt) ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(p.surfaceElevated)
                                    .clickable { app.setTempoAndPitch(s, pt) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(label, color = p.textPrimary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { showTempoPitchDialog = false }) {
                    Text("Done", color = p.accent)
                }
            }
        )
    }

    optionsSheetTrack?.let { selectedTrack ->
        val dislikedIds by app.dislikedTrackIds.collectAsState()
        val liveVolume by remember(playbackManager) {
            playbackManager.state.map { it.volume }.distinctUntilChanged()
        }.collectAsState(initial = playbackManager.state.value.volume)
        ConnectedTrackMoreSheet(
            track = selectedTrack,
            isDownloaded = downloads.contains(selectedTrack.id),
            isDisliked = dislikedIds.contains(selectedTrack.id),
            volumeFraction = liveVolume,
            onVolumeChange = playbackManager::setVolume,
            onStartRadio = {
                optionsSheetTrack = null
                playbackManager.startRadio(selectedTrack) { count ->
                    bottomPillMessage = if (count > 0) {
                        "Radio started • $count related tracks"
                    } else {
                        "No related tracks found"
                    }
                }
            },
            onAddToPlaylist = {
                optionsSheetTrack = null
                addToPlaylistTrack = selectedTrack
            },
            onShare = {
                optionsSheetTrack = null
                shareTrackIntent(context, selectedTrack)
            },
            onViewArtist = {
                optionsSheetTrack = null
                if (selectedTrack.artist.isNotBlank()) {
                    browseTarget = BrowseSheetTarget.Artist(selectedTrack.artist)
                }
            },
            onViewAlbum = {
                optionsSheetTrack = null
                if (selectedTrack.album.isNotBlank()) {
                    browseTarget = BrowseSheetTarget.Album(selectedTrack.album, selectedTrack.artist)
                } else {
                    bottomPillMessage = "Album info unavailable"
                }
            },
            onSongDetails = {
                optionsSheetTrack = null
                songDetailsTrack = selectedTrack
            },
            onDownload = {
                when {
                    downloading.contains(selectedTrack.id) -> {
                        bottomPillMessage = "Already downloading \"${selectedTrack.title}\"..."
                    }
                    downloads.contains(selectedTrack.id) -> {
                        app.toggleDownload(selectedTrack)
                        bottomPillMessage = "Removed from downloads"
                    }
                    else -> {
                        app.toggleDownload(selectedTrack)
                        bottomPillMessage = "Saving offline..."
                    }
                }
            },
            onToggleDislike = {
                val nowDisliked = app.toggleDislikeTrack(selectedTrack.id)
                playbackManager.pruneBlockedSuggestions()
                bottomPillMessage = if (nowDisliked) {
                    "Disliked \"${selectedTrack.title}\""
                } else {
                    "Removed dislike"
                }
            },
            onBlockArtist = {
                optionsSheetTrack = null
                if (selectedTrack.artist.isNotBlank()) {
                    app.blockArtist(selectedTrack.artist)
                    playbackManager.pruneBlockedSuggestions()
                    bottomPillMessage = "Won't recommend ${selectedTrack.artist} anymore"
                }
            },
            onOpenEqualizer = {
                optionsSheetTrack = null
                showEqualizerSheet = true
            },
            onOpenTempoPitch = {
                optionsSheetTrack = null
                showTempoPitchDialog = true
            },
            onOpenSleepTimer = {
                optionsSheetTrack = null
                showSleepTimerDialog = true
            },
            onDismiss = { optionsSheetTrack = null },
            onPlayNext = {
                optionsSheetTrack = null
                playbackManager.playNext(selectedTrack)
                bottomPillMessage = "Playing \"${selectedTrack.title}\" next"
            },
            onAddToQueue = {
                optionsSheetTrack = null
                playbackManager.enqueueTrack(selectedTrack)
                bottomPillMessage = "Added \"${selectedTrack.title}\" to queue"
            }
        )
    }

    browseTarget?.let { target ->
        val isTargetFollowed = remember(target, followedArtists) {
            target is BrowseSheetTarget.Artist && app.isArtistFollowed(target.name)
        }
        ArtistAlbumBrowseSheet(
            target = target,
            activeTrackId = activeTrackId,
            downloadedIds = downloads,
            downloadingIds = downloading,
            isArtistFollowed = isTargetFollowed,
            onToggleFollowArtist = { artist ->
                val nowFollowing = app.toggleFollowArtist(artist)
                bottomPillMessage = if (nowFollowing) "Following $artist" else "Unfollowed $artist"
            },
            onFetchArtist = { name, browseId -> app.innerTubeService.browseArtist(name, browseId) },
            onFetchAlbum = { title, artist, browseId -> app.innerTubeService.browseAlbum(title, artist, browseId) },
            onPlayTrack = onPlayTrack,
            onOpenTrackOptions = { optionsSheetTrack = it },
            onDownloadAllTracks = { tracks ->
                val pending = tracks.distinctBy { it.id }.count { !downloads.contains(it.id) }
                app.downloadAllTracks(tracks)
                bottomPillMessage = if (pending > 0) {
                    "Downloading $pending track(s) offline..."
                } else {
                    "All tracks are already offline"
                }
            },
            onNavigateTarget = { nextTarget -> browseTarget = nextTarget },
            onDismiss = { browseTarget = null }
        )
    }

    if (showSoundCapsuleSheet) {
        val capsuleSummary = remember(listeningHistory, playCounts, favoriteTracksList) {
            computeSoundCapsuleSummary(listeningHistory, playCounts, favoriteTracksList)
        }
        SoundCapsuleSheet(
            capsule = capsuleSummary,
            onPlayTrack = onPlayTrack,
            onOpenArtist = { artist -> browseTarget = BrowseSheetTarget.Artist(artist) },
            onDismiss = { showSoundCapsuleSheet = false }
        )
    }

    if (showWrappedSheet) {
        val wrappedAccent = LocalAppPalette.current.accent
        WrappedStatsModalSheet(
            history = listeningHistory,
            playCounts = playCounts,
            accentColor = wrappedAccent,
            onDismiss = { showWrappedSheet = false },
            onPlayTrack = { track ->
                playbackManager.playTrack(track, listOf(track))
                showWrappedSheet = false
            },
            onShareSummary = { bmp ->
                shareLyricsBitmapIntent(context, bmp, "FM Music Wrapped")
            }
        )
    }

    if (showHandoffSheet) {
        val playbackState by playbackManager.state.collectAsState()
        val liveProgressPair by playbackManager.progressState.collectAsState()
        val livePosMs = maxOf(liveProgressPair.first, playbackState.currentPositionMs).coerceAtLeast(0L)
        WifiHandoffSheet(
            savedPeerUrl = savedHandoffPeerUrl,
            currentTrack = playbackState.currentTrack,
            queue = playbackState.queue,
            positionSec = (livePosMs / 1000L).toInt(),
            playlists = playlists,
            onDiscoverPeers = { app.innerTubeService.discoverLanPeers() },
            onSavePeerUrl = { app.setHandoffPeerUrl(it) },
            onSendPlay = { url, track, q, pos -> app.innerTubeService.sendHandoffPlay(url, track, q, pos) },
            onSendPlaylists = { url, pls -> app.innerTubeService.sendHandoffPlaylists(url, pls) },
            onPullState = { url -> app.innerTubeService.pullHandoffState(url) },
            onApplyPulledState = { pulled ->
                pulled.track?.let { tr ->
                    playbackManager.playTrack(
                        track = tr,
                        queueList = pulled.queue.ifEmpty { listOf(tr) },
                        initialPositionMs = pulled.positionSec * 1000L
                    )
                }
                if (pulled.playlists.isNotEmpty()) {
                    app.mergeIncomingPlaylists(pulled.playlists)
                }
            },
            onStatusMessage = { msg -> bottomPillMessage = msg },
            onDismiss = { showHandoffSheet = false }
        )
    }

    if (showCustomizationDialog) {
        ThemeCustomizationDialog(
            currentThemeId = themeId,
            currentAccentHex = accentHex,
            dynamicColorEnabled = dynamicColorEnabled,
            onToggleDynamicColor = { app.setDynamicColorEnabled(it) },
            onSelectTheme = { app.setTheme(it) },
            onSelectAccent = {
                app.setAccent(it)
                app.setDynamicColorEnabled(false)
            },
            onDismiss = { showCustomizationDialog = false }
        )
    }

    if (showUpdateDialog) {
        AppUpdateSettingsDialog(
            state = updateState,
            notificationsAllowed = notificationsAllowed,
            onEnableNotifications = onEnableNotifications,
            onCheckNow = { updateManager.checkForUpdates(forceManual = true, openPromptDialog = false) },
            onOpenAvailableUpdate = {
                updateState.availableUpdate?.let { updateManager.downloadAndInstallUpdate(it) }
            },
            onDismiss = { showUpdateDialog = false }
        )
    }

    if (updateState.showPromptDialog && updateState.availableUpdate != null) {
        AutoUpdatePromptDialog(
            release = updateState.availableUpdate!!,
            isDownloading = updateState.isDownloading,
            downloadProgress = updateState.downloadProgress,
            onInstall = {
                updateState.availableUpdate?.let { updateManager.downloadAndInstallUpdate(it) }
            },
            onSkip = {
                updateState.availableUpdate?.let { updateManager.skipUpdateVersion(it.tagName) }
            },
            onDismiss = { updateManager.dismissPrompt() }
        )
    }

    if (showSleepTimerDialog) {
        val sleepTimerMinutes by remember(playbackManager) {
            playbackManager.state.map { it.sleepTimerMinutesRemaining }.distinctUntilChanged()
        }.collectAsState(initial = playbackManager.state.value.sleepTimerMinutesRemaining)
        val sleepAtEnd by remember(playbackManager) {
            playbackManager.state.map { it.sleepAtEndOfTrack }.distinctUntilChanged()
        }.collectAsState(initial = playbackManager.state.value.sleepAtEndOfTrack)
        SleepTimerDialog(
            currentMinutes = sleepTimerMinutes,
            sleepAtEndOfTrack = sleepAtEnd,
            onSetTimer = { mins ->
                playbackManager.setSleepTimer(mins)
                showSleepTimerDialog = false
            },
            onSetEndOfTrack = {
                playbackManager.setSleepAtEndOfTrack(true)
                showSleepTimerDialog = false
            },
            onCancelTimer = {
                playbackManager.cancelSleepTimer()
                showSleepTimerDialog = false
            },
            onDismiss = { showSleepTimerDialog = false }
        )
    }

    if (showNewPlaylistDialog) {
        CreatePlaylistDialog(
            onCreate = { name ->
                app.createPlaylist(name)
                showNewPlaylistDialog = false
            },
            onDismiss = { showNewPlaylistDialog = false }
        )
    }

    playlistToRename?.let { pl ->
        RenamePlaylistDialog(
            playlist = pl,
            onRename = { newName ->
                app.renamePlaylist(pl.id, newName)
                playlistToRename = null
            },
            onDismiss = { playlistToRename = null }
        )
    }

    addToPlaylistTrack?.let { trk ->
        AddToPlaylistDialog(
            track = trk,
            playlists = playlists,
            onAddToPlaylist = { plId ->
                app.addTrackToPlaylist(plId, trk)
                addToPlaylistTrack = null
            },
            onCreateNewPlaylistAndAdd = { name ->
                val created = app.createPlaylist(name)
                app.addTrackToPlaylist(created.id, trk)
                addToPlaylistTrack = null
            },
            onDismiss = { addToPlaylistTrack = null }
        )
    }

    if (showImportPlaylistDialog) {
        ImportPlaylistDialog(
            onImported = { res ->
                app.createPlaylistWithTracks(res.playlistName, res.tracks)
                showImportPlaylistDialog = false
                navigateToTab(NavigationTab.LIBRARY)
                bottomPillMessage = "Imported ${res.tracks.size} songs to ${res.playlistName}"
            },
            onDismiss = { showImportPlaylistDialog = false }
        )
    }
}

@Composable
private fun FloatingMiniPlayerCard(
    state: PlaybackUiState,
    playbackManager: ExoPlaybackManager,
    isFavorite: Boolean,
    miniPlayerType: String = "EXPRESSIVE",
    onExpand: () -> Unit,
    onTogglePlay: () -> Unit,
    onOpenQueue: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val palette = LocalDynamicPalette.current
    val appHaptics = LocalAppHaptics.current
    val track = state.currentTrack ?: return
    val dragOffsetX = remember { Animatable(0f) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val skipThresholdPx = remember(density) { with(density) { 82.dp.toPx() } }
    val expandThresholdPx = remember(density) { with(density) { 56.dp.toPx() } }
    var thresholdHapticFired by remember { mutableStateOf(false) }

    val isExpressiveMini = miniPlayerType != "MODERN" && miniPlayerType != "VINTAGE"
    val cornerRadius = when (miniPlayerType) {
        "MODERN" -> 18.dp
        "VINTAGE" -> 10.dp
        else -> 26.dp
    }
    val horizontalPad = when (miniPlayerType) {
        "MODERN" -> 12.dp
        "VINTAGE" -> 8.dp
        else -> 14.dp
    }
    val artCornerRadius = when (miniPlayerType) {
        "MODERN" -> 10.dp
        "VINTAGE" -> 6.dp
        else -> 14.dp
    }
    val cardShape = remember(cornerRadius) { MorphSafeRoundedCornerShape(cornerRadius) }
    val playCornerRadius by animateDpAsState(
        targetValue = if (state.isPlaying) 12.dp else 20.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f),
        label = "miniPlayCorner"
    )
    val playButtonShape = MorphSafeRoundedCornerShape(playCornerRadius)

    val miniModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = horizontalPad, vertical = 2.dp)
        .clip(cardShape)
        .background(palette.miniPlayerBg, shape = cardShape)
        .border(width = 1.dp, color = palette.borderSubtle, shape = cardShape)
        .graphicsLayer {
            val dx = dragOffsetX.value
            translationX = dx
            val ratio = (kotlin.math.abs(dx) / (skipThresholdPx * 3f)).coerceIn(0f, 0.25f)
            alpha = 1f - ratio
        }
        .draggable(
            orientation = Orientation.Horizontal,
            state = rememberDraggableState { delta ->
                scope.launch {
                    val nextX = (dragOffsetX.value + delta).coerceIn(-skipThresholdPx * 1.55f, skipThresholdPx * 1.55f)
                    dragOffsetX.snapTo(nextX)
                    val crossed = kotlin.math.abs(nextX) >= skipThresholdPx
                    if (crossed && !thresholdHapticFired) {
                        thresholdHapticFired = true
                        appHaptics.perform(HapticEvent.DRAG_SNAP)
                    } else if (!crossed) {
                        thresholdHapticFired = false
                    }
                }
            },
            onDragStopped = { velocity ->
                thresholdHapticFired = false
                val dx = dragOffsetX.value
                when {
                    dx <= -skipThresholdPx || velocity <= -1100f -> {
                        appHaptics.perform(HapticEvent.CONFIRM)
                        playbackManager.next()
                    }
                    dx >= skipThresholdPx || velocity >= 1100f -> {
                        appHaptics.perform(HapticEvent.CONFIRM)
                        playbackManager.prev()
                    }
                }
                scope.launch {
                    dragOffsetX.animateTo(
                        targetValue = 0f,
                        animationSpec = FmSnappySpringFloat
                    )
                }
            }
        )
        .draggable(
            orientation = Orientation.Vertical,
            state = rememberDraggableState { delta ->
                dragOffsetY = (dragOffsetY + delta).coerceAtMost(0f)
            },
            onDragStopped = { velocity ->
                if (dragOffsetY <= -expandThresholdPx || velocity <= -900f) {
                    appHaptics.perform(HapticEvent.DRAG_SNAP)
                    onExpand()
                }
                dragOffsetY = 0f
            }
        )
        .clickable {
            appHaptics.perform(HapticEvent.PRESS)
            onExpand()
        }

    Column(modifier = miniModifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isExpressiveMini) 12.dp else 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackArtworkImage(
                url = track.resolvedThumbnailUrl,
                contentDescription = track.title,
                modifier = Modifier.size(44.dp),
                cornerRadius = artCornerRadius,
                showBorder = false
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artist,
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            when {
                isExpressiveMini -> {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .springClickable(pressedScale = 0.94f, haptic = false) {
                                appHaptics.perform(if (isFavorite) HapticEvent.TOGGLE_OFF else HapticEvent.TOGGLE_ON)
                                onToggleFavorite()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        HeartIcon(
                            modifier = Modifier.size(19.dp),
                            tint = if (isFavorite) palette.accent else palette.textSecondary,
                            isFilled = isFavorite
                        )
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(playButtonShape)
                            .background(palette.accent, shape = playButtonShape)
                            .springClickable(pressedScale = 0.93f, haptic = false) {
                                appHaptics.perform(HapticEvent.PRESS)
                                onTogglePlay()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (state.isBuffering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = palette.onAccent,
                                strokeWidth = 2.dp
                            )
                        } else if (state.isPlaying) {
                            PauseIcon(modifier = Modifier.size(18.dp), tint = palette.onAccent)
                        } else {
                            PlayIcon(modifier = Modifier.size(18.dp), tint = palette.onAccent)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .springClickable(pressedScale = 0.94f, haptic = false) {
                                appHaptics.perform(HapticEvent.PRESS)
                                playbackManager.next()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        NextIcon(modifier = Modifier.size(19.dp), tint = palette.textPrimary)
                    }
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .springClickable(pressedScale = 0.96f, haptic = false) {
                                appHaptics.perform(if (isFavorite) HapticEvent.TOGGLE_OFF else HapticEvent.TOGGLE_ON)
                                onToggleFavorite()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        HeartIcon(
                            modifier = Modifier.size(19.dp),
                            tint = if (isFavorite) palette.accent else palette.textSecondary,
                            isFilled = isFavorite
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .springClickable(pressedScale = 0.96f, haptic = false) {
                                appHaptics.perform(HapticEvent.PRESS)
                                onOpenQueue()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        QueueMusicIcon(modifier = Modifier.size(19.dp), tint = palette.textSecondary)
                    }
                    Spacer(modifier = Modifier.width(2.dp))
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(playButtonShape)
                            .background(palette.accent, shape = playButtonShape)
                            .springClickable(pressedScale = 0.93f, haptic = false) {
                                appHaptics.perform(HapticEvent.PRESS)
                                onTogglePlay()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (state.isBuffering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = palette.onAccent,
                                strokeWidth = 2.dp
                            )
                        } else if (state.isPlaying) {
                            PauseIcon(modifier = Modifier.size(18.dp), tint = palette.onAccent)
                        } else {
                            PlayIcon(modifier = Modifier.size(18.dp), tint = palette.onAccent)
                        }
                    }
                }
            }
        }

        MiniPlayerProgressBar(
            trackKey = track.id,
            playbackManager = playbackManager,
            fallbackDurationMs = state.durationMs.coerceAtLeast(track.durationSeconds * 1000L).coerceAtLeast(1000L)
        )
    }
}

@Composable
private fun MiniPlayerProgressBar(
    @Suppress("UNUSED_PARAMETER") trackKey: String,
    playbackManager: ExoPlaybackManager,
    fallbackDurationMs: Long
) {
    val palette = LocalDynamicPalette.current
    val progressState = playbackManager.progressState.collectAsState()
    val accentColor = palette.accent

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.5.dp)
            .background(palette.borderSubtle.copy(alpha = 0.35f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val progress = progressState.value
                    val durMs = (progress.second.takeIf { it > 0L } ?: fallbackDurationMs).coerceAtLeast(1000L)
                    scaleX = (progress.first.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                }
                .background(accentColor)
        )
    }
}

@Composable
private fun MaterialBottomNavBar(
    currentTab: NavigationTab,
    floatingBottomNav: Boolean = true,
    slimBottomNav: Boolean = false,
    onSelectTab: (NavigationTab) -> Unit
) {
    val palette = LocalAppPalette.current
    val appHaptics = LocalAppHaptics.current

    if (floatingBottomNav) {
        val capsuleHeight = if (slimBottomNav) 54.dp else 64.dp
        val capsuleShape = remember { RoundedCornerShape(50) }
        val activePillShape = remember { RoundedCornerShape(50) }
        val dockBg = palette.surfaceElevated.copy(alpha = if (palette.isLight) 0.96f else 0.94f)
        val searchSelected = currentTab == NavigationTab.SEARCH
        val searchBg by animateColorAsState(
            targetValue = if (searchSelected) palette.accent else dockBg,
            animationSpec = tween(220),
            label = "searchFabBg"
        )
        val searchIconTint by animateColorAsState(
            targetValue = if (searchSelected) palette.onAccent else palette.textPrimary,
            animationSpec = tween(220),
            label = "searchFabTint"
        )
        val capsuleTabs = remember { listOf(NavigationTab.HOME, NavigationTab.LIBRARY) }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(capsuleHeight),
                shape = capsuleShape,
                color = dockBg,
                border = BorderStroke(1.dp, palette.borderSubtle),
                shadowElevation = 6.dp,
                tonalElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    capsuleTabs.forEach { tab ->
                        val selected = tab == currentTab
                        val pillColor by animateColorAsState(
                            targetValue = if (selected) palette.accentContainer else Color.Transparent,
                            animationSpec = tween(220),
                            label = "navPill_${tab.name}"
                        )
                        val iconTint by animateColorAsState(
                            targetValue = if (selected) palette.accent else palette.textSecondary,
                            animationSpec = tween(200),
                            label = "navTint_${tab.name}"
                        )
                        val iconScale by animateFloatAsState(
                            targetValue = if (selected) 1.06f else 1f,
                            animationSpec = FmSnappySpringFloat,
                            label = "navScale_${tab.name}"
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(activePillShape)
                                .background(color = pillColor, shape = activePillShape)
                                .springClickable(pressedScale = 0.95f, haptic = false) {
                                    appHaptics.perform(HapticEvent.SEGMENT_TICK)
                                    onSelectTab(tab)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Box(modifier = Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }) {
                                when (tab) {
                                    NavigationTab.HOME -> HomeIcon(
                                        modifier = Modifier.size(if (slimBottomNav) 23.dp else 21.dp),
                                        tint = iconTint,
                                        isFilled = selected
                                    )
                                    NavigationTab.LIBRARY -> LibraryIcon(
                                        modifier = Modifier.size(if (slimBottomNav) 23.dp else 21.dp),
                                        tint = iconTint,
                                        isFilled = selected
                                    )
                                    NavigationTab.SEARCH -> SearchIcon(
                                        modifier = Modifier.size(if (slimBottomNav) 23.dp else 21.dp),
                                        tint = iconTint
                                    )
                                }
                            }
                            if (!slimBottomNav) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = tab.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selected) palette.textPrimary else palette.textSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .size(capsuleHeight)
                    .clip(CircleShape)
                    .springClickable(pressedScale = 0.92f, haptic = false) {
                        appHaptics.perform(HapticEvent.PRESS)
                        onSelectTab(NavigationTab.SEARCH)
                    },
                shape = CircleShape,
                color = searchBg,
                border = if (searchSelected) null else BorderStroke(1.dp, palette.borderSubtle),
                shadowElevation = 6.dp,
                tonalElevation = 4.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    SearchIcon(
                        modifier = Modifier.size(if (slimBottomNav) 22.dp else 23.dp),
                        tint = searchIconTint
                    )
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.surfaceLow)
            .windowInsetsPadding(WindowInsets.navigationBars)
    ) {
        HorizontalDivider(thickness = 1.dp, color = palette.borderSubtle)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = if (slimBottomNav) 6.dp else 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavigationTab.entries.forEach { tab ->
                val selected = tab == currentTab
                val iconScale by animateFloatAsState(
                    targetValue = if (selected) 1.04f else 1f,
                    animationSpec = FmSnappySpringFloat,
                    label = "tabScaleStd"
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .springClickable(pressedScale = 0.96f, haptic = false) {
                            appHaptics.perform(HapticEvent.SEGMENT_TICK)
                            onSelectTab(tab)
                        }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .width(64.dp)
                            .height(32.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) palette.accentContainer else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) {
                        val iconTint = if (selected) palette.accent else palette.textSecondary
                        Box(modifier = Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }) {
                            when (tab) {
                                NavigationTab.HOME -> HomeIcon(
                                    modifier = Modifier.size(22.dp),
                                    tint = iconTint,
                                    isFilled = selected
                                )
                                NavigationTab.SEARCH -> SearchIcon(
                                    modifier = Modifier.size(22.dp),
                                    tint = iconTint
                                )
                                NavigationTab.LIBRARY -> LibraryIcon(
                                    modifier = Modifier.size(22.dp),
                                    tint = iconTint,
                                    isFilled = selected
                                )
                            }
                        }
                    }
                    if (!slimBottomNav) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = tab.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) palette.textPrimary else palette.textSecondary
                        )
                    }
                }
            }
        }
    }
}

private fun shareTrackIntent(context: Context, track: MusicTrack) {
    val isLocalTrack = track.id.startsWith("local_") ||
        track.streamUrl.startsWith("file://") ||
        track.streamUrl.startsWith("content://")
    val vid = track.youtubeId.ifBlank { track.id }
    val shareUrl = if (!isLocalTrack && vid.isNotBlank() && !vid.startsWith("dyn") && !vid.startsWith("uploaded_")) {
        "https://music.youtube.com/watch?v=$vid"
    } else {
        ""
    }
    val text = buildString {
        append("Listening to \"${track.title}\" by ${track.artist} on FM Music")
        if (shareUrl.isNotBlank()) {
            append("\n$shareUrl")
        }
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "Share track"))
    }
}

@Composable
private fun MiniPlayerHost(
    playbackManager: ExoPlaybackManager,
    favorites: Set<String>,
    miniPlayerType: String,
    onExpand: () -> Unit,
    onOpenQueue: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val playbackState by playbackManager.state.collectAsState()
    FloatingMiniPlayerCard(
        state = playbackState,
        playbackManager = playbackManager,
        isFavorite = favorites.contains(playbackState.currentTrack?.id.orEmpty()),
        miniPlayerType = miniPlayerType,
        onExpand = onExpand,
        onTogglePlay = playbackManager::togglePlayPause,
        onOpenQueue = onOpenQueue,
        onToggleFavorite = onToggleFavorite
    )
}

@Composable
private fun NextTrackArtworkPrefetcher(playbackManager: ExoPlaybackManager) {
    val nextTrackArtworkUrl by remember(playbackManager) {
        playbackManager.state
            .map { st ->
                st.queue.getOrNull(st.queueIndex + 1)?.resolvedThumbnailUrl
                    ?: st.suggestedTracks.firstOrNull()?.resolvedThumbnailUrl
            }
            .distinctUntilChanged()
    }.collectAsState(initial = null)
    LaunchedEffect(nextTrackArtworkUrl) {
        val url = nextTrackArtworkUrl
        if (!url.isNullOrBlank()) {
            ArtworkPaletteCache.loadOrFetch(url, extractPalette = true)
        }
    }
}

@Composable
private fun AmbientBackdropHost(
    playbackManager: ExoPlaybackManager,
    playerBgStyle: String
) {
    val palette = LocalDynamicPalette.current
    val hasMedia by remember(playbackManager) {
        playbackManager.state.map { it.hasMedia }.distinctUntilChanged()
    }.collectAsState(initial = playbackManager.state.value.hasMedia)
    val isPlaying by remember(playbackManager) {
        playbackManager.state.map { it.isPlaying }.distinctUntilChanged()
    }.collectAsState(initial = playbackManager.state.value.isPlaying)
    val currentArtworkUrl by remember(playbackManager) {
        playbackManager.state.map { it.currentTrack?.resolvedThumbnailUrl }.distinctUntilChanged()
    }.collectAsState(initial = playbackManager.state.value.currentTrack?.resolvedThumbnailUrl)

    val showLiquid = playerBgStyle == "LIQUID" && !palette.isLight && hasMedia
    if (showLiquid) {
        var currentBitmap by remember { mutableStateOf<Bitmap?>(null) }
        var previousBitmap by remember { mutableStateOf<Bitmap?>(null) }

        LaunchedEffect(currentArtworkUrl) {
            val url = currentArtworkUrl
            if (url.isNullOrBlank()) {
                if (currentBitmap != null) {
                    previousBitmap = currentBitmap
                    currentBitmap = null
                }
            } else {
                val cached = ArtworkPaletteCache.getCached(url)
                val loaded = cached ?: withContext(Dispatchers.IO) {
                    ArtworkPaletteCache.loadOrFetch(url, extractPalette = true)
                }
                val nextBmp = loaded?.androidBitmap?.takeIf { !it.isRecycled }
                if (nextBmp !== currentBitmap) {
                    previousBitmap = currentBitmap
                    currentBitmap = nextBmp
                }
            }
        }

        val fallbackColors = remember(palette.ambientTop, palette.ambientMid, palette.accent, palette.background) {
            listOf(
                palette.ambientTop,
                palette.accent.copy(alpha = 0.55f),
                palette.ambientMid,
                palette.background
            )
        }

        Box(modifier = Modifier.fillMaxSize()) {
            MetrolistLiquidBackground(
                currentBitmap = currentBitmap,
                previousBitmap = previousBitmap,
                fallbackColors = fallbackColors,
                modifier = Modifier.fillMaxSize(),
                isPlaying = hasMedia && isPlaying,
                darkScrimAlpha = 0.72f,
                floorLuminance = 13f / 255f
            )
            SubtleFilmGrainOverlay(
                modifier = Modifier.fillMaxSize(),
                alpha = 0.025f
            )
        }
    } else {
        AmbientBackdrop(
            visible = !palette.isLight && hasMedia && palette.isDynamicActive,
            topColor = palette.ambientTop,
            midColor = palette.ambientMid
        )
    }
}

@Composable
private fun AmbientBackdrop(
    visible: Boolean,
    topColor: Color,
    midColor: Color
) {
    if (!visible) return
    val animTop by animateColorAsState(topColor, tween(450), label = "ambTop")
    val animMid by animateColorAsState(midColor, tween(450), label = "ambMid")
    val ambientBrush = remember(animTop, animMid) {
        Brush.verticalGradient(
            0.0f to animTop.copy(alpha = 0.28f),
            0.52f to animMid.copy(alpha = 0.12f),
            1.0f to Color.Transparent
        )
    }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.48f)
    ) {
        drawRect(brush = ambientBrush)
    }
}

@Composable
private fun KeepAliveTab(
    visible: Boolean,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .layout { measurable, constraints ->
                if (!visible) {
                    layout(0, 0) {}
                } else {
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, placeable.height) {
                        placeable.placeRelative(0, 0)
                    }
                }
            }
            .fillMaxSize()
    ) {
        content()
    }
}
