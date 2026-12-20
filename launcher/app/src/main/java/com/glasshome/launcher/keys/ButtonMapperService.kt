package com.glasshome.launcher.keys

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Lets the remote's app buttons (Netflix, Prime Video, ...) open whatever the user chose.
 *
 * Android only allows an accessibility service to see remote buttons system-wide. This one
 * reads key presses only (no screen content). Unmapped buttons are passed on immediately, so
 * the remote behaves exactly as before for everything else.
 */
class ButtonMapperService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code in ButtonMappings.IGNORED) return false

        // "Press the button you want to map" in Glass Home's settings.
        val learner = ButtonMappings.learner
        if (learner != null) {
            if (event.action == KeyEvent.ACTION_UP) {
                ButtonMappings.learner = null
                learner(code)
            }
            return true
        }

        val target = ButtonMappings.targetFor(this, code) ?: return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) open(target)
        return true // swallow both down and up, so the old action doesn't also run
    }

    private fun open(target: String) {
        val intent = when {
            target == ButtonMappings.TARGET_HOME ->
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(packageName)
            target == ButtonMappings.TARGET_INPUTS ->
                Intent("com.android.tv.action.VIEW_INPUTS").setPackage("com.tcl.tv")
            target == ButtonMappings.TARGET_SETTINGS ->
                Intent(Settings.ACTION_SETTINGS)
            target.startsWith(ButtonMappings.APP_PREFIX) -> {
                val pkg = target.removePrefix(ButtonMappings.APP_PREFIX)
                packageManager.getLeanbackLaunchIntentForPackage(pkg) ?: packageManager.getLaunchIntentForPackage(pkg)
            }
            else -> null
        } ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            // App removed or disabled since it was mapped: nothing to open.
        }
    }
}
