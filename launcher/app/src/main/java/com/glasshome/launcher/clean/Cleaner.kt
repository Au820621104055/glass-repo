package com.glasshome.launcher.clean

import android.app.ActivityManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Memory and storage, as shown on the Clean up cards. Sizes in bytes. */
class SystemStats(
    val memTotal: Long,
    val memAvailable: Long,
    val storageTotal: Long,
    val storageFree: Long,
    /** Every app's cache together, or null if Glass Home may not read it. */
    val appCache: Long?,
)

/** What one clean did. Null fields were not part of that run. */
class CleanResult(
    val freedMemory: Long?,
    val clearedCache: Long?,
    val cacheProblem: String? = null,
)

sealed interface CleanPhase {
    object Idle : CleanPhase
    object Cleaning : CleanPhase
    /** The TV is showing "Allow USB debugging?" for Glass Home's key. */
    object Approving : CleanPhase
    class Done(val result: CleanResult) : CleanPhase
    class Failed(val message: String) : CleanPhase
}

/**
 * The "Clean up" tool:
 *  - closes apps that sit in memory in the background (only what Android lets an app close:
 *    cached and background-service processes, never the app on screen or anything playing);
 *  - optionally clears every app's cache through the TV's own debugging service, once the
 *    user has allowed it on screen (Android 11 offers apps no other way to do that).
 * Voice search, casting, Google services, the TV tuner, keyboards and accessibility services
 * are never closed.
 */
object Cleaner {

    // Blocking work (binder calls, the debugging socket, disk stats): the IO pool.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _stats = MutableStateFlow<SystemStats?>(null)
    val stats: StateFlow<SystemStats?> = _stats.asStateFlow()

    private val _phase = MutableStateFlow<CleanPhase>(CleanPhase.Idle)
    val phase: StateFlow<CleanPhase> = _phase.asStateFlow()

    /** "Clear app cache too" is on (the TV trusts Glass Home's key). */
    private val _cacheClearing = MutableStateFlow(false)
    val cacheClearing: StateFlow<Boolean> = _cacheClearing.asStateFlow()

    /** The user has approved the key at least once (then "Off" is a choice, not "Set up"). */
    private val _approvedOnce = MutableStateFlow(false)
    val approvedOnce: StateFlow<Boolean> = _approvedOnce.asStateFlow()

    private var loaded = false

    /** Called when the sheet opens: forget an old result and read fresh numbers. */
    fun onOpen(context: Context) {
        val app = context.applicationContext
        loadPrefs(app)
        if (!mutex.isLocked) _phase.value = CleanPhase.Idle
        scope.launch { _stats.value = readStats(app) }
    }

    /** Closes background apps, and clears app cache if that is turned on. */
    fun clean(context: Context) {
        val app = context.applicationContext
        if (mutex.isLocked) return
        scope.launch {
            mutex.withLock {
                _phase.value = CleanPhase.Cleaning
                val memBefore = readMemory()?.second
                closeBackgroundApps(app)

                var cleared: Long? = null
                var problem: String? = null
                if (_cacheClearing.value) {
                    val outcome = clearCaches(app, mayAsk = false)
                    cleared = outcome.first
                    problem = outcome.second
                }

                delay(1_200) // let the kernel hand the memory back before measuring
                val memAfter = readMemory()?.second
                val freed = if (memBefore != null && memAfter != null) (memAfter - memBefore).coerceAtLeast(0) else null
                _phase.value = CleanPhase.Done(CleanResult(freed, cleared, problem))
                _stats.value = readStats(app)
            }
        }
    }

    /**
     * Turns on "Clear app cache too". The first time, the TV asks the user to allow Glass
     * Home; once allowed, the cache is cleared straight away.
     */
    fun enableCacheClearing(context: Context) {
        val app = context.applicationContext
        if (mutex.isLocked) return
        scope.launch {
            mutex.withLock {
                _phase.value = CleanPhase.Cleaning
                val (cleared, problem) = clearCaches(app, mayAsk = true)
                if (cleared == null) {
                    _phase.value = CleanPhase.Failed(problem ?: "Couldn't clear the cache.")
                } else {
                    setCacheClearing(app, true)
                    _phase.value = CleanPhase.Done(CleanResult(null, cleared))
                }
                _stats.value = readStats(app)
            }
        }
    }

    fun disableCacheClearing(context: Context) {
        setCacheClearing(context.applicationContext, false)
    }

    // ---- Memory -----------------------------------------------------------------------

    /** Never closed: voice, casting, Google services, the TV tuner and system helpers. */
    private val KEEP = setOf(
        "android",
        "com.android.systemui",
        "com.android.bluetooth",
        "com.android.phone",
        "com.android.se",
        "com.android.networkstack",
        "com.android.providers.settings",
        "com.android.providers.media.module",
        "com.android.providers.tv",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.google.android.katniss",
        "com.google.android.tv.assistant",
        "com.google.android.apps.mediashell",
        "com.google.android.tv.remote.service",
        "com.google.android.ext.services",
        "com.dolby.android.audio.service",
        "com.tcl.tv",
        "com.tcl.tvinput",
        "com.tcl.suspension",
        "com.tcl.system.server",
        "com.tcl.micmanager",
        "com.tcl.tcl_bt_rcu_service",
    )

