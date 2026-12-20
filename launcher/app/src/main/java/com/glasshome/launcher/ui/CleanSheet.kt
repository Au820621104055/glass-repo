package com.glasshome.launcher.ui

import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glasshome.launcher.clean.CleanPhase
import com.glasshome.launcher.clean.CleanResult
import com.glasshome.launcher.clean.Cleaner
import com.glasshome.launcher.clean.formatSize

const val KEY_CLEAN_NOW = "clean:now"
const val KEY_CLEAN_CACHE = "clean:cache"
const val KEY_CLEAN_AUTO = "clean:auto"

/** Short time of day, e.g. "5:12 PM". */
private fun timeOf(millis: Long): String =
    java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(millis))

/**
 * "Clean up", in the same glass sheet as Settings: live memory and storage cards, one big
 * "Clean now" button, and the "Clear app cache too" switch. Back closes it.
 */
@Composable
fun CleanSheet(focus: FocusRegistry) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val stats by Cleaner.stats.collectAsStateWithLifecycle()
    val phase by Cleaner.phase.collectAsStateWithLifecycle()
    val cacheOn by Cleaner.cacheClearing.collectAsStateWithLifecycle()
    val approved by Cleaner.approved.collectAsStateWithLifecycle()
    val afterScreensaver by Cleaner.afterScreensaver.collectAsStateWithLifecycle()
    val lastAuto by Cleaner.lastAuto.collectAsStateWithLifecycle()
    val busy = phase is CleanPhase.Cleaning || phase is CleanPhase.Approving

    val order = listOf(KEY_CLEAN_NOW, KEY_CLEAN_CACHE, KEY_CLEAN_AUTO)
    var index by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        Cleaner.onOpen(context)
        focus[KEY_CLEAN_NOW].requestFocusSafely()
    }

    // Back from the TV's "Allow USB debugging?" prompt: let the cleaner know (Cancel sends
    // no answer) and put focus back on the button, where the result appears.
    val resumeTick = rememberResumeTick()
    val openedAt = remember { resumeTick }
    LaunchedEffect(resumeTick) {
        if (resumeTick == openedAt) return@LaunchedEffect
        Cleaner.onHomeResumed()
        index = 0
        focus[KEY_CLEAN_NOW].requestFocusSafely()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(palette.scrim)
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                when (native.keyCode) {
                    KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN -> {
                        if (native.action == ACTION_DOWN) {
                            val next = (index + if (native.keyCode == KEYCODE_DPAD_UP) -1 else 1).coerceIn(0, order.lastIndex)
                            if (next != index) {
                                index = next
                                focus[order[next]].requestFocus()
                            }
                        }
                        true
                    }
                    KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT -> true // keep focus inside the sheet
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
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 24.dp),
            ) {
                GlassText("Clean up", 28.sp, weight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp))
                GlassText(
                    text = "Close idle apps and clear leftover cache files.",
                    size = 14.sp,
                    color = palette.textSecondary,
                    maxLines = 3,
                    modifier = Modifier.padding(start = 6.dp, top = 8.dp, end = 6.dp),
                )
                Spacer(Modifier.height(18.dp))

                val s = stats
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StatCard(
                        title = "MEMORY",
                        value = s?.let { "${formatSize(it.memAvailable)} free" } ?: "\u2026",
                        fraction = s?.let { 1f - it.memAvailable.toFloat() / it.memTotal.coerceAtLeast(1) },
                        caption = s?.let { "${formatSize(it.memTotal - it.memAvailable)} of ${formatSize(it.memTotal)} in use" } ?: "",
                        modifier = Modifier.weight(1f),
                    )
                    StatCard(
                        title = "STORAGE",
                        value = s?.let { "${formatSize(it.storageFree)} free" } ?: "\u2026",
                        fraction = s?.let { 1f - it.storageFree.toFloat() / it.storageTotal.coerceAtLeast(1) },
                        caption = s?.let { stat ->
                            stat.appCache?.let { "App cache ${formatSize(it)}" } ?: "of ${formatSize(stat.storageTotal)}"
                        } ?: "",
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(16.dp))

                CleanButton(
                    label = when (phase) {
                        CleanPhase.Cleaning -> "Cleaning\u2026"
                        CleanPhase.Approving -> "Waiting for Allow on the TV\u2026"
                        is CleanPhase.Done -> "Clean again"
                        is CleanPhase.Failed -> "Clean now"
                        CleanPhase.Idle -> "Clean now"
                    },
                    busy = busy,
                    focusRequester = focus[KEY_CLEAN_NOW],
                    onFocused = { index = 0 },
                    onClick = { if (!busy) Cleaner.clean(context) },
                )
                StatusLine(phase)

                SectionLabel("OPTIONS", Modifier.padding(start = 6.dp, top = 4.dp))
                Spacer(Modifier.height(6.dp))
                SettingsRow(
                    label = "Clear app cache too",
                    value = if (cacheOn) "On" else "Off",
                    focusRequester = focus[KEY_CLEAN_CACHE],
                    onFocused = { index = 1 },
                    onClick = { Cleaner.setCacheClearing(context, !cacheOn) },
                    glyph = Glyph.Trash,
                )
                Spacer(Modifier.height(10.dp))
                SettingsRow(
                    label = "Clean after the screensaver",
                    value = if (afterScreensaver) "On" else "Off",
                    focusRequester = focus[KEY_CLEAN_AUTO],
                    onFocused = { index = 2 },
                    onClick = { Cleaner.setAfterScreensaver(context, !afterScreensaver) },
                    glyph = Glyph.Clock,
                )
                val auto = lastAuto
                GlassText(
                    text = when {
                        !approved ->
                            "The first time, the TV asks \u201CAllow USB debugging?\u201D for Glass Home. On this TV, only that lets an app close other apps and clear their cache."
                        auto != null ->
                            "Last automatic clean: ${timeOf(auto.time)}" +
                                (auto.freedMemory?.let { if (it >= 5L * 1024 * 1024) ", freed ${formatSize(it)}." else ", nothing to free." } ?: ".")
                        else ->
                            "The app on screen, music, voice search, casting and Google services always keep running."
                    },
                    size = 12.sp,
                    color = palette.textTertiary,
                    maxLines = 3,
                    modifier = Modifier.padding(start = 6.dp, top = 12.dp, end = 6.dp),
                )
            }
        }
    }
}

