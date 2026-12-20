package com.glasshome.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glasshome.launcher.data.AppEntry
import com.glasshome.launcher.data.AppRepository
import com.glasshome.launcher.data.TvInputItem
import com.glasshome.launcher.data.TvInputs
import com.glasshome.launcher.data.networkLabel
import com.glasshome.launcher.keys.ButtonMappings
import com.glasshome.launcher.wallpaper.WallpaperStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the UI asks the activity to do. */
interface HomeActions {
    fun launchApp(app: AppEntry)
    fun openInput(input: TvInputItem)
    fun openInputs()
    fun openSearch()
    fun openNetwork()
    fun openPicture()
    fun openSound()
    fun openSoundMode()
    fun openBluetooth()
    fun openAppsSettings()
    fun openDateTime()
    fun openAccessibilitySettings()
    fun openSettings()
    fun openAppInfo(packageName: String)
}

private const val DESIGN_WIDTH_DP = 960f

/**
 * Scales a 960 dp-wide design to the TV's real width, so the layout looks the same at
 * 1280x720, 1366x768 or 1920x1080, whatever density the TV reports.
 */
@Composable
fun GlassHomeRoot(
    repository: AppRepository,
    wallpapers: WallpaperStore,
    homeSignal: Int,
    actions: HomeActions,
) {
    val base = LocalDensity.current
    val widthDp = LocalConfiguration.current.screenWidthDp
    val scale = if (widthDp > 0) widthDp / DESIGN_WIDTH_DP else 1f
    val density = remember(base, scale) {
        Density(base.density * scale, base.fontScale.coerceAtMost(1.15f))
    }
    val wallpaper by wallpapers.current.collectAsStateWithLifecycle()
    val dark by wallpapers.dark.collectAsStateWithLifecycle()

    CompositionLocalProvider(
        LocalDensity provides density,
        LocalWallpaper provides wallpaper,
        LocalArtCache provides repository.art,
        LocalPalette provides if (dark) Palettes.Dark else Palettes.Light,
    ) {
        HomeContent(repository, wallpapers, homeSignal, actions)
    }
}

private enum class Overlay { None, Settings, AllApps, Background, Buttons, Clean }

private class MenuRequest(val app: AppEntry, val fromGrid: Boolean)

