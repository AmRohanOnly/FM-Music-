package com.fmmusic.client.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.net.Uri
import android.os.Build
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
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.palette.graphics.Palette
import com.fmmusic.client.model.AppFontOption
import com.fmmusic.client.model.DensityScalePref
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
import java.util.concurrent.ConcurrentHashMap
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
    val textMuted: Color,
    val isLight: Boolean = false,
    val defaultAccent: Color = DefaultIdleAccent
) {
    val isExpressive: Boolean get() = id == "SOFT_CHARCOAL"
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
    val isExpressive: Boolean get() = theme.isExpressive
    val isLight: Boolean get() = theme.isLight
}

val FmSnappySpringFloat = spring<Float>(dampingRatio = 0.8f, stiffness = 400f)
val FmSnappySpringIntOffset = spring<IntOffset>(dampingRatio = 0.8f, stiffness = 400f)
val FmTabularNumberStyle = TextStyle(fontFeatureSettings = "tnum")

val DefaultIdleAccent = Color(0xFFF5F5F7)

val AppThemes: List<AppThemeSpec> = listOf(
    AppThemeSpec(
        id = "SOFT_CHARCOAL",
        name = "Soft Charcoal",
        subtitle = "Warm muted charcoal with calm sage accents (Default)",
        background = Color(0xFF141416),
        surfaceLow = Color(0xFF1A1A1E),
        surfaceCard = Color(0xFF1D1D21),
        surfaceElevated = Color(0xFF26262B),
        borderSubtle = Color(0x14FFFFFF),
        textPrimary = Color(0xFFF0EFEA),
        textSecondary = Color(0xFF9C9B95),
        textMuted = Color(0xFF72716C),
        isLight = false,
        defaultAccent = Color(0xFFB8C9A9)
    ),
    AppThemeSpec(
        id = "SOFT_COCOA",
        name = "Warm Cocoa",
        subtitle = "Muted espresso base paired with soft sand tones",
        background = Color(0xFF181413),
        surfaceLow = Color(0xFF1F1A18),
        surfaceCard = Color(0xFF231D1B),
        surfaceElevated = Color(0xFF2E2623),
        borderSubtle = Color(0x14FFFFFF),
        textPrimary = Color(0xFFF3ECE6),
        textSecondary = Color(0xFFA8998E),
        textMuted = Color(0xFF7B6E65),
        isLight = false,
        defaultAccent = Color(0xFFD4B499)
    ),
    AppThemeSpec(
        id = "SOFT_SLATE",
        name = "Soft Slate",
        subtitle = "Calm blue-gray night palette with mist blue accents",
        background = Color(0xFF12151A),
        surfaceLow = Color(0xFF171B22),
        surfaceCard = Color(0xFF1B2028),
        surfaceElevated = Color(0xFF242A34),
        borderSubtle = Color(0x14FFFFFF),
        textPrimary = Color(0xFFEDF1F5),
        textSecondary = Color(0xFF8E9BAE),
        textMuted = Color(0xFF667385),
        isLight = false,
        defaultAccent = Color(0xFFA3BDD4)
    ),
    AppThemeSpec(
        id = "AMOLED_SOFT",
        name = "True Night",
        subtitle = "Pure black OLED canvas with soft neutral elevation",
        background = Color(0xFF000000),
        surfaceLow = Color(0xFF0C0C0E),
        surfaceCard = Color(0xFF111113),
        surfaceElevated = Color(0xFF1A1A1E),
        borderSubtle = Color(0x12FFFFFF),
        textPrimary = Color(0xFFF2F2F4),
        textSecondary = Color(0xFF90909A),
        textMuted = Color(0xFF686872),
        isLight = false,
        defaultAccent = Color(0xFFC8C8CE)
    ),
    AppThemeSpec(
        id = "SOFT_CREAM",
        name = "Soft Cream",
        subtitle = "Warm paper light canvas with soft olive-sage accents",
        background = Color(0xFFF6F4EE),
        surfaceLow = Color(0xFFEFECE4),
        surfaceCard = Color(0xFFECE8DF),
        surfaceElevated = Color(0xFFE2DDD2),
        borderSubtle = Color(0x14000000),
        textPrimary = Color(0xFF1D1E1A),
        textSecondary = Color(0xFF636159),
        textMuted = Color(0xFF88857B),
        isLight = true,
        defaultAccent = Color(0xFF5D734F)
    ),
    AppThemeSpec(
        id = "SOFT_SAGE",
        name = "Soft Sage",
        subtitle = "Gentle botanical light surface with deep sage ink",
        background = Color(0xFFEFF3EE),
        surfaceLow = Color(0xFFE8EEE6),
        surfaceCard = Color(0xFFE3EAE1),
        surfaceElevated = Color(0xFFD6E0D3),
        borderSubtle = Color(0x14000000),
        textPrimary = Color(0xFF18201B),
        textSecondary = Color(0xFF546258),
        textMuted = Color(0xFF76857B),
        isLight = true,
        defaultAccent = Color(0xFF3E6B52)
    ),
    AppThemeSpec(
        id = "SOFT_LAVENDER",
        name = "Soft Lavender",
        subtitle = "Airy lilac-tinted light palette with muted plum accents",
        background = Color(0xFFF3F0F7),
        surfaceLow = Color(0xFFEDE9F3),
        surfaceCard = Color(0xFFE8E3F0),
        surfaceElevated = Color(0xFFDDD6E8),
        borderSubtle = Color(0x14000000),
        textPrimary = Color(0xFF1D1924),
        textSecondary = Color(0xFF5F586B),
        textMuted = Color(0xFF827A8E),
        isLight = true,
        defaultAccent = Color(0xFF6B5491)
    ),
    AppThemeSpec(
        id = "SOFT_ROSE",
        name = "Dusty Rose",
        subtitle = "Soft blush paper canvas with muted rosewood accents",
        background = Color(0xFFF8F0F0),
        surfaceLow = Color(0xFFF3EAEA),
        surfaceCard = Color(0xFFEFE4E4),
        surfaceElevated = Color(0xFFE5D7D7),
        borderSubtle = Color(0x14000000),
        textPrimary = Color(0xFF24191B),
        textSecondary = Color(0xFF6D595C),
        textMuted = Color(0xFF917D80),
        isLight = true,
        defaultAccent = Color(0xFF8F515B)
    ),
    AppThemeSpec(
        id = "SOFT_MIST",
        name = "Mist Blue",
        subtitle = "Cool fog-blue light theme with slate steel accents",
        background = Color(0xFFEEF3F7),
        surfaceLow = Color(0xFFE7EEF4),
        surfaceCard = Color(0xFFE2EAF1),
        surfaceElevated = Color(0xFFD5E0EA),
        borderSubtle = Color(0x14000000),
        textPrimary = Color(0xFF171F26),
        textSecondary = Color(0xFF546370),
        textMuted = Color(0xFF778694),
        isLight = true,
        defaultAccent = Color(0xFF446684)
    )
)

