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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * One entry of a settings sheet. [hero] entries are shown as the big cards at the top;
 * [section] starts a labelled group in the list below.
 */
class SettingItem(
    val key: String,
    val label: String,
    val value: String?,
    val glyph: Glyph? = null,
    val section: String? = null,
    val hero: Boolean = false,
    val action: () -> Unit,
)

/**
 * Glass sheet on the right (as in the reference): two big cards on top, then a grouped list.
 * Focus stays inside: up/down move between rows, left/right between the two cards.
 * Back closes it.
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
    val heroes = items.filter { it.hero }
    val rows = items.filterNot { it.hero }

    // Navigation grid: the hero pair is one row with two columns; every list entry is a row.
    val grid: List<List<String>> = buildList {
        if (heroes.isNotEmpty()) add(heroes.map { it.key })
        rows.forEach { add(listOf(it.key)) }
    }
    var position by remember { mutableStateOf(0 to 0) }

    fun positionOf(key: String): Pair<Int, Int>? {
        grid.forEachIndexed { r, row -> val c = row.indexOf(key); if (c >= 0) return r to c }
        return null
    }

    LaunchedEffect(Unit) {
        val start = initialKey?.let { positionOf(it) } ?: (0 to 0)
        position = start
        grid.getOrNull(start.first)?.getOrNull(start.second)?.let { focus[settingKey(it)].requestFocusSafely() }
    }

    fun moveTo(r: Int, c: Int) {
        val key = grid.getOrNull(r)?.getOrNull(c) ?: return
        position = r to c
        focus[settingKey(key)].requestFocus()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(palette.scrim)
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                val (r, c) = position
                when (native.keyCode) {
                    KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN -> {
                        if (native.action == ACTION_DOWN && grid.isNotEmpty()) {
                            val nr = (r + if (native.keyCode == KEYCODE_DPAD_UP) -1 else 1).coerceIn(0, grid.lastIndex)
                            if (nr != r) moveTo(nr, c.coerceAtMost(grid[nr].lastIndex))
                        }
                        true
                    }
                    KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT -> {
                        if (native.action == ACTION_DOWN && grid.isNotEmpty()) {
                            val row = grid[r]
                            val nc = (c + if (native.keyCode == KEYCODE_DPAD_LEFT) -1 else 1).coerceIn(0, row.lastIndex)
                            if (nc != c) moveTo(r, nc)
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        GlassPanel(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = 18.dp, bottom = 18.dp, end = 18.dp)
                .width(430.dp)
                .fillMaxHeight(),
            corner = 30.dp,
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(start = 24.dp, end = 24.dp, top = 28.dp),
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
                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp, bottom = 28.dp, start = 4.dp, end = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (heroes.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            heroes.forEachIndexed { c, item ->
                                HeroSettingCard(
                                    label = item.label,
                                    value = item.value,
                                    glyph = item.glyph ?: Glyph.Gear,
                                    focusRequester = focus[settingKey(item.key)],
                                    onFocused = { position = 0 to c },
                                    onClick = item.action,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    var lastSection: String? = null
                    rows.forEachIndexed { i, item ->
                        if (item.section != null && item.section != lastSection) {
                            SectionLabel(item.section, Modifier.padding(start = 6.dp, top = 10.dp))
                            lastSection = item.section
                        }
                        val rowIndex = i + if (heroes.isNotEmpty()) 1 else 0
                        SettingsRow(
                            label = item.label,
                            value = item.value,
                            focusRequester = focus[settingKey(item.key)],
                            onFocused = { position = rowIndex to 0 },
                            onClick = item.action,
                            glyph = item.glyph,
                        )
                    }
                }
            }
        }
    }
}

fun settingKey(key: String) = "setting:$key"
