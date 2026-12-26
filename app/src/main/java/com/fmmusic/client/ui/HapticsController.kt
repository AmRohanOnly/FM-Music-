package com.fmmusic.client.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import kotlin.math.roundToInt

enum class HapticEvent {
    PRESS,
    LONG_PRESS,
    CONFIRM,
    REJECT,
    TOGGLE_ON,
    TOGGLE_OFF,
    SEGMENT_TICK,
    DRAG_START,
    DRAG_SNAP,
    DICE_ROLL
}

class AppHaptics(
    private val view: View?,
    private val enabled: Boolean
) {
    fun perform(event: HapticEvent) {
        if (!enabled) return
        val targetView = view ?: return
        val constant = resolveHapticConstant(event)
        targetView.performHapticFeedback(constant)
    }

    private fun resolveHapticConstant(event: HapticEvent): Int {
        val sdk = Build.VERSION.SDK_INT
        return when (event) {
            HapticEvent.PRESS -> HapticFeedbackConstants.VIRTUAL_KEY
            HapticEvent.LONG_PRESS -> HapticFeedbackConstants.LONG_PRESS
            HapticEvent.CONFIRM -> {
                if (sdk >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.CONFIRM
                } else {
                    HapticFeedbackConstants.VIRTUAL_KEY
                }
            }
            HapticEvent.REJECT -> {
                if (sdk >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.REJECT
                } else {
                    HapticFeedbackConstants.LONG_PRESS
                }
            }
            HapticEvent.TOGGLE_ON -> {
                if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    HapticFeedbackConstants.TOGGLE_ON
                } else {
                    HapticFeedbackConstants.VIRTUAL_KEY
                }
            }
            HapticEvent.TOGGLE_OFF -> {
                if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    HapticFeedbackConstants.TOGGLE_OFF
                } else {
                    HapticFeedbackConstants.CLOCK_TICK
                }
            }
            HapticEvent.SEGMENT_TICK -> {
                if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    HapticFeedbackConstants.SEGMENT_TICK
                } else {
                    HapticFeedbackConstants.CLOCK_TICK
                }
            }
            HapticEvent.DRAG_START -> {
                if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    HapticFeedbackConstants.DRAG_START
                } else if (sdk >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.GESTURE_START
                } else {
                    HapticFeedbackConstants.CLOCK_TICK
                }
            }
            HapticEvent.DRAG_SNAP -> {
                if (sdk >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.GESTURE_END
                } else {
                    HapticFeedbackConstants.CLOCK_TICK
                }
            }
            HapticEvent.DICE_ROLL -> {
                if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
                } else {
                    HapticFeedbackConstants.CONTEXT_CLICK
                }
            }
        }
    }
}

class SliderDetents(
    private val haptics: AppHaptics
) {
    private var isDragging: Boolean = false
    private var lastStep: Int = -1
    private var wasAtStartEdge: Boolean = false
    private var wasAtEndEdge: Boolean = false

    fun onStart(initialValue: Float, steps: Int = 0) {
        val clamped = sanitizeFraction(initialValue)
        isDragging = true
        wasAtStartEdge = clamped <= EDGE_EPSILON
        wasAtEndEdge = clamped >= 1f - EDGE_EPSILON
        lastStep = stepIndex(clamped, steps)
        haptics.perform(HapticEvent.DRAG_START)
    }

    fun onMove(newValue: Float, steps: Int = 0) {
        val clamped = sanitizeFraction(newValue)
        if (!isDragging) {
            onStart(clamped, steps)
            return
        }
        val atStart = clamped <= EDGE_EPSILON
        val atEnd = clamped >= 1f - EDGE_EPSILON
        val crossedStart = atStart && !wasAtStartEdge
        val crossedEnd = atEnd && !wasAtEndEdge
        val currentStep = stepIndex(clamped, steps)

        when {
            crossedStart || crossedEnd -> haptics.perform(HapticEvent.DRAG_SNAP)
            steps > 0 && lastStep >= 0 && currentStep != lastStep && !atStart && !atEnd -> {
                haptics.perform(HapticEvent.SEGMENT_TICK)
            }
        }

        wasAtStartEdge = atStart
        wasAtEndEdge = atEnd
        lastStep = currentStep
    }

    fun onTap(value: Float, steps: Int = 0) {
        val clamped = sanitizeFraction(value)
        when {
            clamped <= EDGE_EPSILON || clamped >= 1f - EDGE_EPSILON -> {
                haptics.perform(HapticEvent.DRAG_SNAP)
            }
            steps > 0 -> haptics.perform(HapticEvent.SEGMENT_TICK)
            else -> haptics.perform(HapticEvent.DRAG_START)
        }
    }

    fun onEnd() {
        isDragging = false
        lastStep = -1
        wasAtStartEdge = false
        wasAtEndEdge = false
    }

    private fun sanitizeFraction(value: Float): Float {
        return value.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    }

    private fun stepIndex(value: Float, steps: Int): Int {
        val safe = sanitizeFraction(value)
        return if (steps > 0) (safe * steps).roundToInt().coerceIn(0, steps) else -1
    }

    private companion object {
        const val EDGE_EPSILON = 0.001f
    }
}

val LocalAppHaptics = staticCompositionLocalOf { AppHaptics(null, false) }

@Composable
fun rememberAppHaptics(enabled: Boolean): AppHaptics {
    val view = LocalView.current
    return remember(view, enabled) {
        AppHaptics(view = view, enabled = enabled)
    }
}
