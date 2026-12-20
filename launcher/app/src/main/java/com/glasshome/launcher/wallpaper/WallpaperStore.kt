package com.glasshome.launcher.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * The wallpaper, prepared once:
 *  - [background]: a small, softened image that the GPU stretches to full screen
 *    (one texture draw per frame).
 *  - [frosted]: a tiny, heavily blurred copy. Glass panels show the patch of it that sits
 *    behind them, which looks like live blur without costing anything per frame.
 */
class Wallpaper(val key: String, val background: Bitmap, val frosted: Bitmap)

class WallpaperStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("glass_home", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val _current = MutableStateFlow<Wallpaper?>(null)
    val current: StateFlow<Wallpaper?> = _current.asStateFlow()

    /**
     * Loads the saved choice. A newly pushed photo (see `tv wallpaper`) is picked up and
     * selected automatically. When nothing changed this only checks one file's timestamp.
     */
    suspend fun refresh(): Unit = withContext(Dispatchers.Default) {
        mutex.withLock {
            val custom = findCustomFile()
            val customStamp = custom?.let(::stampOf)
            var choice = prefs.getString(KEY_CHOICE, null) ?: PRESETS.first().id
            if (customStamp != null && customStamp != prefs.getString(KEY_SEEN_CUSTOM, null)) {
                prefs.edit().putString(KEY_SEEN_CUSTOM, customStamp).putString(KEY_CHOICE, CUSTOM_ID).apply()
                choice = CUSTOM_ID
            }
            if (choice == CUSTOM_ID && custom == null) choice = PRESETS.first().id
            val key = keyFor(choice, customStamp)
            if (_current.value?.key != key) _current.value = build(key, choice, custom, customStamp)
        }
    }

    /** Cycles through the presets (and the custom photo, if one was pushed). */
    suspend fun next(): Unit = withContext(Dispatchers.Default) {
        mutex.withLock {
            val custom = findCustomFile()
            val ids = PRESETS.map { it.id } + listOfNotNull(if (custom != null) CUSTOM_ID else null)
            val currentId = prefs.getString(KEY_CHOICE, null) ?: PRESETS.first().id
            val nextId = ids[(ids.indexOf(currentId) + 1).mod(ids.size)]
            prefs.edit().putString(KEY_CHOICE, nextId).apply()
            val customStamp = custom?.let(::stampOf)
            _current.value = build(keyFor(nextId, customStamp), nextId, custom, customStamp)
        }
    }

    private fun keyFor(choice: String, customStamp: String?) =
        if (choice == CUSTOM_ID) "$CUSTOM_ID:$customStamp" else choice

    private fun build(key: String, choice: String, custom: File?, customStamp: String?): Wallpaper {
        if (choice == CUSTOM_ID && custom != null && customStamp != null) {
            loadCustom(key, custom, customStamp)?.let { return it }
            // Unreadable photo: fall back to a preset, but keep the key so it isn't retried.
        }
        val preset = PRESETS.firstOrNull { it.id == choice } ?: PRESETS.first()
        val background = renderPreset(preset)
        return Wallpaper(key, background, frost(background))
    }

    // ---- Custom photo -------------------------------------------------------------------

    private fun findCustomFile(): File? {
        val dir = appContext.getExternalFilesDir(null) ?: return null
        return CUSTOM_NAMES.map { File(dir, it) }.firstOrNull { it.isFile && it.length() > 0 }
    }

    private fun stampOf(file: File) = "${file.name}:${file.length()}:${file.lastModified()}"

    private fun loadCustom(key: String, file: File, stamp: String): Wallpaper? {
        val cachedBackground = File(appContext.filesDir, "wp_custom_bg.png")
        val cachedFrost = File(appContext.filesDir, "wp_custom_frost.png")
        if (prefs.getString(KEY_CACHED_STAMP, null) == stamp && cachedBackground.isFile && cachedFrost.isFile) {
            val background = BitmapFactory.decodeFile(cachedBackground.path)
            val frosted = BitmapFactory.decodeFile(cachedFrost.path)
            if (background != null && frosted != null) return Wallpaper(key, background, frosted)
        }

        val photo = decodeCropped(file, CUSTOM_W, CUSTOM_H) ?: return null
        val background = StackBlur.blur(photo, 3)
        photo.recycle()
        shade(background)
        val frosted = frost(background)
        runCatching {
            save(background, cachedBackground)
            save(frosted, cachedFrost)
            prefs.edit().putString(KEY_CACHED_STAMP, stamp).apply()
        }
        return Wallpaper(key, background, frosted)
    }

    private fun decodeCropped(file: File, width: Int, height: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= width && bounds.outHeight / (sample * 2) >= height) sample *= 2
        val source = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null

        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val scale = max(width / source.width.toFloat(), height / source.height.toFloat())
        val dw = source.width * scale
        val dh = source.height * scale
        val dst = RectF((width - dw) / 2f, (height - dh) / 2f, (width + dw) / 2f, (height + dh) / 2f)
        Canvas(out).drawBitmap(source, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
        source.recycle()
        return out
    }

    private fun save(bitmap: Bitmap, file: File) {
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // ---- Presets ------------------------------------------------------------------------

    private fun renderPreset(preset: Preset): Bitmap {
        val raw = Bitmap.createBitmap(PRESET_W, PRESET_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(raw)
        canvas.drawColor(preset.base)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        for (blob in preset.blobs) {
            val cx = blob.x * PRESET_W
            val cy = blob.y * PRESET_H
            val radius = blob.radius * PRESET_W
            paint.shader = RadialGradient(
                cx, cy, radius,
                intArrayOf(blob.color, blob.color and 0x00FFFFFF),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, radius, paint)
        }
        val soft = StackBlur.blur(raw, 6)
        raw.recycle()
        shade(soft)
        return soft
    }

    /** Darkens slightly and adds a vignette so white text stays readable on any wallpaper. */
    private fun shade(bitmap: Bitmap) {
        val canvas = Canvas(bitmap)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        canvas.drawColor(0x2E000000)
        val vignette = Paint(Paint.DITHER_FLAG).apply {
            shader = RadialGradient(
                w / 2f, h * 0.45f, max(w, h) * 0.75f,
                intArrayOf(0x00000000, 0x00000000, 0x80000000.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, vignette)
    }

    private fun frost(background: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(background, FROST_W, FROST_H, true)
        val frosted = StackBlur.blur(small, 10)
        if (small !== background) small.recycle()
        return frosted
    }

    private class Blob(val color: Int, val x: Float, val y: Float, val radius: Float)
    private class Preset(val id: String, val base: Int, val blobs: List<Blob>)

    companion object {
        private const val KEY_CHOICE = "wallpaper_choice"
        private const val KEY_SEEN_CUSTOM = "wallpaper_seen_custom"
        private const val KEY_CACHED_STAMP = "wallpaper_cached_stamp"
        private const val CUSTOM_ID = "custom"
        private val CUSTOM_NAMES = listOf("wallpaper.jpg", "wallpaper.jpeg", "wallpaper.png", "wallpaper.webp")

        // Small on purpose: the GPU's bilinear stretch to full screen adds softness for free.
        private const val PRESET_W = 480
        private const val PRESET_H = 270
        private const val CUSTOM_W = 640
        private const val CUSTOM_H = 360
        private const val FROST_W = 192
        private const val FROST_H = 108

        private val PRESETS = listOf(
            // Warm evening room: lamp glows left and right, plants above, wooden floor below.
            Preset(
                "lounge", 0xFF17100B.toInt(), listOf(
                    Blob(0xD9C07A30.toInt(), 0.05f, 0.42f, 0.32f),
                    Blob(0xB3E08A3A.toInt(), 0.96f, 0.62f, 0.26f),
                    Blob(0xCC2E4A26.toInt(), 0.50f, 0.02f, 0.50f),
                    Blob(0xB35C3B22.toInt(), 0.45f, 1.05f, 0.55f),
                    Blob(0x80703F1E.toInt(), 0.80f, 0.18f, 0.30f),
                ),
            ),
            Preset(
                "aurora", 0xFF0B1033.toInt(), listOf(
                    Blob(0xE01FB5A8.toInt(), 0.12f, 0.20f, 0.55f),
                    Blob(0xD96A4CFF.toInt(), 0.78f, 0.18f, 0.60f),
                    Blob(0xC7E0457B.toInt(), 0.88f, 0.92f, 0.50f),
                    Blob(0xCC2D6BFF.toInt(), 0.30f, 0.95f, 0.55f),
                ),
            ),
            Preset(
                "dusk", 0xFF1A0F24.toInt(), listOf(
                    Blob(0xE0FF7A45.toInt(), 0.15f, 0.85f, 0.55f),
                    Blob(0xD9FF3D7F.toInt(), 0.55f, 0.60f, 0.50f),
                    Blob(0xCC7B3FE4.toInt(), 0.85f, 0.15f, 0.60f),
                    Blob(0x99FFC15E.toInt(), 0.10f, 0.10f, 0.40f),
                ),
            ),
            Preset(
                "ocean", 0xFF03192B.toInt(), listOf(
                    Blob(0xCC00C2FF.toInt(), 0.20f, 0.25f, 0.55f),
                    Blob(0xD91D4ED8.toInt(), 0.75f, 0.70f, 0.65f),
                    Blob(0xB334D399.toInt(), 0.90f, 0.10f, 0.40f),
                    Blob(0xCC312E81.toInt(), 0.35f, 0.95f, 0.50f),
                ),
            ),
            Preset(
                "graphite", 0xFF111317.toInt(), listOf(
                    Blob(0x995E81AC.toInt(), 0.20f, 0.20f, 0.60f),
                    Blob(0x80A3A8B8.toInt(), 0.85f, 0.30f, 0.50f),
                    Blob(0x804C566A.toInt(), 0.60f, 0.95f, 0.60f),
                ),
            ),
        )

        @Volatile
        private var instance: WallpaperStore? = null

        fun get(context: Context): WallpaperStore =
            instance ?: synchronized(this) {
                instance ?: WallpaperStore(context).also { instance = it }
            }
    }
}
