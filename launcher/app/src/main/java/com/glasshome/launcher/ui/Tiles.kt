package com.glasshome.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.glasshome.launcher.data.AppArt
import com.glasshome.launcher.data.AppEntry

/**
 * A 16:9 glass card. On focus it grows about 10%, its border brightens and a soft shadow
 * lifts it off the panel. The animation only changes layer properties and redraws this
 * one card: no recomposition and no layout pass while it runs.
 */
@Composable
fun GlassTile(
    label: String,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    art: AppArt? = null,
    alwaysShowLabel: Boolean = false,
    badge: Boolean = false,
    content: @Composable BoxScope.() -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val progress by animateFocus(focused)
    val keys = remember { SelectKeyHandler() }
    SideEffect {
        keys.onClick = onClick
        keys.onLongClick = onLongClick
    }
    val bannerPainter = remember { RoundedBitmapPainter() }

    Column(
        modifier = modifier.zIndex(if (focused) 1f else 0f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(Glass.CardWidth, Glass.CardHeight)
                .graphicsLayer {
                    val s = 1f + (Glass.FocusScale - 1f) * progress
                    scaleX = s
                    scaleY = s
                }
                .tvSelectable(keys, focusRequester) { focused = it }
                .drawWithCache {
                    val r = Glass.CardCorner.toPx()
                    val stroke = 1.2.dp.toPx()
                    val shadowCenter = Offset(size.width / 2f, size.height * 0.68f)
                    val shadowRadius = size.width * 0.58f
                    val shadow = Brush.radialGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent),
                        center = shadowCenter,
                        radius = shadowRadius,
                    )
                    val sheen = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.24f),
                        0.45f to Color.Transparent,
                    )
                    val borderIdle = Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.50f),
                        1f to Color.White.copy(alpha = 0.08f),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    )
                    val borderFocused = Brush.linearGradient(
                        0f to Color.White,
                        1f to Color.White.copy(alpha = 0.50f),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    )
                    val badgeRadius = 3.5.dp.toPx()
                    val badgeCenter = Offset(size.width - 12.dp.toPx(), 12.dp.toPx())

                    onDrawWithContent {
                        val p = progress
                        if (p > 0.01f) {
                            // Elliptical shadow: a radial gradient squashed vertically.
                            scale(scaleX = 1f, scaleY = (size.height / size.width) * 1.5f, pivot = shadowCenter) {
                                drawCircle(shadow, radius = shadowRadius, center = shadowCenter, alpha = p)
                            }
                        }
                        val a = art
                        if (a != null && a.isBanner) {
                            bannerPainter.draw(this, a.bitmap, r)
                        } else {
                            drawRoundRect(Color.White.copy(alpha = 0.10f + 0.12f * p), cornerRadius = CornerRadius(r))
                        }
                        drawContent()
                        drawRoundRect(sheen, cornerRadius = CornerRadius(r), alpha = 0.55f + 0.45f * p)
                        drawBorder(borderIdle, stroke, r, alpha = 1f - p)
                        drawBorder(borderFocused, stroke, r, alpha = p)
                        if (badge) drawCircle(Color.White, radius = badgeRadius, center = badgeCenter)
                    }
                },
            contentAlignment = Alignment.Center,
            content = content,
        )
        GlassText(
            text = label,
            size = 14.sp,
            weight = FontWeight.Medium,
            align = TextAlign.Center,
            modifier = Modifier
                .padding(top = 14.dp)
                .width(Glass.CardWidth + 24.dp)
                .graphicsLayer { alpha = if (alwaysShowLabel) 0.72f + 0.28f * progress else progress },
        )
    }
}

private fun DrawScope.drawBorder(brush: Brush, stroke: Float, radius: Float, alpha: Float) {
    if (alpha <= 0.01f) return
    drawRoundRect(
        brush = brush,
        topLeft = Offset(stroke / 2f, stroke / 2f),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(radius - stroke / 2f),
        style = Stroke(stroke),
        alpha = alpha,
    )
}

/** An app card: its TV banner, or for phone-style apps, its icon and name on glass. */
@Composable
fun AppTile(
    app: AppEntry,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    alwaysShowLabel: Boolean = false,
    pinnedBadge: Boolean = false,
) {
    val art = rememberAppArt(app)
    GlassTile(
        label = app.label,
        focusRequester = focusRequester,
        onClick = onClick,
        onLongClick = onMenu,
        art = art,
        alwaysShowLabel = alwaysShowLabel,
        badge = pinnedBadge,
    ) {
        if (art == null || !art.isBanner) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (art != null) {
                    Image(
                        bitmap = art.image,
                        contentDescription = null,
                        modifier = Modifier.size(42.dp),
                        filterQuality = FilterQuality.Low,
                    )
                }
                GlassText(
                    text = app.label,
                    size = 12.sp,
                    color = Glass.TextSecondary,
                    align = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp, start = 10.dp, end = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun rememberAppArt(app: AppEntry): AppArt? {
    val cache = LocalArtCache.current
    val density = LocalDensity.current
    val width = with(density) { Glass.CardWidth.roundToPx() }
    val height = with(density) { Glass.CardHeight.roundToPx() }
    val art by produceState(cache.peek(app, width, height), app.packageName, app.stamp, width, height) {
        value = cache.peek(app, width, height) ?: cache.load(app, width, height)
    }
    return art
}

/** Rounded pill in the header. Turns solid white when focused, as tvOS buttons do. */
@Composable
fun GlassPillButton(text: String, glyph: Glyph, focusRequester: FocusRequester, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val progress by animateFocus(focused)
    val keys = remember { SelectKeyHandler() }
    SideEffect {
        keys.onClick = onClick
        keys.onLongClick = null
    }
    Row(
        modifier = Modifier
            .height(44.dp)
            .graphicsLayer {
                val s = 1f + 0.08f * progress
                scaleX = s
                scaleY = s
            }
            .tvSelectable(keys, focusRequester) { focused = it }
            .drawWithCache {
                val r = size.height / 2f
                val stroke = 1.dp.toPx()
                val border = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.45f),
                    1f to Color.White.copy(alpha = 0.10f),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                onDrawBehind {
                    val p = progress
                    drawRoundRect(Color.White.copy(alpha = 0.12f + 0.80f * p), cornerRadius = CornerRadius(r))
                    drawBorder(border, stroke, r, alpha = 1f - p)
                }
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val fg = if (focused) Glass.Ink else Glass.TextPrimary
        GlyphIcon(glyph, fg, Modifier.size(17.dp))
        GlassText(text, 14.sp, color = fg, weight = FontWeight.Medium)
    }
}

/** Full-width button in the options menu. */
@Composable
fun MenuButton(text: String, focusRequester: FocusRequester, onFocused: () -> Unit, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val progress by animateFocus(focused)
    val keys = remember { SelectKeyHandler() }
    SideEffect {
        keys.onClick = onClick
        keys.onLongClick = null
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .graphicsLayer {
                val s = 1f + 0.03f * progress
                scaleX = s
                scaleY = s
            }
            .tvSelectable(keys, focusRequester) {
                focused = it
                if (it) onFocused()
            }
            .drawBehind {
                drawRoundRect(
                    Color.White.copy(alpha = 0.08f + 0.84f * progress),
                    cornerRadius = CornerRadius(14.dp.toPx()),
                )
            }
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        GlassText(text, 16.sp, color = if (focused) Glass.Ink else Glass.TextPrimary, weight = FontWeight.Medium)
    }
}
