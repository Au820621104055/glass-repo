package com.glasshome.launcher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.glasshome.launcher.data.AppEntry
import com.glasshome.launcher.data.TvInputItem

/** What the home screen's controls can ask for. */
class HomeHandlers(
    val onLaunch: (AppEntry) -> Unit,
    val onMenu: (app: AppEntry, fromGrid: Boolean) -> Unit,
    val onInput: (TvInputItem) -> Unit,
    val onAllApps: () -> Unit,
    val onSearch: () -> Unit,
    val onNetwork: () -> Unit,
    val onPicture: () -> Unit,
    val onSettings: () -> Unit,
)

/**
 * Home, laid out like the reference: big clock top-left, quick pills top-right, then a row
 * of input tiles and a row of app tiles, all glass over the blurred background.
 */
@Composable
fun HomeScreen(
    homeApps: List<AppEntry>,
    inputs: List<TvInputItem>,
    network: String,
    now: Long,
    inputsState: LazyListState,
    appsState: LazyListState,
    focus: FocusRegistry,
    handlers: HomeHandlers,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 56.dp, end = 50.dp, top = 36.dp, bottom = 26.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            BigClock(now, Modifier.weight(1f))
            Row(
                modifier = Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircleButton(Glyph.Mic, focus[KEY_SEARCH], handlers.onSearch)
                PillButton(Glyph.Wifi, network, focus[KEY_PILL_NETWORK], handlers.onNetwork)
                PillButton(Glyph.Picture, "Picture", focus[KEY_PILL_PICTURE], handlers.onPicture)
                CircleButton(Glyph.Gear, focus[KEY_PILL_SETTINGS], handlers.onSettings)
            }
        }

        Spacer(Modifier.weight(1f))

        if (inputs.isNotEmpty()) {
            SectionLabel("INPUTS")
            LazyRow(
                state = inputsState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(inputs, key = { it.id }) { input ->
                    InputTile(input, focus[inputKey(input.id)]) { handlers.onInput(input) }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        SectionLabel("APPS")
        LazyRow(
            state = appsState,
            modifier = Modifier
                .fillMaxWidth()
                .height(128.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(homeApps, key = { it.packageName }) { app ->
                AppIconTile(
                    app = app,
                    focusRequester = focus[homeKey(app.packageName)],
                    onClick = { handlers.onLaunch(app) },
                    onMenu = { handlers.onMenu(app, false) },
                )
            }
            item(key = KEY_ALL_APPS) {
                AllAppsTile(focus[KEY_ALL_APPS], handlers.onAllApps)
            }
        }
    }
}

/** Fades content in once, applying alpha per draw call (no offscreen buffer). */
@Composable
internal fun FadeIn(content: @Composable () -> Unit) {
    val fade = remember { Animatable(0f) }
    LaunchedEffect(Unit) { fade.animateTo(1f, tween(200)) }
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
