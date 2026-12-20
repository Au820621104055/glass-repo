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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One row of the Settings sheet. */
class SettingItem(val key: String, val label: String, val value: String?, val action: () -> Unit)

/**
 * Glass Settings sheet on the right (as in the reference). Up/down move between rows and
 * left/right are ignored, so focus stays in the sheet. Back closes it.
 */
@Composable
fun SettingsSheet(
    items: List<SettingItem>,
    focus: FocusRegistry,
    initialKey: String?,
    title: String = "Settings",
    subtitle: String? = null,
) {
    val palette = LocalPalette.current
    val keys = items.map { it.key }
    var index by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        val start = keys.indexOf(initialKey).coerceAtLeast(0)
        index = start
        if (keys.isNotEmpty()) focus[settingKey(keys[start])].requestFocusSafely()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(palette.scrim)
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                when (native.keyCode) {
                    KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN -> {
                        if (native.action == ACTION_DOWN && keys.isNotEmpty()) {
                            val step = if (native.keyCode == KEYCODE_DPAD_UP) -1 else 1
                            val next = (index + step).coerceIn(0, keys.lastIndex)
                            if (next != index) {
                                index = next
                                focus[settingKey(keys[next])].requestFocus()
                            }
                        }
                        true
                    }
                    KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT -> true
                    else -> false
                }
            },
    ) {
        GlassPanel(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = 20.dp, bottom = 20.dp, end = 20.dp)
                .width(410.dp)
                .fillMaxHeight(),
            corner = 30.dp,
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(start = 26.dp, end = 26.dp, top = 30.dp),
            ) {
                GlassText(title, 28.sp, weight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp))
                if (subtitle != null) {
                    GlassText(
                        text = subtitle,
                        size = 14.sp,
                        color = palette.textSecondary,
                        maxLines = 3,
                        modifier = Modifier.padding(start = 6.dp, top = 8.dp),
                    )
                }
                Spacer(Modifier.height(16.dp))
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp, bottom = 24.dp, start = 4.dp, end = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items.forEachIndexed { i, item ->
                        SettingsRow(
                            label = item.label,
                            value = item.value,
                            focusRequester = focus[settingKey(item.key)],
                            onFocused = { index = i },
                            onClick = item.action,
                        )
                    }
                }
            }
        }
    }
}

fun settingKey(key: String) = "setting:$key"
