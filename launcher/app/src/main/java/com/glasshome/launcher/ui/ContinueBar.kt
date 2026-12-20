package com.glasshome.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasshome.launcher.data.AppEntry

/**
 * Floating glass bar under the window (the reference's now-playing bar): the last app you
 * used, with previous / next to flip through recent apps, a big Open button, and voice search.
 */
@Composable
fun ContinueBar(
    app: AppEntry?,
    subtitle: String,
    focus: FocusRegistry,
    handlers: HomeHandlers,
    modifier: Modifier = Modifier,
) {
    GlassPanel(modifier = modifier, corner = 27.dp, tint = Glass.BarTint) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 10.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Thumbnail(app)
                Column(Modifier.padding(start = 12.dp)) {
                    GlassText(app?.label ?: "Glass Home", 14.sp, weight = FontWeight.Medium)
                    GlassText(subtitle, 11.sp, color = Glass.TextTertiary)
                }
            }
            RoundButton(Glyph.Previous, focus[KEY_BAR_PREVIOUS], primary = false, diameter = 34.dp, onClick = handlers.onPreviousRecent)
            Spacer(Modifier.width(12.dp))
            RoundButton(Glyph.Play, focus[KEY_BAR_OPEN], primary = true, diameter = 42.dp, onClick = handlers.onOpenRecent)
            Spacer(Modifier.width(12.dp))
            RoundButton(Glyph.Next, focus[KEY_BAR_NEXT], primary = false, diameter = 34.dp, onClick = handlers.onNextRecent)
            Row(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassText("Voice", 12.sp, color = Glass.TextTertiary, modifier = Modifier.padding(end = 10.dp))
                RoundButton(Glyph.Mic, focus[KEY_BAR_VOICE], primary = false, diameter = 34.dp, onClick = handlers.onSearch)
            }
        }
    }
}

@Composable
private fun Thumbnail(app: AppEntry?) {
    val art = if (app != null) rememberAppArt(app) else null
    val painter = remember { RoundedBitmapPainter() }
    Box(
        modifier = Modifier
            .size(60.dp, 34.dp)
            .drawBehind {
                val r = 8.dp.toPx()
                val a = art
                if (a != null && a.isBanner) {
                    painter.draw(this, a.bitmap, r)
                } else {
                    drawRoundRect(Color.White.copy(alpha = 0.15f), cornerRadius = CornerRadius(r))
                }
                drawRoundRect(Color.White.copy(alpha = 0.16f), cornerRadius = CornerRadius(r), style = Stroke(1.dp.toPx()))
            },
        contentAlignment = Alignment.Center,
    ) {
        if (art != null && !art.isBanner) {
            Image(bitmap = art.image, contentDescription = null, modifier = Modifier.size(22.dp), filterQuality = FilterQuality.Low)
        }
    }
}
