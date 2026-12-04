package com.fmmusic.client.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.audiofx.Equalizer
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.SyncedLyricLine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class AppThemeSpec(
    val id: String,
    val name: String,
    val subtitle: String,
    val background: Color,
    val surfaceLow: Color,
    val surfaceCard: Color,
    val surfaceElevated: Color,
    val borderSubtle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color
) {
    val isLiquidGlass: Boolean get() = id == "LIQUID_GLASS"
}

data class AccentPreset(
    val name: String,
    val hex: String,
    val color: Color
)

data class ExtractedAlbumPalette(
    val accent: Color,
    val containerTint: Color,
    val ambientTop: Color,
    val ambientMid: Color,
    val isExtracted: Boolean
)

data class AppResolvedPalette(
    val theme: AppThemeSpec,
    val accent: Color,
    val onAccent: Color,
    val accentContainer: Color,
    val miniPlayerBg: Color,
    val ambientTop: Color,
    val ambientMid: Color,
    val isDynamicActive: Boolean
) {
    val background: Color get() = theme.background
    val surfaceLow: Color get() = theme.surfaceLow
    val surfaceCard: Color get() = theme.surfaceCard
    val surfaceElevated: Color get() = theme.surfaceElevated
    val borderSubtle: Color get() = theme.borderSubtle
    val textPrimary: Color get() = theme.textPrimary
    val textSecondary: Color get() = theme.textSecondary
    val textMuted: Color get() = theme.textMuted
    val isLiquidGlass: Boolean get() = theme.isLiquidGlass
}

val DefaultIdleAccent = Color(0xFFF5F5F7)

val AppThemes: List<AppThemeSpec> = listOf(
    AppThemeSpec(
        id = "LIQUID_GLASS",
        name = "Apple Liquid Glass",
        subtitle = "Neutral optical glass panes with specular edge highlights and artwork depth",
        background = Color(0xFF000000),
        surfaceLow = Color(0x880B0B0D),
        surfaceCard = Color(0x16FFFFFF),
        surfaceElevated = Color(0x28FFFFFF),
        borderSubtle = Color(0x3EFFFFFF),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xCCFFFFFF),
        textMuted = Color(0x8AFFFFFF)
    ),
    AppThemeSpec(
        id = "OLED_DYNAMIC",
        name = "True OLED",
        subtitle = "Pitch black #000000 with neutral #121214 tonal cards",
        background = Color(0xFF000000),
        surfaceLow = Color(0xFF0A0A0C),
        surfaceCard = Color(0xFF121214),
        surfaceElevated = Color(0xFF1C1C1F),
        borderSubtle = Color(0x16FFFFFF),
        textPrimary = Color(0xFFF5F5F7),
        textSecondary = Color(0xFFA1A1AA),
        textMuted = Color(0xFF71717A)
    ),
    AppThemeSpec(
        id = "MIDNIGHT_TONAL",
        name = "Graphite Studio",
        subtitle = "Neutral carbon #08080A base with subtle elevated surfaces",
        background = Color(0xFF08080A),
        surfaceLow = Color(0xFF101013),
        surfaceCard = Color(0xFF16161A),
        surfaceElevated = Color(0xFF202026),
        borderSubtle = Color(0x18FFFFFF),
        textPrimary = Color(0xFFF5F5F7),
        textSecondary = Color(0xFFA1A1AA),
        textMuted = Color(0xFF71717A)
    ),
    AppThemeSpec(
        id = "DEEP_OBSIDIAN",
        name = "Obsidian Smoke",
        subtitle = "Ultra-dark neutral slate with crisp high-contrast surfaces",
        background = Color(0xFF040406),
        surfaceLow = Color(0xFF0C0C0F),
        surfaceCard = Color(0xFF141418),
        surfaceElevated = Color(0xFF1E1E24),
        borderSubtle = Color(0x18FFFFFF),
        textPrimary = Color(0xFFF5F5F7),
        textSecondary = Color(0xFFA1A1AA),
        textMuted = Color(0xFF71717A)
    )
)

