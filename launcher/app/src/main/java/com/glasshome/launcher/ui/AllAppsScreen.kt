package com.glasshome.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasshome.launcher.data.AppEntry

/** Every installed app on a full-screen frosted sheet. A dot marks the apps pinned to Home. */
@Composable
fun AllAppsScreen(
    apps: List<AppEntry>,
    pins: List<String>,
    gridState: LazyGridState,
    focus: FocusRegistry,
    onLaunch: (AppEntry) -> Unit,
    onMenu: (AppEntry) -> Unit,
) {
    val pinned = remember(pins) { pins.toHashSet() }
    Box(Modifier.fillMaxSize()) {
        WallpaperBackdrop(LocalWallpaper.current, frosted = true)
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x38000000)),
        )
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 56.dp, end = 56.dp, top = 36.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                GlassText("All apps", 34.sp, weight = FontWeight.Light)
                GlassText(
                    text = "${apps.size}",
                    size = 18.sp,
                    color = Glass.TextSecondary,
                    modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
                )
                Spacer(Modifier.weight(1f))
                GlassText(
                    text = "Hold OK for options",
                    size = 14.sp,
                    color = Glass.TextSecondary,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 28.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(apps, key = { it.packageName }) { app ->
                    AppTile(
                        app = app,
                        focusRequester = focus[gridKey(app.packageName)],
                        onClick = { onLaunch(app) },
                        onMenu = { onMenu(app) },
                        alwaysShowLabel = true,
                        pinnedBadge = app.packageName in pinned,
                    )
                }
            }
        }
    }
}
