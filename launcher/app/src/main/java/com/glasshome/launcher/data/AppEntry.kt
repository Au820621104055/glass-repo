package com.glasshome.launcher.data

import android.content.ComponentName
import android.content.pm.ApplicationInfo

/**
 * One launchable app.
 *
 * [stamp] changes whenever the app is installed or updated, so cached artwork is refreshed.
 * [category] is the app's declared ApplicationInfo category (or -1).
 */
data class AppEntry(
    val packageName: String,
    val label: String,
    val component: ComponentName,
    val isLeanback: Boolean,
    val stamp: Int,
    val category: Int = -1,
)

/** An app the user opened from Glass Home, most recent first. */
data class RecentApp(val packageName: String, val time: Long)

/** Short label for the spotlight card, taken from the app's declared category. */
fun AppEntry.categoryLabel(): String = when (category) {
    ApplicationInfo.CATEGORY_GAME -> "Game"
    ApplicationInfo.CATEGORY_AUDIO -> "Music & audio"
    ApplicationInfo.CATEGORY_VIDEO -> "Video"
    ApplicationInfo.CATEGORY_IMAGE -> "Photos"
    ApplicationInfo.CATEGORY_SOCIAL -> "Social"
    ApplicationInfo.CATEGORY_NEWS -> "News"
    ApplicationInfo.CATEGORY_MAPS -> "Maps"
    ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Productivity"
    else -> if (isLeanback) "TV app" else "App"
}
