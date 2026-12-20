package com.glasshome.launcher.data

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** A TV banner (16:9, fills the card) or, for apps without one, a square icon. */
class AppArt(val bitmap: Bitmap, val isBanner: Boolean) {
    val image: ImageBitmap = bitmap.asImageBitmap()
}

/**
 * Renders each app's banner once, at exactly the card's pixel size, and keeps it in a small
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

    private fun key(app: AppEntry, width: Int, height: Int) =
        "${app.packageName}|${app.stamp}|${width}x$height"

    private companion object {
        const val MAX_BYTES = 8 * 1024 * 1024
    }
}

private fun Drawable.renderTo(width: Int, height: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val oldBounds = Rect(bounds)
    setBounds(0, 0, width, height)
    draw(Canvas(bitmap))
    bounds = oldBounds
    bitmap.prepareToDraw() // upload to the GPU now, not during the first scroll
    return bitmap
}
