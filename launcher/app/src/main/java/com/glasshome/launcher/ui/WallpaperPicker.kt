package com.glasshome.launcher.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glasshome.launcher.data.AppArt
import com.glasshome.launcher.wallpaper.WallpaperChoice
import com.glasshome.launcher.wallpaper.WallpaperStore

/**
 * Background picker. The glass window is hidden while it is open, so the background shows
 * full-screen above this sheet: choose a built-in background or any photo on the TV, and
 * how strongly photos are blurred. Every choice applies immediately.
 */
@Composable
fun WallpaperPicker(store: WallpaperStore, focus: FocusRegistry, onPick: (String) -> Unit, onBlur: (Int) -> Unit) {
    val context = LocalContext.current
    val selected by store.selected.collectAsStateWithLifecycle()
    val blur by store.blur.collectAsStateWithLifecycle()

    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED)
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) askPermission.launch(permission) }

    val choices by produceState<List<WallpaperChoice>?>(null, granted) { value = store.choices() }
    val presets = choices?.filter { it.file == null }.orEmpty()
    val photos = choices?.filter { it.file != null }.orEmpty()

    // Start on the current background.
    LaunchedEffect(choices != null) {
        val list = choices ?: return@LaunchedEffect
        val target = list.firstOrNull { it.id == selected } ?: list.firstOrNull()
        target?.let { focus[pickerKey(it.id)].requestFocusSafely() }
    }

    Box(Modifier.fillMaxSize()) {
        GlassText(
            text = "Background  \u00B7  press Back when done",
            size = 13.sp,
            color = Glass.TextSecondary,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 22.dp, end = 30.dp),
        )
        GlassPanel(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 22.dp, end = 22.dp, bottom = 16.dp)
                .fillMaxWidth()
                .height(352.dp),
            corner = 30.dp,
            tint = Glass.WindowTint,
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(top = 18.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassText("Background", 18.sp, weight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    GlassText("Blur", 13.sp, color = Glass.TextTertiary, modifier = Modifier.padding(end = 12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Soft", "Medium", "Strong").forEachIndexed { level, label ->
                            ChoicePill(label, blur == level, focus["picker:blur$level"]) { onBlur(level) }
                        }
                    }
                }

                PickerLabel("Built-in")
                ChoiceRow(presets, selected, store, focus, onPick)

                PickerLabel("Your photos  \u00B7  Pictures, Download, DCIM")
                when {
                    choices == null -> Hint("Looking for photos...")
                    !granted -> Hint("Allow photo access when asked, to use your own pictures.")
                    photos.isEmpty() -> Hint("No photos yet. Send one from your phone with the Send Files to TV app, then open this again.")
                    else -> ChoiceRow(photos, selected, store, focus, onPick)
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(
    entries: List<WallpaperChoice>,
    selected: String,
    store: WallpaperStore,
    focus: FocusRegistry,
    onPick: (String) -> Unit,
) {
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .height(122.dp),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(entries, key = { it.id }) { choice ->
            val thumb by produceState<Bitmap?>(null, choice.id) { value = store.thumbnail(choice) }
            val art = remember(thumb) { thumb?.let { AppArt(it, isBanner = true) } }
            GlassTile(
                label = choice.name,
                focusRequester = focus[pickerKey(choice.id)],
                onClick = { onPick(choice.id) },
                onLongClick = null,
                art = art,
                alwaysShowLabel = true,
                badge = choice.id == selected,
            )
        }
    }
}

@Composable
private fun PickerLabel(text: String) {
    GlassText(
        text = text,
        size = 13.sp,
        color = Glass.TextTertiary,
        weight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 26.dp, top = 14.dp, bottom = 2.dp),
    )
}

@Composable
private fun Hint(text: String) {
    GlassText(
        text = text,
        size = 13.sp,
        color = Glass.TextSecondary,
        maxLines = 2,
        modifier = Modifier
            .padding(start = 26.dp, end = 26.dp, top = 14.dp)
            .height(108.dp),
    )
}

/** Small selectable pill (blur level). Selected: faint pill; focused: solid white. */
@Composable
private fun ChoicePill(text: String, selected: Boolean, focusRequester: FocusRequester, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val progress by animateFocus(focused)
    val keys = remember { SelectKeyHandler() }
    SideEffect {
        keys.onClick = onClick
        keys.onLongClick = null
    }
    Box(
        modifier = Modifier
            .height(32.dp)
            .graphicsLayer {
                val s = 1f + 0.06f * progress
                scaleX = s
                scaleY = s
            }
            .tvSelectable(keys, focusRequester) { focused = it }
            .drawBehind {
                val r = size.height / 2f
                val base = if (selected) 0.20f else 0.07f
                drawRoundRect(Color.White.copy(alpha = base + (0.92f - base) * progress), cornerRadius = CornerRadius(r))
                if (selected && progress < 0.99f) {
                    drawRoundRect(
                        Glass.Accent.copy(alpha = 0.9f * (1f - progress)),
                        cornerRadius = CornerRadius(r),
                        style = Stroke(1.5.dp.toPx()),
                    )
                }
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        GlassText(
            text = text,
            size = 13.sp,
            color = if (focused) Glass.Ink else Glass.TextPrimary,
            weight = FontWeight.Medium,
        )
    }
}

fun pickerKey(id: String) = "picker:$id"
