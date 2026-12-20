package com.glasshome.launcher.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Wakes once per minute, exactly on the minute, and only while the home screen is visible. */
@Composable
fun rememberMinuteTicker(): Long {
    val owner = LocalLifecycleOwner.current
    val now by produceState(System.currentTimeMillis(), owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val t = System.currentTimeMillis()
                value = t
                delay(60_000L - (t % 60_000L) + 25L)
            }
        }
    }
    return now
}

class ClockText(val time: String, val amPm: String?, val date: String)

@Composable
fun rememberClockText(now: Long): ClockText {
    val context = LocalContext.current
    return remember(now) {
        val locale = Locale.getDefault()
        val date = Date(now)
        val is24h = DateFormat.is24HourFormat(context)
        ClockText(
            time = SimpleDateFormat(if (is24h) "HH:mm" else "h:mm", locale).format(date),
            amPm = if (is24h) null else SimpleDateFormat("a", locale).format(date).uppercase(locale),
            date = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(date),
        )
    }
}

/** Big clock and date, top-left (as in the reference). */
@Composable
fun BigClock(now: Long, modifier: Modifier = Modifier) {
    val text = rememberClockText(now)
    val palette = LocalPalette.current
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            GlassText(text = text.time, size = 76.sp, weight = FontWeight.Light)
            if (text.amPm != null) {
                GlassText(
                    text = text.amPm,
                    size = 24.sp,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(start = 8.dp, bottom = 14.dp),
                )
            }
        }
        GlassText(text = text.date, size = 22.sp, color = palette.text, modifier = Modifier.padding(start = 2.dp))
    }
}

fun greetingFor(now: Long): String {
    val hour = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
    return when (hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Good night"
    }
}

fun timeAgo(then: Long, now: Long): String {
    val minutes = ((now - then) / 60_000L).coerceAtLeast(0L)
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 24 * 60 -> "${minutes / 60} h ago"
        minutes < 48 * 60 -> "yesterday"
        else -> "${minutes / (24 * 60)} days ago"
    }
}
