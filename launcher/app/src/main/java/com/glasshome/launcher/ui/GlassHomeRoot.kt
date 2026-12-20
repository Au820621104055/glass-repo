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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glasshome.launcher.data.AppEntry
import com.glasshome.launcher.data.AppRepository
import com.glasshome.launcher.wallpaper.WallpaperStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** What the UI asks the activity to do. */
interface HomeActions {
    fun launchApp(app: AppEntry)
    fun openInputs()
    fun openSearch()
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

    CompositionLocalProvider(
        LocalDensity provides density,
        LocalWallpaper provides wallpaper,
        LocalArtCache provides repository.art,
    ) {
        HomeContent(repository, wallpapers, homeSignal, actions)
    }
}

private enum class Screen { Home, AllApps }

private class MenuRequest(val app: AppEntry, val fromGrid: Boolean)

@Composable
private fun HomeContent(
    repository: AppRepository,
    wallpapers: WallpaperStore,
    homeSignal: Int,
    actions: HomeActions,
) {
    val apps by repository.apps.collectAsStateWithLifecycle()
    val pins by repository.pins.collectAsStateWithLifecycle()
    val loaded by repository.loaded.collectAsStateWithLifecycle()
    val homeApps = remember(apps, pins) {
        val byPackage = apps.associateBy { it.packageName }
        pins.mapNotNull { byPackage[it] }.ifEmpty { apps.take(8) }
    }
    val latestHomeApps by rememberUpdatedState(homeApps)

    var screen by remember { mutableStateOf(Screen.Home) }
    var menu by remember { mutableStateOf<MenuRequest?>(null) }
    var pendingFocus by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRegistry() }
    val rowState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val dip = remember { Animatable(0f) }
    var wallpaperJob by remember { mutableStateOf<Job?>(null) }

    fun firstHomeKey(): String =
        latestHomeApps.firstOrNull()?.let { homeKey(it.packageName) } ?: KEY_ALL_APPS

    // Put focus on the first app once the app list is known.
    LaunchedEffect(loaded) {
        if (loaded && pendingFocus == null) pendingFocus = firstHomeKey()
    }

    // Moves focus to the requested element once it's on screen. If it has scrolled away,
    // focus the first visible card instead, so the remote never ends up with nothing focused.
    LaunchedEffect(pendingFocus, screen) {
        val key = pendingFocus ?: return@LaunchedEffect
        if (!focus[key].requestFocusSafely()) {
            val fallback = when (screen) {
                Screen.Home -> (rowState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String)
                    ?.let { if (it == KEY_ALL_APPS) it else homeKey(it) }
                Screen.AllApps -> (gridState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? String)
                    ?.let { gridKey(it) }
            }
            fallback?.let { focus[it].requestFocusSafely() }
        }
        pendingFocus = null
    }

    // Home pressed while already home: close everything and go back to the start of the row.
    LaunchedEffect(homeSignal) {
        if (homeSignal == 0) return@LaunchedEffect
        menu = null
        if (screen != Screen.Home) {
            screen = Screen.Home
            withFrameNanos { } // let the row compose and lay out before scrolling it
            withFrameNanos { }
        }
        rowState.scrollToItem(0)
        pendingFocus = firstHomeKey()
    }

    fun closeMenu(refocus: String?) {
        menu = null
        pendingFocus = refocus
    }

    BackHandler(enabled = menu != null) {
        val request = menu
        closeMenu(request?.let { if (it.fromGrid) gridKey(it.app.packageName) else homeKey(it.app.packageName) })
    }
    BackHandler(enabled = menu == null && screen == Screen.AllApps) {
        screen = Screen.Home
        pendingFocus = KEY_ALL_APPS
    }

    Box(Modifier.fillMaxSize()) {
        WallpaperBackdrop(LocalWallpaper.current, frosted = false)

        when (screen) {
            Screen.Home -> HomeScreen(
                homeApps = homeApps,
                rowState = rowState,
                focus = focus,
                onLaunch = actions::launchApp,
                onMenu = { menu = MenuRequest(it, fromGrid = false) },
                onAllApps = {
                    screen = Screen.AllApps
                    pendingFocus = apps.firstOrNull()?.let { gridKey(it.packageName) }
                },
                onInputs = actions::openInputs,
                onSearch = actions::openSearch,
                onWallpaper = {
                    if (wallpaperJob?.isActive != true) {
                        wallpaperJob = scope.launch {
                            dip.animateTo(0.6f, tween(140))
                            wallpapers.next()
                            dip.animateTo(0f, tween(320))
                        }
                    }
                },
                onSettings = actions::openSettings,
            )

            Screen.AllApps -> FadeIn {
                AllAppsScreen(
                    apps = apps,
                    pins = pins,
                    gridState = gridState,
                    focus = focus,
                    onLaunch = actions::launchApp,
                    onMenu = { menu = MenuRequest(it, fromGrid = true) },
                )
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

        // Brief dip to dark while the wallpaper changes (a layer with alpha 0 isn't drawn).
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = dip.value }
                .background(Color.Black),
        )
    }
}

/** Fades content in once, applying alpha per draw call (no offscreen buffer). */
@Composable
private fun FadeIn(content: @Composable () -> Unit) {
    val fade = remember { Animatable(0f) }
    LaunchedEffect(Unit) { fade.animateTo(1f, tween(220)) }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = fade.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
    ) {
        content()
    }
}