val AccentPresets: List<AccentPreset> = listOf(
    AccentPreset("Platinum", "#F5F5F7", Color(0xFFF5F5F7)),
    AccentPreset("Ice Silver", "#D4D4D8", Color(0xFFD4D4D8)),
    AccentPreset("Rose Quartz", "#FFB4C8", Color(0xFFFFB4C8)),
    AccentPreset("Sage Mint", "#9FE2BF", Color(0xFF9FE2BF)),
    AccentPreset("Warm Amber", "#FFCC99", Color(0xFFFFCC99)),
    AccentPreset("Soft Coral", "#FF9E9E", Color(0xFFFF9E9E)),
    AccentPreset("Glacier Sky", "#9EDBFF", Color(0xFF9EDBFF))
)

fun parseHexColor(hex: String, fallback: Color = DefaultIdleAccent): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex))
    }.getOrDefault(fallback)
}

fun findThemeSpec(id: String): AppThemeSpec {
    return AppThemes.firstOrNull { it.id == id } ?: AppThemes.first()
}

private val DefaultExtractedPalette = ExtractedAlbumPalette(
    accent = DefaultIdleAccent,
    containerTint = Color(0xFF121214),
    ambientTop = Color(0xFF0B0B0D),
    ambientMid = Color(0xFF040405),
    isExtracted = false
)

val LocalAppPalette = compositionLocalOf {
    AppResolvedPalette(
        theme = AppThemes.first(),
        accent = DefaultIdleAccent,
        onAccent = Color(0xFF0A0A0C),
        accentContainer = Color(0x26FFFFFF),
        miniPlayerBg = Color(0x9C111114),
        ambientTop = Color(0xFF0B0B0D),
        ambientMid = Color(0xFF040405),
        isDynamicActive = false
    )
}

data class CachedArtworkEntry(
    val imageBitmap: ImageBitmap,
    val androidBitmap: Bitmap,
    val palette: ExtractedAlbumPalette
)

/**
 * Caches decoded album artwork bitmaps alongside extracted Material You / Palette colors.
 */
object ArtworkPaletteCache {
    private val cache = object : LruCache<String, CachedArtworkEntry>(64) {}

    fun getCached(url: String): CachedArtworkEntry? {
        if (url.isBlank()) return null
        synchronized(cache) {
            return cache.get(url)
        }
    }

    suspend fun loadOrFetch(url: String, extractPalette: Boolean = true): CachedArtworkEntry? {
        if (url.isBlank()) return null
        val existing = getCached(url)
        if (existing != null) {
            if (!extractPalette || existing.palette.isExtracted) {
                return existing
            }
            return withContext(Dispatchers.Default) {
                val extracted = extractPaletteFromBitmap(existing.androidBitmap)
                val upgraded = existing.copy(palette = extracted)
                synchronized(cache) {
                    cache.put(url, upgraded)
                }
                upgraded
            }
        }

        return withContext(Dispatchers.IO) {
            val bitmap = decodeBitmapFromUrl(url) ?: return@withContext null
            val extracted = if (extractPalette) extractPaletteFromBitmap(bitmap) else DefaultExtractedPalette
            val entry = CachedArtworkEntry(
                imageBitmap = bitmap.asImageBitmap(),
                androidBitmap = bitmap,
                palette = extracted
            )
            synchronized(cache) {
                cache.put(url, entry)
            }
            entry
        }
    }

