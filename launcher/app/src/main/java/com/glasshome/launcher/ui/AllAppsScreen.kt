package com.glasshome.launcher.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasshome.launcher.data.AppEntry

/**
 * Every installed app, in the same style as the home screen: a light header and a grid of
 * glass tiles straight over the background (no full-screen panel, so it draws less).
 */
@Composable
fun AllAppsSheet(
    apps: List<AppEntry>,
    pins: List<String>,
    gridState: LazyGridState,
    focus: FocusRegistry,
    handlers: HomeHandlers,
) {
    val palette = LocalPalette.current
    val favourites = remember(pins) { pins.toHashSet() }
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 50.dp, end = 50.dp, top = 34.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column {
                GlassText("All apps", 40.sp, weight = FontWeight.Light)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    GlassText("${apps.size} apps", 14.sp, color = palette.textSecondary)
                    Box(
                        Modifier
                            .padding(start = 14.dp, end = 7.dp)
                            .size(7.dp)
                            .drawBehind { drawCircle(palette.accent) },
                    )
                    GlassText("on your Home", 14.sp, color = palette.textSecondary)
                }
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                HintChip("OK", "Open")
                HintChip("Hold OK", "Options")
                HintChip("Back", "Home")
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(5),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 26.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            items(apps, key = { it.packageName }) { app ->
                AppIconTile(
                    app = app,
                    focusRequester = focus[gridKey(app.packageName)],
                    onClick = { handlers.onLaunch(app) },
                    onMenu = { handlers.onMenu(app, true) },
                    width = 152.dp,
                    height = 122.dp,
                    iconSize = 54.dp,
                    favourite = app.packageName in favourites,
                )
            }
        }
    }
}

/** Small key hint, e.g. [OK] Open. */
@Composable
private fun HintChip(key: String, action: String) {
    val palette = LocalPalette.current
    Row(
        modifier = Modifier
            .height(30.dp)
            .drawBehind { drawRoundRect(palette.pill, cornerRadius = CornerRadius(size.height / 2f)) }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassText(key, 12.sp, weight = FontWeight.SemiBold)
        GlassText(action, 12.sp, color = palette.textSecondary, modifier = Modifier.padding(start = 6.dp))
    }
}
