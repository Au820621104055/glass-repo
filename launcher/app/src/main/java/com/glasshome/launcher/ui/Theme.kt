package com.glasshome.launcher.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Every colour the UI uses, for one theme. */
@Immutable
class Palette(
    val dark: Boolean,
    val text: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    /** Glass tile at rest / focused. */
    val tile: Color,
    val tileFocused: Color,
    /** Thin glass edge at rest / focused. */
    val edge: Color,
    val edgeFocused: Color,
    /** Soft glow around the focused control. */
    val glow: Color,
    /** Text on a focused (solid) pill or settings row. */
    val onFocused: Color,
    val pill: Color,
    val pillFocused: Color,
    /** Tint of the big glass sheets (Settings, All apps, Background). */
    val sheet: Color,
    val row: Color,
    val rowFocused: Color,
    val accent: Color,
    val scrim: Color,
)

object Palettes {
    /** Light: milky white glass, navy text, a cool cyan glow (as in the reference). */
    val Light = Palette(
        dark = false,
        text = Color(0xFF1B2140),
        textSecondary = Color(0xB31B2140),
        textTertiary = Color(0x8C1B2140),
        tile = Color(0x6BFFFFFF),
        tileFocused = Color(0xEBFFFFFF),
        edge = Color(0xB3FFFFFF),
        edgeFocused = Color(0xFFFFFFFF),
        glow = Color(0xFF6FD6EA),
        onFocused = Color(0xFF1B2140),
        pill = Color(0x85FFFFFF),
        pillFocused = Color(0xF7FFFFFF),
        sheet = Color(0x9EF2F4FB),
        row = Color(0x66FFFFFF),
        rowFocused = Color(0xF5FFFFFF),
        accent = Color(0xFF4F6BED),
        scrim = Color(0x261B2140),
    )

    /** Dark: near-black smoked glass, white text, a white glow. */
    val Dark = Palette(
        dark = true,
        text = Color(0xF2FFFFFF),
        textSecondary = Color(0xA6FFFFFF),
        textTertiary = Color(0x70FFFFFF),
        tile = Color(0x1CFFFFFF),
        tileFocused = Color(0x42FFFFFF),
        edge = Color(0x33FFFFFF),
        edgeFocused = Color(0xFFFFFFFF),
        glow = Color(0xFFFFFFFF),
        onFocused = Color(0xFF0E1116),
        pill = Color(0x21FFFFFF),
        pillFocused = Color(0xF2FFFFFF),
        sheet = Color(0xC70A0A0C),
        row = Color(0x14FFFFFF),
        rowFocused = Color(0xF2FFFFFF),
        accent = Color(0xFFE9B872),
        scrim = Color(0x73000000),
    )
}

val LocalPalette = staticCompositionLocalOf { Palettes.Light }
