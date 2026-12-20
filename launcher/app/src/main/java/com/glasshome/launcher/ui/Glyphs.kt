package com.glasshome.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate

/** Tiny hand-drawn icons, which avoids pulling in an icon library. */
enum class Glyph { Grid, Gear, Palette, Mic, Input, Home, Search, Play, Previous, Next, Wifi, Picture, Tv, Speaker, Equalizer, Bluetooth, Remote, Clock, Sparkle, Trash }

@Composable
fun GlyphIcon(glyph: Glyph, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        when (glyph) {
            Glyph.Grid -> drawGrid(color)
            Glyph.Gear -> drawGear(color)
            Glyph.Palette -> drawPalette(color)
            Glyph.Mic -> drawMic(color)
            Glyph.Input -> drawInput(color)
            Glyph.Home -> drawHome(color)
            Glyph.Search -> drawSearch(color)
            Glyph.Play -> drawPlay(color)
            Glyph.Previous -> drawSkip(color, forward = false)
            Glyph.Next -> drawSkip(color, forward = true)
            Glyph.Wifi -> drawWifi(color)
            Glyph.Picture -> drawPicture(color)
            Glyph.Tv -> drawTv(color)
            Glyph.Speaker -> drawSpeaker(color)
            Glyph.Equalizer -> drawEqualizer(color)
            Glyph.Bluetooth -> drawBluetooth(color)
            Glyph.Remote -> drawRemote(color)
            Glyph.Clock -> drawClock(color)
            Glyph.Sparkle -> drawSparkle(color)
            Glyph.Trash -> drawTrash(color)
        }
    }
}

/** Clean up: a big four-point sparkle with a small one beside it. */
private fun DrawScope.drawSparkle(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    fun star(cx: Float, cy: Float, s: Float) {
        val k = s * 0.16f // how far the curved sides stay from the centre
        val path = Path().apply {
            moveTo(cx, cy - s)
            cubicTo(cx + k, cy - k, cx + k, cy - k, cx + s, cy)
            cubicTo(cx + k, cy + k, cx + k, cy + k, cx, cy + s)
            cubicTo(cx - k, cy + k, cx - k, cy + k, cx - s, cy)
            cubicTo(cx - k, cy - k, cx - k, cy - k, cx, cy - s)
            close()
        }
        drawPath(path, color)
    }
    star(c.x - r * 0.14f, c.y + r * 0.12f, r * 0.80f)
    star(c.x + r * 0.60f, c.y - r * 0.58f, r * 0.34f)
}

