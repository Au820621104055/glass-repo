package com.glasshome.launcher.data

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.LruCache
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * App icons, rendered once at exactly the size they are shown and kept in a small LRU cache
 * (4 MB cap; ~50 icons need well under 1 MB). Nothing is decoded while scrolling.
 */
class ArtCache(private val pm: PackageManager) {

    private val cache = object : LruCache<String, Bitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    // Two low-priority threads fill a row quickly without competing with the UI thread.
    private val dispatcher = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "glass-icons").apply {
            priority = Thread.NORM_PRIORITY - 1
            isDaemon = true
        }
    }.asCoroutineDispatcher()

    /** The app's launcher icon as a square bitmap of [size] pixels, if already rendered. */
    fun peekIcon(app: AppEntry, size: Int): Bitmap? = cache.get(iconKey(app, size))

    suspend fun loadIcon(app: AppEntry, size: Int): Bitmap? = withContext(dispatcher) {
        val key = iconKey(app, size)
        cache.get(key) ?: runCatching { pm.getActivityIcon(app.component).renderTo(size, size) }
            .getOrNull()
            ?.also { cache.put(key, it) }
    }

    fun evictPackage(packageName: String) {
        val prefix = "$packageName|"
        cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
    }

    fun clear() = cache.evictAll()

    private fun iconKey(app: AppEntry, size: Int) = "${app.packageName}|${app.stamp}|$size"

    private companion object {
        const val MAX_BYTES = 4 * 1024 * 1024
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