val AccentPresets: List<AccentPreset> = listOf(
    AccentPreset("Sage", "#8FA882", Color(0xFF8FA882)),
    AccentPreset("Sand", "#C9AE8E", Color(0xFFC9AE8E)),
    AccentPreset("Mist", "#8BA9C4", Color(0xFF8BA9C4)),
    AccentPreset("Lavender", "#A794C6", Color(0xFFA794C6)),
    AccentPreset("Rose", "#C8949E", Color(0xFFC8949E)),
    AccentPreset("Terracotta", "#C8967E", Color(0xFFC8967E)),
    AccentPreset("Moss", "#6E8F7A", Color(0xFF6E8F7A)),
    AccentPreset("Neutral", "#A6A6AE", Color(0xFFA6A6AE))
)

fun resolveArtworkCornerRadius(shapeMode: String, defaultDp: Dp): Dp {
    return when (shapeMode) {
        "SQUARE" -> 4.dp
        "ROUNDED_RECT" -> (defaultDp * 0.65f).coerceAtLeast(6.dp)
        "CIRCLE" -> 300.dp
        else -> defaultDp
    }
}

fun resolveAppFontScaleFactor(mode: String): Float {
    return when (mode) {
        "SMALL" -> 0.93f
        "LARGE" -> 1.10f
        else -> 1.0f
    }
}

fun resolveDensityMultiplier(mode: String): Float {
    return DensityScalePref.entries.firstOrNull { it.name == mode }?.scale ?: DensityScalePref.NATIVE.scale
}

fun resolveAppFontFamily(option: String, context: Context? = null): FontFamily {
    if (option == AppFontOption.SYSTEM.name) {
        return FontFamily.Default
    }
    if (context != null) {
        val resId = runCatching {
            context.resources.getIdentifier("google_sans_flex", "font", context.packageName)
        }.getOrDefault(0)
        if (resId != 0) {
            return runCatching { FontFamily(Font(resId)) }.getOrDefault(FontFamily.SansSerif)
        }
    }
    return FontFamily.SansSerif
}

