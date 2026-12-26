package com.fmmusic.client.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Minimalist, high-performance vector icons drawn with pure Compose Canvas.
 * Zero external font/emoji dependencies, crisp 60fps rendering, perfectly scaled.
 */

@Composable
fun PlayIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val roundStroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        path.reset()
        path.moveTo(w * 0.34f, h * 0.24f)
        path.lineTo(w * 0.78f, h * 0.50f)
        path.lineTo(w * 0.34f, h * 0.76f)
        path.close()
        drawPath(path, color = tint, style = Fill)
        drawPath(path, color = tint, style = roundStroke)
    }
}

@Composable
fun PauseIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val barW = w * 0.20f
        val barH = h * 0.58f
        val top = h * 0.21f
        val r = barW * 0.45f

        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.24f, top),
            size = Size(barW, barH),
            cornerRadius = CornerRadius(r, r)
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.56f, top),
            size = Size(barW, barH),
            cornerRadius = CornerRadius(r, r)
        )
    }
}

@Composable
fun NextIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val roundStroke = Stroke(width = w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        path.reset()
        path.moveTo(w * 0.24f, h * 0.26f)
        path.lineTo(w * 0.60f, h * 0.50f)
        path.lineTo(w * 0.24f, h * 0.74f)
        path.close()
        drawPath(path, color = tint, style = Fill)
        drawPath(path, color = tint, style = roundStroke)
        val barW = w * 0.11f
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.71f, h * 0.22f),
            size = Size(barW, h * 0.56f),
            cornerRadius = CornerRadius(barW * 0.48f, barW * 0.48f)
        )
    }
}

@Composable
fun PrevIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val barW = w * 0.11f
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.18f, h * 0.22f),
            size = Size(barW, h * 0.56f),
            cornerRadius = CornerRadius(barW * 0.48f, barW * 0.48f)
        )
        val roundStroke = Stroke(width = w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        path.reset()
        path.moveTo(w * 0.76f, h * 0.26f)
        path.lineTo(w * 0.40f, h * 0.50f)
        path.lineTo(w * 0.76f, h * 0.74f)
        path.close()
        drawPath(path, color = tint, style = Fill)
        drawPath(path, color = tint, style = roundStroke)
    }
}

@Composable
fun ShuffleIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.09f

        // Top line crossing down
        val path1 = Path().apply {
            moveTo(w * 0.18f, h * 0.32f)
            cubicTo(w * 0.45f, h * 0.32f, w * 0.55f, h * 0.68f, w * 0.76f, h * 0.68f)
        }
        drawPath(path1, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round))

        // Arrow head 1
        val head1 = Path().apply {
            moveTo(w * 0.66f, h * 0.58f)
            lineTo(w * 0.78f, h * 0.68f)
            lineTo(w * 0.66f, h * 0.78f)
        }
        drawPath(head1, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // Bottom line crossing up
        val path2 = Path().apply {
            moveTo(w * 0.18f, h * 0.68f)
            cubicTo(w * 0.40f, h * 0.68f, w * 0.46f, h * 0.52f, w * 0.50f, h * 0.50f)
        }
        drawPath(path2, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round))

        val path3 = Path().apply {
            moveTo(w * 0.58f, h * 0.44f)
            cubicTo(w * 0.63f, h * 0.36f, w * 0.68f, h * 0.32f, w * 0.76f, h * 0.32f)
        }
        drawPath(path3, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round))

        // Arrow head 2
        val head2 = Path().apply {
            moveTo(w * 0.66f, h * 0.22f)
            lineTo(w * 0.78f, h * 0.32f)
            lineTo(w * 0.66f, h * 0.42f)
        }
        drawPath(head2, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun RepeatIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White,
    isOne: Boolean = false
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.09f

        // Loop top & right
        val loop1 = Path().apply {
            moveTo(w * 0.30f, h * 0.32f)
            lineTo(w * 0.70f, h * 0.32f)
            cubicTo(w * 0.82f, h * 0.32f, w * 0.82f, h * 0.50f, w * 0.82f, h * 0.50f)
        }
        drawPath(loop1, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round))

        // Top arrow
        val arrow1 = Path().apply {
            moveTo(w * 0.62f, h * 0.22f)
            lineTo(w * 0.74f, h * 0.32f)
            lineTo(w * 0.62f, h * 0.42f)
        }
        drawPath(arrow1, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))

        // Loop bottom & left
        val loop2 = Path().apply {
            moveTo(w * 0.70f, h * 0.68f)
            lineTo(w * 0.30f, h * 0.68f)
            cubicTo(w * 0.18f, h * 0.68f, w * 0.18f, h * 0.50f, w * 0.18f, h * 0.50f)
        }
        drawPath(loop2, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round))

        // Bottom arrow
        val arrow2 = Path().apply {
            moveTo(w * 0.38f, h * 0.58f)
            lineTo(w * 0.26f, h * 0.68f)
            lineTo(w * 0.38f, h * 0.78f)
        }
        drawPath(arrow2, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))

        if (isOne) {
            // Draw a subtle "1" in center
            val onePath = Path().apply {
                moveTo(w * 0.45f, h * 0.46f)
                lineTo(w * 0.50f, h * 0.42f)
                lineTo(w * 0.50f, h * 0.58f)
            }
            drawPath(onePath, color = tint, style = Stroke(width = strokeW * 1.1f, cap = StrokeCap.Round))
        }
    }
}

