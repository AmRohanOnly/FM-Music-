package com.fmmusic.client.playback

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.fmmusic.client.MainActivity
import com.fmmusic.client.MusicApplication
import com.fmmusic.client.R
import com.fmmusic.client.model.PlaybackUiState
import kotlin.math.abs
import kotlin.math.sin

/**
 * Floating Apple-style Dynamic Island capsule overlay anchored over the top punch-hole cutout.
 * Active only when enabled by the user and Draw Over Other Apps permission is granted.
 */
class FloatingDynamicIslandManager(
    private val context: Context,
    private val playbackManager: ExoPlaybackManager
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootContainer: FrameLayout? = null
    private var compactContainer: LinearLayout? = null
    private var expandedContainer: LinearLayout? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var compactArtworkView: ImageView? = null
    private var barViews: List<View> = emptyList()
    private var waveAnimator: ValueAnimator? = null

    private var expandedArtworkView: ImageView? = null
    private var expandedTitleView: TextView? = null
    private var expandedArtistView: TextView? = null
    private var expandedProgressBar: ProgressBar? = null
    private var expandedTimeElapsed: TextView? = null
    private var expandedTimeTotal: TextView? = null
    private var expandedLikeBtn: ImageButton? = null
    private var expandedPlayBtn: ImageButton? = null
    private var expandedShuffleBtn: ImageButton? = null

    private var isExpanded = false
    private var lastArtworkUrl: String? = null
    private var lastArtworkBitmap: Bitmap? = null
    private var lastPlaying = false

    fun update(
        enabled: Boolean,
        state: PlaybackUiState,
        isFavorite: Boolean,
        artworkBitmap: Bitmap?
    ) {
        val canDraw = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
        val track = state.currentTrack
        if (!enabled || !canDraw || track == null) {
            hide()
            return
        }

        ensureAttached()

        val artUrl = track.resolvedThumbnailUrl
        if (artworkBitmap != null && (artUrl != lastArtworkUrl || lastArtworkBitmap == null)) {
            lastArtworkUrl = artUrl
            lastArtworkBitmap = artworkBitmap
            compactArtworkView?.setImageBitmap(artworkBitmap)
            expandedArtworkView?.setImageBitmap(artworkBitmap)
        } else if (artUrl != lastArtworkUrl && artworkBitmap == null) {
            lastArtworkUrl = artUrl
            lastArtworkBitmap = null
            compactArtworkView?.setImageResource(R.drawable.ic_notification)
            expandedArtworkView?.setImageResource(R.drawable.ic_notification)
        }

        expandedTitleView?.text = track.title
        expandedArtistView?.text = track.artist

        val durMs = state.durationMs.coerceAtLeast(track.durationSeconds * 1000L).coerceAtLeast(1000L)
        val posMs = state.currentPositionMs.coerceIn(0L, durMs)
        val progressVal = ((posMs.toFloat() / durMs.toFloat()) * 1000f).toInt().coerceIn(0, 1000)
        expandedProgressBar?.progress = progressVal
        expandedTimeElapsed?.text = formatDurationShort(posMs)
        expandedTimeTotal?.text = formatDurationShort(durMs)

        expandedLikeBtn?.setImageResource(
            if (isFavorite) R.drawable.ic_notif_heart_filled else R.drawable.ic_notif_heart_outline
        )
        expandedLikeBtn?.contentDescription = if (isFavorite) "Remove from liked songs" else "Like song"
        expandedLikeBtn?.setColorFilter(
            if (isFavorite) Color.parseColor("#FF7CA3") else Color.WHITE
        )

        val showPause = state.isPlaying || state.isBuffering
        expandedPlayBtn?.setImageResource(
            if (showPause) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
        )
        expandedPlayBtn?.contentDescription = if (showPause) "Pause playback" else "Play track"

        expandedShuffleBtn?.setImageResource(
            if (state.isShuffled) R.drawable.ic_notif_shuffle_on else R.drawable.ic_notif_shuffle_off
        )
        expandedShuffleBtn?.contentDescription = if (state.isShuffled) "Disable shuffle" else "Enable shuffle"
        expandedShuffleBtn?.setColorFilter(
            if (state.isShuffled) Color.parseColor("#FFFFFF") else Color.parseColor("#8AFFFFFF")
        )

        if (state.isPlaying != lastPlaying) {
            lastPlaying = state.isPlaying
            updateWaveAnimation(state.isPlaying)
        }
    }

    fun hide() {
        waveAnimator?.cancel()
        waveAnimator = null
        lastPlaying = false
        isExpanded = false
        lastArtworkUrl = null
        lastArtworkBitmap = null
        val root = rootContainer
        if (root != null) {
            runCatching { windowManager.removeViewImmediate(root) }
        }
        clearViewReferences()
    }

    private fun clearViewReferences() {
        rootContainer = null
        compactContainer = null
        expandedContainer = null
        layoutParams = null
        compactArtworkView = null
        barViews = emptyList()
        expandedArtworkView = null
        expandedTitleView = null
        expandedArtistView = null
        expandedProgressBar = null
        expandedTimeElapsed = null
        expandedTimeTotal = null
        expandedLikeBtn = null
        expandedPlayBtn = null
        expandedShuffleBtn = null
    }

    private fun computeCutoutSpacerPx(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cutout = runCatching {
                windowManager.currentWindowMetrics.windowInsets.displayCutout
            }.getOrNull()
            val topRects = cutout?.boundingRects?.filter { it.top <= dp(28) }.orEmpty()
            val holeWidth = topRects.maxOfOrNull { it.width() } ?: 0
            if (holeWidth > 0) {
                return (holeWidth + dp(18)).coerceIn(dp(44), dp(128))
            }
            if (cutout != null) {
                return dp(44)
            }
        }
        return dp(68)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureAttached() {
        if (rootContainer != null) return

        val displayMetrics = context.resources.displayMetrics
        val expandedWidth = (displayMetrics.widthPixels * 0.92f).toInt().coerceAtMost(dp(390))

        val typeFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            typeFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(6)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val root = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_OUTSIDE && isExpanded) {
                    setExpandedState(false)
                    true
                } else {
                    false
                }
            }
        }

        val compact = buildCompactCapsule()
        val expanded = buildExpandedCard(expandedWidth).apply {
            visibility = View.GONE
        }

        root.addView(compact)
        root.addView(expanded)
        compactContainer = compact
        expandedContainer = expanded
        layoutParams = lp
        rootContainer = root

        try {
            windowManager.addView(root, lp)
        } catch (_: Exception) {
            clearViewReferences()
        }
    }

    private fun buildCompactCapsule(): LinearLayout {
        val pillBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20).toFloat()
            setColor(Color.parseColor("#E608080A"))
            setStroke(dp(1), Color.parseColor("#66FFFFFF"))
        }

        val compact = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg
            setPadding(dp(7), dp(5), dp(10), dp(5))
            elevation = dp(10).toFloat()
            minimumWidth = dp(148)
            contentDescription = "Expand mini playback capsule"
            setOnClickListener {
                setExpandedState(true)
            }
        }

        val artView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.ic_notification)
            contentDescription = "Playing track artwork"
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            clipToOutline = true
        }
        compactArtworkView = artView
        compact.addView(artView, LinearLayout.LayoutParams(dp(22), dp(22)))

        // Spacer dynamically sized to camera cutout insets when available
        val holeSpacer = View(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        compact.addView(holeSpacer, LinearLayout.LayoutParams(computeCutoutSpacerPx(), dp(1)))

        val waveRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val bars = mutableListOf<View>()
        val barColor = Color.parseColor("#F5F5F7")
        for (idx in 0..2) {
            val bar = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(2).toFloat()
                    setColor(barColor)
                }
            }
            val barLp = LinearLayout.LayoutParams(dp(3), dp(14)).apply {
                if (idx > 0) leftMargin = dp(2)
            }
            bar.scaleY = 0.38f
            waveRow.addView(bar, barLp)
            bars.add(bar)
        }
        barViews = bars
        compact.addView(waveRow)

        return compact
    }

    private fun buildExpandedCard(cardWidth: Int): LinearLayout {
        val glassBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(28).toFloat()
            setColor(Color.parseColor("#EB0A0A0C"))
            setStroke(dp(1), Color.parseColor("#6EFFFFFF"))
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = glassBg
            setPadding(dp(16), dp(14), dp(16), dp(14))
            elevation = dp(16).toFloat()
            layoutParams = FrameLayout.LayoutParams(cardWidth, FrameLayout.LayoutParams.WRAP_CONTENT)
        }

        // Top Row: Artwork + Title/Artist + Collapse button
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener {
                openAppActivity()
                setExpandedState(false)
            }
        }

        val expArt = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.ic_notification)
            contentDescription = "Now playing album artwork"
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(12).toFloat())
                }
            }
            clipToOutline = true
        }
        expandedArtworkView = expArt
        headerRow.addView(expArt, LinearLayout.LayoutParams(dp(46), dp(46)))

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
        }
        val titleTv = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isSelected = true
        }
        val artistTv = TextView(context).apply {
            setTextColor(Color.parseColor("#A1A1AA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        expandedTitleView = titleTv
        expandedArtistView = artistTv
        textCol.addView(titleTv)
        textCol.addView(artistTv)
        headerRow.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val collapseBtn = TextView(context).apply {
            text = "⌃"
            contentDescription = "Collapse playback capsule"
            setTextColor(Color.parseColor("#F5F5F7"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(4))
            setOnClickListener { setExpandedState(false) }
        }
        headerRow.addView(collapseBtn)
        card.addView(headerRow)

        // Progress Bar + Timestamps
        val progressTrack = GradientDrawable().apply {
            cornerRadius = dp(3).toFloat()
            setColor(Color.parseColor("#2EFFFFFF"))
        }
        val progressFill = ClipDrawable(
            GradientDrawable().apply {
                cornerRadius = dp(3).toFloat()
                setColor(Color.parseColor("#F5F5F7"))
            },
            Gravity.START,
            ClipDrawable.HORIZONTAL
        )
        val progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressDrawable = LayerDrawable(arrayOf(progressTrack, progressFill))
        }
        expandedProgressBar = progressBar
        card.addView(
            progressBar,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4)).apply {
                topMargin = dp(12)
            }
        )

        val timeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(6))
        }
        val elapsedTv = TextView(context).apply {
            setTextColor(Color.parseColor("#9AA3BA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        }
        val totalTv = TextView(context).apply {
            setTextColor(Color.parseColor("#9AA3BA"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            gravity = Gravity.END
        }
        expandedTimeElapsed = elapsedTv
        expandedTimeTotal = totalTv
        timeRow.addView(elapsedTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        timeRow.addView(totalTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(timeRow)

        // 5 Controls Row: [Like] [Prev] [Play/Pause] [Next] [Shuffle]
        val controlsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        fun makeIconBtn(
            resId: Int,
            desc: String,
            sizeDp: Int,
            pillHighlight: Boolean = false,
            onClick: () -> Unit
        ): ImageButton {
            return ImageButton(context).apply {
                setImageResource(resId)
                contentDescription = desc
                setColorFilter(Color.WHITE)
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(
                        if (pillHighlight) Color.parseColor("#38FFFFFF") else Color.TRANSPARENT
                    )
                }
                setPadding(dp(8), dp(8), dp(8), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, dp(sizeDp), 1f)
                setOnClickListener { onClick() }
            }
        }

        val likeBtn = makeIconBtn(R.drawable.ic_notif_heart_outline, "Toggle favorite", 38) {
            playbackManager.state.value.currentTrack?.let {
                MusicApplication.instance.toggleFavorite(it)
            }
        }
        val prevBtn = makeIconBtn(R.drawable.ic_notif_prev, "Previous track", 40) {
            playbackManager.prev()
        }
        val playBtn = makeIconBtn(R.drawable.ic_notif_play, "Play or pause", 44, pillHighlight = true) {
            playbackManager.togglePlayPause()
        }
        val nextBtn = makeIconBtn(R.drawable.ic_notif_next, "Next track", 40) {
            playbackManager.next()
        }
        val shuffleBtn = makeIconBtn(R.drawable.ic_notif_shuffle_off, "Toggle shuffle", 38) {
            playbackManager.toggleShuffle()
        }

        expandedLikeBtn = likeBtn
        expandedPlayBtn = playBtn
        expandedShuffleBtn = shuffleBtn

        controlsRow.addView(likeBtn)
        controlsRow.addView(prevBtn)
        controlsRow.addView(playBtn)
        controlsRow.addView(nextBtn)
        controlsRow.addView(shuffleBtn)
        card.addView(controlsRow)

        return card
    }

    private fun setExpandedState(expand: Boolean) {
        isExpanded = expand
        val compact = compactContainer ?: return
        val expanded = expandedContainer ?: return
        if (expand) {
            compact.visibility = View.GONE
            expanded.visibility = View.VISIBLE
            expanded.alpha = 0f
            expanded.scaleX = 0.88f
            expanded.scaleY = 0.82f
            expanded.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(190L).start()
        } else {
            expanded.visibility = View.GONE
            compact.visibility = View.VISIBLE
            compact.alpha = 0f
            compact.animate().alpha(1f).setDuration(160L).start()
        }
    }

    private fun updateWaveAnimation(playing: Boolean) {
        waveAnimator?.cancel()
        waveAnimator = null
        if (!playing) {
            barViews.forEach { bar ->
                bar.scaleY = 0.38f
            }
            return
        }
        waveAnimator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
            duration = 900L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val phase = anim.animatedValue as Float
                barViews.forEachIndexed { idx, bar ->
                    val factor = abs(sin(phase + idx * 1.15f))
                    bar.scaleY = 0.32f + 0.68f * factor
                }
            }
            start()
        }
    }

    private fun openAppActivity() {
        runCatching {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            context.startActivity(intent)
        }
    }

    private fun formatDurationShort(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(totalSec / 60L, totalSec % 60L)
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }
}