/**
 * Rounded corner shape that clamps every corner radius to >= 0 px so animated
 * spring/morph lerps that briefly overshoot never throw IllegalArgumentException.
 */
@Immutable
class MorphSafeRoundedCornerShape(
    val topStart: Dp,
    val topEnd: Dp,
    val bottomEnd: Dp,
    val bottomStart: Dp
) : Shape {
    constructor(all: Dp) : this(all, all, all, all)

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val maxRadius = (minOf(size.width, size.height) / 2f).coerceAtLeast(0f)
        fun Dp.safePx(): Float = with(density) { this@safePx.toPx() }.coerceIn(0f, maxRadius)

        val isLtr = layoutDirection == LayoutDirection.Ltr
        val tl = if (isLtr) topStart.safePx() else topEnd.safePx()
        val tr = if (isLtr) topEnd.safePx() else topStart.safePx()
        val br = if (isLtr) bottomEnd.safePx() else bottomStart.safePx()
        val bl = if (isLtr) bottomStart.safePx() else bottomEnd.safePx()

        return Outline.Rounded(
            RoundRect(
                left = 0f,
                top = 0f,
                right = size.width.coerceAtLeast(0f),
                bottom = size.height.coerceAtLeast(0f),
                topLeftCornerRadius = CornerRadius(tl, tl),
                topRightCornerRadius = CornerRadius(tr, tr),
                bottomRightCornerRadius = CornerRadius(br, br),
                bottomLeftCornerRadius = CornerRadius(bl, bl)
            )
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MorphSafeRoundedCornerShape) return false
        return topStart == other.topStart &&
            topEnd == other.topEnd &&
            bottomEnd == other.bottomEnd &&
            bottomStart == other.bottomStart
    }

    override fun hashCode(): Int {
        var result = topStart.hashCode()
        result = 31 * result + topEnd.hashCode()
        result = 31 * result + bottomEnd.hashCode()
        result = 31 * result + bottomStart.hashCode()
        return result
    }

    companion object {
        fun lerp(
            start: MorphSafeRoundedCornerShape,
            stop: MorphSafeRoundedCornerShape,
            fraction: Float
        ): MorphSafeRoundedCornerShape {
            return MorphSafeRoundedCornerShape(
                topStart = lerpDp(start.topStart, stop.topStart, fraction).coerceAtLeast(0.dp),
                topEnd = lerpDp(start.topEnd, stop.topEnd, fraction).coerceAtLeast(0.dp),
                bottomEnd = lerpDp(start.bottomEnd, stop.bottomEnd, fraction).coerceAtLeast(0.dp),
                bottomStart = lerpDp(start.bottomStart, stop.bottomStart, fraction).coerceAtLeast(0.dp)
            )
        }
    }
}

@Immutable
data class ComponentShapes(
    val AlbumArtShape: Shape = MorphSafeRoundedCornerShape(16.dp),
    val CardShape: Shape = MorphSafeRoundedCornerShape(20.dp),
    val BottomSheetShape: Shape = MorphSafeRoundedCornerShape(
        topStart = 28.dp,
        topEnd = 28.dp,
        bottomEnd = 0.dp,
        bottomStart = 0.dp
    ),
    val MenuExteriorShape: Shape = MorphSafeRoundedCornerShape(24.dp),
    val MenuGroupShape: Shape = MorphSafeRoundedCornerShape(18.dp),
    val MenuItemShape: Shape = MorphSafeRoundedCornerShape(12.dp)
)

val LocalComponentShapes = compositionLocalOf { ComponentShapes() }

fun parseHexColor(hex: String, fallback: Color = DefaultIdleAccent): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex))
    }.getOrDefault(fallback)
}

fun resolveLegacyThemeId(id: String): String {
    return when (id.trim().uppercase(java.util.Locale.US)) {
        "LIQUID_GLASS", "METROLIST_EXPRESSIVE", "MIDNIGHT_TONAL", "DEEP_OBSIDIAN",
        "APPLE-LIQUID-GLASS", "IOS-GLASS-DARK", "IOS_GLASS_DARK" -> "SOFT_CHARCOAL"
        "OLED_DYNAMIC" -> "AMOLED_SOFT"
        "IOS_GLASS_LIGHT", "EDITORIAL_CREAM", "IOS-GLASS-LIGHT" -> "SOFT_CREAM"
        else -> id
    }
}

fun findThemeSpec(id: String): AppThemeSpec {
    val resolvedId = resolveLegacyThemeId(id)
    return AppThemes.firstOrNull { it.id == resolvedId } ?: AppThemes.first()
}

