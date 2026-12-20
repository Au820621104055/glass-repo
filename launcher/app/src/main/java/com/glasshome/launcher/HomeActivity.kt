package com.glasshome.launcher

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.tv.TvContract
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableIntStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.glasshome.launcher.clean.Cleaner
import com.glasshome.launcher.data.AppEntry
import com.glasshome.launcher.data.AppRepository
import com.glasshome.launcher.data.TvInputItem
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
    private var lastInputDeviceId = -1

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            repository.onPackageChanged(intent.data?.schemeSpecificPart)
            lifecycleScope.launch { repository.refresh() }
        }
    }

    /** The screensaver ended: let Clean up free what it left behind. */
    private val screensaverReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Cleaner.onScreensaverStopped(context)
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
        // Sent by the system only (protected broadcast).
        ContextCompat.registerReceiver(
            this,
            screensaverReceiver,
            IntentFilter(Intent.ACTION_DREAMING_STOPPED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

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

    @Suppress("DEPRECATION") // TRIM_MEMORY_COMPLETE is still delivered on Android 11
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // The icon cache is well under 1 MB: dropping it whenever Home goes to the background
        // only made the return to Home redraw every icon. Give it back only when the system
        // is about to close Glass Home anyway.
        if (level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE) repository.art.clear()
    }

    override fun onDestroy() {
        unregisterReceiver(packageReceiver)
        unregisterReceiver(screensaverReceiver)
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

    /**
     * Switches straight to an input (HDMI 1, AV, TV...): the standard TV-input link, which
     * TCL's TV app opens on that source. Falls back to the input list.
     */
    override fun openInput(input: TvInputItem) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(TvContract.buildChannelUriForPassthroughInput(input.id), TvContract.Channels.CONTENT_ITEM_TYPE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!tryStart(intent)) openInputs()
    }

    override fun openNetwork() {
        openFirst(
            Intent(Settings.ACTION_WIFI_SETTINGS),
            Intent("com.tcl.settings.action.NETWORKSETTINGS"),
            Intent(Settings.ACTION_SETTINGS),
        )
    }

    /**
     * TCL keeps picture mode and sound mode in its Quick Panel (com.tcl.suspension). On this
     * TV, Android's own Sound screen closes immediately, so the Quick Panel is the reliable
     * place for both.
     */
    override fun openPicture() {
        openFirst(
            Intent(ACTION_TCL_QUICK_PANEL),
            Intent(Settings.ACTION_SETTINGS),
        )
    }

    override fun openSoundMode() = openPicture()

    override fun openSound() {
        openFirst(
            Intent(ACTION_TCL_QUICK_PANEL),
            Intent(Settings.ACTION_SOUND_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
    }

    override fun openBluetooth() {
        openFirst(
            Intent("com.tcl.settings.action.BT_PAIR"),
            Intent().setClassName("com.android.tv.settings", "com.android.tv.settings.accessories.AddAccessoryActivity"),
            Intent(Settings.ACTION_SETTINGS),
        )
    }

    override fun openAppsSettings() {
        openFirst(
            Intent().setClassName("com.android.tv.settings", "com.android.tv.settings.device.apps.AppsActivity"),
            Intent(Settings.ACTION_SETTINGS),
        )
    }

    override fun openDateTime() {
        openFirst(Intent(Settings.ACTION_DATE_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    }

    /** Starts the first intent that works. */
    private fun openFirst(vararg intents: Intent) {
        for (intent in intents) {
            if (tryStart(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) return
        }
        Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show()
    }

    /** HDMI / antenna source list: TCL's own input selector, else the standard one. */
    override fun openInputs() {
        val standard = Intent(ACTION_VIEW_INPUTS)
        val handlers = packageManager.queryIntentActivities(standard, 0).map { it.activityInfo.packageName }
        val preferred = handlers.firstOrNull { it !in STOCK_LAUNCHERS } ?: handlers.firstOrNull()
        if (preferred != null) standard.setPackage(preferred)
        openFirst(Intent(ACTION_TCL_VIEW_INPUTS), standard)
    }

    /**
     * Voice search: shows the Google Assistant session exactly as the remote's mic key does
     * (Activity.showAssist), passing the remote that was used so its microphone listens.
     * Falls back to the assistant / search screens if the session can't be shown.
     */
    override fun openSearch() {
        val args = Bundle().apply {
            if (lastInputDeviceId > 0) putInt(Intent.EXTRA_ASSIST_INPUT_DEVICE_ID, lastInputDeviceId)
            putBoolean(Intent.EXTRA_ASSIST_INPUT_HINT_KEYBOARD, false)
        }
        if (showAssist(args)) return
        openFirst(
            Intent(Intent.ACTION_ASSIST).putExtras(args),
            Intent("android.intent.action.VOICE_ASSIST"),
            Intent("android.search.action.GLOBAL_SEARCH"),
        )
    }

    /**
     * On this TV the standard Accessibility link resolves to an empty stub, so open the main
     * Settings (Device Preferences > Accessibility is one level down).
     */
    override fun openAccessibilitySettings() {
        openFirst(Intent(Settings.ACTION_SETTINGS))
    }

    /** Remembers which remote is in use, for voice search. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.deviceId > 0) lastInputDeviceId = event.deviceId
        return super.dispatchKeyEvent(event)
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
        const val ACTION_TCL_QUICK_PANEL = "com.tcl.suspension.action.main"
        const val ACTION_TCL_VIEW_INPUTS = "com.tcl.suspension.VIEW_INPUTS"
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