/** App cache: a bin. */
private fun DrawScope.drawTrash(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.14f
    drawLine(color, Offset(c.x - r * 0.78f, c.y - r * 0.56f), Offset(c.x + r * 0.78f, c.y - r * 0.56f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(c.x - r * 0.24f, c.y - r * 0.82f), Offset(c.x + r * 0.24f, c.y - r * 0.82f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawRoundRect(
        color = color,
        topLeft = Offset(c.x - r * 0.56f, c.y - r * 0.36f),
        size = Size(r * 1.12f, r * 1.22f),
        cornerRadius = CornerRadius(r * 0.18f),
        style = Stroke(width = stroke),
    )
    drawLine(color, Offset(c.x - r * 0.19f, c.y - r * 0.10f), Offset(c.x - r * 0.19f, c.y + r * 0.60f), strokeWidth = stroke * 0.85f, cap = StrokeCap.Round)
    drawLine(color, Offset(c.x + r * 0.19f, c.y - r * 0.10f), Offset(c.x + r * 0.19f, c.y + r * 0.60f), strokeWidth = stroke * 0.85f, cap = StrokeCap.Round)
}

private fun DrawScope.drawSpeaker(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.14f
    val cone = Path().apply {
        moveTo(c.x - r * 0.85f, c.y - r * 0.28f)
        lineTo(c.x - r * 0.45f, c.y - r * 0.28f)
        lineTo(c.x - r * 0.02f, c.y - r * 0.70f)
        lineTo(c.x - r * 0.02f, c.y + r * 0.70f)
        lineTo(c.x - r * 0.45f, c.y + r * 0.28f)
        lineTo(c.x - r * 0.85f, c.y + r * 0.28f)
        close()
    }
    drawPath(cone, color)
    for (k in 1..2) {
        val radius = r * (0.28f + 0.30f * k)
        drawArc(
            color = color,
            startAngle = -45f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(c.x - r * 0.05f - radius, c.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

private fun DrawScope.drawEqualizer(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.14f
    val knobs = floatArrayOf(-0.30f, 0.35f, -0.05f)
    for (i in 0..2) {
        val x = c.x + (i - 1) * r * 0.62f
        drawLine(color, Offset(x, c.y - r * 0.80f), Offset(x, c.y + r * 0.80f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawCircle(color, radius = r * 0.22f, center = Offset(x, c.y + knobs[i] * r * 1.6f))
    }
}

private fun DrawScope.drawBluetooth(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val rune = Path().apply {
        moveTo(c.x - r * 0.42f, c.y - r * 0.40f)
        lineTo(c.x + r * 0.40f, c.y + r * 0.38f)
        lineTo(c.x, c.y + r * 0.82f)
        lineTo(c.x, c.y - r * 0.82f)
        lineTo(c.x + r * 0.40f, c.y - r * 0.38f)
        lineTo(c.x - r * 0.42f, c.y + r * 0.40f)
    }
    drawPath(rune, color, style = Stroke(width = r * 0.15f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawRemote(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.13f
    drawRoundRect(
        color = color,
        topLeft = Offset(c.x - r * 0.40f, c.y - r * 0.92f),
        size = Size(r * 0.80f, r * 1.84f),
        cornerRadius = CornerRadius(r * 0.30f),
        style = Stroke(width = stroke),
    )
    drawCircle(color, radius = r * 0.20f, center = Offset(c.x, c.y - r * 0.38f), style = Stroke(width = stroke))
    drawCircle(color, radius = r * 0.08f, center = Offset(c.x, c.y + r * 0.20f))
    drawCircle(color, radius = r * 0.08f, center = Offset(c.x, c.y + r * 0.52f))
}

private fun DrawScope.drawClock(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.14f
    drawCircle(color, radius = r * 0.82f, center = c, style = Stroke(width = stroke))
    drawLine(color, c, Offset(c.x, c.y - r * 0.48f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, c, Offset(c.x + r * 0.36f, c.y + r * 0.10f), strokeWidth = stroke, cap = StrokeCap.Round)
}

private fun DrawScope.drawWifi(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.16f
    val base = Offset(c.x, c.y + r * 0.62f)
    for (k in 1..3) {
        val radius = r * 0.42f * k
        drawArc(
            color = color,
            startAngle = -135f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(base.x - radius, base.y - radius),
            size = Size(radius * 2f, radius * 2f),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
    drawCircle(color, radius = stroke * 0.9f, center = base)
}

private fun DrawScope.drawPicture(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.14f
    drawRoundRect(
        color = color,
        topLeft = Offset(c.x - r * 0.85f, c.y - r * 0.68f),
        size = Size(r * 1.70f, r * 1.36f),
        cornerRadius = CornerRadius(r * 0.18f),
        style = Stroke(width = stroke),
    )
    val hills = Path().apply {
        moveTo(c.x - r * 0.62f, c.y + r * 0.45f)
        lineTo(c.x - r * 0.20f, c.y - r * 0.05f)
        lineTo(c.x + r * 0.10f, c.y + r * 0.22f)
        lineTo(c.x + r * 0.30f, c.y + r * 0.05f)
        lineTo(c.x + r * 0.62f, c.y + r * 0.45f)
        close()
    }
    drawPath(hills, color)
    drawCircle(color, radius = r * 0.13f, center = Offset(c.x + r * 0.38f, c.y - r * 0.32f))
}

private fun DrawScope.drawTv(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.14f
    drawRoundRect(
        color = color,
        topLeft = Offset(c.x - r * 0.88f, c.y - r * 0.70f),
        size = Size(r * 1.76f, r * 1.20f),
        cornerRadius = CornerRadius(r * 0.16f),
        style = Stroke(width = stroke),
    )
    drawLine(color, Offset(c.x - r * 0.40f, c.y + r * 0.82f), Offset(c.x + r * 0.40f, c.y + r * 0.82f), strokeWidth = stroke, cap = StrokeCap.Round)
}

private fun DrawScope.drawGrid(color: Color) {
    val d = size.minDimension
    val gap = d * 0.14f
    val cell = (d - gap) / 2f
    val left = (size.width - d) / 2f
    val top = (size.height - d) / 2f
    for (i in 0..1) for (j in 0..1) {
        drawRoundRect(
            color = color,
            topLeft = Offset(left + i * (cell + gap), top + j * (cell + gap)),
            size = Size(cell, cell),
            cornerRadius = CornerRadius(cell * 0.28f),
        )
    }
}

private fun DrawScope.drawGear(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val toothW = r * 0.34f
    val toothH = r * 0.42f
    for (k in 0 until 8) {
        rotate(degrees = k * 45f, pivot = c) {
            drawRoundRect(
                color = color,
                topLeft = Offset(c.x - toothW / 2f, c.y - r),
                size = Size(toothW, toothH),
                cornerRadius = CornerRadius(toothW * 0.25f),
            )
        }
    }
    drawCircle(color = color, radius = r * 0.56f, center = c, style = Stroke(width = r * 0.30f))
}

private fun DrawScope.drawPalette(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    drawCircle(color = color, radius = r * 0.84f, center = c, style = Stroke(width = r * 0.16f))
    val inner = r * 0.56f
    drawArc(
        color = color,
        startAngle = -90f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(c.x - inner, c.y - inner),
        size = Size(inner * 2f, inner * 2f),
    )
}

private fun DrawScope.drawMic(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.14f
    drawRoundRect(
        color = color,
        topLeft = Offset(c.x - r * 0.30f, c.y - r * 0.95f),
        size = Size(r * 0.60f, r * 1.10f),
        cornerRadius = CornerRadius(r * 0.30f),
    )
    val arc = r * 0.55f
    drawArc(
        color = color,
        startAngle = 0f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(c.x - arc, c.y - r * 0.10f - arc),
        size = Size(arc * 2f, arc * 2f),
        style = Stroke(width = stroke, cap = StrokeCap.Round),
    )
    drawLine(color, Offset(c.x, c.y + r * 0.45f), Offset(c.x, c.y + r * 0.85f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(c.x - r * 0.30f, c.y + r * 0.88f), Offset(c.x + r * 0.30f, c.y + r * 0.88f), strokeWidth = stroke, cap = StrokeCap.Round)
}

private fun DrawScope.drawInput(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.14f
    drawRoundRect(
        color = color,
        topLeft = Offset(c.x - r * 0.30f, c.y - r * 0.80f),
        size = Size(r * 1.15f, r * 1.60f),
        cornerRadius = CornerRadius(r * 0.18f),
        style = Stroke(width = stroke),
    )
    drawLine(color, Offset(c.x - r * 0.95f, c.y), Offset(c.x + r * 0.40f, c.y), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(c.x + r * 0.40f, c.y), Offset(c.x + r * 0.05f, c.y - r * 0.35f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(c.x + r * 0.40f, c.y), Offset(c.x + r * 0.05f, c.y + r * 0.35f), strokeWidth = stroke, cap = StrokeCap.Round)
}

private fun DrawScope.drawHome(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.15f
    val roof = Path().apply {
        moveTo(c.x - r * 0.85f, c.y - r * 0.05f)
        lineTo(c.x, c.y - r * 0.82f)
        lineTo(c.x + r * 0.85f, c.y - r * 0.05f)
    }
    drawPath(roof, color, style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawRoundRect(
        color = color,
        topLeft = Offset(c.x - r * 0.58f, c.y - r * 0.20f),
        size = Size(r * 1.16f, r * 1.00f),
        cornerRadius = CornerRadius(r * 0.12f),
        style = Stroke(width = stroke),
    )
    drawRoundRect(
        color = color,
        topLeft = Offset(c.x - r * 0.16f, c.y + r * 0.30f),
        size = Size(r * 0.32f, r * 0.50f),
        cornerRadius = CornerRadius(r * 0.06f),
    )
}

private fun DrawScope.drawSearch(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.17f
    drawCircle(color = color, radius = r * 0.52f, center = Offset(c.x - r * 0.15f, c.y - r * 0.15f), style = Stroke(width = stroke))
    drawLine(color, Offset(c.x + r * 0.25f, c.y + r * 0.25f), Offset(c.x + r * 0.80f, c.y + r * 0.80f), strokeWidth = stroke, cap = StrokeCap.Round)
}

private fun DrawScope.drawPlay(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val triangle = Path().apply {
        moveTo(c.x - r * 0.45f, c.y - r * 0.70f)
        lineTo(c.x + r * 0.70f, c.y)
        lineTo(c.x - r * 0.45f, c.y + r * 0.70f)
        close()
    }
    drawPath(triangle, color)
}

private fun DrawScope.drawSkip(color: Color, forward: Boolean) {
    val r = size.minDimension / 2f
    val c = center
    val dir = if (forward) 1f else -1f
    val triangle = Path().apply {
        moveTo(c.x - dir * r * 0.55f, c.y - r * 0.60f)
        lineTo(c.x + dir * r * 0.35f, c.y)
        lineTo(c.x - dir * r * 0.55f, c.y + r * 0.60f)
        close()
    }
    drawPath(triangle, color)
    val barX = if (forward) c.x + r * 0.40f else c.x - r * 0.58f
    drawRoundRect(
        color = color,
        topLeft = Offset(barX, c.y - r * 0.60f),
        size = Size(r * 0.18f, r * 1.20f),
        cornerRadius = CornerRadius(r * 0.06f),
    )
}
