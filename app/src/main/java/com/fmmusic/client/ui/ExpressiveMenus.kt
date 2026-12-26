package com.fmmusic.client.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Immutable
data class ExpressiveMenuItem(
    val title: String,
    val subtitle: String? = null,
    val icon: (@Composable () -> Unit)? = null,
    val trailing: (@Composable () -> Unit)? = null,
    val isDestructive: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

private fun groupedItemShape(
    index: Int,
    count: Int,
    outerRadius: Dp,
    innerRadius: Dp
): MorphSafeRoundedCornerShape {
    val safeCount = count.coerceAtLeast(1)
    val safeIndex = index.coerceIn(0, safeCount - 1)
    val topRadius = if (safeIndex == 0) outerRadius else innerRadius
    val bottomRadius = if (safeIndex == safeCount - 1) outerRadius else innerRadius
    return MorphSafeRoundedCornerShape(
        topStart = topRadius,
        topEnd = topRadius,
        bottomEnd = bottomRadius,
        bottomStart = bottomRadius
    )
}

@Composable
fun Material3MenuGroup(
    items: List<ExpressiveMenuItem>,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    outerRadius: Dp = 20.dp,
    innerRadius: Dp = 6.dp,
    itemGap: Dp = 2.dp
) {
    if (items.isEmpty()) return

    val haptics = LocalAppHaptics.current
    val componentShapes = LocalComponentShapes.current
    val errorColor = MaterialTheme.colorScheme.error
    val count = items.size

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(itemGap)
    ) {
        items.forEachIndexed { index, item ->
            val itemShape = groupedItemShape(
                index = index,
                count = count,
                outerRadius = outerRadius,
                innerRadius = innerRadius
            )
            val baseContainer = if (item.isDestructive && item.enabled) {
                lerp(containerColor, errorColor, 0.06f)
            } else {
                containerColor
            }
            val itemContainerColor = if (item.enabled) {
                baseContainer
            } else {
                baseContainer.copy(alpha = baseContainer.alpha * 0.55f)
            }
            val baseContent = if (item.isDestructive) errorColor else contentColor
            val itemContentColor = if (item.enabled) {
                baseContent
            } else {
                baseContent.copy(alpha = 0.38f)
            }
            val subtitleColor = if (item.isDestructive) {
                itemContentColor.copy(alpha = if (item.enabled) 0.78f else 0.34f)
            } else {
                itemContentColor.copy(alpha = if (item.enabled) 0.72f else 0.32f)
            }

            CompositionLocalProvider(
                LocalContentColor provides itemContentColor,
                LocalComponentShapes provides componentShapes.copy(MenuItemShape = itemShape)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(itemShape)
                        .springClickable(
                            pressedScale = 0.98f,
                            haptic = false,
                            enabled = item.enabled
                        ) {
                            haptics.perform(HapticEvent.PRESS)
                            item.onClick()
                        }
                        .background(itemContainerColor)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (item.icon != null) {
                        Box(
                            modifier = Modifier.size(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            item.icon.invoke()
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.Medium
                            ),
                            color = itemContentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!item.subtitle.isNullOrBlank()) {
                            Text(
                                text = item.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = subtitleColor,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (item.trailing != null) {
                        Box(contentAlignment = Alignment.Center) {
                            item.trailing.invoke()
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GroupedSectionCard(
    modifier: Modifier = Modifier,
    index: Int = 0,
    count: Int = 1,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    outerRadius: Dp = 20.dp,
    innerRadius: Dp = 6.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val componentShapes = LocalComponentShapes.current
    val shape = groupedItemShape(
        index = index,
        count = count,
        outerRadius = outerRadius,
        innerRadius = innerRadius
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        CompositionLocalProvider(
            LocalComponentShapes provides componentShapes.copy(CardShape = shape)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                content = content
            )
        }
    }
}

@Composable
fun PopupOriginReveal(
    visible: Boolean,
    modifier: Modifier = Modifier,
    transformOrigin: TransformOrigin = TransformOrigin(1f, 0f),
    content: @Composable () -> Unit
) {
    val transitionState = remember { MutableTransitionState(false) }
    LaunchedEffect(visible) {
        transitionState.targetState = visible
    }

    AnimatedVisibility(
        visibleState = transitionState,
        modifier = modifier,
        enter = scaleIn(
            initialScale = 0.86f,
            transformOrigin = transformOrigin,
            animationSpec = spring(
                dampingRatio = 0.72f,
                stiffness = Spring.StiffnessMediumLow
            )
        ) + fadeIn(animationSpec = tween(durationMillis = 150)),
        exit = scaleOut(
            targetScale = 0.90f,
            transformOrigin = transformOrigin,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            )
        ) + fadeOut(animationSpec = tween(durationMillis = 110))
    ) {
        content()
    }
}

@Composable
fun SwipeSongRow(
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onSwipeRight: (() -> Unit)? = null,
    onSwipeLeft: (() -> Unit)? = null,
    rightLabel: String = "Play next",
    leftLabel: String = "Queue",
    rightColor: Color = MaterialTheme.colorScheme.primary,
    leftColor: Color = MaterialTheme.colorScheme.secondary,
    isDestructiveLeft: Boolean = false,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val haptics = LocalAppHaptics.current
    val coroutineScope = rememberCoroutineScope()
    val errorColor = MaterialTheme.colorScheme.error

    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnSwipeRight by rememberUpdatedState(onSwipeRight)
    val currentOnSwipeLeft by rememberUpdatedState(onSwipeLeft)

    val hasRight = onSwipeRight != null
    val hasLeft = onSwipeLeft != null
    val canSwipe = enabled && (hasRight || hasLeft)

    val thresholdPx = with(density) { 88.dp.toPx() }
    val maxDragPx = with(density) { 128.dp.toPx() }
    val pillRadiusPx = with(density) { 16.dp.toPx() }
    val pillInsetHorizontalPx = with(density) { 4.dp.toPx() }
    val pillInsetVerticalPx = with(density) { 3.dp.toPx() }
    val offsetX = remember { Animatable(0f) }

    LaunchedEffect(canSwipe) {
        if (!canSwipe && offsetX.value != 0f) {
            offsetX.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    val gestureModifier = if (canSwipe) {
        Modifier.pointerInput(hasRight, hasLeft, thresholdPx, maxDragPx) {
            var rawDrag = 0f
            var lastDampedOffset = 0f
            var snapJob: Job? = null
            var dragStarted = false
            var crossedThreshold = false

            detectHorizontalDragGestures(
                onDragStart = {
                    snapJob?.cancel()
                    snapJob = null
                    rawDrag = offsetX.value
                    lastDampedOffset = offsetX.value
                    dragStarted = false
                    crossedThreshold = abs(rawDrag) >= thresholdPx
                },
                onDragEnd = {
                    snapJob?.cancel()
                    snapJob = null
                    val finalOffset = lastDampedOffset
                    val triggeredRight = finalOffset >= thresholdPx && currentOnSwipeRight != null
                    val triggeredLeft = finalOffset <= -thresholdPx && currentOnSwipeLeft != null
                    dragStarted = false
                    crossedThreshold = false
                    lastDampedOffset = 0f
                    if (currentEnabled) {
                        when {
                            triggeredRight -> currentOnSwipeRight?.invoke()
                            triggeredLeft -> currentOnSwipeLeft?.invoke()
                        }
                    }
                    coroutineScope.launch {
                        offsetX.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    }
                },
                onDragCancel = {
                    snapJob?.cancel()
                    snapJob = null
                    dragStarted = false
                    crossedThreshold = false
                    lastDampedOffset = 0f
                    coroutineScope.launch {
                        offsetX.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    }
                },
                onHorizontalDrag = { change, dragAmount ->
                    val allowRight = currentOnSwipeRight != null
                    val allowLeft = currentOnSwipeLeft != null
                    val proposed = rawDrag + dragAmount
                    val clampedRaw = when {
                        proposed > 0f && !allowRight -> 0f
                        proposed < 0f && !allowLeft -> 0f
                        else -> proposed
                    }
                    rawDrag = clampedRaw

                    val rawAbs = abs(clampedRaw)
                    val dampedAbs = if (rawAbs <= thresholdPx) {
                        rawAbs
                    } else {
                        thresholdPx + (rawAbs - thresholdPx) * 0.35f
                    }.coerceAtMost(maxDragPx)
                    val dampedOffset = if (clampedRaw >= 0f) dampedAbs else -dampedAbs
                    lastDampedOffset = dampedOffset

                    if (clampedRaw != 0f || (dragAmount > 0f && allowRight) || (dragAmount < 0f && allowLeft)) {
                        change.consume()
                    }
                    if (!dragStarted && dampedOffset != 0f) {
                        dragStarted = true
                        haptics.perform(HapticEvent.DRAG_START)
                    }

                    val nowCrossed = dampedAbs >= thresholdPx
                    if (nowCrossed && !crossedThreshold) {
                        crossedThreshold = true
                        haptics.perform(HapticEvent.DRAG_SNAP)
                    } else if (!nowCrossed && crossedThreshold) {
                        crossedThreshold = false
                    }

                    snapJob?.cancel()
                    snapJob = coroutineScope.launch {
                        offsetX.snapTo(dampedOffset)
                    }
                }
            )
        }
    } else {
        Modifier
    }

    val currentOffset = offsetX.value
    val isSwipingRight = currentOffset > 0f
    val progress = (abs(currentOffset) / thresholdPx).coerceIn(0f, 1f)
    val armed = progress >= 1f
    val iconScale by animateFloatAsState(
        targetValue = if (armed) 1.14f else 0.88f + (0.12f * progress),
        animationSpec = spring(
            dampingRatio = 0.65f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "swipeActionScale"
    )

    val resolvedLeftColor = if (isDestructiveLeft) errorColor else leftColor
    val activeAccent = if (isSwipingRight) rightColor else resolvedLeftColor
    val bgAlpha = if (armed) 0.24f else 0.10f + 0.10f * progress
    val revealLabelAlpha = ((progress - 0.12f) / 0.60f).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(gestureModifier)
    ) {
        if (abs(currentOffset) > 0.5f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawBehind {
                        val availWidth = (size.width - pillInsetHorizontalPx * 2f).coerceAtLeast(0f)
                        val availHeight = (size.height - pillInsetVerticalPx * 2f).coerceAtLeast(0f)
                        val revealWidth = abs(currentOffset).coerceIn(0f, availWidth)
                        if (revealWidth > 0f && availHeight > 0f) {
                            val leftX = if (isSwipingRight) {
                                pillInsetHorizontalPx
                            } else {
                                size.width - pillInsetHorizontalPx - revealWidth
                            }
                            drawRoundRect(
                                color = activeAccent.copy(alpha = bgAlpha),
                                topLeft = Offset(x = leftX, y = pillInsetVerticalPx),
                                size = Size(width = revealWidth, height = availHeight),
                                cornerRadius = CornerRadius(pillRadiusPx, pillRadiusPx)
                            )
                        }
                    }
                    .padding(horizontal = 18.dp),
                contentAlignment = if (isSwipingRight) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                Row(
                    modifier = Modifier.graphicsLayer {
                        alpha = revealLabelAlpha
                        scaleX = iconScale
                        scaleY = iconScale
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isSwipingRight) {
                        NextIcon(
                            modifier = Modifier.size(18.dp),
                            tint = activeAccent
                        )
                        Text(
                            text = rightLabel,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = activeAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = leftLabel,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = activeAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isDestructiveLeft) {
                            TrashIcon(
                                modifier = Modifier.size(18.dp),
                                tint = activeAccent
                            )
                        } else {
                            QueueMusicIcon(
                                modifier = Modifier.size(18.dp),
                                tint = activeAccent
                            )
                        }
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = offsetX.value }
        ) {
            content()
        }
    }
}
