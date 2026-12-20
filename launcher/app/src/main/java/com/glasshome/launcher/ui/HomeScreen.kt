package com.glasshome.launcher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasshome.launcher.data.AppEntry

enum class Page { Home, AllApps }

/** Everything the window's controls can ask for. */
class HomeHandlers(
    val onLaunch: (AppEntry) -> Unit,
    val onMenu: (app: AppEntry, fromGrid: Boolean) -> Unit,
    val onSpotlight: (AppEntry) -> Unit,
    val onHome: () -> Unit,
    val onAllApps: () -> Unit,
    val onAllAppsFromRow: () -> Unit,
    val onInputs: () -> Unit,
    val onSearch: () -> Unit,
    val onWallpaper: () -> Unit,
    val onSettings: () -> Unit,
    val onPreviousRecent: () -> Unit,
    val onOpenRecent: () -> Unit,
    val onNextRecent: () -> Unit,
)

/**
 * One large smoked-glass window (sidebar + page) floating over the wallpaper, with the
 * Continue bar below it, as in the visionOS-style reference design.
 */
@Composable
fun HomeScreen(
    page: Page,
    homeApps: List<AppEntry>,
    apps: List<AppEntry>,
    pins: List<String>,
    spotlight: AppEntry?,
    spotlightMeta: String,
    continueApp: AppEntry?,
    continueSubtitle: String,
    now: Long,
    rowState: LazyListState,
    gridState: LazyGridState,
    focus: FocusRegistry,
    handlers: HomeHandlers,
) {
    Box(Modifier.fillMaxSize()) {
        GlassPanel(
            modifier = Modifier
                .padding(start = 22.dp, end = 22.dp, top = 16.dp)
                .fillMaxWidth()
                .height(446.dp),
            corner = 30.dp,
            tint = Glass.WindowTint,
        ) {
            Row(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(30.dp)),
            ) {
                Sidebar(
                    page = page,
                    now = now,
                    focus = focus,
                    handlers = handlers,
                    modifier = Modifier
                        .width(196.dp)
                        .fillMaxHeight()
                        .background(Glass.SidebarTint),
                )
                Box(
                    Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(Glass.Divider),
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    key(page) {
                        FadeIn {
                            when (page) {
                                Page.Home -> HomePage(homeApps, spotlight, spotlightMeta, now, rowState, focus, handlers)
                                Page.AllApps -> AllAppsPage(apps, pins, gridState, focus, handlers)
                            }
                        }
                    }
                }
            }
        }

        ContinueBar(
            app = continueApp,
            subtitle = continueSubtitle,
            focus = focus,
            handlers = handlers,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
                .width(600.dp)
                .height(54.dp),
        )
    }
}

@Composable
private fun HomePage(
    homeApps: List<AppEntry>,
    spotlight: AppEntry?,
    spotlightMeta: String,
    now: Long,
    rowState: LazyListState,
    focus: FocusRegistry,
    handlers: HomeHandlers,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(top = 20.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionTitle("Spotlight")
            Spacer(Modifier.weight(1f))
            GlassText(greetingFor(now), 13.sp, color = Glass.TextTertiary)
        }
        Spacer(Modifier.height(12.dp))
        SpotlightCard(
            app = spotlight,
            meta = spotlightMeta,
            modifier = Modifier
                .padding(horizontal = 22.dp)
                .fillMaxWidth()
                .height(190.dp),
        )
        Spacer(Modifier.height(16.dp))
        SectionTitle("Favourites", Modifier.padding(start = 22.dp))
        LazyRow(
            state = rowState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            items(homeApps, key = { it.packageName }) { app ->
                AppTile(
                    app = app,
                    focusRequester = focus[homeKey(app.packageName)],
                    onClick = { handlers.onLaunch(app) },
                    onMenu = { handlers.onMenu(app, false) },
                    onFocused = { handlers.onSpotlight(app) },
                )
            }
            item(key = KEY_ALL_APPS) {
                GlassTile(
                    label = "All apps",
                    focusRequester = focus[KEY_ALL_APPS],
                    onClick = handlers.onAllAppsFromRow,
                    onLongClick = null,
                ) {
                    GlyphIcon(Glyph.Grid, Glass.TextPrimary, Modifier.size(26.dp))
                }
            }
        }
    }
}

/** Section heading with a chevron, as in the reference ("Continue Watching  >"). */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        GlassText(text, 17.sp, weight = FontWeight.SemiBold)
        GlassText("\u203A", 20.sp, color = Glass.TextSecondary, modifier = Modifier.padding(start = 10.dp, bottom = 2.dp))
    }
}

/** Fades content in once, applying alpha per draw call (no offscreen buffer). */
@Composable
internal fun FadeIn(content: @Composable () -> Unit) {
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