/** Glass card with a figure, a thin usage bar and a caption. */
@Composable
private fun StatCard(title: String, value: String, fraction: Float?, caption: String, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val shown by animateFloatAsState(fraction?.coerceIn(0f, 1f) ?: 0f, tween(700), label = "usage")
    Box(
        modifier
            .height(116.dp)
            .drawBehind {
                val r = 20.dp.toPx()
                val stroke = 1.2.dp.toPx()
                drawRoundRect(palette.row, cornerRadius = CornerRadius(r))
                drawRoundRect(
                    color = palette.edge,
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(r - stroke / 2f),
                    style = Stroke(stroke),
                )
            },
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 12.dp),
        ) {
            GlassText(title, 11.sp, color = palette.textSecondary, weight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
            GlassText(value, 21.sp, weight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .drawBehind {
                        val r = CornerRadius(size.height / 2f)
                        drawRoundRect(palette.text.copy(alpha = 0.12f), cornerRadius = r)
                        val w = size.width * shown
                        if (w > 0f) drawRoundRect(palette.accent, size = Size(w.coerceAtLeast(size.height), size.height), cornerRadius = r)
                    },
            )
            GlassText(caption, 12.sp, color = palette.textSecondary, modifier = Modifier.padding(top = 7.dp))
        }
    }
}

/** The big "Clean now" button; its sparkle turns while a clean is running. */
@Composable
private fun CleanButton(
    label: String,
    busy: Boolean,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val spin: State<Float>? = if (busy) {
        rememberInfiniteTransition(label = "spin").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
            label = "spin",
        )
    } else {
        null
    }
    GlassButton(
        focusRequester = focusRequester,
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp),
        corner = 20.dp,
        focusScale = 1.03f,
        rest = palette.accent.copy(alpha = if (palette.dark) 0.20f else 0.18f),
        focusedFill = palette.rowFocused,
        onFocusChange = { if (it) onFocused() },
        contentAlignment = Alignment.Center,
    ) { focused ->
        val fg = if (focused) palette.onFocused else palette.text
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(
                Glyph.Sparkle,
                fg,
                Modifier
                    .size(20.dp)
                    .graphicsLayer { rotationZ = spin?.value ?: 0f },
            )
            GlassText(label, 18.sp, color = fg, weight = FontWeight.Medium, modifier = Modifier.padding(start = 10.dp))
        }
    }
}

/** One or two lines under the button: progress, the result, or what went wrong. */
@Composable
private fun StatusLine(phase: CleanPhase) {
    val palette = LocalPalette.current
    val text = when (phase) {
        CleanPhase.Idle -> ""
        CleanPhase.Cleaning -> "Closing idle apps\u2026"
        CleanPhase.Approving -> "On the TV's prompt, tick \u201CAlways allow from this computer\u201D, then choose Allow."
        is CleanPhase.Done -> describe(phase.result)
        is CleanPhase.Failed -> phase.message
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(start = 6.dp, end = 6.dp, top = 10.dp),
    ) {
        if (text.isNotEmpty()) {
            GlassText(
                text = text,
                size = 13.sp,
                color = if (phase is CleanPhase.Done) palette.text else palette.textSecondary,
                weight = if (phase is CleanPhase.Done) FontWeight.Medium else FontWeight.Normal,
                maxLines = 2,
            )
        }
    }
}

private fun describe(result: CleanResult): String {
    val parts = buildList {
        result.freedMemory?.let { freed ->
            add(if (freed < 5L * 1024 * 1024) "no idle apps were in memory" else "freed ${formatSize(freed)} of memory")
        }
        result.clearedCache?.let { add("cleared ${formatSize(it)} of app cache") }
    }
    val main = if (parts.isEmpty()) "Done" else parts.joinToString(" \u00B7 ").replaceFirstChar { it.uppercase() }
    return "\u2713 $main"
}
