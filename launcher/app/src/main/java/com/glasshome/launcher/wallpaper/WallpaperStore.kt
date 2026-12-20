package com.glasshome.launcher.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Environment
import android.util.LruCache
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
 * The background, prepared once:
 *  - [background]: a small, blurred and darkened image that the GPU stretches to full
 *    screen (one texture draw per frame).
 *  - [frosted]: a tiny, heavily blurred copy. Glass panels show the patch of it that sits
 *    behind them, which looks like live blur without costing anything per frame.
 */
class Wallpaper(val key: String, val background: Bitmap, val frosted: Bitmap)

/** One entry in the background picker: a built-in preset, or a photo on the TV. */
class WallpaperChoice(val id: String, val name: String, val file: File?)

class WallpaperStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("glass_home", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val thumbs = object : LruCache<String, Bitmap>(THUMB_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    private val _current = MutableStateFlow<Wallpaper?>(null)
    val current: StateFlow<Wallpaper?> = _current.asStateFlow()

    private val _selected = MutableStateFlow(prefs.getString(KEY_CHOICE, null) ?: PRESETS.first().id)
    val selected: StateFlow<String> = _selected.asStateFlow()

    /** 0 = soft, 1 = medium, 2 = strong (photos only; presets are already soft). */
    private val _blur = MutableStateFlow(prefs.getInt(KEY_BLUR, 1).coerceIn(0, 2))
    val blur: StateFlow<Int> = _blur.asStateFlow()

    /**
     * Loads the saved choice. A photo newly sent with `tv wallpaper` (into the app's own
     * folder) is selected automatically. When nothing changed this only checks timestamps.
     */
    suspend fun refresh(): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            val pushed = newestPushedPhoto()
            if (pushed != null) {
                val stamp = stampOf(pushed)
                if (stamp != prefs.getString(KEY_SEEN_PUSHED, null)) {
                    prefs.edit().putString(KEY_SEEN_PUSHED, stamp).apply()
                    setChoiceLocked(PHOTO_PREFIX + pushed.absolutePath)
                }
            }
            ensureBuiltLocked()
        }
    }

    suspend fun select(id: String): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            setChoiceLocked(id)
            ensureBuiltLocked()
        }
    }

    suspend fun setBlur(level: Int): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            val value = level.coerceIn(0, 2)
            prefs.edit().putInt(KEY_BLUR, value).apply()
            _blur.value = value
            ensureBuiltLocked()
        }
    }

    /** Built-in presets first, then photos found on the TV (newest first). */
    suspend fun choices(): List<WallpaperChoice> = withContext(Dispatchers.IO) {
        PRESETS.map { WallpaperChoice(it.id, it.name, null) } +
            photos().map { WallpaperChoice(PHOTO_PREFIX + it.absolutePath, prettyName(it), it) }
    }

    /** Small preview for the picker (cached). */
    suspend fun thumbnail(choice: WallpaperChoice): Bitmap? = withContext(Dispatchers.IO) {
        val file = choice.file
        val key = if (file != null) "${choice.id}|${stampOf(file)}" else choice.id
        thumbs.get(key) ?: runCatching {
            val bitmap = if (file != null) {
                decodeCropped(file, THUMB_W, THUMB_H)
            } else {
                PRESETS.firstOrNull { it.id == choice.id }?.let { renderPreset(it, THUMB_W, THUMB_H, blurRadius = 2) }
            }
            bitmap?.also {
                it.prepareToDraw()
                thumbs.put(key, it)
            }
        }.getOrNull()
    }

    // ---- Building the selected background -----------------------------------------------

    private fun setChoiceLocked(id: String) {
        prefs.edit().putString(KEY_CHOICE, id).apply()
        _selected.value = id
    }

    private fun ensureBuiltLocked() {
        var id = _selected.value
        var photo = photoFile(id)
        if (id.startsWith(PHOTO_PREFIX) && photo == null) {
            // The photo was deleted (or can't be read): fall back to the default preset.
            id = PRESETS.first().id
            photo = null
            setChoiceLocked(id)
        }
        val key = if (photo != null) "$id|${stampOf(photo)}|blur${_blur.value}" else id
        if (_current.value?.key != key) _current.value = build(key, id, photo)
    }

    private fun build(key: String, id: String, photo: File?): Wallpaper {
        if (photo != null) {
            loadPhoto(key, photo)?.let { return it }
            // Unreadable photo: show a preset, but keep the key so it isn't retried every time.
        }
        val preset = PRESETS.firstOrNull { it.id == id } ?: PRESETS.first()
        val background = renderPreset(preset, PRESET_W, PRESET_H, blurRadius = 6)
        return Wallpaper(key, background, frost(background))
    }

    private fun loadPhoto(key: String, file: File): Wallpaper? {
        val cachedBackground = File(appContext.filesDir, "wp_photo_bg.png")
        val cachedFrost = File(appContext.filesDir, "wp_photo_frost.png")
        if (prefs.getString(KEY_CACHED_STAMP, null) == key && cachedBackground.isFile && cachedFrost.isFile) {
            val background = BitmapFactory.decodeFile(cachedBackground.path)
            val frosted = BitmapFactory.decodeFile(cachedFrost.path)
            if (background != null && frosted != null) return Wallpaper(key, background, frosted)
        }

        val photo = decodeCropped(file, PHOTO_W, PHOTO_H) ?: return null
        val background = StackBlur.blur(photo, BLUR_RADII[_blur.value])
        photo.recycle()
        shade(background, PHOTO_DIM)
        val frosted = frost(background)
        runCatching {
            save(background, cachedBackground)
            save(frosted, cachedFrost)
            prefs.edit().putString(KEY_CACHED_STAMP, key).apply()
        }
        return Wallpaper(key, background, frosted)
    }

    // ---- Photos -------------------------------------------------------------------------

    private fun photoFile(id: String): File? {
        if (!id.startsWith(PHOTO_PREFIX)) return null
        return File(id.removePrefix(PHOTO_PREFIX)).takeIf { it.isFile && it.canRead() }
    }

    private fun newestPushedPhoto(): File? {
        val dir = appContext.getExternalFilesDir(null) ?: return null
        return dir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS && it.length() > 0 }
            ?.maxByOrNull { it.lastModified() }
    }

    private fun photos(): List<File> {
        val roots = listOfNotNull(
            appContext.getExternalFilesDir(null),
            publicDir(Environment.DIRECTORY_PICTURES),
            publicDir(Environment.DIRECTORY_DOWNLOADS),
            publicDir(Environment.DIRECTORY_DCIM),
            publicDir(Environment.DIRECTORY_DOCUMENTS),
        )
        val found = ArrayList<File>()
        for (root in roots) collectImages(root, 0, found)
        return found.distinctBy { it.absolutePath }.sortedByDescending { it.lastModified() }.take(MAX_PHOTOS)
    }

    private fun collectImages(dir: File, depth: Int, out: MutableList<File>) {
        val entries = dir.listFiles() ?: return
        for (f in entries) {
            if (f.isDirectory) {
                if (depth < 2 && !f.name.startsWith(".")) collectImages(f, depth + 1, out)
            } else if (f.extension.lowercase() in IMAGE_EXTENSIONS && f.length() > 20_000) {
                out += f
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun publicDir(type: String): File? = runCatching { Environment.getExternalStoragePublicDirectory(type) }.getOrNull()

    private fun prettyName(file: File): String =
        file.nameWithoutExtension.replace('-', ' ').replace('_', ' ').trim()
            .replaceFirstChar { it.uppercaseChar() }
            .ifEmpty { "Photo" }

    private fun stampOf(file: File) = "${file.length()}:${file.lastModified()}"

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

    private fun renderPreset(preset: Preset, width: Int, height: Int, blurRadius: Int): Bitmap {
        val raw = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(raw)
        canvas.drawColor(preset.base)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        for (blob in preset.blobs) {
            val cx = blob.x * width
            val cy = blob.y * height
            val radius = blob.radius * width
            paint.shader = RadialGradient(
                cx, cy, radius,
                intArrayOf(blob.color, blob.color and 0x00FFFFFF),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, radius, paint)
        }
        val soft = StackBlur.blur(raw, blurRadius)
        raw.recycle()
        shade(soft, PRESET_DIM)
        return soft
    }

    /** Darkens and adds a vignette, so white text stays readable on any background. */
    private fun shade(bitmap: Bitmap, dim: Int) {
        val canvas = Canvas(bitmap)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        canvas.drawColor(dim shl 24)
        val vignette = Paint(Paint.DITHER_FLAG).apply {
            shader = RadialGradient(
                w / 2f, h * 0.45f, max(w, h) * 0.75f,
                intArrayOf(0x00000000, 0x00000000, 0x99000000.toInt()),
                floatArrayOf(0f, 0.5f, 1f),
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
    private class Preset(val id: String, val name: String, val base: Int, val blobs: List<Blob>)

    companion object {
        private const val KEY_CHOICE = "background_choice"
        private const val KEY_BLUR = "background_blur"
        private const val KEY_SEEN_PUSHED = "background_seen_pushed"
        private const val KEY_CACHED_STAMP = "background_cached_key"
        const val PHOTO_PREFIX = "photo:"
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        private const val MAX_PHOTOS = 40

        // Small on purpose: the GPU's bilinear stretch to full screen adds softness for free.
        private const val PRESET_W = 480
        private const val PRESET_H = 270
        private const val PHOTO_W = 640
        private const val PHOTO_H = 360
        private const val FROST_W = 192
        private const val FROST_H = 108
        private const val THUMB_W = 240
        private const val THUMB_H = 135
        private const val THUMB_CACHE_BYTES = 4 * 1024 * 1024
        private val BLUR_RADII = intArrayOf(3, 7, 14) // soft, medium, strong (at 640 px wide)
        private const val PRESET_DIM = 0x2E // alpha of the black wash
        private const val PHOTO_DIM = 0x59

        private val PRESETS = listOf(
            // Near-black with faint cool and warm light: the default, for the dark glass theme.
            Preset(
                "midnight", "Midnight", 0xFF07080A.toInt(), listOf(
                    Blob(0x662A3446.toInt(), 0.18f, 0.18f, 0.55f),
                    Blob(0x4D4A3424.toInt(), 0.86f, 0.86f, 0.45f),
                    Blob(0x40303A52.toInt(), 0.82f, 0.10f, 0.40f),
                ),
            ),
            // Warm evening room: lamp glows left and right, plants above, wooden floor below.
            Preset(
                "lounge", "Lounge", 0xFF17100B.toInt(), listOf(
                    Blob(0xD9C07A30.toInt(), 0.05f, 0.42f, 0.32f),
                    Blob(0xB3E08A3A.toInt(), 0.96f, 0.62f, 0.26f),
                    Blob(0xCC2E4A26.toInt(), 0.50f, 0.02f, 0.50f),
                    Blob(0xB35C3B22.toInt(), 0.45f, 1.05f, 0.55f),
                    Blob(0x80703F1E.toInt(), 0.80f, 0.18f, 0.30f),
                ),
            ),
            Preset(
                "aurora", "Aurora", 0xFF0B1033.toInt(), listOf(
                    Blob(0xE01FB5A8.toInt(), 0.12f, 0.20f, 0.55f),
                    Blob(0xD96A4CFF.toInt(), 0.78f, 0.18f, 0.60f),
                    Blob(0xC7E0457B.toInt(), 0.88f, 0.92f, 0.50f),
                    Blob(0xCC2D6BFF.toInt(), 0.30f, 0.95f, 0.55f),
                ),
            ),
            Preset(
                "dusk", "Dusk", 0xFF1A0F24.toInt(), listOf(
                    Blob(0xE0FF7A45.toInt(), 0.15f, 0.85f, 0.55f),
                    Blob(0xD9FF3D7F.toInt(), 0.55f, 0.60f, 0.50f),
                    Blob(0xCC7B3FE4.toInt(), 0.85f, 0.15f, 0.60f),
                    Blob(0x99FFC15E.toInt(), 0.10f, 0.10f, 0.40f),
                ),
            ),
            Preset(
                "ocean", "Ocean", 0xFF03192B.toInt(), listOf(
                    Blob(0xCC00C2FF.toInt(), 0.20f, 0.25f, 0.55f),
                    Blob(0xD91D4ED8.toInt(), 0.75f, 0.70f, 0.65f),
                    Blob(0xB334D399.toInt(), 0.90f, 0.10f, 0.40f),
                    Blob(0xCC312E81.toInt(), 0.35f, 0.95f, 0.50f),
                ),
            ),
            Preset(
                "graphite", "Graphite", 0xFF111317.toInt(), listOf(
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