    private fun decodeDownsampledStream(bytes: ByteArray, maxDimPx: Int = 320): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        var sampleSize = 1
        val maxSide = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        while (maxSide / (sampleSize * 2) >= maxDimPx) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }

    private fun decodeBitmapFromUrl(urlString: String): Bitmap? {
        if (urlString.startsWith("content://") || urlString.startsWith("file://")) {
            return runCatching {
                com.fmmusic.client.MusicApplication.instance.contentResolver
                    .openInputStream(android.net.Uri.parse(urlString))
                    ?.use { input ->
                        val bytes = input.readBytes()
                        if (bytes.isNotEmpty()) decodeDownsampledStream(bytes, maxDimPx = 320) else null
                    }
            }.getOrNull()
        }
        var conn: HttpURLConnection? = null
        return runCatching {
            val url = URL(urlString)
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 7000
                readTimeout = 9000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android) FM-Music/1.0")
            }
            if (conn?.responseCode in 200..299) {
                conn?.inputStream?.use { input ->
                    val bytes = input.readBytes()
                    if (bytes.isNotEmpty()) decodeDownsampledStream(bytes, maxDimPx = 320) else null
                }
            } else {
                null
            }
        }.getOrNull().also {
            runCatching { conn?.disconnect() }
        }
    }

    private fun extractPaletteFromBitmap(bitmap: Bitmap): ExtractedAlbumPalette {
        val palette = Palette.from(bitmap).maximumColorCount(16).generate()
        val chosenSwatch = listOfNotNull(
            palette.mutedSwatch,
            palette.lightMutedSwatch,
            palette.vibrantSwatch,
            palette.lightVibrantSwatch,
            palette.dominantSwatch,
            palette.darkMutedSwatch,
            palette.darkVibrantSwatch
        ).firstOrNull { swatch ->
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(swatch.rgb, hsv)
            hsv[2] > 0.14f
        } ?: return DefaultExtractedPalette

        val rawAccent = Color(chosenSwatch.rgb)
        val rawAmbient = Color(
            (palette.darkMutedSwatch ?: palette.darkVibrantSwatch ?: chosenSwatch).rgb
        )

        val tonalAccent = liftToMaterialPastelAccent(rawAccent)
        val containerTint = lerp(Color(0xFF141416), tonalAccent, 0.15f)
        val darkAmbientTop = capAmbientLuminance(rawAmbient, maxValue = 0.24f)
        val darkAmbientMid = lerp(Color(0xFF000000), darkAmbientTop, 0.42f)

        return ExtractedAlbumPalette(
            accent = tonalAccent,
            containerTint = containerTint,
            ambientTop = darkAmbientTop,
            ambientMid = darkAmbientMid,
            isExtracted = true
        )
    }

    private fun liftToMaterialPastelAccent(source: Color): Color {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(source.toArgb(), hsv)
        // Soften overly neon hues into refined Material You dark-mode pastel accents
        hsv[1] = hsv[1].coerceIn(0.24f, 0.58f)
        hsv[2] = hsv[2].coerceIn(0.74f, 0.92f)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    private fun capAmbientLuminance(source: Color, maxValue: Float): Color {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(source.toArgb(), hsv)
        hsv[1] = hsv[1].coerceIn(0.20f, 0.56f)
        hsv[2] = hsv[2].coerceIn(0.11f, maxValue)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }
}