private val DefaultExtractedPalette = ExtractedAlbumPalette(
    accent = DefaultIdleAccent,
    containerTint = Color(0xFF171719),
    ambientTop = Color(0xFF0D0D0E),
    ambientMid = Color(0xFF050506),
    isExtracted = false
)

private val DefaultResolvedPalette = AppResolvedPalette(
    theme = AppThemes.first(),
    accent = DefaultIdleAccent,
    onAccent = Color(0xFF0D0D0E),
    accentContainer = Color(0x1FFFFFFF),
    miniPlayerBg = Color(0xFF171719),
    ambientTop = Color(0xFF0D0D0E),
    ambientMid = Color(0xFF050506),
    isDynamicActive = false
)

val LocalAppPalette = compositionLocalOf { DefaultResolvedPalette }

val LocalDynamicPalette = compositionLocalOf { DefaultResolvedPalette }

val LocalArtworkShapeMode = compositionLocalOf { "ROUNDED_SQUARE" }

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
                withContext(Dispatchers.Default) {
                    extractPaletteFromBitmap(bitmap)
                }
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
            if (urlString.startsWith("content://") && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val thumbnail = runCatching {
                    val resolver = com.fmmusic.client.MusicApplication.instance.contentResolver
                    resolver.loadThumbnail(Uri.parse(urlString), android.util.Size(256, 256), null)
                }.getOrNull()
                if (thumbnail != null) return thumbnail
            }
            return runCatching {
                val resolver = com.fmmusic.client.MusicApplication.instance.contentResolver
                val uri = Uri.parse(urlString)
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
        val containerTint = lerp(Color(0xFF171719), tonalAccent, 0.11f)
        val darkAmbientTop = capAmbientLuminance(rawAmbient, maxValue = 0.19f)
        val darkAmbientMid = lerp(Color(0xFF000000), darkAmbientTop, 0.38f)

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
        // Keep extracted accents muted and tasteful for native dark surfaces
        hsv[1] = hsv[1].coerceIn(0.16f, 0.44f)
        hsv[2] = hsv[2].coerceIn(0.74f, 0.88f)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    private fun capAmbientLuminance(source: Color, maxValue: Float): Color {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(source.toArgb(), hsv)
        hsv[1] = hsv[1].coerceIn(0.14f, 0.40f)
        hsv[2] = hsv[2].coerceIn(0.08f, maxValue)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }
}

