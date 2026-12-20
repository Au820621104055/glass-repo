package com.glasshome.launcher.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.glasshome.launcher.data.AppEntry
import com.glasshome.launcher.data.TvInputItem

/**
 * The one glass control everything is built from. On focus it lifts slightly, the glass
 * brightens, the edge turns solid and a soft glow appears around it (cyan in the light theme,
 * white in the dark one). The animation only redraws this control: no layout pass, and no
 * recomposition while it runs.
 */
@Composable
fun GlassButton(
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    corner: Dp = 18.dp,
    focusScale: Float = 1.06f,
    rest: Color = LocalPalette.current.tile,
    focusedFill: Color = LocalPalette.current.tileFocused,
    onFocusChange: (Boolean) -> Unit = {},
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val palette = LocalPalette.current
    var focused by remember { mutableStateOf(false) }
    val progress by animateFocus(focused)
    val keys = remember { SelectKeyHandler() }
    SideEffect {
        keys.onClick = onClick
        keys.onLongClick = onLongClick
    }
    Box(
        modifier = modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                val s = 1f + (focusScale - 1f) * progress
                scaleX = s
                scaleY = s
            }
            .tvSelectable(keys, focusRequester) {
                focused = it
                onFocusChange(it)
            }
            .drawWithCache {
                val r = corner.toPx()
                val stroke = 1.2.dp.toPx()
                val rings = floatArrayOf(2.5.dp.toPx(), 5.5.dp.toPx(), 10.dp.toPx())
                val ringAlpha = floatArrayOf(0.60f, 0.22f, 0.08f)
                val sheen = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = if (palette.dark) 0.10f else 0.40f),
                    0.5f to Color.Transparent,
                )
                onDrawBehind {
                    val p = progress
                    if (p > 0.01f) {
                        for (i in rings.indices) {
                            val s = rings[i]
                            drawRoundRect(
                                color = palette.glow.copy(alpha = ringAlpha[i] * p),
                                topLeft = Offset(-s / 2f, -s / 2f),
                                size = Size(size.width + s, size.height + s),
                                cornerRadius = CornerRadius(r + s / 2f),
                                style = Stroke(s),
                            )
                        }
                    }
                    drawRoundRect(lerp(rest, focusedFill, p), cornerRadius = CornerRadius(r))
                    drawRoundRect(sheen, cornerRadius = CornerRadius(r))
                    drawRoundRect(
                        color = lerp(palette.edge, palette.edgeFocused, p),
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(r - stroke / 2f),
                        style = Stroke(stroke),
                    )
                }
            },
        contentAlignment = contentAlignment,
    ) {
        content(focused)
    }
}

/** HDMI / AV / TV tile: source icon at the top, name at the bottom. */
@Composable
fun InputTile(input: TvInputItem, focusRequester: FocusRequester, onClick: () -> Unit) {
    GlassButton(
        focusRequester = focusRequester,
        onClick = onClick,
        modifier = Modifier.size(150.dp, 92.dp),
        corner = 20.dp,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 18.dp, top = 16.dp, bottom = 14.dp, end = 12.dp),
        ) {
            GlyphIcon(if (input.isTuner) Glyph.Tv else Glyph.Input, LocalPalette.current.text, Modifier.size(22.dp))
            Spacer(Modifier.weight(1f))
            GlassText(input.label, 20.sp, weight = FontWeight.Medium)
        }
    }
}

/** App tile: the app's icon on glass, with its name below the icon. A dot marks favourites. */
@Composable
fun AppIconTile(
    app: AppEntry,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    width: Dp = 132.dp,
    height: Dp = 108.dp,
    iconSize: Dp = 48.dp,
    favourite: Boolean = false,
) {
    val icon = rememberAppIcon(app, iconSize)
    val accent = LocalPalette.current.accent
    GlassButton(
        focusRequester = focusRequester,
        onClick = onClick,
        onLongClick = onMenu,
        modifier = Modifier.size(width, height),
        corner = 20.dp,
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                if (icon != null) {
                    val image = remember(icon) { icon.asImageBitmap() }
                    Image(image, contentDescription = null, modifier = Modifier.size(iconSize), filterQuality = FilterQuality.Low)
                }
            }
            GlassText(
                text = app.label,
                size = 13.sp,
                weight = FontWeight.Medium,
                align = TextAlign.Center,
                modifier = Modifier.padding(top = 9.dp, start = 8.dp, end = 8.dp),
            )
        }
        if (favourite) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .size(7.dp)
                    .drawBehind { drawCircle(accent) },
            )
        }
    }
}

/** Last tile of the Apps row. */
@Composable
fun AllAppsTile(focusRequester: FocusRequester, onClick: () -> Unit) {
    GlassButton(
        focusRequester = focusRequester,
        onClick = onClick,
        modifier = Modifier.size(132.dp, 108.dp),
        corner = 20.dp,
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            GlyphIcon(Glyph.Grid, LocalPalette.current.text, Modifier.size(30.dp))
            GlassText("All apps", 13.sp, weight = FontWeight.Medium, modifier = Modifier.padding(top = 14.dp))
        }
    }
}

/** Rounded pill in the top bar, e.g. "Wi-Fi" or "Picture". Turns solid when focused. */
@Composable
fun PillButton(glyph: Glyph, text: String, focusRequester: FocusRequester, onClick: () -> Unit) {
    val palette = LocalPalette.current
    GlassButton(
        focusRequester = focusRequester,
        onClick = onClick,
        modifier = Modifier.height(42.dp),
        corner = 21.dp,
        focusScale = 1.06f,
        rest = palette.pill,
        focusedFill = palette.pillFocused,
        contentAlignment = Alignment.Center,
    ) { focused ->
        val fg = if (focused) palette.onFocused else palette.text
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(glyph, fg, Modifier.size(17.dp))
            GlassText(
                text,
                15.sp,
                color = fg,
                weight = FontWeight.Medium,
                modifier = Modifier
                    .padding(start = 9.dp)
                    .widthIn(max = 190.dp),
            )
        }
    }
}

