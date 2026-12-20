package com.glasshome.launcher.ui

import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.ACTION_UP
import android.view.KeyEvent.KEYCODE_BUTTON_A
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_ENTER
import android.view.KeyEvent.KEYCODE_MENU
import android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Remote-control "select" handling:
 *  - OK / Enter: click, fired on key-up
 *  - Hold OK (about half a second) or press Menu: long click
 * A key-up without a matching key-down (for example when focus has just moved here while
 * the key was held) is ignored, so a menu never opens and then clicks itself.
 */
class SelectKeyHandler {
    var onClick: () -> Unit = {}
    var onLongClick: (() -> Unit)? = null

    private var pressed = false
    private var longFired = false

    fun handle(event: KeyEvent): Boolean {
        val native = event.nativeKeyEvent
        return when (native.keyCode) {
            KEYCODE_DPAD_CENTER, KEYCODE_ENTER, KEYCODE_NUMPAD_ENTER, KEYCODE_BUTTON_A -> {
                when (native.action) {
                    ACTION_DOWN -> {
                        if (native.repeatCount == 0) {
                            pressed = true
                            longFired = false
                        } else if (pressed && !longFired) {
                            val long = onLongClick
                            if (long != null) {
                                longFired = true
                                long()
                            }
                        }
                    }
                    ACTION_UP -> {
                        val fire = pressed && !longFired
                        reset()
                        if (fire) onClick()
                    }
                }
                true
            }
            KEYCODE_MENU -> {
                val long = onLongClick ?: return false
                if (native.action == ACTION_UP) long()
                true
            }
            else -> false
        }
    }

    fun reset() {
        pressed = false
        longFired = false
    }
}

/** Makes an element focusable and clickable with the remote (and with a mouse/air-mouse). */
fun Modifier.tvSelectable(
    keys: SelectKeyHandler,
    focusRequester: FocusRequester?,
    onFocus: (Boolean) -> Unit,
): Modifier {
    var m = this
        .onFocusChanged { state ->
            onFocus(state.isFocused)
            if (!state.isFocused) keys.reset()
        }
        .onKeyEvent { keys.handle(it) }
    if (focusRequester != null) m = m.focusRequester(focusRequester)
    return m
        .focusable()
        .pointerInput(keys) {
            detectTapGestures(
                onLongPress = { keys.onLongClick?.invoke() },
                onTap = { keys.onClick() },
            )
        }
}

/** 0 -> 1 focus progress, animated. Read it only inside draw/graphicsLayer lambdas. */
@Composable
fun animateFocus(focused: Boolean): State<Float> = animateFloatAsState(
    targetValue = if (focused) 1f else 0f,
    animationSpec = tween(Glass.FocusAnimMs, easing = FastOutSlowInEasing),
    label = "focus",
)

/** Requests focus once the target is composed (lazy rows compose items a frame later). */
suspend fun FocusRequester.requestFocusSafely(attempts: Int = 10): Boolean {
    repeat(attempts) {
        withFrameNanos { }
        try {
            requestFocus()
            return true
        } catch (e: IllegalStateException) {
            // Not attached yet: try again next frame.
        }
    }
    return false
}

/** One FocusRequester per logical target, so focus can be restored after overlays close. */
class FocusRegistry {
    private val map = HashMap<String, FocusRequester>()
    operator fun get(key: String): FocusRequester = map.getOrPut(key) { FocusRequester() }
}

const val KEY_ALL_APPS = "home:__all_apps"
const val KEY_SEARCH = "side:search"
const val KEY_NAV_HOME = "side:home"
const val KEY_NAV_APPS = "side:apps"
const val KEY_NAV_INPUTS = "side:inputs"
const val KEY_NAV_WALLPAPER = "side:wallpaper"
const val KEY_NAV_SETTINGS = "side:settings"
const val KEY_BAR_PREVIOUS = "bar:previous"
const val KEY_BAR_OPEN = "bar:open"
const val KEY_BAR_NEXT = "bar:next"
const val KEY_BAR_VOICE = "bar:voice"
fun homeKey(packageName: String) = "home:$packageName"
fun gridKey(packageName: String) = "grid:$packageName"