@Composable
fun DynamicThemeProvider(
    themeId: String,
    manualAccentHex: String,
    dynamicColorEnabled: Boolean,
    activeArtworkUrl: String?,
    themeMode: String = "DARK",
    paletteStyle: String = "TONAL_SPOT",
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val themeSpec = remember(themeId, themeMode, systemDark) {
        val base = findThemeSpec(themeId)
        val modeAdjusted = when {
            themeMode == "AUTO" && !systemDark && !base.isLight -> findThemeSpec("SOFT_CREAM")
            themeMode == "AUTO" && systemDark && base.isLight -> findThemeSpec("SOFT_CHARCOAL")
            else -> base
        }
        if (themeMode == "PURE_BLACK" && !modeAdjusted.isLight) {
            modeAdjusted.copy(
                background = Color(0xFF000000),
                surfaceLow = Color(0xFF060608)
            )
        } else {
            modeAdjusted
        }
    }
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

    val staticTargetAccent = remember(themeSpec, manualAccent, manualAccentHex) {
        if (manualAccentHex.equals("#F5F5F7", ignoreCase = true)) {
            themeSpec.defaultAccent
        } else {
            manualAccent
        }
    }
    val animatedStaticAccent by animateColorAsState(
        targetValue = staticTargetAccent,
        animationSpec = tween(durationMillis = 450),
        label = "themeStaticAccent"
    )
    val animatedStaticBg by animateColorAsState(
        targetValue = themeSpec.background,
        animationSpec = tween(durationMillis = 450),
        label = "themeStaticBg"
    )
    val animatedStaticSurfaceLow by animateColorAsState(
        targetValue = themeSpec.surfaceLow,
        animationSpec = tween(durationMillis = 450),
        label = "themeStaticSurfaceLow"
    )
    val animatedStaticSurfaceCard by animateColorAsState(
        targetValue = themeSpec.surfaceCard,
        animationSpec = tween(durationMillis = 450),
        label = "themeStaticSurfaceCard"
    )
    val animatedStaticSurfaceElevated by animateColorAsState(
        targetValue = themeSpec.surfaceElevated,
        animationSpec = tween(durationMillis = 450),
        label = "themeStaticSurfaceElevated"
    )
    val animatedThemeSpec = remember(
        themeSpec,
        animatedStaticBg,
        animatedStaticSurfaceLow,
        animatedStaticSurfaceCard,
        animatedStaticSurfaceElevated
    ) {
        themeSpec.copy(
            background = animatedStaticBg,
            surfaceLow = animatedStaticSurfaceLow,
            surfaceCard = animatedStaticSurfaceCard,
            surfaceElevated = animatedStaticSurfaceElevated
        )
    }

    val staticPalette = remember(animatedThemeSpec, animatedStaticAccent) {
        val manualOnAccent = if (animatedStaticAccent.luminance() > 0.36f) Color(0xFF141812) else Color.White
        AppResolvedPalette(
            theme = animatedThemeSpec,
            accent = animatedStaticAccent,
            onAccent = manualOnAccent,
            accentContainer = if (animatedThemeSpec.isLight) animatedStaticAccent.copy(alpha = 0.32f) else animatedStaticAccent.copy(alpha = 0.24f),
            miniPlayerBg = animatedThemeSpec.surfaceCard,
            ambientTop = animatedThemeSpec.surfaceLow,
            ambientMid = animatedThemeSpec.background,
            isDynamicActive = false
        )
    }

    val useExtracted = dynamicColorEnabled && extracted.isExtracted
    val styledAccent = remember(useExtracted, extracted, themeSpec, staticTargetAccent, paletteStyle) {
        if (!useExtracted) {
            staticTargetAccent
        } else {
            val base = if (themeSpec.isLight) {
                lerp(extracted.accent, Color(0xFF2F5E46), 0.18f)
            } else {
                extracted.accent
            }
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(base.toArgb(), hsv)
            when (paletteStyle) {
                "VIBRANT" -> {
                    hsv[1] = (hsv[1] * 1.45f).coerceIn(0.32f, 0.78f)
                    hsv[2] = hsv[2].coerceIn(0.78f, 0.96f)
                    Color(android.graphics.Color.HSVToColor(hsv))
                }
                "NEUTRAL" -> {
                    hsv[1] = (hsv[1] * 0.35f).coerceIn(0.05f, 0.16f)
                    Color(android.graphics.Color.HSVToColor(hsv))
                }
                "MONOCHROME" -> {
                    hsv[1] = 0f
                    hsv[2] = if (themeSpec.isLight) 0.18f else 0.92f
                    Color(android.graphics.Color.HSVToColor(hsv))
                }
                "DYNAMIC", "CONTENT" -> {
                    hsv[1] = (hsv[1] * 1.18f).coerceIn(0.22f, 0.62f)
                    Color(android.graphics.Color.HSVToColor(hsv))
                }
                else -> base // TONAL_SPOT
            }
        }
    }
    val rawTargetMiniBg = when {
        useExtracted && themeSpec.isLight -> lerp(themeSpec.surfaceCard, styledAccent, 0.14f)
        useExtracted -> lerp(themeSpec.surfaceCard, styledAccent, 0.11f)
        else -> themeSpec.surfaceCard
    }
    val rawTargetAmbientTop = when {
        useExtracted && themeSpec.isLight -> lerp(themeSpec.background, styledAccent, 0.16f)
        useExtracted -> extracted.ambientTop
        else -> themeSpec.surfaceLow
    }
    val rawTargetAmbientMid = when {
        useExtracted && themeSpec.isLight -> lerp(themeSpec.background, styledAccent, 0.06f)
        useExtracted -> extracted.ambientMid
        else -> themeSpec.background
    }

    // ColorSchemeMotion: smooth 450ms crossfade on dynamic palette/theme transitions
    val animAccent by animateColorAsState(
        targetValue = styledAccent,
        animationSpec = tween(durationMillis = 450),
        label = "dynamicAccent"
    )
    val animMiniBg by animateColorAsState(
        targetValue = rawTargetMiniBg,
        animationSpec = tween(durationMillis = 450),
        label = "dynamicMiniBg"
    )
    val animAmbientTop by animateColorAsState(
        targetValue = rawTargetAmbientTop,
        animationSpec = tween(durationMillis = 450),
        label = "dynamicAmbientTop"
    )
    val animAmbientMid by animateColorAsState(
        targetValue = rawTargetAmbientMid,
        animationSpec = tween(durationMillis = 450),
        label = "dynamicAmbientMid"
    )
    val targetOnAccent = if (styledAccent.luminance() > 0.36f) Color(0xFF141812) else Color.White
    val animOnAccent by animateColorAsState(
        targetValue = targetOnAccent,
        animationSpec = tween(durationMillis = 450),
        label = "dynamicOnAccent"
    )

    val resolved = remember(
        animatedThemeSpec,
        animAccent,
        animOnAccent,
        animMiniBg,
        animAmbientTop,
        animAmbientMid,
        useExtracted
    ) {
        AppResolvedPalette(
            theme = animatedThemeSpec,
            accent = animAccent,
            onAccent = animOnAccent,
            accentContainer = if (animatedThemeSpec.isLight) animAccent.copy(alpha = 0.28f) else animAccent.copy(alpha = 0.22f),
            miniPlayerBg = animMiniBg,
            ambientTop = animAmbientTop,
            ambientMid = animAmbientMid,
            isDynamicActive = useExtracted
        )
    }

    val componentShapes = remember { ComponentShapes() }

    CompositionLocalProvider(
        LocalAppPalette provides staticPalette,
        LocalDynamicPalette provides resolved,
        LocalComponentShapes provides componentShapes
    ) {
        content()
    }
}