/** Round icon-only button in the top bar (voice search, settings). */
@Composable
fun CircleButton(glyph: Glyph, focusRequester: FocusRequester, onClick: () -> Unit) {
    val palette = LocalPalette.current
    GlassButton(
        focusRequester = focusRequester,
        onClick = onClick,
        modifier = Modifier.size(42.dp),
        corner = 21.dp,
        focusScale = 1.08f,
        rest = palette.pill,
        focusedFill = palette.pillFocused,
        contentAlignment = Alignment.Center,
    ) { focused ->
        GlyphIcon(glyph, if (focused) palette.onFocused else palette.text, Modifier.size(18.dp))
    }
}

/** Round glass badge holding an icon (settings rows and cards). */
@Composable
fun IconBadge(glyph: Glyph, focused: Boolean, diameter: Dp) {
    val palette = LocalPalette.current
    Box(
        modifier = Modifier
            .size(diameter)
            .drawBehind {
                val fill = when {
                    focused && palette.dark -> palette.onFocused.copy(alpha = 0.10f)
                    focused -> palette.glow.copy(alpha = 0.22f)
                    palette.dark -> Color.White.copy(alpha = 0.10f)
                    else -> Color.White.copy(alpha = 0.70f)
                }
                drawCircle(fill)
            },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, if (focused) palette.onFocused else palette.text, Modifier.size(diameter * 0.50f))
    }
}

/** One row of the Settings sheet: icon, name, and the current value on the right. */
@Composable
fun SettingsRow(
    label: String,
    value: String?,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    glyph: Glyph? = null,
) {
    val palette = LocalPalette.current
    GlassButton(
        focusRequester = focusRequester,
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        corner = 18.dp,
        focusScale = 1.02f,
        rest = palette.row,
        focusedFill = palette.rowFocused,
        onFocusChange = { if (it) onFocused() },
        contentAlignment = Alignment.CenterStart,
    ) { focused ->
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = if (glyph != null) 12.dp else 22.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (glyph != null) {
                IconBadge(glyph, focused, 32.dp)
                Spacer(Modifier.size(14.dp))
            }
            GlassText(label, 16.sp, color = if (focused) palette.onFocused else palette.text, weight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            if (value != null) {
                GlassText(value, 14.sp, color = if (focused) palette.onFocused.copy(alpha = 0.7f) else palette.textSecondary)
            }
        }
    }
}

/** Big settings card (the top pair of the Settings sheet): icon, name and status. */
@Composable
fun HeroSettingCard(
    label: String,
    value: String?,
    glyph: Glyph,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalPalette.current
    GlassButton(
        focusRequester = focusRequester,
        onClick = onClick,
        modifier = modifier.height(120.dp),
        corner = 22.dp,
        focusScale = 1.04f,
        rest = palette.row,
        focusedFill = palette.rowFocused,
        onFocusChange = { if (it) onFocused() },
    ) { focused ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 16.dp, top = 16.dp, end = 14.dp, bottom = 14.dp),
        ) {
            IconBadge(glyph, focused, 38.dp)
            Spacer(Modifier.weight(1f))
            GlassText(label, 16.sp, color = if (focused) palette.onFocused else palette.text, weight = FontWeight.Medium)
            if (value != null) {
                GlassText(
                    value,
                    13.sp,
                    color = if (focused) palette.onFocused.copy(alpha = 0.7f) else palette.textSecondary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/** Full-width button in the options menu. */
@Composable
fun MenuButton(text: String, focusRequester: FocusRequester, onFocused: () -> Unit, onClick: () -> Unit) {
    SettingsRow(text, null, focusRequester, onFocused, onClick)
}

/** Background thumbnail in the picker. A gold dot marks the current background. */
@Composable
fun ThumbTile(thumb: Bitmap?, name: String, selected: Boolean, focusRequester: FocusRequester, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val painter = remember { RoundedBitmapPainter() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        GlassButton(
            focusRequester = focusRequester,
            onClick = onClick,
            modifier = Modifier.size(144.dp, 81.dp),
            corner = 14.dp,
            focusScale = 1.08f,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val r = 14.dp.toPx()
                        if (thumb != null) painter.draw(this, thumb, r)
                        if (selected) {
                            drawCircle(palette.accent, radius = 4.dp.toPx(), center = Offset(size.width - 12.dp.toPx(), 12.dp.toPx()))
                            drawCircle(Color.White, radius = 4.dp.toPx(), center = Offset(size.width - 12.dp.toPx(), 12.dp.toPx()), style = Stroke(1.dp.toPx()))
                        }
                    },
            )
        }
        GlassText(name, 12.sp, color = palette.textSecondary, modifier = Modifier.padding(top = 9.dp))
    }
}

/** The app's launcher icon, rendered once at [size] and cached. */
@Composable
fun rememberAppIcon(app: AppEntry, size: Dp): Bitmap? {
    val cache = LocalArtCache.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val icon by produceState(cache.peekIcon(app, px), app.packageName, app.stamp, px) {
        value = cache.peekIcon(app, px) ?: cache.loadIcon(app, px)
    }
    return icon
}

/** Section label above a row: small capitals, as in the reference ("INPUTS", "APPS"). */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    GlassText(
        text = text,
        size = 13.sp,
        color = LocalPalette.current.textSecondary,
        weight = FontWeight.SemiBold,
        letterSpacing = 2.sp,
        modifier = modifier.padding(start = 6.dp, bottom = 4.dp),
    )
}
