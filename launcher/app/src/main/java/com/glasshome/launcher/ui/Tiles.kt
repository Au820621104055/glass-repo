package com.glasshome.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.glasshome.launcher.data.AppArt
import com.glasshome.launcher.data.AppEntry

/**
 * A 16:9 glass card. On focus it grows about 10%, its border brightens and a soft shadow
 * lifts it off the window. The animation only changes layer properties and redraws this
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
    onFocusChange: (Boolean) -> Unit = {},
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
                .tvSelectable(keys, focusRequester) {
                    focused = it
                    onFocusChange(it)
                }
                .drawWithCache {
                    val r = Glass.CardCorner.toPx()
                    val stroke = 1.2.dp.toPx()
                    val shadowCenter = Offset(size.width / 2f, size.height * 0.70f)
                    val shadowRadius = size.width * 0.58f
                    val shadow = Brush.radialGradient(
                        colors = listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent),
                        center = shadowCenter,
                        radius = shadowRadius,
                    )
                    val sheen = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = 0.18f),
                        0.45f to Color.Transparent,
                    )
                    val borderIdle = Brush.linearGradient(
                        0f to Color.White.copy(alpha = 0.28f),
                        1f to Color.White.copy(alpha = 0.05f),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    )
                    val borderFocused = Brush.linearGradient(
                        0f to Color.White,
                        1f to Color.White.copy(alpha = 0.55f),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    )
                    val badgeRadius = 3.dp.toPx()
                    val badgeCenter = Offset(size.width - 10.dp.toPx(), 10.dp.toPx())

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
                            drawRoundRect(Color.White.copy(alpha = 0.09f + 0.12f * p), cornerRadius = CornerRadius(r))
                        }
                        drawContent()
                        drawRoundRect(sheen, cornerRadius = CornerRadius(r), alpha = 0.5f + 0.5f * p)
                        drawBorder(borderIdle, stroke, r, alpha = 1f - p)
                        drawBorder(borderFocused, stroke, r, alpha = p)
                        if (badge) drawCircle(Glass.Accent, radius = badgeRadius, center = badgeCenter)
                    }
                },
            contentAlignment = Alignment.Center,
            content = content,
        )
        GlassText(
            text = label,
            size = 13.sp,
            weight = FontWeight.Medium,
            align = TextAlign.Center,
            modifier = Modifier
                .padding(top = 12.dp)
                .width(Glass.CardWidth + 24.dp)
                .graphicsLayer { alpha = if (alwaysShowLabel) 0.72f + 0.28f * progress else progress },
        )
    }
}

internal fun DrawScope.drawBorder(brush: Brush, stroke: Float, radius: Float, alpha: Float) {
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
    onFocused: () -> Unit = {},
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
        onFocusChange = { if (it) onFocused() },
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
                        modifier = Modifier.size(36.dp),
                        filterQuality = FilterQuality.Low,
                    )
                }
                GlassText(
                    text = app.label,
                    size = 11.sp,
                    color = Glass.TextSecondary,
                    align = TextAlign.Center,
                    modifier = Modifier.padding(top = 5.dp, start = 8.dp, end = 8.dp),
                )
            }
        }
    }
}

/** The app's banner (or icon) rendered once at the given size, from the shared cache. */
@Composable
fun rememberAppArt(app: AppEntry, width: Dp = Glass.CardWidth, height: Dp = Glass.CardHeight): AppArt? {
    val cache = LocalArtCache.current
    val density = LocalDensity.current
    val w = with(density) { width.roundToPx() }
    val h = with(density) { height.roundToPx() }
    val art by produceState(cache.peek(app, w, h), app.packageName, app.stamp, w, h) {
        value = cache.peek(app, w, h) ?: cache.load(app, w, h)
    }
    return art
}

/** Sidebar menu row. Selected: a faint pill. Focused: solid white, as in tvOS / visionOS. */
@Composable
fun NavItem(glyph: Glyph, text: String, selected: Boolean, focusRequester: FocusRequester, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val progress by animateFocus(focused)
    val keys = remember { SelectKeyHandler() }
    SideEffect {
        keys.onClick = onClick
        keys.onLongClick = null
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .graphicsLayer {
                val s = 1f + 0.03f * progress
                scaleX = s
                scaleY = s
            }
            .tvSelectable(keys, focusRequester) { focused = it }
            .drawBehind {
                val base = if (selected) 0.11f else 0f
                drawRoundRect(
                    Color.White.copy(alpha = base + (0.92f - base) * progress),
                    cornerRadius = CornerRadius(10.dp.toPx()),
                )
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val fg = when {
            focused -> Glass.Ink
            selected -> Glass.TextPrimary
            else -> Glass.TextSecondary
        }
        GlyphIcon(glyph, fg, Modifier.size(16.dp))
        GlassText(text, 14.sp, color = fg, weight = if (selected || focused) FontWeight.Medium else FontWeight.Normal)
    }
}

/** "Search" field at the top of the sidebar: opens Google voice search. */
@Composable
fun SearchField(focusRequester: FocusRequester, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val progress by animateFocus(focused)
    val keys = remember { SelectKeyHandler() }
    SideEffect {
        keys.onClick = onClick
        keys.onLongClick = null
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .graphicsLayer {
                val s = 1f + 0.03f * progress
                scaleX = s
                scaleY = s
            }
            .tvSelectable(keys, focusRequester) { focused = it }
            .drawBehind {
                val r = size.height / 2f
                drawRoundRect(Color.White.copy(alpha = 0.07f + 0.85f * progress), cornerRadius = CornerRadius(r))
                drawRoundRect(
                    Color.White.copy(alpha = 0.14f * (1f - progress)),
                    cornerRadius = CornerRadius(r),
                    style = Stroke(1.dp.toPx()),
                )
            }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (focused) Glass.Ink else Glass.TextSecondary
        GlyphIcon(Glyph.Search, fg, Modifier.size(15.dp))
        GlassText("Search...", 14.sp, color = if (focused) Glass.Ink else Glass.TextTertiary, modifier = Modifier.padding(start = 10.dp))
        Spacer(Modifier.weight(1f))
        GlyphIcon(Glyph.Mic, fg, Modifier.size(15.dp))
    }
}

/** Round control (Continue bar). The primary one is solid white, like a Play button. */
@Composable
fun RoundButton(glyph: Glyph, focusRequester: FocusRequester, primary: Boolean, diameter: Dp, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val progress by animateFocus(focused)
    val keys = remember { SelectKeyHandler() }
    SideEffect {
        keys.onClick = onClick
        keys.onLongClick = null
    }
    Box(
        modifier = Modifier
            .size(diameter)
            .graphicsLayer {
                val s = 1f + 0.12f * progress
                scaleX = s
                scaleY = s
            }
            .tvSelectable(keys, focusRequester) { focused = it }
            .drawBehind {
                val fill = if (primary) 0.95f else 0.10f + 0.82f * progress
                drawCircle(Color.White.copy(alpha = fill))
                if (primary && progress > 0.01f) {
                    drawCircle(
                        Color.White.copy(alpha = 0.45f * progress),
                        radius = size.minDimension / 2f + 3.dp.toPx(),
                        style = Stroke(2.dp.toPx()),
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, if (primary || focused) Glass.Ink else Glass.TextPrimary, Modifier.size(diameter * 0.40f))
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
            .height(46.dp)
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
                    cornerRadius = CornerRadius(13.dp.toPx()),
                )
            }
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        GlassText(text, 15.sp, color = if (focused) Glass.Ink else Glass.TextPrimary, weight = FontWeight.Medium)
    }
}
