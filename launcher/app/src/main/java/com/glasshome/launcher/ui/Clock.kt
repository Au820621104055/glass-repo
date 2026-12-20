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
private fun rememberMinuteTicker(): Long {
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

@Composable
fun ClockBlock(modifier: Modifier = Modifier) {
    val now = rememberMinuteTicker()
    val context = LocalContext.current
    val text = remember(now) {
        val locale = Locale.getDefault()
        val date = Date(now)
        val is24h = DateFormat.is24HourFormat(context)
        val hour = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
        ClockText(
            greeting = when (hour) {
                in 5..11 -> "Good morning"
                in 12..16 -> "Good afternoon"
                in 17..21 -> "Good evening"
                else -> "Good night"
            },
            time = SimpleDateFormat(if (is24h) "HH:mm" else "h:mm", locale).format(date),
            amPm = if (is24h) null else SimpleDateFormat("a", locale).format(date),
            date = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(date),
        )
    }

    Column(modifier) {
        GlassText(
            text = text.greeting.uppercase(),
            size = 13.sp,
            color = Glass.TextSecondary,
            weight = FontWeight.Medium,
            letterSpacing = 2.sp,
            modifier = Modifier.padding(start = 4.dp),
        )
        Row(verticalAlignment = Alignment.Bottom) {
            GlassText(text = text.time, size = 84.sp, weight = FontWeight.Thin)
            if (text.amPm != null) {
                GlassText(
                    text = text.amPm,
                    size = 22.sp,
                    color = Glass.TextSecondary,
                    weight = FontWeight.Light,
                    modifier = Modifier.padding(start = 8.dp, bottom = 18.dp),
                )
            }
        }
        GlassText(
            text = text.date,
            size = 20.sp,
            color = Glass.TextSecondary,
            weight = FontWeight.Light,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

private class ClockText(val greeting: String, val time: String, val amPm: String?, val date: String)