@Composable
fun DynamicThemeProvider(
    themeId: String,
    manualAccentHex: String,
    dynamicColorEnabled: Boolean,
    activeArtworkUrl: String?,
    content: @Composable () -> Unit
) {
    val themeSpec = remember(themeId) { findThemeSpec(themeId) }
    val manualAccent = remember(manualAccentHex) { parseHexColor(manualAccentHex, DefaultIdleAccent) }

    var extracted by remember { mutableStateOf(DefaultExtractedPalette) }
    LaunchedEffect(activeArtworkUrl, dynamicColorEnabled) {
        if (!dynamicColorEnabled || activeArtworkUrl.isNullOrBlank()) {
            extracted = DefaultExtractedPalette
        } else {
            val cached = ArtworkPaletteCache.getCached(activeArtworkUrl)
            if (cached != null) {
                extracted = cached.palette
            } else {
                val loaded = withContext(Dispatchers.IO) {
                    ArtworkPaletteCache.loadOrFetch(activeArtworkUrl)
                }
                extracted = loaded?.palette ?: DefaultExtractedPalette
            }
        }
    }

    val useExtracted = dynamicColorEnabled && extracted.isExtracted
    val targetAccent = if (useExtracted) extracted.accent else manualAccent
    val targetOnAccent = if (targetAccent.luminance() > 0.34f) Color(0xFF0A0A0C) else Color.White
    val targetMiniBg = when {
        themeSpec.isLiquidGlass && useExtracted -> lerp(Color(0x9E0E0E11), extracted.ambientTop, 0.38f)
        themeSpec.isLiquidGlass -> Color(0x9C111114)
        useExtracted -> extracted.containerTint
        else -> lerp(themeSpec.surfaceCard, targetAccent, 0.10f)
    }
    val targetAmbientTop = when {
        useExtracted -> extracted.ambientTop
        themeSpec.isLiquidGlass -> Color(0xFF0A0A0C)
        else -> lerp(Color(0xFF060608), targetAccent, 0.14f)
    }
    val targetAmbientMid = when {
        useExtracted -> extracted.ambientMid
        else -> themeSpec.background
    }

    val animatedAccent by animateColorAsState(targetAccent, tween(550), label = "accentColor")
    val animatedOnAccent by animateColorAsState(targetOnAccent, tween(450), label = "onAccentColor")
    val animatedMiniBg by animateColorAsState(targetMiniBg, tween(550), label = "miniPlayerBg")
    val animatedAmbientTop by animateColorAsState(targetAmbientTop, tween(650), label = "ambientTop")
    val animatedAmbientMid by animateColorAsState(targetAmbientMid, tween(650), label = "ambientMid")

    val resolved = AppResolvedPalette(
        theme = themeSpec,
        accent = animatedAccent,
        onAccent = animatedOnAccent,
        accentContainer = animatedAccent.copy(alpha = 0.18f),
        miniPlayerBg = animatedMiniBg,
        ambientTop = animatedAmbientTop,
        ambientMid = animatedAmbientMid,
        isDynamicActive = useExtracted
    )

    CompositionLocalProvider(LocalAppPalette provides resolved) {
        content()
    }
}

fun Modifier.liquidGlassSurface(
    shape: Shape,
    palette: AppResolvedPalette,
    elevated: Boolean = false
): Modifier {
    return if (palette.isLiquidGlass) {
        val baseVeil = if (elevated) Color(0x9E0D0D10) else Color(0x6E09090B)
        val topHighlight = if (elevated) Color(0x28FFFFFF) else Color(0x1CFFFFFF)
        val midClear = if (elevated) Color(0x09FFFFFF) else Color(0x06FFFFFF)
        val bottomSpecular = if (elevated) Color(0x18FFFFFF) else Color(0x12FFFFFF)
        val artworkGlow = if (palette.isDynamicActive && elevated) {
            palette.accent.copy(alpha = 0.08f)
        } else {
            Color.Transparent
        }
        this
            .clip(shape)
            .background(baseVeil, shape = shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(topHighlight, midClear, bottomSpecular)
                ),
                shape = shape
            )
            .background(artworkGlow, shape = shape)
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        if (elevated) Color(0xBAFFFFFF) else Color(0x88FFFFFF),
                        Color(0x20FFFFFF),
                        Color(0x14FFFFFF),
                        if (elevated) Color(0x70FFFFFF) else Color(0x48FFFFFF)
                    )
                ),
                shape = shape
            )
    } else {
        this
            .clip(shape)
            .background(if (elevated) palette.surfaceElevated else palette.surfaceCard, shape = shape)
            .border(1.dp, palette.borderSubtle, shape = shape)
    }
}

data class LyricsThemeSpec(
    val id: String,
    val label: String,
    val isGlassRim: Boolean,
    val fontFamily: FontFamily,
    val useAccentGlow: Boolean,
    val activeTextSizeSp: Int,
    val inactiveOpacityFar: Float,
    val containerBrushColors: (AppResolvedPalette) -> List<Color>,
    val borderColor: (AppResolvedPalette) -> Color,
    val activePillColor: (AppResolvedPalette) -> Color,
    val activeTextColor: (AppResolvedPalette) -> Color,
    val timestampActiveColor: (AppResolvedPalette) -> Color
)

