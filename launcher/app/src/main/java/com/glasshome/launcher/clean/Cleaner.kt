package com.glasshome.launcher.clean

import android.app.ActivityManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import android.os.storage.StorageManager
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

/** What one clean did. A null field was not part of that run. */
class CleanResult(val freedMemory: Long?, val clearedCache: Long?)

sealed interface CleanPhase {
    object Idle : CleanPhase
    object Cleaning : CleanPhase
    /** The TV is showing "Allow USB debugging?" for Glass Home's key. */
    object Approving : CleanPhase
    class Done(val result: CleanResult) : CleanPhase
    class Failed(val message: String) : CleanPhase
}

/**
 * The "Clean up" tool. On this TV (TCL, Android 11) an app can't close other apps or clear
 * their cache: the system ignores those requests from apps. The TV's own debugging service
 * can, so Glass Home connects to it on 127.0.0.1 (the TV asks the user once) and runs:
 *  - `am kill-all`: closes idle apps, the "cached" processes Android keeps around. The app
 *    on screen, music playing, voice search, casting and Google services are never touched;
 *  - `pm trim-caches`: deletes every app's cache files, if "Clear app cache too" is on.
 */
object Cleaner {

    // Blocking work (the debugging socket, disk stats): the IO pool.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _stats = MutableStateFlow<SystemStats?>(null)
    val stats: StateFlow<SystemStats?> = _stats.asStateFlow()

    private val _phase = MutableStateFlow<CleanPhase>(CleanPhase.Idle)
    val phase: StateFlow<CleanPhase> = _phase.asStateFlow()

    /** "Clear app cache too". On unless the user turns it off. */
    private val _cacheClearing = MutableStateFlow(true)
    val cacheClearing: StateFlow<Boolean> = _cacheClearing.asStateFlow()

    /** The TV has trusted Glass Home's key at least once. */
    private val _approved = MutableStateFlow(false)
    val approved: StateFlow<Boolean> = _approved.asStateFlow()

    /** "Clean after the screensaver". On unless the user turns it off. */
    private val _afterScreensaver = MutableStateFlow(true)
    val afterScreensaver: StateFlow<Boolean> = _afterScreensaver.asStateFlow()

    /** The last automatic clean (after the screensaver), for the sheet's footnote. */
    class AutoClean(val time: Long, val freedMemory: Long?)

    private val _lastAuto = MutableStateFlow<AutoClean?>(null)
    val lastAuto: StateFlow<AutoClean?> = _lastAuto.asStateFlow()

    private var loaded = false

    /** When Home came back to the front while the TV's prompt was up (0 = not yet). */
    @Volatile
    private var promptClosedAt = 0L

    /**
     * Home is in front again. If the TV's prompt was showing, it has closed: Allow arrives
     * within moments, so after a short grace period a missing answer means Cancel.
     */
    fun onHomeResumed() {
        if (_phase.value == CleanPhase.Approving) promptClosedAt = SystemClock.elapsedRealtime()
    }

    /** Called when the sheet opens: forget an old result and read fresh numbers. */
    fun onOpen(context: Context) {
        val app = context.applicationContext
        loadPrefs(app)
        if (!mutex.isLocked) _phase.value = CleanPhase.Idle
        scope.launch { _stats.value = readStats(app) }
    }

    fun setCacheClearing(context: Context, on: Boolean) {
        prefs(context.applicationContext).edit().putBoolean(KEY_CACHE, on).apply()
        _cacheClearing.value = on
    }

    fun setAfterScreensaver(context: Context, on: Boolean) {
        prefs(context.applicationContext).edit().putBoolean(KEY_AFTER_DREAM, on).apply()
        _afterScreensaver.value = on
    }

