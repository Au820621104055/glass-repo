package com.glasshome.launcher

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.glasshome.launcher.data.AppEntry
import com.glasshome.launcher.data.AppRepository
import com.glasshome.launcher.ui.GlassHomeRoot
import com.glasshome.launcher.ui.HomeActions
import com.glasshome.launcher.wallpaper.WallpaperStore
import kotlinx.coroutines.launch

class HomeActivity : ComponentActivity(), HomeActions {

    private lateinit var repository: AppRepository
    private lateinit var wallpapers: WallpaperStore

    /** Increments when Home is pressed while already on the home screen. */
    private val homeSignal = mutableIntStateOf(0)
    private var stoppedSinceLastHome = true

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            repository.onPackageChanged(intent.data?.schemeSpecificPart)
            lifecycleScope.launch { repository.refresh() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = AppRepository.get(this)
        wallpapers = WallpaperStore.get(this)

        // The home screen is the bottom of the stack: Back must never close it.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageReceiver, filter, ContextCompat.RECEIVER_EXPORTED)

        setContent {
            GlassHomeRoot(
                repository = repository,
                wallpapers = wallpapers,
                homeSignal = homeSignal.intValue,
                actions = this,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { repository.refresh() }
    }

    override fun onResume() {
        super.onResume()
        stoppedSinceLastHome = false
        // Cheap when nothing changed; picks up a photo pushed with `tv wallpaper`.
        lifecycleScope.launch { wallpapers.refresh() }
    }

    override fun onStop() {
        super.onStop()
        stoppedSinceLastHome = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Coming back from an app keeps focus on that app. Pressing Home while already
        // home resets to the start, like the stock launcher.
        if (!stoppedSinceLastHome && intent.hasCategory(Intent.CATEGORY_HOME)) {
            homeSignal.intValue += 1
        }
    }

    @Suppress("DEPRECATION") // TRIM_MEMORY_BACKGROUND is still delivered on Android 11
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // When the system is short of memory, give back the banner cache (it rebuilds in
        // milliseconds) so the app in front, such as YouTube, gets the RAM.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) repository.art.clear()
    }

    override fun onDestroy() {
        unregisterReceiver(packageReceiver)
        super.onDestroy()
    }

    // ---- HomeActions --------------------------------------------------------------------

    override fun launchApp(app: AppEntry) {
        val category = if (app.isLeanback) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(category)
            .setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        if (tryStart(intent)) {
            repository.recordLaunch(app.packageName)
        } else {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        }
    }

    /** HDMI / antenna source list. Prefers the TV app over the stock launcher's own panel. */
    override fun openInputs() {
        val intent = Intent(ACTION_VIEW_INPUTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val handlers = packageManager.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }
        val preferred = handlers.firstOrNull { it !in STOCK_LAUNCHERS } ?: handlers.firstOrNull()
        if (preferred != null) intent.setPackage(preferred)
        start(intent)
    }

    /** Google Assistant / voice search (the same one the remote's mic button opens). */
    override fun openSearch() {
        val assist = Intent(Intent.ACTION_ASSIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!tryStart(assist)) {
            start(Intent("android.search.action.GLOBAL_SEARCH").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    override fun openSettings() {
        start(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun openAppInfo(packageName: String) {
        start(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun start(intent: Intent) {
        if (!tryStart(intent)) Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val ACTION_VIEW_INPUTS = "com.android.tv.action.VIEW_INPUTS"
        val STOCK_LAUNCHERS = setOf(
            "com.google.android.tvlauncher",
            "com.google.android.apps.tv.launcherx",
            "com.google.android.leanbacklauncher",
        )
    }

    private fun tryStart(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
