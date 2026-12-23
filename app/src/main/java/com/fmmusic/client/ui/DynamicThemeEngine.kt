package com.fmmusic.client.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import com.fmmusic.client.model.MusicTrack
import com.fmmusic.client.model.SyncedLyricLine
import com.fmmusic.client.network.SharedNetworkClient
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

@Immutable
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

@Immutable
data class ExtractedAlbumPalette(
    val accent: Color,
    val containerTint: Color,
    val ambientTop: Color,
    val ambientMid: Color,
    val isExtracted: Boolean
)

@Immutable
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
    ),
    AppThemeSpec(
        id = "MIDNIGHT_LIME",
        name = "Midnight Lime",
        subtitle = "Obsidian studio glass with electric chartreuse highlights",
        background = Color(0xFF0B0B10),
        surfaceLow = Color(0xFF121513),
        surfaceCard = Color(0xFF181E1A),
        surfaceElevated = Color(0xFF212B24),
        borderSubtle = Color(0x20B9F36A),
        textPrimary = Color(0xFFF5F5F7),
        textSecondary = Color(0xFFB4BEB6),
        textMuted = Color(0xFF77827A)
    ),
    AppThemeSpec(
        id = "AURORA_CYAN",
        name = "Aurora Glass",
        subtitle = "Deep twilight slate glass with glacier cyan",
        background = Color(0xFF07101F),
        surfaceLow = Color(0xFF0C172B),
        surfaceCard = Color(0xFF10223A),
        surfaceElevated = Color(0xFF172E4E),
        borderSubtle = Color(0x2438BDF8),
        textPrimary = Color(0xFFF5F9FF),
        textSecondary = Color(0xFFA7C4DF),
        textMuted = Color(0xFF6B8BAE)
    ),
    AppThemeSpec(
        id = "OBSIDIAN_ROSE",
        name = "Velvet Rose",
        subtitle = "Smoked plum glass with warm rose-coral highlights",
        background = Color(0xFF120B12),
        surfaceLow = Color(0xFF1B101B),
        surfaceCard = Color(0xFF261522),
        surfaceElevated = Color(0xFF331C2E),
        borderSubtle = Color(0x24FB7185),
        textPrimary = Color(0xFFFFF5F7),
        textSecondary = Color(0xFFDAB4BE),
        textMuted = Color(0xFF9E7784)
    ),
    AppThemeSpec(
        id = "AMBER_VINYL",
        name = "Amber Vinyl",
        subtitle = "Warm espresso studio glass with golden amber tone",
        background = Color(0xFF120F0B),
        surfaceLow = Color(0xFF1B1610),
        surfaceCard = Color(0xFF251E15),
        surfaceElevated = Color(0xFF31281B),
        borderSubtle = Color(0x24FBBF24),
        textPrimary = Color(0xFFFFFAF0),
        textSecondary = Color(0xFFD6C5AA),
        textMuted = Color(0xFF9C8A70)
    )
)