@Composable
fun HeartIcon(
    modifier: Modifier = Modifier.size(24.dp),
    isFilled: Boolean = false,
    tint: Color = Color.White
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        path.reset()
        path.moveTo(w * 0.5f, h * 0.82f)
        path.cubicTo(w * 0.15f, h * 0.55f, w * 0.08f, h * 0.32f, w * 0.24f, h * 0.20f)
        path.cubicTo(w * 0.38f, h * 0.10f, w * 0.48f, h * 0.22f, w * 0.5f, h * 0.30f)
        path.cubicTo(w * 0.52f, h * 0.22f, w * 0.62f, h * 0.10f, w * 0.76f, h * 0.20f)
        path.cubicTo(w * 0.92f, h * 0.32f, w * 0.85f, h * 0.55f, w * 0.5f, h * 0.82f)
        path.close()

        if (isFilled) {
            drawPath(path, color = tint, style = Fill)
        } else {
            drawPath(path, color = tint, style = Stroke(width = w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun DownloadIcon(
    modifier: Modifier = Modifier.size(24.dp),
    isDownloaded: Boolean = false,
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.09f

        if (isDownloaded) {
            // Checkmark in circle
            drawCircle(color = tint, radius = w * 0.42f, style = Stroke(width = strokeW))
            val checkPath = Path().apply {
                moveTo(w * 0.32f, h * 0.50f)
                lineTo(w * 0.46f, h * 0.64f)
                lineTo(w * 0.68f, h * 0.38f)
            }
            drawPath(checkPath, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            // Down arrow
            val arrow = Path().apply {
                moveTo(w * 0.50f, h * 0.18f)
                lineTo(w * 0.50f, h * 0.62f)
            }
            drawPath(arrow, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round))

            val head = Path().apply {
                moveTo(w * 0.34f, h * 0.48f)
                lineTo(w * 0.50f, h * 0.64f)
                lineTo(w * 0.66f, h * 0.48f)
            }
            drawPath(head, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))

            // Bottom tray
            val tray = Path().apply {
                moveTo(w * 0.22f, h * 0.80f)
                lineTo(w * 0.78f, h * 0.80f)
            }
            drawPath(tray, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round))
        }
    }
}

@Composable
fun ChevronDownIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.10f
        path.reset()
        path.moveTo(w * 0.22f, h * 0.38f)
        path.lineTo(w * 0.50f, h * 0.66f)
        path.lineTo(w * 0.78f, h * 0.38f)
        drawPath(path, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun PlusIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.10f
        drawLine(color = tint, start = Offset(w * 0.50f, h * 0.22f), end = Offset(w * 0.50f, h * 0.78f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(color = tint, start = Offset(w * 0.22f, h * 0.50f), end = Offset(w * 0.78f, h * 0.50f), strokeWidth = strokeW, cap = StrokeCap.Round)
    }
}

@Composable
fun SearchIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.09f
        val radius = w * 0.28f
        drawCircle(color = tint, center = Offset(w * 0.44f, h * 0.44f), radius = radius, style = Stroke(width = strokeW))
        drawLine(
            color = tint,
            start = Offset(w * 0.64f, h * 0.64f),
            end = Offset(w * 0.84f, h * 0.84f),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun HomeIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White,
    isFilled: Boolean = false
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.08f
        path.reset()
        path.moveTo(w * 0.50f, h * 0.16f)
        path.lineTo(w * 0.84f, h * 0.46f)
        path.lineTo(w * 0.74f, h * 0.46f)
        path.lineTo(w * 0.74f, h * 0.84f)
        path.lineTo(w * 0.26f, h * 0.84f)
        path.lineTo(w * 0.26f, h * 0.46f)
        path.lineTo(w * 0.16f, h * 0.46f)
        path.close()
        if (isFilled) {
            drawPath(path, color = tint, style = Fill)
            drawPath(path, color = tint, style = Stroke(width = strokeW * 0.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            drawPath(path, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun ExploreIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White,
    isFilled: Boolean = false
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.08f
        // Compass outer ring
        drawCircle(color = tint, radius = w * 0.38f, style = Stroke(width = strokeW))
        // Compass needle diamond
        val needle = Path().apply {
            moveTo(w * 0.50f, h * 0.26f)
            lineTo(w * 0.60f, h * 0.50f)
            lineTo(w * 0.50f, h * 0.74f)
            lineTo(w * 0.40f, h * 0.50f)
            close()
        }
        drawPath(needle, color = tint, style = if (isFilled) Fill else Stroke(width = strokeW * 0.8f))
    }
}

@Composable
fun LibraryIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White,
    isFilled: Boolean = false
) {
    val tilted = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.08f

        // Bottom horizontal shelf / bar
        drawLine(color = tint, start = Offset(w * 0.16f, h * 0.82f), end = Offset(w * 0.84f, h * 0.82f), strokeWidth = strokeW, cap = StrokeCap.Round)

        // Three playlist / library cards
        val r = w * 0.04f
        drawRoundRect(color = tint, topLeft = Offset(w * 0.20f, h * 0.22f), size = Size(w * 0.15f, h * 0.54f), cornerRadius = CornerRadius(r, r), style = if (isFilled) Fill else Stroke(width = strokeW))
        drawRoundRect(color = tint, topLeft = Offset(w * 0.42f, h * 0.22f), size = Size(w * 0.15f, h * 0.54f), cornerRadius = CornerRadius(r, r), style = if (isFilled) Fill else Stroke(width = strokeW))

        // Tilted card
        tilted.reset()
        tilted.moveTo(w * 0.64f, h * 0.26f)
        tilted.lineTo(w * 0.78f, h * 0.32f)
        tilted.lineTo(w * 0.70f, h * 0.76f)
        tilted.lineTo(w * 0.58f, h * 0.70f)
        tilted.close()
        drawPath(tilted, color = tint, style = if (isFilled) Fill else Stroke(width = strokeW, join = StrokeJoin.Round))
    }
}

@Composable
fun OfflineIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White,
    isFilled: Boolean = false
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.08f

        // Folder outline
        val folder = Path().apply {
            moveTo(w * 0.18f, h * 0.34f)
            lineTo(w * 0.40f, h * 0.34f)
            lineTo(w * 0.48f, h * 0.42f)
            lineTo(w * 0.82f, h * 0.42f)
            lineTo(w * 0.82f, h * 0.80f)
            lineTo(w * 0.18f, h * 0.80f)
            close()
        }
        drawPath(folder, color = tint, style = if (isFilled) Fill else Stroke(width = strokeW, join = StrokeJoin.Round))

        // Inside down arrow
        val arrow = Path().apply {
            moveTo(w * 0.50f, h * 0.48f)
            lineTo(w * 0.50f, h * 0.68f)
        }
        drawPath(arrow, color = if (isFilled) Color.Black else tint, style = Stroke(width = strokeW, cap = StrokeCap.Round))
        val head = Path().apply {
            moveTo(w * 0.40f, h * 0.60f)
            lineTo(w * 0.50f, h * 0.70f)
            lineTo(w * 0.60f, h * 0.60f)
        }
        drawPath(head, color = if (isFilled) Color.Black else tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun PaletteIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.08f
        // Palette circle outline
        drawCircle(color = tint, center = Offset(w * 0.5f, h * 0.5f), radius = w * 0.38f, style = Stroke(width = strokeW))
        // 3 paint dots
        val r = w * 0.06f
        drawCircle(color = tint, center = Offset(w * 0.36f, h * 0.38f), radius = r)
        drawCircle(color = tint, center = Offset(w * 0.54f, h * 0.34f), radius = r)
        drawCircle(color = tint, center = Offset(w * 0.64f, h * 0.48f), radius = r)
    }
}

@Composable
fun SettingsIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.08f
        // Minimal horizontal slider controls icon
        drawLine(color = tint, start = Offset(w * 0.18f, h * 0.32f), end = Offset(w * 0.82f, h * 0.32f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawCircle(color = tint, center = Offset(w * 0.38f, h * 0.32f), radius = w * 0.11f)

        drawLine(color = tint, start = Offset(w * 0.18f, h * 0.68f), end = Offset(w * 0.82f, h * 0.68f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawCircle(color = tint, center = Offset(w * 0.62f, h * 0.68f), radius = w * 0.11f)
    }
}

@Composable
fun TimerIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White,
    isActive: Boolean = false
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.08f

        // Stopwatch circle
        drawCircle(color = tint, center = Offset(w * 0.50f, h * 0.54f), radius = w * 0.34f, style = Stroke(width = strokeW))

        // Top button
        drawLine(color = tint, start = Offset(w * 0.42f, h * 0.12f), end = Offset(w * 0.58f, h * 0.12f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(color = tint, start = Offset(w * 0.50f, h * 0.12f), end = Offset(w * 0.50f, h * 0.20f), strokeWidth = strokeW, cap = StrokeCap.Round)

        // Clock hand
        drawLine(color = tint, start = Offset(w * 0.50f, h * 0.54f), end = Offset(w * 0.66f, h * 0.42f), strokeWidth = strokeW, cap = StrokeCap.Round)
    }
}

/**
 * Official FM Music Eighth-Note Brand Logo
 * Rendered using precision vector path with hollow note head and curved flag.
 */
@Composable
fun MusicNoteLogo(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    val path = remember { Path().apply { fillType = PathFillType.EvenOdd } }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        path.reset()
        path.fillType = PathFillType.EvenOdd

        // Outer contour of the eighth note
        path.moveTo(w * 0.523f, h * 0.222f)
        path.cubicTo(w * 0.523f, h * 0.222f, w * 0.542f, h * 0.287f, w * 0.593f, h * 0.343f)
        path.cubicTo(w * 0.639f, h * 0.394f, w * 0.699f, h * 0.426f, w * 0.704f, h * 0.509f)
        path.cubicTo(w * 0.708f, h * 0.565f, w * 0.685f, h * 0.593f, w * 0.676f, h * 0.597f)
        path.cubicTo(w * 0.667f, h * 0.597f, w * 0.667f, h * 0.574f, w * 0.653f, h * 0.523f)
        path.cubicTo(w * 0.634f, h * 0.458f, w * 0.583f, h * 0.412f, w * 0.551f, h * 0.384f)
        path.lineTo(w * 0.551f, h * 0.628f)
        path.cubicTo(w * 0.537f, h * 0.619f, w * 0.514f, h * 0.609f, w * 0.481f, h * 0.604f)
        path.cubicTo(w * 0.398f, h * 0.589f, w * 0.319f, h * 0.628f, w * 0.306f, h * 0.690f)
        path.cubicTo(w * 0.292f, h * 0.752f, w * 0.347f, h * 0.813f, w * 0.431f, h * 0.828f)
        path.cubicTo(w * 0.514f, h * 0.843f, w * 0.581f, h * 0.807f, w * 0.595f, h * 0.745f)
        path.cubicTo(w * 0.600f, h * 0.722f, w * 0.597f, h * 0.696f, w * 0.588f, h * 0.671f)
        path.lineTo(w * 0.588f, h * 0.278f)
        path.cubicTo(w * 0.588f, h * 0.250f, w * 0.583f, h * 0.222f, w * 0.523f, h * 0.222f)
        path.close()

        // Inner hole for the hollow note head
        path.moveTo(w * 0.449f, h * 0.650f)
        path.cubicTo(w * 0.495f, h * 0.658f, w * 0.532f, h * 0.693f, w * 0.525f, h * 0.727f)
        path.cubicTo(w * 0.518f, h * 0.761f, w * 0.469f, h * 0.782f, w * 0.422f, h * 0.774f)
        path.cubicTo(w * 0.376f, h * 0.766f, w * 0.350f, h * 0.731f, w * 0.357f, h * 0.697f)
        path.cubicTo(w * 0.365f, h * 0.663f, w * 0.403f, h * 0.642f, w * 0.449f, h * 0.650f)
        path.close()
        drawPath(path, color = tint, style = Fill)
    }
}

@Composable
fun HistoryIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        // Open counter-clockwise arc
        drawArc(
            color = tint,
            startAngle = -140f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(w * 0.16f, h * 0.16f),
            size = Size(w * 0.68f, h * 0.68f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        // Arrow head on left top
        val arrow = Path().apply {
            moveTo(w * 0.14f, h * 0.22f)
            lineTo(w * 0.18f, h * 0.38f)
            lineTo(w * 0.32f, h * 0.34f)
        }
        drawPath(arrow, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
        // Clock hands
        drawLine(color = tint, start = Offset(w * 0.50f, h * 0.32f), end = Offset(w * 0.50f, h * 0.52f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(color = tint, start = Offset(w * 0.50f, h * 0.52f), end = Offset(w * 0.64f, h * 0.60f), strokeWidth = strokeW, cap = StrokeCap.Round)
    }
}

@Composable
fun CommunityIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.08f
        // Primary user head & shoulders
        drawCircle(color = tint, center = Offset(w * 0.38f, h * 0.33f), radius = w * 0.13f, style = Stroke(width = strokeW))
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.14f, h * 0.54f),
            size = Size(w * 0.48f, h * 0.44f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        // Secondary user head & shoulders
        drawCircle(color = tint, center = Offset(w * 0.68f, h * 0.38f), radius = w * 0.105f, style = Stroke(width = strokeW))
        drawArc(
            color = tint,
            startAngle = 200f,
            sweepAngle = 160f,
            useCenter = false,
            topLeft = Offset(w * 0.50f, h * 0.57f),
            size = Size(w * 0.38f, h * 0.38f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun PersonProfileIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        drawCircle(color = tint, center = Offset(w * 0.50f, h * 0.33f), radius = w * 0.16f, style = Stroke(width = strokeW))
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.20f, h * 0.56f),
            size = Size(w * 0.60f, h * 0.50f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun ChevronRightIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color.White
) {
    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        path.reset()
        path.moveTo(w * 0.36f, h * 0.22f)
        path.lineTo(w * 0.66f, h * 0.50f)
        path.lineTo(w * 0.36f, h * 0.78f)
        drawPath(path, color = tint, style = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun DiceIcon(
    modifier: Modifier = Modifier.size(28.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.16f, h * 0.16f),
            size = Size(w * 0.68f, h * 0.68f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
            style = Stroke(width = strokeW)
        )
        val pipR = w * 0.06f
        drawCircle(color = tint, center = Offset(w * 0.34f, h * 0.34f), radius = pipR)
        drawCircle(color = tint, center = Offset(w * 0.66f, h * 0.34f), radius = pipR)
        drawCircle(color = tint, center = Offset(w * 0.50f, h * 0.50f), radius = pipR)
        drawCircle(color = tint, center = Offset(w * 0.34f, h * 0.66f), radius = pipR)
        drawCircle(color = tint, center = Offset(w * 0.66f, h * 0.66f), radius = pipR)
    }
}

@Composable
fun MoreVertIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val r = w * 0.09f
        drawCircle(color = tint, center = Offset(w * 0.50f, h * 0.24f), radius = r)
        drawCircle(color = tint, center = Offset(w * 0.50f, h * 0.50f), radius = r)
        drawCircle(color = tint, center = Offset(w * 0.50f, h * 0.76f), radius = r)
    }
}

@Composable
fun ChartIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val barW = w * 0.16f
        drawRoundRect(color = tint, topLeft = Offset(w * 0.16f, h * 0.52f), size = Size(barW, h * 0.32f), cornerRadius = CornerRadius(barW / 2f, barW / 2f))
        drawRoundRect(color = tint, topLeft = Offset(w * 0.42f, h * 0.24f), size = Size(barW, h * 0.60f), cornerRadius = CornerRadius(barW / 2f, barW / 2f))
        drawRoundRect(color = tint, topLeft = Offset(w * 0.68f, h * 0.38f), size = Size(barW, h * 0.46f), cornerRadius = CornerRadius(barW / 2f, barW / 2f))
    }
}

@Composable
fun CacheSyncIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        drawArc(
            color = tint,
            startAngle = 210f,
            sweepAngle = 120f,
            useCenter = false,
            topLeft = Offset(w * 0.18f, h * 0.18f),
            size = Size(w * 0.64f, h * 0.64f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        drawArc(
            color = tint,
            startAngle = 30f,
            sweepAngle = 120f,
            useCenter = false,
            topLeft = Offset(w * 0.18f, h * 0.18f),
            size = Size(w * 0.64f, h * 0.64f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        val topArrow = Path().apply {
            moveTo(w * 0.72f, h * 0.22f)
            lineTo(w * 0.78f, h * 0.38f)
            lineTo(w * 0.62f, h * 0.36f)
        }
        drawPath(topArrow, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
        val botArrow = Path().apply {
            moveTo(w * 0.28f, h * 0.78f)
            lineTo(w * 0.22f, h * 0.62f)
            lineTo(w * 0.38f, h * 0.64f)
        }
        drawPath(botArrow, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun CloudUploadIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        val cloud = Path().apply {
            moveTo(w * 0.28f, h * 0.70f)
            lineTo(w * 0.74f, h * 0.70f)
            cubicTo(w * 0.86f, h * 0.70f, w * 0.90f, h * 0.56f, w * 0.80f, h * 0.48f)
            cubicTo(w * 0.80f, h * 0.32f, w * 0.64f, h * 0.24f, w * 0.50f, h * 0.30f)
            cubicTo(w * 0.38f, h * 0.22f, w * 0.22f, h * 0.32f, w * 0.24f, h * 0.46f)
            cubicTo(w * 0.14f, h * 0.50f, w * 0.15f, h * 0.70f, w * 0.28f, h * 0.70f)
        }
        drawPath(cloud, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(color = tint, start = Offset(w * 0.50f, h * 0.76f), end = Offset(w * 0.50f, h * 0.44f), strokeWidth = strokeW, cap = StrokeCap.Round)
        val arrow = Path().apply {
            moveTo(w * 0.39f, h * 0.54f)
            lineTo(w * 0.50f, h * 0.43f)
            lineTo(w * 0.61f, h * 0.54f)
        }
        drawPath(arrow, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun QueueMusicIcon(
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = Color.White
) {
    val playTri = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.09f
        drawLine(color = tint, start = Offset(w * 0.16f, h * 0.28f), end = Offset(w * 0.84f, h * 0.28f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(color = tint, start = Offset(w * 0.16f, h * 0.50f), end = Offset(w * 0.84f, h * 0.50f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(color = tint, start = Offset(w * 0.16f, h * 0.72f), end = Offset(w * 0.56f, h * 0.72f), strokeWidth = strokeW, cap = StrokeCap.Round)
        playTri.reset()
        playTri.moveTo(w * 0.70f, h * 0.64f)
        playTri.lineTo(w * 0.84f, h * 0.72f)
        playTri.lineTo(w * 0.70f, h * 0.80f)
        playTri.close()
        drawPath(playTri, color = tint, style = Fill)
        drawPath(playTri, color = tint, style = Stroke(width = w * 0.055f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun HeadphonesIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.09f
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.18f, h * 0.18f),
            size = Size(w * 0.64f, h * 0.64f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.16f, h * 0.52f),
            size = Size(w * 0.18f, h * 0.30f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
            style = Stroke(width = strokeW)
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.66f, h * 0.52f),
            size = Size(w * 0.18f, h * 0.30f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
            style = Stroke(width = strokeW)
        )
    }
}

@Composable
fun VideoSquareIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.14f, h * 0.22f),
            size = Size(w * 0.72f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
            style = Stroke(width = strokeW)
        )
        val tri = Path().apply {
            moveTo(w * 0.43f, h * 0.38f)
            lineTo(w * 0.62f, h * 0.50f)
            lineTo(w * 0.43f, h * 0.62f)
            close()
        }
        drawPath(tri, color = tint, style = Fill)
        drawPath(tri, color = tint, style = Stroke(width = w * 0.05f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun ShareIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        val r = w * 0.105f
        drawLine(color = tint, start = Offset(w * 0.34f, h * 0.46f), end = Offset(w * 0.64f, h * 0.28f), strokeWidth = strokeW)
        drawLine(color = tint, start = Offset(w * 0.34f, h * 0.54f), end = Offset(w * 0.64f, h * 0.72f), strokeWidth = strokeW)
        drawCircle(color = tint, center = Offset(w * 0.26f, h * 0.50f), radius = r, style = Stroke(width = strokeW))
        drawCircle(color = tint, center = Offset(w * 0.72f, h * 0.24f), radius = r, style = Stroke(width = strokeW))
        drawCircle(color = tint, center = Offset(w * 0.72f, h * 0.76f), radius = r, style = Stroke(width = strokeW))
    }
}

@Composable
fun EqualizerIcon(
    modifier: Modifier = Modifier.size(22.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        val knobR = w * 0.085f
        // Column 1
        drawLine(color = tint, start = Offset(w * 0.24f, h * 0.18f), end = Offset(w * 0.24f, h * 0.82f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawCircle(color = tint, center = Offset(w * 0.24f, h * 0.36f), radius = knobR)
        // Column 2
        drawLine(color = tint, start = Offset(w * 0.50f, h * 0.18f), end = Offset(w * 0.50f, h * 0.82f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawCircle(color = tint, center = Offset(w * 0.50f, h * 0.66f), radius = knobR)
        // Column 3
        drawLine(color = tint, start = Offset(w * 0.76f, h * 0.18f), end = Offset(w * 0.76f, h * 0.82f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawCircle(color = tint, center = Offset(w * 0.76f, h * 0.44f), radius = knobR)
    }
}

@Composable
fun LyricsIcon(
    modifier: Modifier = Modifier.size(22.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        val bubble = Path().apply {
            moveTo(w * 0.22f, h * 0.20f)
            lineTo(w * 0.78f, h * 0.20f)
            quadraticBezierTo(w * 0.86f, h * 0.20f, w * 0.86f, h * 0.30f)
            lineTo(w * 0.86f, h * 0.64f)
            quadraticBezierTo(w * 0.86f, h * 0.74f, w * 0.78f, h * 0.74f)
            lineTo(w * 0.38f, h * 0.74f)
            lineTo(w * 0.18f, h * 0.86f)
            lineTo(w * 0.18f, h * 0.30f)
            quadraticBezierTo(w * 0.18f, h * 0.20f, w * 0.22f, h * 0.20f)
            close()
        }
        drawPath(bubble, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(color = tint, start = Offset(w * 0.32f, h * 0.38f), end = Offset(w * 0.70f, h * 0.38f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(color = tint, start = Offset(w * 0.32f, h * 0.54f), end = Offset(w * 0.56f, h * 0.54f), strokeWidth = strokeW, cap = StrokeCap.Round)
    }
}

@Composable
fun SortArrowIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.10f
        drawLine(color = tint, start = Offset(w * 0.50f, h * 0.18f), end = Offset(w * 0.50f, h * 0.78f), strokeWidth = strokeW, cap = StrokeCap.Round)
        val head = Path().apply {
            moveTo(w * 0.26f, h * 0.56f)
            lineTo(w * 0.50f, h * 0.80f)
            lineTo(w * 0.74f, h * 0.56f)
        }
        drawPath(head, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun GridViewIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val s = w * 0.28f
        val r = CornerRadius(w * 0.06f, w * 0.06f)
        val strokeW = w * 0.085f
        drawRoundRect(color = tint, topLeft = Offset(w * 0.16f, h * 0.16f), size = Size(s, s), cornerRadius = r, style = Stroke(width = strokeW))
        drawRoundRect(color = tint, topLeft = Offset(w * 0.56f, h * 0.16f), size = Size(s, s), cornerRadius = r, style = Stroke(width = strokeW))
        drawRoundRect(color = tint, topLeft = Offset(w * 0.16f, h * 0.56f), size = Size(s, s), cornerRadius = r, style = Stroke(width = strokeW))
        drawRoundRect(color = tint, topLeft = Offset(w * 0.56f, h * 0.56f), size = Size(s, s), cornerRadius = r, style = Stroke(width = strokeW))
    }
}

@Composable
fun ListViewIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.095f
        val r = w * 0.055f
        listOf(0.28f, 0.50f, 0.72f).forEach { y ->
            drawCircle(color = tint, center = Offset(w * 0.20f, h * y), radius = r)
            drawLine(color = tint, start = Offset(w * 0.36f, h * y), end = Offset(w * 0.84f, h * y), strokeWidth = strokeW, cap = StrokeCap.Round)
        }
    }
}

@Composable
fun CheckIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.20f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.74f)
            lineTo(w * 0.80f, h * 0.28f)
        }
        drawPath(path, color = tint, style = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun BackArrowIcon(
    modifier: Modifier = Modifier.size(22.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.095f
        drawLine(color = tint, start = Offset(w * 0.78f, h * 0.50f), end = Offset(w * 0.22f, h * 0.50f), strokeWidth = strokeW, cap = StrokeCap.Round)
        val path = Path().apply {
            moveTo(w * 0.46f, h * 0.26f)
            lineTo(w * 0.22f, h * 0.50f)
            lineTo(w * 0.46f, h * 0.74f)
        }
        drawPath(path, color = tint, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun PinDiscIcon(
    modifier: Modifier = Modifier.size(14.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawCircle(color = tint, center = Offset(w * 0.50f, h * 0.50f), radius = w * 0.40f, style = Stroke(width = w * 0.12f))
        drawCircle(color = tint, center = Offset(w * 0.50f, h * 0.50f), radius = w * 0.14f)
    }
}

@Composable
fun RadioIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        val cx = w * 0.50f
        val cy = h * 0.50f
        drawCircle(color = tint, center = Offset(cx, cy), radius = w * 0.11f)
        drawArc(
            color = tint,
            startAngle = -50f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = Offset(cx - w * 0.25f, cy - h * 0.25f),
            size = Size(w * 0.50f, h * 0.50f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        drawArc(
            color = tint,
            startAngle = 130f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = Offset(cx - w * 0.25f, cy - h * 0.25f),
            size = Size(w * 0.50f, h * 0.50f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        drawArc(
            color = tint,
            startAngle = -55f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(cx - w * 0.42f, cy - h * 0.42f),
            size = Size(w * 0.84f, h * 0.84f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        drawArc(
            color = tint,
            startAngle = 125f,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(cx - w * 0.42f, cy - h * 0.42f),
            size = Size(w * 0.84f, h * 0.84f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
    }
}

@Composable
fun VolumeIcon(
    muted: Boolean = false,
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White
) {
    val speakerPath = remember { Path() }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        speakerPath.reset()
        speakerPath.moveTo(w * 0.14f, h * 0.38f)
        speakerPath.lineTo(w * 0.32f, h * 0.38f)
        speakerPath.lineTo(w * 0.54f, h * 0.20f)
        speakerPath.lineTo(w * 0.54f, h * 0.80f)
        speakerPath.lineTo(w * 0.32f, h * 0.62f)
        speakerPath.lineTo(w * 0.14f, h * 0.62f)
        speakerPath.close()
        drawPath(speakerPath, color = tint)
        if (muted) {
            drawLine(color = tint, start = Offset(w * 0.68f, h * 0.36f), end = Offset(w * 0.90f, h * 0.64f), strokeWidth = strokeW, cap = StrokeCap.Round)
            drawLine(color = tint, start = Offset(w * 0.90f, h * 0.36f), end = Offset(w * 0.68f, h * 0.64f), strokeWidth = strokeW, cap = StrokeCap.Round)
        } else {
            drawArc(
                color = tint,
                startAngle = -45f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(w * 0.50f, h * 0.30f),
                size = Size(w * 0.26f, h * 0.40f),
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
            drawArc(
                color = tint,
                startAngle = -50f,
                sweepAngle = 100f,
                useCenter = false,
                topLeft = Offset(w * 0.56f, h * 0.18f),
                size = Size(w * 0.34f, h * 0.64f),
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
fun FolderIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.085f
        val path = Path().apply {
            moveTo(w * 0.12f, h * 0.24f)
            lineTo(w * 0.40f, h * 0.24f)
            lineTo(w * 0.50f, h * 0.34f)
            lineTo(w * 0.88f, h * 0.34f)
            lineTo(w * 0.88f, h * 0.78f)
            lineTo(w * 0.12f, h * 0.78f)
            close()
        }
        drawPath(path, color = tint, style = Stroke(width = strokeW, join = StrokeJoin.Round))
    }
}

@Composable
fun CloseIcon(
    modifier: Modifier = Modifier.size(16.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.11f
        drawLine(color = tint, start = Offset(w * 0.25f, h * 0.25f), end = Offset(w * 0.75f, h * 0.75f), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(color = tint, start = Offset(w * 0.75f, h * 0.25f), end = Offset(w * 0.25f, h * 0.75f), strokeWidth = strokeW, cap = StrokeCap.Round)
    }
}

@Composable
fun MoreHorizIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val r = size.minDimension * 0.095f
        val cy = size.height * 0.50f
        drawCircle(color = tint, radius = r, center = Offset(size.width * 0.22f, cy))
        drawCircle(color = tint, radius = r, center = Offset(size.width * 0.50f, cy))
        drawCircle(color = tint, radius = r, center = Offset(size.width * 0.78f, cy))
    }
}

@Composable
fun ExpandCornersIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White,
    collapsed: Boolean = false
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.11f
        if (!collapsed) {
            // 4 corner brackets pointing outward
            drawPath(
                Path().apply {
                    moveTo(w * 0.18f, h * 0.38f); lineTo(w * 0.18f, h * 0.18f); lineTo(w * 0.38f, h * 0.18f)
                    moveTo(w * 0.62f, h * 0.18f); lineTo(w * 0.82f, h * 0.18f); lineTo(w * 0.82f, h * 0.38f)
                    moveTo(w * 0.18f, h * 0.62f); lineTo(w * 0.18f, h * 0.82f); lineTo(w * 0.38f, h * 0.82f)
                    moveTo(w * 0.62f, h * 0.82f); lineTo(w * 0.82f, h * 0.82f); lineTo(w * 0.82f, h * 0.62f)
                },
                color = tint,
                style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        } else {
            // 4 corner brackets pointing inward
            drawPath(
                Path().apply {
                    moveTo(w * 0.38f, h * 0.18f); lineTo(w * 0.38f, h * 0.38f); lineTo(w * 0.18f, h * 0.38f)
                    moveTo(w * 0.62f, h * 0.18f); lineTo(w * 0.62f, h * 0.38f); lineTo(w * 0.82f, h * 0.38f)
                    moveTo(w * 0.38f, h * 0.82f); lineTo(w * 0.38f, h * 0.62f); lineTo(w * 0.18f, h * 0.62f)
                    moveTo(w * 0.62f, h * 0.82f); lineTo(w * 0.62f, h * 0.62f); lineTo(w * 0.82f, h * 0.62f)
                },
                color = tint,
                style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
fun CopyIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.095f
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.34f, h * 0.28f),
            size = androidx.compose.ui.geometry.Size(w * 0.48f, h * 0.56f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.08f, w * 0.08f),
            style = Stroke(width = strokeW)
        )
        drawPath(
            Path().apply {
                moveTo(w * 0.26f, h * 0.70f)
                lineTo(w * 0.20f, h * 0.70f)
                lineTo(w * 0.20f, h * 0.18f)
                lineTo(w * 0.66f, h * 0.18f)
                lineTo(w * 0.66f, h * 0.24f)
            },
            color = tint,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun TranslateIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = w * 0.09f
        // Compact 'A' & glyph stroke
        drawPath(
            Path().apply {
                moveTo(w * 0.16f, h * 0.80f); lineTo(w * 0.34f, h * 0.22f); lineTo(w * 0.52f, h * 0.80f)
                moveTo(w * 0.22f, h * 0.62f); lineTo(w * 0.46f, h * 0.62f)
                moveTo(w * 0.60f, h * 0.32f); lineTo(w * 0.88f, h * 0.32f)
                moveTo(w * 0.74f, h * 0.22f); lineTo(w * 0.74f, h * 0.56f)
                moveTo(w * 0.62f, h * 0.56f); lineTo(w * 0.86f, h * 0.80f)
            },
            color = tint,
            style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun FastForwardDotsIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawPath(
            Path().apply {
                moveTo(w * 0.16f, h * 0.26f); lineTo(w * 0.48f, h * 0.50f); lineTo(w * 0.16f, h * 0.74f); close()
                moveTo(w * 0.52f, h * 0.26f); lineTo(w * 0.84f, h * 0.50f); lineTo(w * 0.52f, h * 0.74f); close()
            },
            color = tint
        )
    }
}

/**
 * Geometric tilted "FM" brand monogram matching the FM Music design sheets.
 */
@Composable
fun FmBrandMark(
    modifier: Modifier = Modifier.size(28.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Stylized bold F
        val fPath = Path().apply {
            moveTo(w * 0.08f, h * 0.22f)
            lineTo(w * 0.44f, h * 0.22f)
            lineTo(w * 0.41f, h * 0.36f)
            lineTo(w * 0.20f, h * 0.36f)
            lineTo(w * 0.18f, h * 0.46f)
            lineTo(w * 0.37f, h * 0.46f)
            lineTo(w * 0.34f, h * 0.59f)
            lineTo(w * 0.15f, h * 0.59f)
            lineTo(w * 0.11f, h * 0.80f)
            lineTo(w * 0.00f, h * 0.80f)
            close()
        }
        drawPath(fPath, color = tint, style = Fill)

        // Stylized bold M interlocking next to F
        val mPath = Path().apply {
            moveTo(w * 0.38f, h * 0.80f)
            lineTo(w * 0.48f, h * 0.22f)
            lineTo(w * 0.62f, h * 0.22f)
            lineTo(w * 0.67f, h * 0.54f)
            lineTo(w * 0.82f, h * 0.22f)
            lineTo(w * 0.96f, h * 0.22f)
            lineTo(w * 0.88f, h * 0.80f)
            lineTo(w * 0.76f, h * 0.80f)
            lineTo(w * 0.81f, h * 0.44f)
            lineTo(w * 0.67f, h * 0.72f)
            lineTo(w * 0.59f, h * 0.72f)
            lineTo(w * 0.54f, h * 0.44f)
            lineTo(w * 0.49f, h * 0.80f)
            close()
        }
        drawPath(mPath, color = tint, style = Fill)
    }
}

@Composable
fun DragHandleIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val r = size.minDimension * 0.095f
        val x1 = size.width * 0.34f
        val x2 = size.width * 0.66f
        listOf(0.24f, 0.50f, 0.76f).forEach { y ->
            drawCircle(color = tint, radius = r, center = Offset(x1, size.height * y))
            drawCircle(color = tint, radius = r, center = Offset(x2, size.height * y))
        }
    }
}

@Composable
fun TrashIcon(
    modifier: Modifier = Modifier.size(20.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sw = w * 0.085f
        drawLine(color = tint, start = Offset(w * 0.20f, h * 0.26f), end = Offset(w * 0.80f, h * 0.26f), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color = tint, start = Offset(w * 0.40f, h * 0.16f), end = Offset(w * 0.60f, h * 0.16f), strokeWidth = sw, cap = StrokeCap.Round)
        val body = Path().apply {
            moveTo(w * 0.28f, h * 0.26f)
            lineTo(w * 0.32f, h * 0.82f)
            lineTo(w * 0.68f, h * 0.82f)
            lineTo(w * 0.72f, h * 0.26f)
        }
        drawPath(body, color = tint, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(color = tint, start = Offset(w * 0.44f, h * 0.42f), end = Offset(w * 0.44f, h * 0.68f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
        drawLine(color = tint, start = Offset(w * 0.56f, h * 0.42f), end = Offset(w * 0.56f, h * 0.68f), strokeWidth = sw * 0.85f, cap = StrokeCap.Round)
    }
}

@Composable
fun EqualizerBarsIcon(
    modifier: Modifier = Modifier.size(18.dp),
    tint: Color = Color.White
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val barW = w * 0.16f
        val r = CornerRadius(barW / 2f, barW / 2f)
        drawRoundRect(color = tint, topLeft = Offset(w * 0.16f, h * 0.48f), size = Size(barW, h * 0.36f), cornerRadius = r)
        drawRoundRect(color = tint, topLeft = Offset(w * 0.42f, h * 0.20f), size = Size(barW, h * 0.64f), cornerRadius = r)
        drawRoundRect(color = tint, topLeft = Offset(w * 0.68f, h * 0.36f), size = Size(barW, h * 0.48f), cornerRadius = r)
    }
}
