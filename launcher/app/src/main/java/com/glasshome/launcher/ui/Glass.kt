package com.glasshome.launcher.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.glasshome.launcher.data.ArtCache
import com.glasshome.launcher.wallpaper.Wallpaper
import kotlin.math.max

/** Design tokens. All sizes are in a 960 x 540 dp canvas that is scaled to fit any TV. */
object Glass {
    val CardWidth = 148.dp
    val CardHeight = 83.dp // 16:9, the shape of Android TV banners
    val CardCorner = 14.dp
    val HeroArtWidth = 216.dp
    val HeroArtHeight = 122.dp
    const val FocusScale = 1.10f
    const val FocusAnimMs = 170

    val TextPrimary = Color(0xF2FFFFFF)
    val TextSecondary = Color(0xA6FFFFFF)
    val TextTertiary = Color(0x70FFFFFF)
    val Ink = Color(0xFF0E1116) // text on a focused (white) button
    val Accent = Color(0xFFE9B872) // warm gold, used sparingly

    // Near-black smoked glass (like the visionOS reference): the background still glows
    // through faintly.
    val WindowTint = Color(0xB80A0A0C)
    val SidebarTint = Color(0x08FFFFFF)
    val MenuTint = Color(0xE00C0C0E)
    val Divider = Color(0x14FFFFFF)
    val CardBase = Color(0xFF0E0E10)

    val Sans = FontFamily.SansSerif
}

val LocalWallpaper = staticCompositionLocalOf<Wallpaper?> { null }
val LocalArtCache = staticCompositionLocalOf<ArtCache> { error("ArtCache not provided") }

@Composable
fun GlassText(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = Glass.TextPrimary,
    weight: FontWeight = FontWeight.Normal,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = 1,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontSize = size,
            fontWeight = weight,
            fontFamily = Glass.Sans,
            letterSpacing = letterSpacing,
            textAlign = align,
        ),
        overflow = TextOverflow.Ellipsis,
        maxLines = maxLines,
    )
}

/** Full-screen wallpaper: one bitmap stretched by the GPU, kept in its own cached layer. */
@Composable
fun WallpaperBackdrop(wallpaper: Wallpaper?, frosted: Boolean, modifier: Modifier = Modifier) {
    val painter = remember { CoverPainter() }
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer { }
            .drawBehind {
                val bitmap = wallpaper?.let { if (frosted) it.frosted else it.background } ?: return@drawBehind
                painter.draw(this, bitmap)
            },
    )
}

/**
 * Frosted glass panel. Instead of blurring live, it shows the matching patch of the
 * pre-blurred wallpaper, then adds a light tint, a top sheen and a thin gradient border.
 * The cost per frame is one textured rounded rectangle.
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    corner: Dp = 28.dp,
    tint: Color = Color(0x14FFFFFF),
    content: @Composable BoxScope.() -> Unit,
) {
    val wallpaper = LocalWallpaper.current
    val sampler = remember { FrostSampler() }
    Box(
        modifier
            .onGloballyPositioned { coords ->
                sampler.offset = coords.positionInRoot()
                sampler.root = coords.findRootCoordinates().size
            }
            .drawWithCache {
                val radius = corner.toPx()
                val stroke = 1.dp.toPx()
                val border = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.30f),
                    0.5f to Color.White.copy(alpha = 0.08f),
                    1f to Color.White.copy(alpha = 0.16f),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                val sheen = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.07f),
                    0.35f to Color.Transparent,
                )
                onDrawBehind {
                    wallpaper?.let { sampler.draw(this, it.frosted, radius) }
                    drawRoundRect(tint, cornerRadius = CornerRadius(radius))
                    drawRoundRect(sheen, cornerRadius = CornerRadius(radius))
                    drawRoundRect(
                        brush = border,
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(radius - stroke / 2f),
                        style = Stroke(stroke),
                    )
                }
            },
        content = content,
    )
}

/** Draws a bitmap like ContentScale.Crop, with bilinear filtering. */
class CoverPainter {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val matrix = Matrix()

    fun draw(scope: DrawScope, bitmap: Bitmap) {
        val w = scope.size.width
        val h = scope.size.height
        val s = max(w / bitmap.width, h / bitmap.height)
        matrix.setScale(s, s)
        matrix.postTranslate((w - bitmap.width * s) / 2f, (h - bitmap.height * s) / 2f)
        scope.drawContext.canvas.nativeCanvas.drawBitmap(bitmap, matrix, paint)
    }
}

/** Remembers where a panel is on screen and paints the frosted wallpaper patch behind it. */
private class FrostSampler {
    var offset by mutableStateOf(Offset.Zero)
    var root by mutableStateOf(IntSize.Zero)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val matrix = Matrix()
    private var shaderBitmap: Bitmap? = null
    private var shader: BitmapShader? = null

    fun draw(scope: DrawScope, bitmap: Bitmap, radius: Float) {
        val rw = root.width
        val rh = root.height
        if (rw == 0 || rh == 0) return
        val bitmapShader = shaderFor(bitmap)
        // Same mapping as CoverPainter uses for the full-screen wallpaper, shifted by our position.
        val s = max(rw / bitmap.width.toFloat(), rh / bitmap.height.toFloat())
        matrix.setScale(s, s)
        matrix.postTranslate(
            (rw - bitmap.width * s) / 2f - offset.x,
            (rh - bitmap.height * s) / 2f - offset.y,
        )
        bitmapShader.setLocalMatrix(matrix)
        paint.shader = bitmapShader
        scope.drawContext.canvas.nativeCanvas.drawRoundRect(
            0f, 0f, scope.size.width, scope.size.height, radius, radius, paint,
        )
    }

    private fun shaderFor(bitmap: Bitmap): BitmapShader {
        val cached = shader
        if (cached != null && shaderBitmap === bitmap) return cached
        return BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
            shader = it
            shaderBitmap = bitmap
        }
    }
}

/** Draws a bitmap stretched into a rounded rectangle (anti-aliased corners, no clip path). */
class RoundedBitmapPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private var shaderBitmap: Bitmap? = null
    private var shader: BitmapShader? = null

    fun draw(scope: DrawScope, bitmap: Bitmap, radius: Float) {
        val bitmapShader = shaderFor(bitmap)
        matrix.setScale(scope.size.width / bitmap.width, scope.size.height / bitmap.height)
        bitmapShader.setLocalMatrix(matrix)
        paint.shader = bitmapShader
        scope.drawContext.canvas.nativeCanvas.drawRoundRect(
            0f, 0f, scope.size.width, scope.size.height, radius, radius, paint,
        )
    }

    private fun shaderFor(bitmap: Bitmap): BitmapShader {
        val cached = shader
        if (cached != null && shaderBitmap === bitmap) return cached
        return BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
            shader = it
            shaderBitmap = bitmap
        }
    }
}