val LyricsThemes: List<LyricsThemeSpec> = listOf(
    LyricsThemeSpec(
        id = "LIQUID_GLASS",
        label = "Liquid",
        isGlassRim = true,
        fontFamily = FontFamily.SansSerif,
        useAccentGlow = true,
        activeTextSizeSp = 21,
        inactiveOpacityFar = 0.28f,
        containerBrushColors = { listOf(Color(0x32FFFFFF), Color(0x14FFFFFF)) },
        borderColor = { Color(0x68FFFFFF) },
        activePillColor = { Color(0x2EFFFFFF) },
        activeTextColor = { Color.White },
        timestampActiveColor = { Color.White.copy(alpha = 0.9f) }
    ),
    LyricsThemeSpec(
        id = "AMBIENT_GLOW",
        label = "Dynamic",
        isGlassRim = false,
        fontFamily = FontFamily.SansSerif,
        useAccentGlow = true,
        activeTextSizeSp = 20,
        inactiveOpacityFar = 0.30f,
        containerBrushColors = { p -> listOf(p.ambientTop.copy(alpha = 0.55f), Color(0x38000000)) },
        borderColor = { p -> p.accent.copy(alpha = 0.28f) },
        activePillColor = { p -> p.accentContainer },
        activeTextColor = { Color.White },
        timestampActiveColor = { p -> p.accent }
    ),
    LyricsThemeSpec(
        id = "KARAOKE",
        label = "Karaoke",
        isGlassRim = true,
        fontFamily = FontFamily.SansSerif,
        useAccentGlow = true,
        activeTextSizeSp = 23,
        inactiveOpacityFar = 0.22f,
        containerBrushColors = { p -> listOf(p.accent.copy(alpha = 0.16f), Color(0x6006070B)) },
        borderColor = { p -> p.accent.copy(alpha = 0.45f) },
        activePillColor = { p -> p.accent.copy(alpha = 0.26f) },
        activeTextColor = { p -> lerp(Color.White, p.accent, 0.28f) },
        timestampActiveColor = { p -> p.accent }
    ),
    LyricsThemeSpec(
        id = "AMOLED",
        label = "AMOLED",
        isGlassRim = false,
        fontFamily = FontFamily.SansSerif,
        useAccentGlow = false,
        activeTextSizeSp = 20,
        inactiveOpacityFar = 0.24f,
        containerBrushColors = { listOf(Color(0xFF000000), Color(0xFF050507)) },
        borderColor = { Color(0x22FFFFFF) },
        activePillColor = { Color(0x1CFFFFFF) },
        activeTextColor = { Color.White },
        timestampActiveColor = { p -> p.accent }
    ),
    LyricsThemeSpec(
        id = "EDITORIAL",
        label = "Serif",
        isGlassRim = false,
        fontFamily = FontFamily.Serif,
        useAccentGlow = false,
        activeTextSizeSp = 21,
        inactiveOpacityFar = 0.32f,
        containerBrushColors = { listOf(Color(0xE016110D), Color(0xE00C0907)) },
        borderColor = { Color(0x38FFD699) },
        activePillColor = { Color(0x26FFD699) },
        activeTextColor = { Color(0xFFFFF4E0) },
        timestampActiveColor = { Color(0xFFFFD699) }
    )
)

fun findLyricsThemeSpec(id: String): LyricsThemeSpec {
    return LyricsThemes.firstOrNull { it.id == id } ?: LyricsThemes.first()
}

@Composable
fun TrackArtworkImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    fallbackTint: Color? = null
) {
    val palette = LocalAppPalette.current
    val shape = RoundedCornerShape(cornerRadius)
    var bitmap by remember(url) {
        mutableStateOf(ArtworkPaletteCache.getCached(url)?.imageBitmap)
    }

    LaunchedEffect(url) {
        if (url.isNotBlank() && bitmap == null) {
            bitmap = ArtworkPaletteCache.loadOrFetch(url, extractPalette = false)?.imageBitmap
        }
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        palette.surfaceElevated,
                        palette.surfaceCard
                    )
                )
            )
            .border(1.dp, palette.borderSubtle, shape),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            MusicNoteLogo(
                modifier = Modifier.size(26.dp),
                tint = (fallbackTint ?: palette.accent).copy(alpha = 0.55f)
            )
        }
    }
}

