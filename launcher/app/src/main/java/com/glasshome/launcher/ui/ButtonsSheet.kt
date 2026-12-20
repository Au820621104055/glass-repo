package com.glasshome.launcher.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.glasshome.launcher.data.AppEntry
import com.glasshome.launcher.keys.ButtonMappings

/** Steps of the "Remote buttons" screens. */
sealed class ButtonsStep {
    object List : ButtonsStep()
    object Learning : ButtonsStep()
    class Choose(val code: Int) : ButtonsStep()
}

/**
 * Remote button mapping, in the same glass sheet as Settings:
 * list of mapped buttons -> "press a button" -> "choose what it opens".
 */
@Composable
fun ButtonsSheet(
    step: ButtonsStep,
    mappings: Map<Int, String>,
    apps: List<AppEntry>,
    serviceOn: Boolean,
    focus: FocusRegistry,
    onOpenAccessibility: () -> Unit,
    onStep: (ButtonsStep) -> Unit,
) {
    val context = LocalContext.current
    val byPackage = remember(apps) { apps.associateBy { it.packageName } }

    fun targetLabel(target: String): String = when {
        target == ButtonMappings.TARGET_HOME -> "Glass Home"
        target == ButtonMappings.TARGET_INPUTS -> "Inputs"
        target == ButtonMappings.TARGET_SETTINGS -> "Settings"
        target.startsWith(ButtonMappings.APP_PREFIX) -> {
            val pkg = target.removePrefix(ButtonMappings.APP_PREFIX)
            byPackage[pkg]?.label ?: pkg
        }
        else -> target
    }

    key(step) {
        when (step) {
            ButtonsStep.List -> {
                val items = buildList {
                    if (!serviceOn) {
                        add(SettingItem("enable", "Turn on button mapping", "Off") { onOpenAccessibility() })
                    } else {
                        add(SettingItem("add", "Map a new button", null) { onStep(ButtonsStep.Learning) })
                    }
                    mappings.entries.sortedBy { ButtonMappings.buttonName(it.key) }.forEach { (code, target) ->
                        add(SettingItem("map$code", ButtonMappings.buttonName(code), targetLabel(target)) {
                            onStep(ButtonsStep.Choose(code))
                        })
                    }
                }
                SettingsSheet(
                    items = items,
                    focus = focus,
                    initialKey = null,
                    title = "Remote buttons",
                    subtitle = if (serviceOn) {
                        "Make the Netflix, Prime Video or any other app button on your remote open what you choose."
                    } else {
                        "In Settings > Device Preferences > Accessibility, turn on \"Glass Home remote buttons\", then come back here."
                    },
                )
            }

            ButtonsStep.Learning -> {
                DisposableEffect(Unit) {
                    ButtonMappings.learner = { code -> onStep(ButtonsStep.Choose(code)) }
                    onDispose { ButtonMappings.learner = null }
                }
                SettingsSheet(
                    items = listOf(SettingItem("cancel", "Cancel", null) { onStep(ButtonsStep.List) }),
                    focus = focus,
                    initialKey = null,
                    title = "Press a button",
                    subtitle = "Press the button on your remote that you want to change, for example Netflix or Prime Video.",
                )
            }

            is ButtonsStep.Choose -> {
                val current = mappings[step.code]
                val tick = "\u2713"
                val items = buildList {
                    add(SettingItem("none", "Default (no change)", if (current == null) tick else null) {
                        ButtonMappings.remove(context, step.code)
                        onStep(ButtonsStep.List)
                    })
                    listOf(
                        ButtonMappings.TARGET_HOME to "Glass Home",
                        ButtonMappings.TARGET_INPUTS to "Inputs",
                        ButtonMappings.TARGET_SETTINGS to "Settings",
                    ).forEach { (target, label) ->
                        add(SettingItem(target, label, if (current == target) tick else null) {
                            ButtonMappings.set(context, step.code, target)
                            onStep(ButtonsStep.List)
                        })
                    }
                    apps.forEach { app ->
                        val target = ButtonMappings.APP_PREFIX + app.packageName
                        add(SettingItem(target, app.label, if (current == target) tick else null) {
                            ButtonMappings.set(context, step.code, target)
                            onStep(ButtonsStep.List)
                        })
                    }
                }
                SettingsSheet(
                    items = items,
                    focus = focus,
                    initialKey = current ?: "none",
                    title = ButtonMappings.buttonName(step.code),
                    subtitle = "Choose what this button opens.",
                )
            }
        }
    }
}

/** Increments every time the home screen resumes (e.g. after returning from Settings). */
@Composable
fun rememberResumeTick(): Int {
    val owner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return tick
}
