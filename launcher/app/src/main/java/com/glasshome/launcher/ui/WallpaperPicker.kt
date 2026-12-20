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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glasshome.launcher.wallpaper.WallpaperChoice
import com.glasshome.launcher.wallpaper.WallpaperStore

/**
 * Background picker. The home screen steps aside while it is open, so the background shows
 * full-screen above this sheet: choose a built-in background or any photo on the TV, and how
 * strongly photos are blurred. Every choice applies immediately.
 */
@Composable
fun WallpaperPicker(store: WallpaperStore, focus: FocusRegistry, onPick: (String) -> Unit, onBlur: (Int) -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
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
        GlassPanel(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 22.dp, end = 22.dp, bottom = 18.dp)
                .fillMaxWidth()
                .height(360.dp),
            corner = 30.dp,
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(top = 22.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 30.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassText("Background", 22.sp, weight = FontWeight.Medium)
                    GlassText("Back when done", 13.sp, color = palette.textTertiary, modifier = Modifier.padding(start = 14.dp, top = 4.dp))
                    Spacer(Modifier.weight(1f))
                    GlassText("Blur", 14.sp, color = palette.textSecondary, modifier = Modifier.padding(end = 12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("Soft", "Medium", "Strong").forEachIndexed { level, label ->
                            ChoicePill(label, blur == level, focus["picker:blur$level"]) { onBlur(level) }
                        }
                    }
                }

                PickerLabel("BUILT-IN")
                ChoiceRow(presets, selected, store, focus, onPick)

                PickerLabel("YOUR PHOTOS  \u00B7  PICTURES, DOWNLOAD, DCIM")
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
            .height(118.dp),
        contentPadding = PaddingValues(start = 30.dp, end = 30.dp, top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(entries, key = { it.id }) { choice ->
            val thumb by produceState<Bitmap?>(null, choice.id) { value = store.thumbnail(choice) }
            ThumbTile(
                thumb = thumb,
                name = choice.name,
                selected = choice.id == selected,
                focusRequester = focus[pickerKey(choice.id)],
                onClick = { onPick(choice.id) },
            )
        }
    }
}

@Composable
private fun PickerLabel(text: String) {
    SectionLabel(text, Modifier.padding(start = 26.dp, top = 14.dp))
}

@Composable
private fun Hint(text: String) {
    GlassText(
        text = text,
        size = 14.sp,
        color = LocalPalette.current.textSecondary,
        maxLines = 2,
        modifier = Modifier
            .padding(start = 32.dp, end = 32.dp, top = 14.dp)
            .height(104.dp),
    )
}

/** Small selectable pill (blur level). */
@Composable
private fun ChoicePill(text: String, selected: Boolean, focusRequester: androidx.compose.ui.focus.FocusRequester, onClick: () -> Unit) {
    val palette = LocalPalette.current
    GlassButton(
        focusRequester = focusRequester,
        onClick = onClick,
        modifier = Modifier.height(34.dp),
        corner = 17.dp,
        rest = if (selected) palette.rowFocused.copy(alpha = if (palette.dark) 0.25f else 0.85f) else palette.pill,
        focusedFill = palette.pillFocused,
        contentAlignment = Alignment.Center,
    ) { focused ->
        GlassText(
            text = text,
            size = 13.sp,
            color = if (focused) palette.onFocused else palette.text,
            weight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

fun pickerKey(id: String) = "picker:$id"
