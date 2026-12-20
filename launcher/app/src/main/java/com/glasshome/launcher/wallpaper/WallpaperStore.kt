package com.glasshome.launcher.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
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
 *  - [background]: a small, blurred image that the GPU stretches to full screen (one texture
 *    draw per frame).
 *  - [frosted]: a tiny, heavily blurred copy. Glass sheets show the patch of it that sits
 *    behind them, which looks like live blur without costing anything per frame.
 */
class Wallpaper(val key: String, val background: Bitmap, val frosted: Bitmap)

/** One entry in the background picker: a built-in background, or a photo on the TV. */
class WallpaperChoice(val id: String, val name: String, val file: File?)

/** Background and theme (light / dark) for the whole home screen. */
class WallpaperStore private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("glass_home", Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val thumbs = object : LruCache<String, Bitmap>(THUMB_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    init {
        // First start of the light/dark version: begin with the light glass look and the
        // Mist mountains (as in the reference). The photo stays available in the picker.
        if (!prefs.contains(KEY_DARK)) {
            prefs.edit().putBoolean(KEY_DARK, false).putString(KEY_CHOICE, MIST).apply()
        }
    }

    private val _current = MutableStateFlow<Wallpaper?>(null)
    val current: StateFlow<Wallpaper?> = _current.asStateFlow()

    private val _dark = MutableStateFlow(prefs.getBoolean(KEY_DARK, false))
    val dark: StateFlow<Boolean> = _dark.asStateFlow()

    private val _selected = MutableStateFlow(prefs.getString(KEY_CHOICE, null) ?: MIST)
    val selected: StateFlow<String> = _selected.asStateFlow()

    /** 0 = soft, 1 = medium, 2 = strong (photos only; built-in backgrounds are already soft). */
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

    /** Switches light/dark. The theme's own mountains follow along if they were showing. */
    suspend fun setDark(dark: Boolean): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            prefs.edit().putBoolean(KEY_DARK, dark).apply()
            _dark.value = dark
            val id = _selected.value
            if (dark && id == MIST) setChoiceLocked(NIGHT)
            if (!dark && (id == NIGHT || id == MIDNIGHT)) setChoiceLocked(MIST)
            ensureBuiltLocked()
        }
    }

    /** Built-in backgrounds first, then photos found on the TV (newest first). */
    suspend fun choices(): List<WallpaperChoice> = withContext(Dispatchers.IO) {
        PRESETS.map { WallpaperChoice(it.id, it.name, null) } +
            photos().map { WallpaperChoice(PHOTO_PREFIX + it.absolutePath, prettyName(it), it) }
    }

    /** Display name of a choice, for the Settings sheet. */
    fun nameOf(id: String): String =
        if (id.startsWith(PHOTO_PREFIX)) prettyName(File(id.removePrefix(PHOTO_PREFIX)))
        else PRESETS.firstOrNull { it.id == id }?.name ?: "Background"

    /** Small preview for the picker (cached). */
    suspend fun thumbnail(choice: WallpaperChoice): Bitmap? = withContext(Dispatchers.IO) {
        val file = choice.file
        val key = if (file != null) "${choice.id}|${stampOf(file)}" else choice.id
        thumbs.get(key) ?: runCatching {
            val bitmap = if (file != null) {
                decodeCropped(file, THUMB_W, THUMB_H)
            } else {
                PRESETS.firstOrNull { it.id == choice.id }?.let { renderPreset(it, THUMB_W, THUMB_H, blurRadius = 1) }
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
            // The photo was deleted (or can't be read): fall back to the theme's mountains.
            id = if (_dark.value) NIGHT else MIST
            photo = null
            setChoiceLocked(id)
        }
        val theme = if (_dark.value) "dark" else "light"
        val key = if (photo != null) "$id|${stampOf(photo)}|blur${_blur.value}|$theme" else "$id|$theme"
        if (_current.value?.key != key) _current.value = build(key, id, photo)
    }

    private fun build(key: String, id: String, photo: File?): Wallpaper {
        if (photo != null) {
            loadPhoto(key, photo)?.let { return it }
            // Unreadable photo: show a preset, but keep the key so it isn't retried every time.
        }
        val preset = PRESETS.firstOrNull { it.id == id } ?: PRESETS.first()
        val background = renderPreset(preset, PRESET_W, PRESET_H, blurRadius = 3)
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
        if (_dark.value) darken(background, PHOTO_DIM) else lighten(background, PHOTO_WASH)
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

    // ---- Built-in backgrounds -----------------------------------------------------------

    private fun renderPreset(preset: Preset, width: Int, height: Int, blurRadius: Int): Bitmap {
        val raw = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(raw)
        val scene = preset.mountains
        if (scene != null) {
            drawMountains(canvas, width.toFloat(), height.toFloat(), scene)
        } else {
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
        }
        val soft = StackBlur.blur(raw, blurRadius)
        raw.recycle()
        if (preset.darkScene) darken(soft, PRESET_DIM)
        return soft
    }

    /** Layered mountain ridges over a soft sky, with a still lake reflecting them. */
    private fun drawMountains(canvas: Canvas, w: Float, h: Float, scene: Mountains) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, h * 0.78f, scene.skyTop, scene.skyBottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)

        paint.shader = RadialGradient(
            w * 0.60f, h * 0.30f, w * 0.38f,
            intArrayOf(scene.glow, scene.glow and 0x00FFFFFF),
            null,
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(w * 0.60f, h * 0.30f, w * 0.38f, paint)
        paint.shader = null

        val lakeTop = h * LAKE_TOP
        RIDGES.forEachIndexed { i, points ->
            paint.color = scene.ridges[i]
            canvas.drawPath(ridgePath(points, w, h, lakeTop), paint)
        }

        // Lake, with the nearest ridges mirrored faintly in it.
        paint.shader = LinearGradient(0f, lakeTop, 0f, h, scene.lake, scene.skyBottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, lakeTop, w, h, paint)
        paint.shader = null
        canvas.save()
        canvas.scale(1f, -0.6f, 0f, lakeTop)
        for (i in RIDGES.size - 2 until RIDGES.size) {
            paint.color = (scene.ridges[i] and 0x00FFFFFF) or 0x38000000
            canvas.drawPath(ridgePath(RIDGES[i], w, h, lakeTop), paint)
        }
        canvas.restore()
    }

    /** A smooth ridge line through the given (x, y) points, filled down to [bottom]. */
    private fun ridgePath(points: FloatArray, w: Float, h: Float, bottom: Float): Path {
        val path = Path()
        path.moveTo(0f, bottom)
        path.lineTo(points[0] * w, points[1] * h)
        var i = 2
        while (i < points.size) {
            val px = points[i - 2] * w
            val py = points[i - 1] * h
            val x = points[i] * w
            val y = points[i + 1] * h
            path.quadTo(px, py, (px + x) / 2f, (py + y) / 2f)
            i += 2
        }
        path.lineTo(points[points.size - 2] * w, points[points.size - 1] * h)
        path.lineTo(w, bottom)
        path.close()
        return path
    }

    private fun darken(bitmap: Bitmap, dim: Int) {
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

    /** Milky white wash, so navy text stays readable over photos in the light theme. */
    private fun lighten(bitmap: Bitmap, wash: Int) {
        Canvas(bitmap).drawColor((wash shl 24) or 0x00F2F4FB)
    }

    private fun frost(background: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(background, FROST_W, FROST_H, true)
        val frosted = StackBlur.blur(small, 10)
        if (small !== background) small.recycle()
        return frosted
    }

    private class Blob(val color: Int, val x: Float, val y: Float, val radius: Float)
    private class Mountains(
        val skyTop: Int,
        val skyBottom: Int,
        val glow: Int,
        val ridges: IntArray,
        val lake: Int,
    )
    private class Preset(
        val id: String,
        val name: String,
        val base: Int = 0,
        val blobs: List<Blob> = emptyList(),
        val mountains: Mountains? = null,
        val darkScene: Boolean = true,
    )

    companion object {
        private const val KEY_CHOICE = "bg_choice"
        private const val KEY_DARK = "bg_dark_theme"
        private const val KEY_BLUR = "bg_blur"
        private const val KEY_SEEN_PUSHED = "background_seen_pushed"
        private const val KEY_CACHED_STAMP = "bg_cached_key"
        const val PHOTO_PREFIX = "photo:"
        private const val MIST = "mist"
        private const val NIGHT = "night"
        private const val MIDNIGHT = "midnight"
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
        private const val PRESET_DIM = 0x2E // alpha of the black wash (dark scenes)
        private const val PHOTO_DIM = 0x59
        private const val PHOTO_WASH = 0x47 // alpha of the white wash (light theme photos)
        private const val LAKE_TOP = 0.80f

        // Ridge lines, back to front: x, y pairs as fractions of the width / height.
        private val RIDGES = listOf(
            floatArrayOf(0f, 0.58f, 0.12f, 0.50f, 0.25f, 0.55f, 0.40f, 0.42f, 0.55f, 0.24f, 0.68f, 0.40f, 0.80f, 0.35f, 0.92f, 0.46f, 1f, 0.44f),
            floatArrayOf(0f, 0.63f, 0.10f, 0.57f, 0.22f, 0.61f, 0.35f, 0.53f, 0.48f, 0.61f, 0.62f, 0.55f, 0.78f, 0.59f, 0.90f, 0.53f, 1f, 0.57f),
            floatArrayOf(0f, 0.70f, 0.15f, 0.65f, 0.30f, 0.69f, 0.45f, 0.64f, 0.60f, 0.70f, 0.75f, 0.66f, 0.90f, 0.71f, 1f, 0.68f),
            floatArrayOf(0f, 0.77f, 0.20f, 0.73f, 0.40f, 0.76f, 0.60f, 0.72f, 0.80f, 0.75f, 1f, 0.73f),
        )

        private val PRESETS = listOf(
            // Soft lavender mountains and a still lake: the light theme's default (as in the reference).
            Preset(
                MIST, "Mist",
                mountains = Mountains(
                    skyTop = 0xFFF2F4FC.toInt(),
                    skyBottom = 0xFFD3DAF3.toInt(),
                    glow = 0xB3FFFFFF.toInt(),
                    ridges = intArrayOf(0xFFCAD1F0.toInt(), 0xFFB8C2E9.toInt(), 0xFFA7B3E1.toInt(), 0xFF96A4D7.toInt()),
                    lake = 0xFFDCE1F6.toInt(),
                ),
                darkScene = false,
            ),
            // The same mountains at night: the dark theme's default.
            Preset(
                NIGHT, "Night",
                mountains = Mountains(
                    skyTop = 0xFF06080F.toInt(),
                    skyBottom = 0xFF18203F.toInt(),
                    glow = 0x405A6FB0,
                    ridges = intArrayOf(0xFF1F2747.toInt(), 0xFF19203D.toInt(), 0xFF141A33.toInt(), 0xFF0F1428.toInt()),
                    lake = 0xFF121833.toInt(),
                ),
            ),
            // Near-black with faint cool and warm light.
            Preset(
                MIDNIGHT, "Midnight", 0xFF07080A.toInt(), listOf(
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