    private fun keepSet(context: Context): Set<String> {
        val keep = HashSet(KEEP)
        keep += context.packageName
        val resolver = context.contentResolver
        // Keyboards and accessibility services in use ("pkg/.Class:pkg2/.Class2").
        listOf(
            Settings.Secure.ENABLED_INPUT_METHODS,
            Settings.Secure.DEFAULT_INPUT_METHOD,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).forEach { name ->
            Settings.Secure.getString(resolver, name)
                ?.split(':')
                ?.mapNotNull { it.substringBefore('/').trim().ifEmpty { null } }
                ?.let(keep::addAll)
        }
        return keep
    }

    /**
     * Asks Android to close each app's background processes. Android only closes cached and
     * background-service processes this way: the app on screen, anything playing and
     * anything the system protects keep running.
     */
    private fun closeBackgroundApps(context: Context) {
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        val keep = keepSet(context)
        val packages = try {
            context.packageManager.getInstalledApplications(0)
        } catch (e: RuntimeException) {
            return
        }
        for (info in packages) {
            if (info.packageName in keep) continue
            if (!info.enabled) continue
            if (info.flags and ApplicationInfo.FLAG_PERSISTENT != 0) continue
            try {
                am.killBackgroundProcesses(info.packageName)
            } catch (e: SecurityException) {
                return
            } catch (e: RuntimeException) {
                // Package vanished meanwhile: ignore.
            }
        }
    }

    /** (MemTotal, MemAvailable) in bytes, from the kernel. */
    private fun readMemory(): Pair<Long, Long>? = try {
        var total = -1L
        var available = -1L
        File("/proc/meminfo").forEachLine { line ->
            when {
                line.startsWith("MemTotal:") -> total = kb(line)
                line.startsWith("MemAvailable:") -> available = kb(line)
            }
        }
        if (total > 0 && available >= 0) total to available else null
    } catch (e: IOException) {
        null
    }

    private fun kb(line: String): Long =
        line.substringAfter(':').trim().substringBefore(' ').toLongOrNull()?.times(1024) ?: -1L

    // ---- Storage ----------------------------------------------------------------------

    private fun dataFree(): Long = StatFs(Environment.getDataDirectory().path).availableBytes

    /**
     * Clears every app's cache through the TV's debugging service. Returns (bytes freed, null)
     * on success, or (null, what went wrong).
     */
    private suspend fun clearCaches(context: Context, mayAsk: Boolean): Pair<Long?, String?> {
        val adb = try {
            LocalAdb.open(context)
        } catch (e: IOException) {
            return null to "Turn on network debugging in Developer options to clear app cache."
        }
        return try {
            var trusted = adb.handshake()
            if (!trusted) {
                if (!mayAsk) {
                    setCacheClearing(context, false)
                    return null to "The TV no longer allows Glass Home. Turn \"Clear app cache\" on again."
                }
                _phase.value = CleanPhase.Approving
                trusted = adb.requestApproval(APPROVAL_TIMEOUT_MS)
                if (!trusted) return null to "Not allowed. Choose \"Clear app cache\" to try again."
                markApproved(context)
                _phase.value = CleanPhase.Cleaning
            }
            val before = dataFree()
            adb.shell(AdbCommands.TRIM_CACHES)
            delay(300)
            (dataFree() - before).coerceAtLeast(0) to null
        } catch (e: IOException) {
            null to "Couldn't reach the TV's debugging service."
        } finally {
            adb.close()
        }
    }

    private fun readStats(context: Context): SystemStats {
        val (memTotal, memAvailable) = readMemory() ?: run {
            val info = ActivityManager.MemoryInfo()
            context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
            info.totalMem to info.availMem
        }
        val fs = StatFs(Environment.getDataDirectory().path)
        // Needs "usage access" (granted by `tv install`); otherwise the size is left out.
        val cache = try {
            context.getSystemService(StorageStatsManager::class.java)
                ?.queryStatsForUser(StorageManager.UUID_DEFAULT, Process.myUserHandle())
                ?.cacheBytes
        } catch (e: SecurityException) {
            null
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null
        }
        return SystemStats(memTotal, memAvailable, fs.totalBytes, fs.availableBytes, cache)
    }

    // ---- Settings ---------------------------------------------------------------------

    private fun prefs(context: Context) = context.getSharedPreferences("cleaner", Context.MODE_PRIVATE)

    @Synchronized
    private fun loadPrefs(context: Context) {
        if (loaded) return
        val p = prefs(context)
        _cacheClearing.value = p.getBoolean(KEY_CACHE, false)
        _approvedOnce.value = p.getBoolean(KEY_APPROVED, false)
        loaded = true
    }

    private fun setCacheClearing(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_CACHE, on).apply()
        _cacheClearing.value = on
    }

    private fun markApproved(context: Context) {
        prefs(context).edit().putBoolean(KEY_APPROVED, true).apply()
        _approvedOnce.value = true
    }

    private const val KEY_CACHE = "clear_cache"
    private const val KEY_APPROVED = "approved_once"
    private const val APPROVAL_TIMEOUT_MS = 90_000L
}

/** "312 MB" / "1.4 GB". */
fun formatSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1000) String.format("%.1f GB", mb / 1024.0) else "${mb.toLong()} MB"
}
