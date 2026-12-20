package com.glasshome.launcher.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasshome.launcher.data.AppEntry

/** Every installed app, inside the glass window. A gold dot marks the apps pinned to Home. */
@Composable
fun AllAppsPage(
    apps: List<AppEntry>,
    pins: List<String>,
    gridState: LazyGridState,
    focus: FocusRegistry,
    handlers: HomeHandlers,
) {
    val pinned = remember(pins) { pins.toHashSet() }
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
            SectionTitle("All apps")
            GlassText("${apps.size}", 13.sp, color = Glass.TextTertiary, modifier = Modifier.padding(start = 2.dp))
            Spacer(Modifier.weight(1f))
            GlassText("Hold OK for options", 12.sp, color = Glass.TextTertiary)
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(apps, key = { it.packageName }) { app ->
                AppTile(
                    app = app,
                    focusRequester = focus[gridKey(app.packageName)],
                    onClick = { handlers.onLaunch(app) },
                    onMenu = { handlers.onMenu(app, true) },
                    alwaysShowLabel = true,
                    pinnedBadge = app.packageName in pinned,
                )
            }
        }
    }
}