@Composable
private fun HomeContent(
    repository: AppRepository,
    wallpapers: WallpaperStore,
    homeSignal: Int,
    actions: HomeActions,
) {
    val context = LocalContext.current
    val apps by repository.apps.collectAsStateWithLifecycle()
    val pins by repository.pins.collectAsStateWithLifecycle()
    val loaded by repository.loaded.collectAsStateWithLifecycle()
    val dark by wallpapers.dark.collectAsStateWithLifecycle()
    val selectedBackground by wallpapers.selected.collectAsStateWithLifecycle()
    val byPackage = remember(apps) { apps.associateBy { it.packageName } }
    val homeApps = remember(byPackage, pins) {
        pins.mapNotNull { byPackage[it] }.ifEmpty { apps.take(8) }
    }
    val latestHomeApps by rememberUpdatedState(homeApps)
    val inputs by produceState(emptyList<TvInputItem>()) {
        value = withContext(Dispatchers.IO) { TvInputs.load(context) }
    }

    var overlay by remember { mutableStateOf(Overlay.None) }
    var settingsFocus by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<MenuRequest?>(null) }
    var pendingFocus by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRegistry() }
    val inputsState = rememberLazyListState()
    val appsState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val dip = remember { Animatable(0f) }
    var backgroundJob by remember { mutableStateOf<Job?>(null) }
    val now = rememberMinuteTicker()
    val resumeTick = rememberResumeTick()
    // Wi-Fi name / Ethernet / Offline: refreshed every minute and whenever Home comes back.
    val network = remember(now, resumeTick) { networkLabel(context) }
    var buttonsStep by remember { mutableStateOf<ButtonsStep>(ButtonsStep.List) }
    remember { ButtonMappings.load(context) }
    val mappings by ButtonMappings.mappings.collectAsStateWithLifecycle()
    val buttonServiceOn = remember(resumeTick, overlay) { ButtonMappings.isServiceEnabled(context) }

    fun firstHomeKey(): String =
        latestHomeApps.firstOrNull()?.let { homeKey(it.packageName) } ?: KEY_ALL_APPS

    // Put focus on the first app once the app list is known.
    LaunchedEffect(loaded) {
        if (loaded && pendingFocus == null) pendingFocus = firstHomeKey()
    }

    // Moves focus to the requested element once it's on screen; falls back to a safe target.
    LaunchedEffect(pendingFocus, overlay) {
        val key = pendingFocus ?: return@LaunchedEffect
        if (!focus[key].requestFocusSafely()) {
            val fallback = when (overlay) {
                Overlay.AllApps -> (gridState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String)?.let { gridKey(it) }
                else -> (appsState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String)
                    ?.let { if (it == KEY_ALL_APPS) it else homeKey(it) }
            }
            (fallback ?: KEY_PILL_SETTINGS).let { focus[it].requestFocusSafely() }
        }
        pendingFocus = null
    }

    // Home pressed while already home: close everything and go back to the first app.
    LaunchedEffect(homeSignal) {
        if (homeSignal == 0) return@LaunchedEffect
        menu = null
        if (overlay != Overlay.None) {
            overlay = Overlay.None
            withFrameNanos { } // let the rows compose and lay out before scrolling them
            withFrameNanos { }
        }
        appsState.scrollToItem(0)
        inputsState.scrollToItem(0)
        pendingFocus = firstHomeKey()
    }

    fun closeMenu(refocus: String?) {
        menu = null
        pendingFocus = refocus
    }

    // Changes the background behind a brief dip, so the swap never looks abrupt.
    fun changeBackground(change: suspend () -> Unit) {
        if (backgroundJob?.isActive == true) return
        backgroundJob = scope.launch {
            dip.animateTo(0.5f, tween(140))
            change()
            dip.animateTo(0f, tween(320))
        }
    }

    BackHandler(enabled = menu != null) {
        val request = menu
        closeMenu(request?.let { if (it.fromGrid) gridKey(it.app.packageName) else homeKey(it.app.packageName) })
    }
    BackHandler(enabled = menu == null && overlay != Overlay.None) {
        when (overlay) {
            Overlay.Background -> {
                settingsFocus = "background"
                overlay = Overlay.Settings
            }
            Overlay.Buttons -> {
                if (buttonsStep != ButtonsStep.List) {
                    buttonsStep = ButtonsStep.List
                } else {
                    settingsFocus = "buttons"
                    overlay = Overlay.Settings
                }
            }
            Overlay.AllApps -> {
                overlay = Overlay.None
                pendingFocus = KEY_ALL_APPS
            }
            Overlay.Clean -> {
                overlay = Overlay.None
                pendingFocus = KEY_PILL_CLEAN
            }
            else -> {
                overlay = Overlay.None
                pendingFocus = KEY_PILL_SETTINGS
            }
        }
    }

    val handlers = HomeHandlers(
        onLaunch = actions::launchApp,
        onMenu = { app, fromGrid -> menu = MenuRequest(app, fromGrid) },
        onInput = actions::openInput,
        onAllApps = {
            overlay = Overlay.AllApps
            pendingFocus = apps.firstOrNull()?.let { gridKey(it.packageName) }
        },
        onSearch = actions::openSearch,
        onNetwork = actions::openNetwork,
        onClean = { overlay = Overlay.Clean },
        onSettings = {
            settingsFocus = null
            overlay = Overlay.Settings
        },
    )

    val settingItems = listOf(
        // The two big cards at the top.
        SettingItem(
            "network", "Wi-Fi & network",
            if (network == "Offline") "Not connected" else "Connected \u00B7 $network",
            Glyph.Wifi, hero = true,
        ) { actions.openNetwork() },
        SettingItem("picture", "Picture", "Picture mode \u00B7 brightness", Glyph.Picture, hero = true) { actions.openPicture() },

        // TCL keeps sound and sound mode together in its Quick Panel.
        SettingItem("sound", "Sound & sound mode", null, Glyph.Speaker, section = "SOUND") { actions.openSound() },

        SettingItem("bluetooth", "Bluetooth & remotes", null, Glyph.Bluetooth, section = "CONNECTIONS") { actions.openBluetooth() },
        SettingItem(
            "inputs", "Inputs", if (inputs.isEmpty()) null else "${inputs.size} sources",
            Glyph.Input, section = "CONNECTIONS",
        ) { actions.openInputs() },
        SettingItem(
            "buttons", "Remote buttons",
            when {
                !buttonServiceOn -> "Off"
                mappings.isEmpty() -> "None"
                else -> "${mappings.size} mapped"
            },
            Glyph.Remote, section = "CONNECTIONS",
        ) {
            buttonsStep = ButtonsStep.List
            overlay = Overlay.Buttons
        },

        SettingItem("theme", "Theme", if (dark) "Dark" else "Light", Glyph.Palette, section = "HOME SCREEN") {
            changeBackground { wallpapers.setDark(!dark) }
        },
        SettingItem("background", "Background", wallpapers.nameOf(selectedBackground), Glyph.Picture, section = "HOME SCREEN") {
            overlay = Overlay.Background
        },

        SettingItem("apps", "Apps", null, Glyph.Grid, section = "SYSTEM") { actions.openAppsSettings() },
        SettingItem("datetime", "Date & time", null, Glyph.Clock, section = "SYSTEM") { actions.openDateTime() },
        SettingItem("all", "All settings", null, Glyph.Gear, section = "SYSTEM") { actions.openSettings() },
    )

    Box(Modifier.fillMaxSize()) {
        WallpaperBackdrop(LocalWallpaper.current)

        when (overlay) {
            Overlay.AllApps -> FadeIn { AllAppsSheet(apps, pins, gridState, focus, handlers) }
            Overlay.Background -> FadeIn {
                WallpaperPicker(
                    store = wallpapers,
                    focus = focus,
                    onPick = { id -> changeBackground { wallpapers.select(id) } },
                    onBlur = { level -> changeBackground { wallpapers.setBlur(level) } },
                )
            }
            else -> {
                HomeScreen(
                    homeApps = homeApps,
                    inputs = inputs,
                    network = network,
                    now = now,
                    inputsState = inputsState,
                    appsState = appsState,
                    focus = focus,
                    handlers = handlers,
                )
                if (overlay == Overlay.Settings) {
                    FadeIn { SettingsSheet(settingItems, focus, settingsFocus) }
                }
                if (overlay == Overlay.Clean) {
                    FadeIn { CleanSheet(focus) }
                }
                if (overlay == Overlay.Buttons) {
                    FadeIn {
                        ButtonsSheet(
                            step = buttonsStep,
                            mappings = mappings,
                            apps = apps,
                            serviceOn = buttonServiceOn,
                            focus = focus,
                            onOpenAccessibility = actions::openAccessibilitySettings,
                            onStep = { buttonsStep = it },
                        )
                    }
                }
            }
        }

        menu?.let { request ->
            val pkg = request.app.packageName
            val pinned = pkg in pins
            val originKey = if (request.fromGrid) gridKey(pkg) else homeKey(pkg)
            AppMenu(
                app = request.app,
                pinned = pinned,
                canMove = !request.fromGrid && pinned && homeApps.size > 1,
                onAction = { action ->
                    when (action) {
                        MenuAction.TogglePin -> {
                            val index = homeApps.indexOfFirst { it.packageName == pkg }
                            repository.togglePin(pkg)
                            val refocus = when {
                                request.fromGrid || !pinned -> originKey
                                // Removed from the row: focus its neighbour instead.
                                else -> (homeApps.getOrNull(index + 1) ?: homeApps.getOrNull(index - 1))
                                    ?.let { homeKey(it.packageName) } ?: KEY_ALL_APPS
                            }
                            closeMenu(refocus)
                        }
                        MenuAction.MoveLeft -> {
                            repository.movePin(pkg, -1)
                            closeMenu(originKey)
                        }
                        MenuAction.MoveRight -> {
                            repository.movePin(pkg, +1)
                            closeMenu(originKey)
                        }
                        MenuAction.AppInfo -> {
                            closeMenu(originKey)
                            actions.openAppInfo(pkg)
                        }
                    }
                },
            )
        }

        // Brief dip while the background changes (a layer with alpha 0 isn't drawn).
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = dip.value }
                .background(if (dark) Color.Black else Color.White),
        )
    }
}
