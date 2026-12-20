package com.glasshome.launcher.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasshome.launcher.data.AppEntry

/**
 * Home: a clock, two header pills and one frosted dock with the pinned apps.
 * Few elements on purpose, so every frame is cheap.
 */
@Composable
fun HomeScreen(
    homeApps: List<AppEntry>,
    rowState: LazyListState,
    focus: FocusRegistry,
    onLaunch: (AppEntry) -> Unit,
    onMenu: (AppEntry) -> Unit,
    onAllApps: () -> Unit,
    onInputs: () -> Unit,
    onSearch: () -> Unit,
    onWallpaper: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 56.dp, end = 56.dp, top = 40.dp, bottom = 44.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            ClockBlock(Modifier.weight(1f))
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassPillButton("Inputs", Glyph.Input, focus[KEY_INPUTS], onInputs)
                GlassPillButton("Search", Glyph.Mic, focus[KEY_SEARCH], onSearch)
                GlassPillButton("Wallpaper", Glyph.Palette, focus[KEY_WALLPAPER], onWallpaper)
                GlassPillButton("Settings", Glyph.Gear, focus[KEY_SETTINGS], onSettings)
            }
        }

        Spacer(Modifier.weight(1f))

        GlassText(
            text = "Apps",
            size = 15.sp,
            color = Glass.TextSecondary,
            weight = FontWeight.Medium,
            letterSpacing = 1.sp,
            modifier = Modifier.padding(start = 10.dp, bottom = 12.dp),
        )
        GlassPanel(
            modifier = Modifier
                .fillMaxWidth()
                .height(206.dp),
            corner = 34.dp,
        ) {
            LazyRow(
                state = rowState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 30.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(homeApps, key = { it.packageName }) { app ->
                    AppTile(
                        app = app,
                        focusRequester = focus[homeKey(app.packageName)],
                        onClick = { onLaunch(app) },
                        onMenu = { onMenu(app) },
                    )
                }
                item(key = KEY_ALL_APPS) {
                    GlassTile(
                        label = "All apps",
                        focusRequester = focus[KEY_ALL_APPS],
                        onClick = onAllApps,
                        onLongClick = null,
                    ) {
                        GlyphIcon(Glyph.Grid, Glass.TextPrimary, Modifier.size(30.dp))
                    }
                }
            }
        }
    }
}