val AccentPresets: List<AccentPreset> = listOf(
    AccentPreset("Platinum", "#F5F5F7", Color(0xFFF5F5F7)),
    AccentPreset("Ice Silver", "#D4D4D8", Color(0xFFD4D4D8)),
    AccentPreset("Rose Quartz", "#FFB4C8", Color(0xFFFFB4C8)),
    AccentPreset("Sage Mint", "#9FE2BF", Color(0xFF9FE2BF)),
    AccentPreset("YouTube Red", "#FF0000", Color(0xFFFF0000)),
    AccentPreset("Electric Lime", "#B9F36A", Color(0xFFB9F36A)),
    AccentPreset("Apple Azure", "#007AFF", Color(0xFF007AFF)),
    AccentPreset("Royal Purple", "#8B5CF6", Color(0xFF8B5CF6)),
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

private val DefaultResolvedPalette = AppResolvedPalette(
    theme = AppThemes.first(),
    accent = DefaultIdleAccent,
    onAccent = Color(0xFF0A0A0C),
    accentContainer = Color(0x26FFFFFF),
    miniPlayerBg = Color(0x9C111114),
    ambientTop = Color(0xFF0B0B0D),
    ambientMid = Color(0xFF040405),
    isDynamicActive = false
)

val LocalAppPalette = compositionLocalOf { DefaultResolvedPalette }

val LocalDynamicPalette = compositionLocalOf { DefaultResolvedPalette }

data class CachedArtworkEntry(
    val imageBitmap: ImageBitmap,
    val androidBitmap: Bitmap,
    val palette: ExtractedAlbumPalette,
    val decodedMaxDim: Int = 200
)

/**
 * Caches decoded album artwork bitmaps alongside extracted Material You / Palette colors.
 */
object ArtworkPaletteCache {
    private val maxMemoryKb = minOf(
        32 * 1024,
        (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceAtLeast(8 * 1024)
    )
    private val cache = object : LruCache<String, CachedArtworkEntry>(maxMemoryKb) {
        override fun sizeOf(key: String, value: CachedArtworkEntry): Int {
            return (value.androidBitmap.allocationByteCount / 1024).coerceAtLeast(1)
        }
    }
    private val networkSemaphore = Semaphore(6)
    private val artHttpClient: HttpClient get() = SharedNetworkClient.httpClient
    private const val MAX_DISK_CACHE_BYTES = 24L * 1024L * 1024L
    private const val MAX_DISK_CACHE_FILES = 350
    private val lastTrimCheckAtMs = AtomicLong(0L)
    private val trimScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun scheduleDiskCacheTrim(dir: File?) {
        dir ?: return
        val now = System.currentTimeMillis()
        val prev = lastTrimCheckAtMs.get()
        if (now - prev < 30_000L || !lastTrimCheckAtMs.compareAndSet(prev, now)) {
            return
        }
        trimScope.launch {
            runCatching {
                val files = dir.listFiles { f -> f.isFile }?.toMutableList() ?: return@runCatching
                var totalBytes = files.sumOf { it.length() }
                if (files.size <= MAX_DISK_CACHE_FILES && totalBytes <= MAX_DISK_CACHE_BYTES) {
                    return@runCatching
                }
                files.sortBy { it.lastModified() }
                var remainingCount = files.size
                for (f in files) {
                    if (remainingCount <= MAX_DISK_CACHE_FILES && totalBytes <= MAX_DISK_CACHE_BYTES) break
                    val len = f.length()
                    if (f.delete()) {
                        totalBytes -= len
                        remainingCount -= 1
                    }
                }
            }
        }
    }

    private fun diskFileForUrl(url: String): File? {
        return runCatching {
            val dir = File(com.fmmusic.client.MusicApplication.instance.cacheDir, "artwork_thumbs")
            if (!dir.exists()) dir.mkdirs()
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(url.toByteArray(Charsets.UTF_8))
                .take(16)
                .joinToString("") { "%02x".format(it) }
            File(dir, "$digest.img")
        }.getOrNull()
    }

    fun getCached(url: String, minDimPx: Int = 0): CachedArtworkEntry? {
        if (url.isBlank()) return null
        synchronized(cache) {
            val hit = cache.get(url) ?: return null
            if (minDimPx > 0 && hit.decodedMaxDim < minDimPx &&
                hit.androidBitmap.width < minDimPx && hit.androidBitmap.height < minDimPx
            ) {
                return null
            }
            return hit
        }
    }

    suspend fun loadOrFetch(
        url: String,
        extractPalette: Boolean = true,
        maxDimPx: Int = 200
    ): CachedArtworkEntry? {
        if (url.isBlank()) return null
        val existingAny = synchronized(cache) { cache.get(url) }
        val existingMatchesRes = existingAny != null && (
            existingAny.decodedMaxDim >= maxDimPx ||
                existingAny.androidBitmap.width >= maxDimPx ||
                existingAny.androidBitmap.height >= maxDimPx
            )
        if (existingMatchesRes && existingAny != null) {
            if (!extractPalette || existingAny.palette.isExtracted) {
                return existingAny
            }
            return withContext(Dispatchers.Default) {
                val extracted = extractPaletteFromBitmap(existingAny.androidBitmap)
                val upgraded = existingAny.copy(palette = extracted)
                synchronized(cache) {
                    cache.put(url, upgraded)
                }
                upgraded
            }
        }

        return withContext(Dispatchers.IO) {
            val bitmap = decodeBitmapFromUrl(url, maxDimPx = maxDimPx) ?: return@withContext existingAny
            val extracted = if (existingAny?.palette?.isExtracted == true) {
                existingAny.palette
            } else if (extractPalette) {
                extractPaletteFromBitmap(bitmap)
            } else {
                DefaultExtractedPalette
            }
            val entry = CachedArtworkEntry(
                imageBitmap = bitmap.asImageBitmap(),
                androidBitmap = bitmap,
                palette = extracted,
                decodedMaxDim = maxDimPx
            )
            synchronized(cache) {
                cache.put(url, entry)
            }
            entry
        }
    }

    suspend fun prefetchThumbnails(urls: List<String>) {
        if (urls.isEmpty()) return
        withContext(Dispatchers.IO) {
            for (url in urls) {
                if (url.isBlank() || getCached(url) != null) continue
                loadOrFetch(url, extractPalette = false, maxDimPx = 200)
            }
        }
    }

    private fun decodeDownsampledStream(bytes: ByteArray, maxDimPx: Int = 200): Bitmap? {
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

    private fun decodeDownsampledFile(filePath: String, maxDimPx: Int = 200): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(filePath, boundsOpts)
        val maxSide = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        if (maxSide <= 0) return null
        var sampleSize = 1
        while (maxSide / (sampleSize * 2) >= maxDimPx) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeFile(filePath, decodeOpts)
    }

    private suspend fun decodeBitmapFromUrl(urlString: String, maxDimPx: Int = 200): Bitmap? {
        if (urlString.startsWith("file://")) {
            val path = android.net.Uri.parse(urlString).path
            if (!path.isNullOrBlank()) {
                return runCatching { decodeDownsampledFile(path, maxDimPx = maxDimPx) }.getOrNull()
            }
        }
        if (urlString.startsWith("content://") || urlString.startsWith("file://")) {
            return runCatching {
                val resolver = com.fmmusic.client.MusicApplication.instance.contentResolver
                val uri = android.net.Uri.parse(urlString)
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { input ->
                    BitmapFactory.decodeStream(input, null, boundsOpts)
                }
                val maxSide = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
                if (maxSide > 0) {
                    var sampleSize = 1
                    while (maxSide / (sampleSize * 2) >= maxDimPx) {
                        sampleSize *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    resolver.openInputStream(uri)?.use { input ->
                        BitmapFactory.decodeStream(input, null, decodeOpts)
                    }
                } else {
                    resolver.openInputStream(uri)?.use { input ->
                        val bytes = input.readBytes()
                        if (bytes.isNotEmpty()) decodeDownsampledStream(bytes, maxDimPx = maxDimPx) else null
                    }
                }
            }.getOrNull()
        }

        val cachedDisk = diskFileForUrl(urlString)
        if (cachedDisk != null && cachedDisk.exists() && cachedDisk.length() > 128L) {
            runCatching {
                val bmp = decodeDownsampledFile(cachedDisk.path, maxDimPx = maxDimPx)
                if (bmp != null) {
                    val now = System.currentTimeMillis()
                    if (now - cachedDisk.lastModified() > 3_600_000L) {
                        runCatching { cachedDisk.setLastModified(now) }
                    }
                    return bmp
                }
            }
        }

        return networkSemaphore.withPermit {
            runCatching {
                val resp = artHttpClient.get(urlString) {
                    header("User-Agent", "Mozilla/5.0 (Android) FM-Music/1.0")
                }
                if (!resp.status.isSuccess()) return@withPermit null
                val bytes = resp.body<ByteArray>()
                if (bytes.isEmpty()) return@withPermit null
                cachedDisk?.let { file ->
                    runCatching {
                        val tmpFile = File(file.parentFile, "${file.name}.${Thread.currentThread().id}.tmp")
                        tmpFile.writeBytes(bytes)
                        if (!tmpFile.renameTo(file)) {
                            file.writeBytes(bytes)
                            tmpFile.delete()
                        }
                        scheduleDiskCacheTrim(file.parentFile)
                    }
                }
                decodeDownsampledStream(bytes, maxDimPx = maxDimPx)
            }.getOrNull()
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
            if (cached != null && cached.palette.isExtracted) {
                extracted = cached.palette
            } else {
                val loaded = withContext(Dispatchers.IO) {
                    ArtworkPaletteCache.loadOrFetch(activeArtworkUrl, extractPalette = true)
                }
                extracted = loaded?.palette ?: DefaultExtractedPalette
            }
        }
    }

    val staticPalette = remember(themeSpec, manualAccent) {
        val manualOnAccent = if (manualAccent.luminance() > 0.34f) Color(0xFF0A0A0C) else Color.White
        AppResolvedPalette(
            theme = themeSpec,
            accent = manualAccent,
            onAccent = manualOnAccent,
            accentContainer = manualAccent.copy(alpha = 0.18f),
            miniPlayerBg = if (themeSpec.isLiquidGlass) Color(0xA4111114) else lerp(themeSpec.surfaceCard, manualAccent, 0.10f),
            ambientTop = if (themeSpec.isLiquidGlass) Color(0xFF0A0A0C) else lerp(Color(0xFF060608), manualAccent, 0.14f),
            ambientMid = themeSpec.background,
            isDynamicActive = false
        )
    }

    val useExtracted = dynamicColorEnabled && extracted.isExtracted
    val targetAccent = if (useExtracted) extracted.accent else manualAccent
    val resolved = remember(themeSpec, targetAccent, useExtracted, extracted) {
        val targetOnAccent = if (targetAccent.luminance() > 0.34f) Color(0xFF0A0A0C) else Color.White
        val targetMiniBg = when {
            themeSpec.isLiquidGlass && useExtracted -> lerp(Color(0xA60E0E11), extracted.ambientTop, 0.38f)
            themeSpec.isLiquidGlass -> Color(0xA4111114)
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
        AppResolvedPalette(
            theme = themeSpec,
            accent = targetAccent,
            onAccent = targetOnAccent,
            accentContainer = targetAccent.copy(alpha = 0.18f),
            miniPlayerBg = targetMiniBg,
            ambientTop = targetAmbientTop,
            ambientMid = targetAmbientMid,
            isDynamicActive = useExtracted
        )
    }

    CompositionLocalProvider(
        LocalAppPalette provides staticPalette,
        LocalDynamicPalette provides resolved
    ) {
        content()
    }
}

private val LiquidGlassElevatedTopHighlight = Brush.verticalGradient(
    colors = listOf(Color(0x28FFFFFF), Color(0x06FFFFFF), Color(0x14FFFFFF))
)
private val LiquidGlassStandardTopHighlight = Brush.verticalGradient(
    colors = listOf(Color(0x1AFFFFFF), Color(0x04FFFFFF), Color(0x0EFFFFFF))
)

fun Modifier.liquidGlassSurface(
    shape: Shape,
    palette: AppResolvedPalette,
    elevated: Boolean = false
): Modifier {
    return if (palette.isLiquidGlass) {
        val baseVeil = if (elevated) Color(0xA40D0D10) else Color(0x7409090B)
        val sheen = if (elevated) LiquidGlassElevatedTopHighlight else LiquidGlassStandardTopHighlight
        val borderColor = if (elevated) Color(0x5AFFFFFF) else Color(0x38FFFFFF)
        this
            .clip(shape)
            .background(baseVeil, shape = shape)
            .background(sheen, shape = shape)
            .border(width = 1.dp, color = borderColor, shape = shape)
    } else {
        this
            .clip(shape)
            .background(if (elevated) palette.surfaceElevated else palette.surfaceCard, shape = shape)
            .border(1.dp, palette.borderSubtle, shape = shape)
    }
}

@Immutable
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
fun Modifier.springClickable(
    pressedScale: Float = 0.95f,
    haptic: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = 0.64f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "springPress"
    )
    val hapticFeedback = if (haptic) LocalHapticFeedback.current else null
    return this
        .drawWithContent {
            val s = scaleState.value
            if (s >= 0.999f) {
                drawContent()
            } else {
                scale(scaleX = s, scaleY = s) {
                    this@drawWithContent.drawContent()
                }
            }
        }
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            enabled = enabled
        ) {
            hapticFeedback?.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
}

private val StaticArtworkPlaceholderBg = Color(0xFF151519)
private val StaticArtworkBorder = Color(0x1EFFFFFF)

@Composable
fun TrackArtworkImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    fallbackTint: Color? = null,
    showBorder: Boolean = true,
    preferredMaxDimPx: Int = 200
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    var bitmap by remember(url, preferredMaxDimPx) {
        mutableStateOf(ArtworkPaletteCache.getCached(url, minDimPx = preferredMaxDimPx)?.imageBitmap)
    }

    LaunchedEffect(url, preferredMaxDimPx) {
        if (url.isNotBlank() && bitmap == null) {
            bitmap = ArtworkPaletteCache.loadOrFetch(
                url = url,
                extractPalette = false,
                maxDimPx = preferredMaxDimPx
            )?.imageBitmap
        }
    }

    val loaded = bitmap
    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (loaded == null) {
                    Modifier.background(StaticArtworkPlaceholderBg)
                } else {
                    Modifier
                }
            )
            .then(
                if (showBorder) Modifier.border(1.dp, StaticArtworkBorder, shape) else Modifier
            ),
        contentAlignment = Alignment.Center
    ) {
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Low,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            MusicNoteLogo(
                modifier = Modifier.size(26.dp),
                tint = (fallbackTint ?: DefaultIdleAccent).copy(alpha = 0.55f)
            )
        }
    }
}

