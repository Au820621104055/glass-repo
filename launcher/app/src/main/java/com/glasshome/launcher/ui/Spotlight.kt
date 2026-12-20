package com.glasshome.launcher.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasshome.launcher.data.AppEntry
import com.glasshome.launcher.data.categoryLabel

/**
 * Large "spotlight" card (the reference's Continue Watching hero), showing the focused
 * favourite. Behind it sits a tiny pre-blurred copy of the app's banner, so each app tints
 * the card in its own colours. It cross-fades when focus moves, and the blur is computed once
 * per app, never per frame.
 */
@Composable
fun SpotlightCard(app: AppEntry?, meta: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF1A1512)),
    ) {
        Crossfade(targetState = app, animationSpec = tween(260), label = "spotlight") { current ->
            if (current != null) SpotlightContent(current, meta) else Box(Modifier.fillMaxSize())
        }
        // Thin glass edge on top of whatever is showing.
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRoundRect(
                        Color.White.copy(alpha = 0.14f),
                        cornerRadius = CornerRadius(20.dp.toPx()),
                        style = Stroke(1.dp.toPx()),
                    )
                },
        )
    }
}

@Composable
private fun SpotlightContent(app: AppEntry, meta: String) {
    val cache = LocalArtCache.current
    val glow by produceState(cache.peekGlow(app), app.packageName, app.stamp) {
        value = cache.peekGlow(app) ?: cache.loadGlow(app)
    }
    val art = rememberAppArt(app, Glass.HeroArtWidth, Glass.HeroArtHeight)
    val cover = remember { CoverPainter() }
    val bannerPainter = remember { RoundedBitmapPainter() }

    Box(
        Modifier
            .fillMaxSize()
            .drawWithCache {
                val shade = Brush.horizontalGradient(
                    0f to Color(0xF0120E0B),
                    0.55f to Color(0xB0120E0B),
                    1f to Color(0x47120E0B),
                )
                val bottom = Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0x8C000000))
                onDrawBehind {
                    glow?.let { cover.draw(this, it) }
                    drawRect(shade)
                    drawRect(bottom)
                }
            },
    ) {
        // The app's own banner, crisp, on the right.
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 24.dp)
                .size(Glass.HeroArtWidth, Glass.HeroArtHeight)
                .drawWithCache {
                    val r = 12.dp.toPx()
                    val shadowCenter = Offset(size.width / 2f, size.height * 0.62f)
                    val shadow = Brush.radialGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent),
                        center = shadowCenter,
                        radius = size.width * 0.62f,
                    )
                    onDrawBehind {
                        drawCircle(shadow, radius = size.width * 0.62f, center = shadowCenter)
                        val a = art
                        if (a != null && a.isBanner) {
                            bannerPainter.draw(this, a.bitmap, r)
                        } else {
                            drawRoundRect(Color.White.copy(alpha = 0.12f), cornerRadius = CornerRadius(r))
                            if (a != null) {
                                drawImage(
                                    a.image,
                                    topLeft = Offset(
                                        (size.width - a.bitmap.width) / 2f,
                                        (size.height - a.bitmap.height) / 2f,
                                    ),
                                )
                            }
                        }
                        drawRoundRect(
                            Color.White.copy(alpha = 0.22f),
                            cornerRadius = CornerRadius(r),
                            style = Stroke(1.dp.toPx()),
                        )
                    }
                },
        )

        Column(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = 26.dp)
                .width(300.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(Glass.Accent, CircleShape),
                )
                GlassText(
                    text = app.categoryLabel().uppercase(),
                    size = 11.sp,
                    color = Glass.TextSecondary,
                    weight = FontWeight.SemiBold,
                    letterSpacing = 2.sp,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            GlassText(text = app.label, size = 30.sp, weight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            GlassText(text = meta, size = 12.sp, color = Glass.TextSecondary)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HintPill(Glyph.Play, "Open", primary = true)
                HintPill(null, "Hold OK  ·  Options", primary = false)
            }
        }
    }
}

/** Looks like the reference's Play / More Info buttons; shows what OK and hold-OK do. */
@Composable
private fun HintPill(glyph: Glyph?, text: String, primary: Boolean) {
    val fg = if (primary) Glass.Ink else Glass.TextPrimary
    Row(
        modifier = Modifier
            .height(30.dp)
            .drawBehind {
                val r = size.height / 2f
                if (primary) {
                    drawRoundRect(Color.White.copy(alpha = 0.95f), cornerRadius = CornerRadius(r))
                } else {
                    drawRoundRect(Color.White.copy(alpha = 0.12f), cornerRadius = CornerRadius(r))
                    drawRoundRect(Color.White.copy(alpha = 0.18f), cornerRadius = CornerRadius(r), style = Stroke(1.dp.toPx()))
                }
            }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) {
            GlyphIcon(glyph, fg, Modifier.size(11.dp))
            Spacer(Modifier.width(7.dp))
        }
        GlassText(text, 12.sp, color = fg, weight = FontWeight.Medium)
    }
}
