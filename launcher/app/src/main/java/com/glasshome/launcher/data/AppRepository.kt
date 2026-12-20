package com.glasshome.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Installed apps, plus the ordered list of apps pinned to the home row. */
class AppRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val pm = appContext.packageManager
    private val prefs = appContext.getSharedPreferences("glass_home", Context.MODE_PRIVATE)

    val art = ArtCache(pm)

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps.asStateFlow()

    private val _pins = MutableStateFlow(readPins())
    val pins: StateFlow<List<String>> = _pins.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _recents = MutableStateFlow(readRecents())
    val recents: StateFlow<List<RecentApp>> = _recents.asStateFlow()

    /** Remembers that an app was opened, for the Continue bar and the spotlight card. */
    fun recordLaunch(packageName: String) {
        val entry = RecentApp(packageName, System.currentTimeMillis())
        val list = (listOf(entry) + _recents.value.filter { it.packageName != packageName }).take(MAX_RECENTS)
        prefs.edit().putString(KEY_RECENTS, list.joinToString("|") { "${it.packageName},${it.time}" }).apply()
        _recents.value = list
    }

    private fun readRecents(): List<RecentApp> =
        prefs.getString(KEY_RECENTS, null)
            ?.split('|')
            ?.mapNotNull { item ->
                val comma = item.lastIndexOf(',')
                if (comma <= 0) null
                else item.substring(comma + 1).toLongOrNull()?.let { RecentApp(item.substring(0, comma), it) }
            }
            ?: emptyList()

    suspend fun refresh() {
        val list = withContext(Dispatchers.IO) { queryApps() }
        _apps.value = list
        if (!prefs.contains(KEY_PINS)) writePins(defaultPins(list))
        _loaded.value = true
    }

    fun onPackageChanged(packageName: String?) {
        if (packageName != null) art.evictPackage(packageName)
    }

    fun togglePin(packageName: String) {
        val current = _pins.value
        writePins(if (packageName in current) current - packageName else current + packageName)
    }

    /** Moves a pinned app [delta] places along the home row (only installed apps count). */
    fun movePin(packageName: String, delta: Int) {
        val installed = _apps.value.mapTo(HashSet()) { it.packageName }
        val list = _pins.value.filter { it in installed }.toMutableList()
        val from = list.indexOf(packageName)
        if (from < 0) return
        val to = (from + delta).coerceIn(0, list.lastIndex)
        if (to == from) return
        list.removeAt(from)
        list.add(to, packageName)
        writePins(list)
    }

    private fun readPins(): List<String> =
        prefs.getString(KEY_PINS, null)?.split('|')?.filter { it.isNotBlank() } ?: emptyList()

    private fun writePins(list: List<String>) {
        prefs.edit().putString(KEY_PINS, list.joinToString("|")).apply()
        _pins.value = list
    }

    private fun queryApps(): List<AppEntry> {
        val seen = HashSet<String>()
        val result = ArrayList<AppEntry>()

        fun collect(category: String, leanback: Boolean) {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
            for (info in pm.queryIntentActivities(intent, 0)) {
                val activity = info.activityInfo ?: continue
                val pkg = activity.packageName
                if (pkg == appContext.packageName || pkg in HIDDEN || !seen.add(pkg)) continue
                result += AppEntry(
                    packageName = pkg,
                    label = info.loadLabel(pm).toString().trim().ifEmpty { pkg },
                    component = ComponentName(pkg, activity.name),
                    isLeanback = leanback,
                    stamp = (activity.applicationInfo.sourceDir ?: "").hashCode(),
                    category = activity.applicationInfo.category,
                )
            }
        }

        // TV apps first; phone-style apps only when they have no TV entry.
        collect(Intent.CATEGORY_LEANBACK_LAUNCHER, leanback = true)
        collect(Intent.CATEGORY_LAUNCHER, leanback = false)
        result.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        return result
    }

    private fun defaultPins(apps: List<AppEntry>): List<String> {
        val installed = apps.mapTo(HashSet()) { it.packageName }
        val preferred = PREFERRED.filter { it in installed }
        val rest = apps.filter { it.isLeanback && it.packageName !in preferred }.map { it.packageName }
        return (preferred + rest).take(DEFAULT_PIN_COUNT)
    }

    companion object {
        private const val KEY_PINS = "pins"
        private const val KEY_RECENTS = "recents"
        private const val DEFAULT_PIN_COUNT = 8
        private const val MAX_RECENTS = 8

        // Setup and factory tools that should never be one click away. TCL's InitSetup can switch
        // the TV into "Shop" (store demo) mode.
        private val HIDDEN = setOf(
            "com.tcl.initsetup",
            "com.tcl.factory.view",
            "com.tcl.esticker",
            "com.google.android.tungsten.setupwraith",
        )

        // First-run order of the home row (only apps that are installed count).
        private val PREFERRED = listOf(
            "com.google.android.youtube.tv",
            "org.smarttube.stable",
            "in.startv.hotstar",
            "app.netmirror.newtv",
            "com.lagradost.cloudstream3",
            "com.netflix.ninja",
            "com.amazon.amazonvideo.livingroom",
            "org.videolan.vlc",
            "com.tcl.tv",
            "com.spotify.tv.android",
            "com.android.vending",
        )

        @Volatile
        private var instance: AppRepository? = null

        fun get(context: Context): AppRepository =
            instance ?: synchronized(this) {
                instance ?: AppRepository(context).also { instance = it }
            }
    }
}