@Immutable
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
    var isEnabled by mutableStateOf(true)
            private set
    var selectedPresetName by mutableStateOf("Flat")
        private set
    val bandGainsDb = mutableStateListOf(0f, 0f, 0f, 0f, 0f)
    val customPresets = mutableStateListOf<EqPresetSpec>()
    var isAttachedToHardware by mutableStateOf(false)
        private set
    var loudnessNormalizationEnabled by mutableStateOf(true)
        private set

    private const val PREF_EQ_ENABLED = "eq_enabled_v1"
    private const val PREF_EQ_PRESET = "eq_preset_v1"
    private const val PREF_EQ_BANDS = "eq_bands_v1"
    private const val PREF_CUSTOM_EQ_PRESETS = "eq_custom_presets_v1"
    private const val PREF_LOUDNESS_NORM = "loudness_norm_v1"

    private val eqScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var appContext: Context? = null
    private var equalizer: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var attachedLoudnessSessionId: Int = -1
    private var attachedSessionId: Int = -1
    private var latestAudioSessionId: Int = -1
    private val failedSessionIds = mutableSetOf<Int>()
    private val failedLoudnessSessionIds = mutableSetOf<Int>()

    private fun isFlatCurve(): Boolean =
        bandGainsDb.all { kotlin.math.abs(it) < 0.05f }

    private fun shouldAttachHardware(): Boolean = isEnabled && !isFlatCurve()

    fun initFromPrefs(context: Context) {
        appContext = context.applicationContext
        val prefs = appContext?.getSharedPreferences("fm_music_prefs", Context.MODE_PRIVATE) ?: return
        isEnabled = prefs.getBoolean(PREF_EQ_ENABLED, true)
        selectedPresetName = prefs.getString(PREF_EQ_PRESET, "Flat") ?: "Flat"
        loudnessNormalizationEnabled = prefs.getBoolean(PREF_LOUDNESS_NORM, true)
        val rawBands = prefs.getString(PREF_EQ_BANDS, null)
        if (!rawBands.isNullOrBlank()) {
            val parts = rawBands.split(",")
            for (i in 0 until bandGainsDb.size) {
                val parsed = parts.getOrNull(i)?.toFloatOrNull()
                if (parsed != null) {
                    bandGainsDb[i] = parsed.coerceIn(-12f, 12f)
                }
            }
        }
        customPresets.clear()
        val rawCustom = prefs.getString(PREF_CUSTOM_EQ_PRESETS, null)
        if (!rawCustom.isNullOrBlank()) {
            runCatching {
                val arr = org.json.JSONArray(rawCustom)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val pName = obj.optString("name", "").trim()
                    val bArr = obj.optJSONArray("bands") ?: continue
                    if (pName.isNotBlank() && bArr.length() == bandGainsDb.size) {
                        val bands = List(bandGainsDb.size) { idx ->
                            bArr.optDouble(idx, 0.0).toFloat().coerceIn(-12f, 12f)
                        }
                        customPresets.add(EqPresetSpec(pName, bands))
                    }
                }
            }
        }
    }

    private fun persistSettings() {
        val prefs = appContext?.getSharedPreferences("fm_music_prefs", Context.MODE_PRIVATE) ?: return
        val customArr = org.json.JSONArray().apply {
            customPresets.forEach { preset ->
                put(org.json.JSONObject().apply {
                    put("name", preset.name)
                    put("bands", org.json.JSONArray().apply { preset.bandsDb.forEach { put(it.toDouble()) } })
                })
            }
        }
        prefs.edit()
            .putBoolean(PREF_EQ_ENABLED, isEnabled)
            .putString(PREF_EQ_PRESET, selectedPresetName)
            .putString(PREF_EQ_BANDS, bandGainsDb.joinToString(",") { "%.2f".format(java.util.Locale.US, it) })
            .putString(PREF_CUSTOM_EQ_PRESETS, customArr.toString())
            .putBoolean(PREF_LOUDNESS_NORM, loudnessNormalizationEnabled)
            .apply()
    }

    fun saveCustomPreset(rawName: String): Boolean {
        val clean = rawName.trim()
        if (clean.isBlank()) return false
        if (EqualizerPresets.any { it.name.equals(clean, ignoreCase = true) }) return false
        val spec = EqPresetSpec(clean, bandGainsDb.toList())
        customPresets.removeAll { it.name.equals(clean, ignoreCase = true) }
        customPresets.add(spec)
        selectedPresetName = clean
        isEnabled = true
        persistSettings()
        return true
    }

    fun deleteCustomPreset(name: String) {
        customPresets.removeAll { it.name.equals(name, ignoreCase = true) }
        if (selectedPresetName.equals(name, ignoreCase = true)) {
            selectedPresetName = "Custom"
        }
        persistSettings()
    }

    fun onAudioSessionChanged(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        latestAudioSessionId = audioSessionId
        if (shouldAttachHardware()) {
            ensureAttached(audioSessionId)
        }
        eqScope.launch {
            syncLoudnessInternal(audioSessionId)
        }
    }

    fun setLoudnessNormalization(enabled: Boolean) {
        loudnessNormalizationEnabled = enabled
        persistSettings()
        val sessionId = latestAudioSessionId
        eqScope.launch {
            if (!enabled) {
                releaseLoudnessEnhancer()
            } else if (sessionId > 0) {
                syncLoudnessInternal(sessionId)
            }
        }
    }

    fun ensureAttached(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        latestAudioSessionId = audioSessionId
        if (!shouldAttachHardware() || audioSessionId == attachedSessionId || failedSessionIds.contains(audioSessionId)) {
            return
        }
        val gainsSnapshot = bandGainsDb.toList()
        eqScope.launch {
            attachAndApplyInternal(audioSessionId, gainsSnapshot)
        }
    }

    fun setEqEnabled(enabled: Boolean) {
        isEnabled = enabled
        persistSettings()
        val gainsSnapshot = bandGainsDb.toList()
        val sessionId = latestAudioSessionId
        val active = shouldAttachHardware()
        eqScope.launch {
            if (!active) {
                releaseHardwareEqualizer()
            } else if (sessionId > 0) {
                if (attachedSessionId != sessionId) {
                    attachAndApplyInternal(sessionId, gainsSnapshot)
                } else {
                    applyGainsSynchronized(gainsSnapshot)
                }
            }
        }
    }

    fun selectPreset(preset: EqPresetSpec) {
        selectedPresetName = preset.name
        preset.bandsDb.forEachIndexed { idx, value ->
            if (idx < bandGainsDb.size) bandGainsDb[idx] = value
        }
        if (preset.name != "Flat" && !isEnabled) {
            isEnabled = true
        }
        persistSettings()
        val active = shouldAttachHardware()
        val gainsSnapshot = bandGainsDb.toList()
        val sessionId = latestAudioSessionId
        eqScope.launch {
            if (!active) {
                releaseHardwareEqualizer()
            } else if (sessionId > 0) {
                if (attachedSessionId != sessionId) {
                    attachAndApplyInternal(sessionId, gainsSnapshot)
                } else {
                    applyGainsSynchronized(gainsSnapshot)
                }
            }
        }
    }

    fun setBandGainDb(index: Int, db: Float) {
        if (index !in 0 until bandGainsDb.size) return
        selectedPresetName = "Custom"
        bandGainsDb[index] = db.coerceIn(-12f, 12f)
        if (!isEnabled && !isFlatCurve()) {
            isEnabled = true
        }
        persistSettings()
        val gainsSnapshot = bandGainsDb.toList()
        val sessionId = latestAudioSessionId
        val active = shouldAttachHardware()
        eqScope.launch {
            if (!active) {
                releaseHardwareEqualizer()
            } else if (sessionId > 0) {
                if (attachedSessionId != sessionId) {
                    attachAndApplyInternal(sessionId, gainsSnapshot)
                } else {
                    applyGainsSynchronized(gainsSnapshot)
                }
            }
        }
    }

    fun release() {
        latestAudioSessionId = -1
        eqScope.launch {
            releaseHardwareEqualizer()
            releaseLoudnessEnhancer()
        }
    }

    @Synchronized
    private fun syncLoudnessInternal(audioSessionId: Int) {
        if (!loudnessNormalizationEnabled) {
            releaseLoudnessEnhancer()
            return
        }
        if (audioSessionId <= 0 || failedLoudnessSessionIds.contains(audioSessionId)) return
        if (attachedLoudnessSessionId != audioSessionId || loudnessEnhancer == null) {
            runCatching {
                loudnessEnhancer?.enabled = false
                loudnessEnhancer?.release()
            }
            loudnessEnhancer = null
            attachedLoudnessSessionId = -1
            runCatching {
                val enhancer = LoudnessEnhancer(audioSessionId).apply {
                    setTargetGain(350)
                    enabled = true
                }
                loudnessEnhancer = enhancer
                attachedLoudnessSessionId = audioSessionId
            }.onFailure {
                failedLoudnessSessionIds.add(audioSessionId)
                loudnessEnhancer = null
                attachedLoudnessSessionId = -1
            }
        } else {
            runCatching {
                loudnessEnhancer?.setTargetGain(350)
                loudnessEnhancer?.enabled = true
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

    @Synchronized
    private fun attachAndApplyInternal(audioSessionId: Int, gains: List<Float>) {
        if (audioSessionId <= 0 || failedSessionIds.contains(audioSessionId) || !shouldAttachHardware()) return
        if (attachedSessionId != audioSessionId || equalizer == null) {
            runCatching {
                equalizer?.enabled = false
                equalizer?.release()
            }
            equalizer = null
            attachedSessionId = -1
            runCatching {
                val eq = Equalizer(0, audioSessionId).apply { enabled = true }
                equalizer = eq
                attachedSessionId = audioSessionId
                mainScope.launch {
                    isAttachedToHardware = true
                }
            }.onFailure {
                failedSessionIds.add(audioSessionId)
                equalizer = null
                attachedSessionId = -1
                mainScope.launch {
                    isAttachedToHardware = false
                }
                return
            }
        }
        applyGainsSynchronized(gains)
    }

    @Synchronized
    private fun releaseHardwareEqualizer() {
        runCatching {
            equalizer?.enabled = false
            equalizer?.release()
        }
        equalizer = null
        attachedSessionId = -1
        mainScope.launch {
            isAttachedToHardware = false
        }
    }

    @Synchronized
    private fun applyGainsSynchronized(gains: List<Float>) {
        val eq = equalizer ?: return
        runCatching {
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val numBands = eq.numberOfBands.toInt().coerceAtMost(gains.size)
            for (i in 0 until numBands) {
                val targetMb = (gains[i] * 100f).toInt().coerceIn(minMb, maxMb).toShort()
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
