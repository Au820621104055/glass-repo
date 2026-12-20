package com.glasshome.launcher.data

import android.content.ComponentName

/**
 * One launchable app.
 *
 * [stamp] changes whenever the app is installed or updated, so cached artwork is refreshed.
 */
data class AppEntry(
    val packageName: String,
    val label: String,
    val component: ComponentName,
    val isLeanback: Boolean,
    val stamp: Int,
)
