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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasshome.launcher.data.AppEntry

/** Every installed app on one big glass sheet. */
@Composable
fun AllAppsSheet(
    apps: List<AppEntry>,
    gridState: LazyGridState,
    focus: FocusRegistry,
    handlers: HomeHandlers,
) {
    val palette = LocalPalette.current
    GlassPanel(
        modifier = Modifier
            .fillMaxSize()
            .padding(22.dp),
        corner = 30.dp,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = 26.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 34.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassText("All apps", 28.sp, weight = FontWeight.Medium)
                GlassText("${apps.size}", 15.sp, color = palette.textTertiary, modifier = Modifier.padding(start = 12.dp, top = 6.dp))
                Spacer(Modifier.weight(1f))
                GlassText("Hold OK for options  \u00B7  Back to close", 13.sp, color = palette.textSecondary)
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 30.dp, end = 30.dp, top = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(apps, key = { it.packageName }) { app ->
                    AppIconTile(
                        app = app,
                        focusRequester = focus[gridKey(app.packageName)],
                        onClick = { handlers.onLaunch(app) },
                        onMenu = { handlers.onMenu(app, true) },
                    )
                }
            }
        }
    }
}