@Immutable
data class LyricsThemeSpec(
    val id: String,
    val label: String,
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
        id = "AMOLED",
        label = "AMOLED",
        fontFamily = FontFamily.SansSerif,
        useAccentGlow = false,
        activeTextSizeSp = 21,
        inactiveOpacityFar = 0.28f,
        containerBrushColors = { listOf(Color(0xFF000000), Color(0xFF000000)) },
        borderColor = { Color(0x12FFFFFF) },
        activePillColor = { Color(0x1AFFFFFF) },
        activeTextColor = { Color.White },
        timestampActiveColor = { p -> p.accent }
    ),
    LyricsThemeSpec(
        id = "AMBIENT_GLOW",
        label = "Tonal",
        fontFamily = FontFamily.SansSerif,
        useAccentGlow = false,
        activeTextSizeSp = 21,
        inactiveOpacityFar = 0.30f,
        containerBrushColors = { p -> listOf(p.ambientTop, Color(0xFF0D0D0E)) },
        borderColor = { Color(0x12FFFFFF) },
        activePillColor = { p -> p.accentContainer },
        activeTextColor = { Color.White },
        timestampActiveColor = { p -> p.accent }
    ),
    LyricsThemeSpec(
        id = "KARAOKE",
        label = "Highlight",
        fontFamily = FontFamily.SansSerif,
        useAccentGlow = false,
        activeTextSizeSp = 22,
        inactiveOpacityFar = 0.26f,
        containerBrushColors = { p -> listOf(p.surfaceLow, p.background) },
        borderColor = { p -> p.accent.copy(alpha = 0.24f) },
        activePillColor = { p -> p.accentContainer },
        activeTextColor = { p -> lerp(Color.White, p.accent, 0.22f) },
        timestampActiveColor = { p -> p.accent }
    ),
    LyricsThemeSpec(
        id = "CHARCOAL",
        label = "Charcoal",
        fontFamily = FontFamily.SansSerif,
        useAccentGlow = false,
        activeTextSizeSp = 21,
        inactiveOpacityFar = 0.30f,
        containerBrushColors = { listOf(Color(0xFF141416), Color(0xFF1A1A1E)) },
        borderColor = { Color(0x12FFFFFF) },
        activePillColor = { Color(0x1EFFFFFF) },
        activeTextColor = { Color.White },
        timestampActiveColor = { p -> p.accent }
    ),
    LyricsThemeSpec(
        id = "EDITORIAL",
        label = "Serif",
        fontFamily = FontFamily.Serif,
        useAccentGlow = false,
        activeTextSizeSp = 21,
        inactiveOpacityFar = 0.32f,
        containerBrushColors = { listOf(Color(0xFF14110E), Color(0xFF0D0B09)) },
        borderColor = { Color(0x1AFFFFFF) },
        activePillColor = { Color(0x20D6C2A3) },
        activeTextColor = { Color(0xFFF5EFE6) },
        timestampActiveColor = { Color(0xFFD6C2A3) }
    )
)

fun findLyricsThemeSpec(id: String): LyricsThemeSpec {
    val resolvedId = if (id == "LIQUID_GLASS") "CHARCOAL" else id
    return LyricsThemes.firstOrNull { it.id == resolvedId } ?: LyricsThemes.first()
}

@Composable
fun Modifier.springClickable(
    pressedScale: Float = 0.96f,
    haptic: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = FmSnappySpringFloat,
        label = "springPress"
    )
    val appHaptics = if (haptic) LocalAppHaptics.current else null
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
            appHaptics?.perform(HapticEvent.PRESS)
            onClick()
        }
}

