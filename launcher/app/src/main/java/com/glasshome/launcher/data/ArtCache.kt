package com.glasshome.launcher.data

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.glasshome.launcher.wallpaper.StackBlur
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** A TV banner (16:9, fills the card) or, for apps without one, a square icon. */
class AppArt(val bitmap: Bitmap, val isBanner: Boolean) {
    val image: ImageBitmap = bitmap.asImageBitmap()
}

/**
 * Renders each app's banner once, at exactly the size it is shown, and keeps it in a small
 * LRU cache. Nothing is decoded while scrolling, and the cache is capped at 8 MB.
 */
class ArtCache(private val pm: PackageManager) {

    private val cache = object : LruCache<String, AppArt>(MAX_BYTES) {
        override fun sizeOf(key: String, value: AppArt): Int = value.bitmap.allocationByteCount
    }

    // Two low-priority threads fill a row quickly without competing with the UI thread.
    private val dispatcher = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "glass-art").apply {
            priority = Thread.NORM_PRIORITY - 1
            isDaemon = true
        }
    }.asCoroutineDispatcher()

    fun peek(app: AppEntry, width: Int, height: Int): AppArt? = cache.get(key(app, width, height))

    suspend fun load(app: AppEntry, width: Int, height: Int): AppArt? = withContext(dispatcher) {
        val key = key(app, width, height)
        cache.get(key) ?: render(app, width, height)?.also { cache.put(key, it) }
    }

    /** The app's launcher icon, rendered once as a square bitmap of [size] pixels. */
    fun peekIcon(app: AppEntry, size: Int): Bitmap? = cache.get(iconKey(app, size))?.bitmap

    suspend fun loadIcon(app: AppEntry, size: Int): Bitmap? = withContext(dispatcher) {
        val key = iconKey(app, size)
        cache.get(key)?.bitmap ?: runCatching { pm.getActivityIcon(app.component).renderTo(size, size) }
            .getOrNull()
            ?.also { cache.put(key, AppArt(it, isBanner = false)) }
    }

    private fun iconKey(app: AppEntry, size: Int) = "${app.packageName}|${app.stamp}|icon$size"

    /** A tiny, heavily blurred copy of the banner: the colour glow behind the spotlight card. */
    fun peekGlow(app: AppEntry): Bitmap? = cache.get(glowKey(app))?.bitmap

    suspend fun loadGlow(app: AppEntry): Bitmap? = withContext(dispatcher) {
        val key = glowKey(app)
        cache.get(key)?.bitmap ?: renderGlow(app)?.also { cache.put(key, AppArt(it, isBanner = false)) }
    }

    fun evictPackage(packageName: String) {
        val prefix = "$packageName|"
        cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
    }

    fun clear() = cache.evictAll()

    private fun render(app: AppEntry, width: Int, height: Int): AppArt? = try {
        val banner = runCatching { pm.getActivityBanner(app.component) }.getOrNull()
        if (banner != null) {
            AppArt(banner.renderTo(width, height), isBanner = true)
        } else {
            val size = (height * 0.46f).roundToInt().coerceAtLeast(1)
            AppArt(pm.getActivityIcon(app.component).renderTo(size, size), isBanner = false)
        }
    } catch (e: Exception) {
        null
    }

    private fun renderGlow(app: AppEntry): Bitmap? = try {
        val w = GLOW_W
        val h = GLOW_H
        val base = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(base)
        canvas.drawColor(0xFF15120F.toInt())
        val banner = runCatching { pm.getActivityBanner(app.component) }.getOrNull()
        if (banner != null) {
            banner.drawInto(canvas, 0, 0, w, h)
        } else {
            pm.getActivityIcon(app.component).drawInto(canvas, (w - h) / 2, 0, h, h)
        }
        val glow = StackBlur.blur(base, 7)
        base.recycle()
        glow.prepareToDraw()
        glow
    } catch (e: Exception) {
        null
    }

    private fun key(app: AppEntry, width: Int, height: Int) =
        "${app.packageName}|${app.stamp}|${width}x$height"

    private fun glowKey(app: AppEntry) = "${app.packageName}|${app.stamp}|glow"

    private companion object {
        const val MAX_BYTES = 8 * 1024 * 1024
        const val GLOW_W = 128
        const val GLOW_H = 72
    }
}

private fun Drawable.drawInto(canvas: Canvas, x: Int, y: Int, width: Int, height: Int) {
    val oldBounds = Rect(bounds)
    setBounds(x, y, x + width, y + height)
    draw(canvas)
    bounds = oldBounds
}

private fun Drawable.renderTo(width: Int, height: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    drawInto(Canvas(bitmap), 0, 0, width, height)
    bitmap.prepareToDraw() // upload to the GPU now, not during the first scroll
    return bitmap
}
