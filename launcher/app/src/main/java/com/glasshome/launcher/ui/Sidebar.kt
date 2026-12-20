package com.glasshome.launcher.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Left column of the glass window: clock, search, and the menu. */
@Composable
fun Sidebar(page: Page, now: Long, focus: FocusRegistry, handlers: HomeHandlers, modifier: Modifier = Modifier) {
    Column(modifier.padding(start = 16.dp, end = 14.dp, top = 22.dp, bottom = 16.dp)) {
        CompactClock(now, Modifier.padding(start = 8.dp))
        Spacer(Modifier.height(18.dp))
        SearchField(focus[KEY_SEARCH], handlers.onSearch)
        Spacer(Modifier.height(18.dp))

        SidebarLabel("Home")
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            NavItem(Glyph.Home, "Home", page == Page.Home, focus[KEY_NAV_HOME], handlers.onHome)
            NavItem(Glyph.Grid, "All apps", page == Page.AllApps, focus[KEY_NAV_APPS], handlers.onAllApps)
            NavItem(Glyph.Input, "Inputs", false, focus[KEY_NAV_INPUTS], handlers.onInputs)
        }
        Spacer(Modifier.height(14.dp))

        SidebarLabel("System")
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            NavItem(Glyph.Palette, "Wallpaper", false, focus[KEY_NAV_WALLPAPER], handlers.onWallpaper)
            NavItem(Glyph.Gear, "Settings", false, focus[KEY_NAV_SETTINGS], handlers.onSettings)
        }
    }
}

@Composable
private fun SidebarLabel(text: String) {
    GlassText(
        text = text,
        size = 13.sp,
        color = Glass.TextTertiary,
        weight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 10.dp, bottom = 6.dp),
    )
}
