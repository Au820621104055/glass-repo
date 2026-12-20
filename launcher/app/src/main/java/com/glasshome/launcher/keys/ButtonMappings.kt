package com.glasshome.launcher.keys

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Remote buttons the user has re-mapped (e.g. the Netflix / Prime Video keys): key code to
 * target ("app:<package>", "home", "inputs" or "settings"). Shared by the UI and
 * [ButtonMapperService], which run in the same process.
 */
object ButtonMappings {
    const val TARGET_HOME = "home"
    const val TARGET_INPUTS = "inputs"
    const val TARGET_SETTINGS = "settings"
    const val APP_PREFIX = "app:"

    private const val PREFS = "button_map"

    private val _mappings = MutableStateFlow<Map<Int, String>>(emptyMap())
    val mappings: StateFlow<Map<Int, String>> = _mappings.asStateFlow()

    @Volatile
    private var loaded = false

    /** While set, the next non-navigation button press is reported here instead of acted on. */
    @Volatile
    var learner: ((Int) -> Unit)? = null

    /** Keys that are never captured, so the remote always keeps working normally. */
    val IGNORED: Set<Int> = setOf(
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE,
        KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_SLEEP,
        KeyEvent.KEYCODE_WAKEUP, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_UNKNOWN,
    )

    fun load(context: Context): Map<Int, String> {
        if (!loaded) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _mappings.value = prefs.all.mapNotNull { (key, value) ->
                val code = key.toIntOrNull()
                val target = value as? String
                if (code != null && target != null) code to target else null
            }.toMap()
            loaded = true
        }
        return _mappings.value
    }

    fun targetFor(context: Context, code: Int): String? = load(context)[code]

    fun set(context: Context, code: Int, target: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(code.toString(), target).apply()
        _mappings.value = load(context) + (code to target)
    }

    fun remove(context: Context, code: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(code.toString()).apply()
        _mappings.value = load(context) - code
    }

    /** "Netflix", "Prime Video", "YouTube" for TCL's keys; a readable name for others. */
    fun buttonName(code: Int): String {
        val raw = KeyEvent.keyCodeToString(code)
        if (raw.all { it.isDigit() }) return "Button $raw"
        val name = raw.removePrefix("KEYCODE_").removePrefix("TCL_").lowercase()
        return KNOWN_NAMES[name] ?: name.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
    }

    private val KNOWN_NAMES = mapOf(
        "netflix" to "Netflix",
        "primevideo" to "Prime Video",
        "prime_video" to "Prime Video",
        "youtube" to "YouTube",
        "google_play" to "Google Play",
    )

    fun isServiceEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        val component = ComponentName(context, ButtonMapperService::class.java)
        return enabled.split(':').any {
            it.equals(component.flattenToString(), ignoreCase = true) ||
                it.equals(component.flattenToShortString(), ignoreCase = true)
        }
    }
}
