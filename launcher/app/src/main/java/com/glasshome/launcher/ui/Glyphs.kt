package com.glasshome.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate

/** Tiny hand-drawn icons, which avoids pulling in an icon library. */
enum class Glyph { Grid, Gear, Palette, Mic, Input }

@Composable
fun GlyphIcon(glyph: Glyph, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        when (glyph) {
            Glyph.Grid -> drawGrid(color)
            Glyph.Gear -> drawGear(color)
            Glyph.Palette -> drawPalette(color)
            Glyph.Mic -> drawMic(color)
            Glyph.Input -> drawInput(color)
        }
    }
}

private fun DrawScope.drawInput(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.14f
    // Screen frame, with an arrow coming in from the left.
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

private fun DrawScope.drawMic(color: Color) {
    val r = size.minDimension / 2f
    val c = center
    val stroke = r * 0.14f
    // Capsule.
    drawRoundRect(
        color = color,
        topLeft = Offset(c.x - r * 0.30f, c.y - r * 0.95f),
        size = Size(r * 0.60f, r * 1.10f),
        cornerRadius = CornerRadius(r * 0.30f),
    )
    // Cradle.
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
    // Stand.
    drawLine(color, Offset(c.x, c.y + r * 0.45f), Offset(c.x, c.y + r * 0.85f), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(color, Offset(c.x - r * 0.30f, c.y + r * 0.88f), Offset(c.x + r * 0.30f, c.y + r * 0.88f), strokeWidth = stroke, cap = StrokeCap.Round)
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