private val StaticArtworkPlaceholderBg = Color(0xFF171719)
private val StaticArtworkBorder = Color(0x12FFFFFF)

@Composable
fun TrackArtworkImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 12.dp,
    fallbackTint: Color? = null,
    showBorder: Boolean = true,
    preferredMaxDimPx: Int = 200
) {
    val palette = LocalAppPalette.current
    val shapeMode = LocalArtworkShapeMode.current
    val resolvedRadius = if (cornerRadius >= 200.dp) cornerRadius else resolveArtworkCornerRadius(shapeMode, cornerRadius)
    val shape = remember(resolvedRadius) { RoundedCornerShape(resolvedRadius) }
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
                    Modifier.background(if (palette.isLight) palette.surfaceElevated else StaticArtworkPlaceholderBg)
                } else {
                    Modifier
                }
            )
            .then(
                if (showBorder) Modifier.border(1.dp, palette.borderSubtle, shape) else Modifier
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
    var bassBoostLevel by mutableStateOf(0f)
        private set
    var virtualizerLevel by mutableStateOf(0f)
        private set

    private const val PREF_EQ_ENABLED = "eq_enabled_v1"
    private const val PREF_EQ_PRESET = "eq_preset_v1"
    private const val PREF_EQ_BANDS = "eq_bands_v1"
    private const val PREF_CUSTOM_EQ_PRESETS = "eq_custom_presets_v1"
    private const val PREF_LOUDNESS_NORM = "pref_loudness_norm_enabled_v1"
    private const val PREF_BASS_BOOST = "eq_bass_boost_v1"
    private const val PREF_VIRTUALIZER = "eq_virtualizer_v1"

    private val eqScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var appContext: Context? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    @Volatile
    private var attachedSessionId: Int = -1
    @Volatile
    private var attachedBassBoostSessionId: Int = -1
    @Volatile
    private var attachedVirtualizerSessionId: Int = -1
    @Volatile
    private var latestAudioSessionId: Int = -1
    private val failedSessionIds: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    private val failedBassBoostSessionIds: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    private val failedVirtualizerSessionIds: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    private fun isFlatCurve(): Boolean =
        bandGainsDb.all { kotlin.math.abs(it) < 0.05f }

    private fun shouldAttachHardware(): Boolean = isEnabled && !isFlatCurve()

    fun initFromPrefs(context: Context) {
        appContext = context.applicationContext
        val prefs = appContext?.getSharedPreferences("fm_music_prefs", Context.MODE_PRIVATE) ?: return
        isEnabled = prefs.getBoolean(PREF_EQ_ENABLED, true)
        selectedPresetName = prefs.getString(PREF_EQ_PRESET, "Flat") ?: "Flat"
        loudnessNormalizationEnabled = prefs.getBoolean(PREF_LOUDNESS_NORM, true)
        bassBoostLevel = prefs.getFloat(PREF_BASS_BOOST, 0f).coerceIn(0f, 1f)
        virtualizerLevel = prefs.getFloat(PREF_VIRTUALIZER, 0f).coerceIn(0f, 1f)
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
            .putFloat(PREF_BASS_BOOST, bassBoostLevel)
            .putFloat(PREF_VIRTUALIZER, virtualizerLevel)
            .apply()
    }

    fun setBassBoost(level: Float) {
        val clamped = level.coerceIn(0f, 1f)
        bassBoostLevel = clamped
        if (clamped > 0.01f && !isEnabled) isEnabled = true
        persistSettings()
        val sessionId = latestAudioSessionId
        eqScope.launch { syncSpatialEffectsInternal(sessionId) }
    }

    fun setVirtualizer(level: Float) {
        val clamped = level.coerceIn(0f, 1f)
        virtualizerLevel = clamped
        if (clamped > 0.01f && !isEnabled) isEnabled = true
        persistSettings()
        val sessionId = latestAudioSessionId
        eqScope.launch { syncSpatialEffectsInternal(sessionId) }
    }

    fun resetAll() {
        selectedPresetName = "Flat"
        for (i in 0 until bandGainsDb.size) {
            bandGainsDb[i] = 0f
        }
        bassBoostLevel = 0f
        virtualizerLevel = 0f
        persistSettings()
        val sessionId = latestAudioSessionId
        eqScope.launch {
            releaseHardwareEqualizer()
            syncSpatialEffectsInternal(sessionId)
        }
    }

    @Synchronized
    private fun syncSpatialEffectsInternal(audioSessionId: Int) {
        val activeBass = isEnabled && bassBoostLevel > 0.01f &&
            audioSessionId > 0 && !failedBassBoostSessionIds.contains(audioSessionId)
        val activeVirt = isEnabled && virtualizerLevel > 0.01f &&
            audioSessionId > 0 && !failedVirtualizerSessionIds.contains(audioSessionId)

        if (!activeBass) {
            runCatching { bassBoost?.enabled = false; bassBoost?.release() }
            bassBoost = null
            attachedBassBoostSessionId = -1
        } else {
            if (attachedBassBoostSessionId != audioSessionId) {
                runCatching { bassBoost?.enabled = false; bassBoost?.release() }
                bassBoost = null
                attachedBassBoostSessionId = audioSessionId
            }
            runCatching {
                val bb = bassBoost ?: BassBoost(0, audioSessionId).also { bassBoost = it }
                if (bb.strengthSupported) {
                    bb.setStrength((bassBoostLevel * 1000f).toInt().coerceIn(0, 1000).toShort())
                }
                bb.enabled = true
            }.onFailure {
                failedBassBoostSessionIds.add(audioSessionId)
                bassBoost = null
                attachedBassBoostSessionId = -1
            }
        }

        if (!activeVirt) {
            runCatching { virtualizer?.enabled = false; virtualizer?.release() }
            virtualizer = null
            attachedVirtualizerSessionId = -1
        } else {
            if (attachedVirtualizerSessionId != audioSessionId) {
                runCatching { virtualizer?.enabled = false; virtualizer?.release() }
                virtualizer = null
                attachedVirtualizerSessionId = audioSessionId
            }
            runCatching {
                val vt = virtualizer ?: Virtualizer(0, audioSessionId).also { virtualizer = it }
                if (vt.strengthSupported) {
                    vt.setStrength((virtualizerLevel * 1000f).toInt().coerceIn(0, 1000).toShort())
                }
                vt.enabled = true
            }.onFailure {
                failedVirtualizerSessionIds.add(audioSessionId)
                virtualizer = null
                attachedVirtualizerSessionId = -1
            }
        }
    }

    fun applyProfile(
        gainsDb: List<Float>,
        bassBoost: Float,
        virtualizer: Float,
        label: String
    ) {
        val cleanLabel = label.trim().ifBlank { "Custom" }
        selectedPresetName = cleanLabel
        for (i in 0 until bandGainsDb.size) {
            val raw = gainsDb.getOrNull(i) ?: 0f
            bandGainsDb[i] = raw.coerceIn(-12f, 12f)
        }
        bassBoostLevel = bassBoost.coerceIn(0f, 1f)
        virtualizerLevel = virtualizer.coerceIn(0f, 1f)
        if (!isFlatCurve() || bassBoostLevel > 0.01f || virtualizerLevel > 0.01f) {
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
            syncSpatialEffectsInternal(sessionId)
        }
    }

    fun restoreCustomPresets(presets: List<EqPresetSpec>) {
        val restored = mutableListOf<EqPresetSpec>()
        val seenNames = mutableSetOf<String>()
        presets.forEach { preset ->
            val clean = preset.name.trim()
            if (clean.isBlank()) return@forEach
            if (EqualizerPresets.any { it.name.equals(clean, ignoreCase = true) }) return@forEach
            if (preset.bandsDb.size != bandGainsDb.size) return@forEach
            if (!seenNames.add(clean.lowercase(java.util.Locale.US))) return@forEach
            val clampedBands = preset.bandsDb.map { it.coerceIn(-12f, 12f) }
            restored.add(EqPresetSpec(clean, clampedBands))
        }
        customPresets.clear()
        customPresets.addAll(restored)
        persistSettings()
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
            syncSpatialEffectsInternal(audioSessionId)
        }
    }

    fun setLoudnessNormalization(enabled: Boolean) {
        loudnessNormalizationEnabled = enabled
        persistSettings()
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
            syncSpatialEffectsInternal(sessionId)
        }
    }

    fun selectPreset(preset: EqPresetSpec) {
        selectedPresetName = preset.name
        preset.bandsDb.forEachIndexed { idx, value ->
            if (idx < bandGainsDb.size) bandGainsDb[idx] = value.coerceIn(-12f, 12f)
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
            syncSpatialEffectsInternal(sessionId)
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
            syncSpatialEffectsInternal(sessionId)
        }
    }

    fun release() {
        latestAudioSessionId = -1
        eqScope.launch {
            releaseHardwareEqualizer()
            syncSpatialEffectsInternal(-1)
        }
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
