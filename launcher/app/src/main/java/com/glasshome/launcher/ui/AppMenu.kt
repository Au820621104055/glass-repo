package com.glasshome.launcher.ui

import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.glasshome.launcher.data.AppEntry

enum class MenuAction { TogglePin, MoveLeft, MoveRight, AppInfo }

/**
 * Glass options sheet. Focus is kept inside it: up and down move between buttons, and
 * left and right do nothing, so the remote can't wander onto the cards behind it.
 */
@Composable
fun AppMenu(
    app: AppEntry,
    pinned: Boolean,
    canMove: Boolean,
    onAction: (MenuAction) -> Unit,
) {
    val actions = remember(canMove) {
        buildList {
            add(MenuAction.TogglePin)
            if (canMove) {
                add(MenuAction.MoveLeft)
                add(MenuAction.MoveRight)
            }
            add(MenuAction.AppInfo)
        }
    }
    val requesters = remember(actions) { List(actions.size) { FocusRequester() } }
    var index by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) { requesters[0].requestFocusSafely() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x73000000))
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                when (native.keyCode) {
                    KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN -> {
                        if (native.action == ACTION_DOWN) {
                            val step = if (native.keyCode == KEYCODE_DPAD_UP) -1 else 1
                            val next = (index + step).coerceIn(0, actions.lastIndex)
                            if (next != index) {
                                index = next
                                requesters[next].requestFocus()
                            }
                        }
                        true
                    }
                    KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT -> true
                    else -> false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        GlassPanel(
            modifier = Modifier.width(360.dp),
            corner = 30.dp,
            tint = Color(0x26FFFFFF),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlassText(
                    text = app.label,
                    size = 22.sp,
                    weight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
                )
                actions.forEachIndexed { i, action ->
                    MenuButton(
                        text = when (action) {
                            MenuAction.TogglePin -> if (pinned) "Remove from Home" else "Add to Home"
                            MenuAction.MoveLeft -> "Move left"
                            MenuAction.MoveRight -> "Move right"
                            MenuAction.AppInfo -> "App info"
                        },
                        focusRequester = requesters[i],
                        onFocused = { index = i },
                        onClick = { onAction(action) },
                    )
                }
            }
        }
    }
}