data class EqPresetSpec(
    val name: String,
    val bandsDb: List<Float> // 5 bands: 60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz
)

val EqualizerPresets: List<EqPresetSpec> = listOf(
    EqPresetSpec("Flat", listOf(0f, 0f, 0f, 0f, 0f)),
    EqPresetSpec("Bass Boost", listOf(6.5f, 4.0f, 0.5f, 1.0f, 2.0f)),
    EqPresetSpec("Vocal Focus", listOf(-2.0f, 1.0f, 4.5f, 4.0f, 1.5f)),
    EqPresetSpec("Late Night", listOf(2.5f, 2.0f, 1.5f, -1.0f, -2.5f)),
    EqPresetSpec("Crisp Studio", listOf(3.0f, 0.5f, -1.0f, 3.5f, 5.0f))
)

/**
 * Lightweight audio equalizer wrapper bound to ExoPlayer's audioSessionId.
 * Safe no-op on emulators or devices that disallow AudioEffect binding.
 */
object MusicEqualizerController {
    val bandLabels = listOf("60Hz", "230Hz", "910Hz", "3.6k", "14k")
    var selectedPresetName by mutableStateOf("Flat")
        private set
    val bandGainsDb = mutableStateListOf(0f, 0f, 0f, 0f, 0f)
    var isAttachedToHardware by mutableStateOf(false)
        private set

    private var equalizer: Equalizer? = null
    private var attachedSessionId: Int = -1

    fun ensureAttached(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == attachedSessionId) return
        runCatching {
            equalizer?.release()
            val eq = Equalizer(0, audioSessionId).apply { enabled = true }
            equalizer = eq
            attachedSessionId = audioSessionId
            isAttachedToHardware = true
            applyBandsToHardware()
        }.onFailure {
            isAttachedToHardware = false
        }
    }

    fun selectPreset(preset: EqPresetSpec) {
        selectedPresetName = preset.name
        preset.bandsDb.forEachIndexed { idx, value ->
            if (idx < bandGainsDb.size) bandGainsDb[idx] = value
        }
        applyBandsToHardware()
    }

    fun setBandGainDb(index: Int, db: Float) {
        if (index !in 0 until bandGainsDb.size) return
        selectedPresetName = "Custom"
        bandGainsDb[index] = db.coerceIn(-12f, 12f)
        applyBandsToHardware()
    }

    private fun applyBandsToHardware() {
        val eq = equalizer ?: return
        runCatching {
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val numBands = eq.numberOfBands.toInt().coerceAtMost(bandGainsDb.size)
            for (i in 0 until numBands) {
                val targetMb = (bandGainsDb[i] * 100f).toInt().coerceIn(minMb, maxMb).toShort()
                eq.setBandLevel(i.toShort(), targetMb)
            }
        }
    }
}

/**
 * Produces synchronized timeline lyric/section markers derived from track metadata & duration
 * so interactive tap-to-seek and live active-line tracking always work seamlessly.
 */
fun buildSyncedLyrics(track: MusicTrack, totalDurationMs: Long): List<SyncedLyricLine> {
    val safeDuration = totalDurationMs.coerceAtLeast(track.durationSeconds * 1000L).coerceAtLeast(180_000L)
    if (track.lyrics.isNotEmpty()) {
        val count = track.lyrics.size.coerceAtLeast(1)
        val step = (safeDuration * 0.90f / count).toLong().coerceAtLeast(3500L)
        return track.lyrics.mapIndexed { index, line ->
            SyncedLyricLine(timestampMs = (index * step).coerceAtMost(safeDuration - 1000L), text = line)
        }
    }
    return emptyList()
}