    /**
     * The screensaver just ended. Ambient mode leaves ~100 MB behind (itself plus a WebView
     * helper), so close idle apps a few seconds later, once the screen underneath is back.
     * Only if the TV already trusts Glass Home: this never shows the TV's prompt.
     */
    fun onScreensaverStopped(context: Context) {
        val app = context.applicationContext
        loadPrefs(app)
        if (!_approved.value || !_afterScreensaver.value || mutex.isLocked) return
        scope.launch {
            delay(3_000)
            if (!mutex.tryLock()) return@launch
            try {
                val before = readMemory()?.second
                val ran = try {
                    LocalAdb.open(app).use { adb ->
                        if (adb.handshake()) {
                            adb.shell(AdbCommands.CLOSE_IDLE_APPS)
                            true
                        } else {
                            false // no longer trusted: leave it to the user's next Clean now
                        }
                    }
                } catch (e: IOException) {
                    false
                }
                if (ran) {
                    delay(1_500)
                    val after = readMemory()?.second
                    val freed = if (before != null && after != null) (after - before).coerceAtLeast(0) else null
                    _lastAuto.value = AutoClean(System.currentTimeMillis(), freed)
                    _stats.value = readStats(app)
                }
            } finally {
                mutex.unlock()
            }
        }
    }

    /** Closes idle apps and, if turned on, clears app cache. Asks the TV once if needed. */
    fun clean(context: Context) {
        val app = context.applicationContext
        if (mutex.isLocked) return
        scope.launch {
            mutex.withLock {
                _phase.value = CleanPhase.Cleaning
                _phase.value = try {
                    perform(app)
                } catch (e: IOException) {
                    CleanPhase.Failed("Couldn't reach the TV's debugging service. Try again.")
                }
                _stats.value = readStats(app)
            }
        }
    }

    private suspend fun perform(context: Context): CleanPhase {
        val memBefore = readMemory()?.second
        val adb = try {
            LocalAdb.open(context)
        } catch (e: IOException) {
            return CleanPhase.Failed("Turn on USB debugging in Settings > Device Preferences > Developer options, then try again.")
        }
        adb.use {
            if (!adb.handshake()) {
                promptClosedAt = 0L
                _phase.value = CleanPhase.Approving
                val dismissed = {
                    val closed = promptClosedAt
                    closed != 0L && SystemClock.elapsedRealtime() - closed > PROMPT_GRACE_MS
                }
                if (!adb.requestApproval(APPROVAL_TIMEOUT_MS, dismissed)) {
                    return CleanPhase.Failed("Not allowed on the TV. Press Clean now to try again.")
                }
                _phase.value = CleanPhase.Cleaning
            }
            markApproved(context)

            adb.shell(AdbCommands.CLOSE_IDLE_APPS)
            var cleared: Long? = null
            if (_cacheClearing.value) {
                val before = dataFree()
                adb.shell(AdbCommands.TRIM_CACHES)
                cleared = (dataFree() - before).coerceAtLeast(0)
            }
            delay(1_500) // let the kernel hand the memory back before measuring
            val memAfter = readMemory()?.second
            val freed = if (memBefore != null && memAfter != null) (memAfter - memBefore).coerceAtLeast(0) else null
            return CleanPhase.Done(CleanResult(freed, cleared))
        }
    }

    // ---- Numbers ----------------------------------------------------------------------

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

    private fun dataFree(): Long = StatFs(Environment.getDataDirectory().path).availableBytes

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
        _cacheClearing.value = p.getBoolean(KEY_CACHE, true)
        _afterScreensaver.value = p.getBoolean(KEY_AFTER_DREAM, true)
        _approved.value = p.getBoolean(KEY_APPROVED, false)
        loaded = true
    }

    private fun markApproved(context: Context) {
        if (_approved.value) return
        prefs(context).edit().putBoolean(KEY_APPROVED, true).apply()
        _approved.value = true
    }

    private const val KEY_CACHE = "clear_cache"
    private const val KEY_AFTER_DREAM = "after_screensaver"
    private const val KEY_APPROVED = "approved_once"
    private const val APPROVAL_TIMEOUT_MS = 90_000L
    private const val PROMPT_GRACE_MS = 3_000L
}

/** "312 MB" / "1.4 GB". */
fun formatSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1000) String.format("%.1f GB", mb / 1024.0) else "${mb.toLong()} MB"
}
