package ly.anoma.hex.keyboard

import android.content.Context
import android.graphics.Color
import android.view.inputmethod.EditorInfo
import ly.anoma.hex.R

/** Labs › Keyboard › Key colors: iPhone Hex's key themes (KeyboardTheme.swift), in the same colours so the two apps
 * match. A theme colours the keys only: every keycap, the special keys included, a pressed key, the pop-up and the
 * held key's options, an action field's enter key and the labels. The keyboard's background, the strip, the emoji
 * panel's grid and the Hex menu keep the system's light or dark. Automatic is the keys as they always were. */
internal enum class KeyColor(val key: String, val label: Int, val keys: KeyColorSet?) {
    Automatic("automatic", R.string.settings_automatic, null),
    /** Black keys with white labels, on whichever background the phone shows. */
    Black("black", R.string.key_color_black, KeyColorSet(keyFill = 0x000000, keyPressedFill = 0x2C2C2E,
        functionHeldFill = 0x48484A, bubbleFill = 0x1C1C1E, accentSelectFill = 0x3A3A3C, actionFill = 0x007AFF,
        actionPressedFill = 0x0062CC)),
    /** White keys with black labels: the light keys, kept in dark mode too. */
    White("white", R.string.key_color_white, KeyColorSet(darkLabels = true, keyFill = 0xFFFFFF, keyPressedFill = 0xD8DCE4,
        functionHeldFill = 0xC5C5C9, bubbleFill = 0xFFFFFF, accentSelectFill = 0xE3E3E6, actionFill = 0x007AFF,
        actionPressedFill = 0x0062CC)),
    // The tinted themes are OKLCH lightness 0.40 keys, each state a fixed step lighter at the theme's hue
    // (KeyboardTheme.swift has the recipe), and the theme's own action colour.
    Navy("navy", R.string.key_color_navy, KeyColorSet(keyFill = 0x294875, keyPressedFill = 0x416190,
        functionHeldFill = 0x4F70A0, bubbleFill = 0x345381, accentSelectFill = 0x4F70A0, actionFill = 0x2563EB,
        actionPressedFill = 0x1D4ED8)),
    Forest("forest", R.string.key_color_forest, KeyColorSet(keyFill = 0x215339, keyPressedFill = 0x3B6D51,
        functionHeldFill = 0x4A7B5F, bubbleFill = 0x2D5E44, accentSelectFill = 0x4A7B5F, actionFill = 0x1F7A4C,
        actionPressedFill = 0x186B41)),
    Ember("ember", R.string.key_color_ember, KeyColorSet(keyFill = 0x6E3524, keyPressedFill = 0x894E3C,
        functionHeldFill = 0x995D4A, bubbleFill = 0x7A402E, accentSelectFill = 0x995D4A, actionFill = 0xC2410C,
        actionPressedFill = 0x9A3412)),
    Burgundy("burgundy", R.string.key_color_burgundy, KeyColorSet(keyFill = 0x6F303C, keyPressedFill = 0x8B4955,
        functionHeldFill = 0x9B5763, bubbleFill = 0x7C3B47, accentSelectFill = 0x9B5763, actionFill = 0xBC4059,
        actionPressedFill = 0x9E354A));

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Automatic
    }
}

/** One theme's key colours (0xRRGGBB, opaque), the same in light and dark: iPhone Hex's KeyboardThemeColors, named
 * as there. Android has one pressed state for every key, so the iPhone's held steps are not used, except the special
 * key's held step as the pop-up's rim. */
internal class KeyColorSet(val darkLabels: Boolean = false, keyFill: Int, keyPressedFill: Int, functionHeldFill: Int,
                           bubbleFill: Int, accentSelectFill: Int, actionFill: Int, actionPressedFill: Int) {
    val keyFill = opaque(keyFill)
    val keyPressedFill = opaque(keyPressedFill)
    val functionHeldFill = opaque(functionHeldFill)
    val bubbleFill = opaque(bubbleFill)
    val accentSelectFill = opaque(accentSelectFill)
    val actionFill = opaque(actionFill)
    val actionPressedFill = opaque(actionPressedFill)
    /** A label or icon on a key, its pop-up or a held key's options. */
    val ink = if (darkLabels) Color.BLACK else Color.WHITE
    /** Row 1's digits, the space bar's language and a phone key's letters: white at 0.7 on tinted keys keeps 5:1 or
     * more, and on White iPhone Hex's grey. */
    val quiet = if (darkLabels) opaque(0x525763) else 0xB3FFFFFF.toInt()
    private companion object { fun opaque(rgb: Int) = rgb or 0xFF000000.toInt() }
}

/** One immutable paint snapshot for a mounted keyboard (or the studio preview). */
internal class KeyPaints(
    context: Context,
    val color: KeyColor,
    val studio: StudioStyle = StudioTheme.style(context),
) {
    val studioEnabled = studio.enabled
    val reducedMotion = studioEnabled && studio.reducedMotion
    private val mode = if (studioEnabled) studio.palette else StudioPalette.System
    private val custom = if (mode == StudioPalette.Custom) studio.colors else emptyMap()
    private val set = color.keys.takeIf { mode == StudioPalette.System }
    private val wallpaper = if (mode == StudioPalette.Wallpaper) StudioTheme.wallpaperColor(context) else null
    private fun base(rgb: Int, color: Int) = wallpaper?.let { studioBlend(color, it, rgb / 100.0) } ?: color

    val background = StudioTheme.background(context, studio, wallpaper)
    val key = custom[StudioColor.Key] ?: when (mode) {
        StudioPalette.Oled -> 0xFF171717.toInt()
        StudioPalette.Contrast -> Color.BLACK
        else -> set?.keyFill ?: base(18, context.getColor(R.color.key))
    }
    val modifier = custom[StudioColor.Modifier] ?: when (mode) {
        StudioPalette.Oled -> 0xFF292929.toInt()
        StudioPalette.Contrast -> 0xFF242424.toInt()
        else -> set?.keyFill ?: base(21, context.getColor(R.color.modifier))
    }
    val pressed = custom[StudioColor.Pressed] ?: when (mode) {
        StudioPalette.Oled, StudioPalette.Contrast -> 0xFF404040.toInt()
        else -> set?.keyPressedFill ?: base(24, context.getColor(R.color.pressed))
    }
    val ink = custom[StudioColor.Ink] ?: when (mode) {
        StudioPalette.Oled, StudioPalette.Contrast -> Color.WHITE
        else -> set?.ink ?: context.getColor(R.color.ink)
    }
    val quiet = custom[StudioColor.Hint] ?: when (mode) {
        StudioPalette.Oled, StudioPalette.Contrast -> 0xFFDEDEDE.toInt()
        StudioPalette.Custom, StudioPalette.Wallpaper -> ink
        StudioPalette.System -> set?.quiet ?: context.getColor(R.color.quiet)
    }
    val border = custom[StudioColor.Border] ?: when (mode) {
        StudioPalette.Contrast -> 0xFFF5DE69.toInt()
        StudioPalette.Oled -> 0xFF828282.toInt()
        else -> studioBlend(background, studioInk(background), .53)
    }

    val popup = custom[StudioColor.Popup] ?: when (mode) {
        StudioPalette.Oled -> 0xFF202020.toInt()
        StudioPalette.Contrast -> Color.BLACK
        else -> set?.bubbleFill ?: base(23, context.getColor(R.color.sheet))
    }
    val popupInk = custom[StudioColor.PopupInk] ?: if (mode == StudioPalette.System) ink else studioInk(popup)
    val popupRim = if (mode == StudioPalette.System) set?.functionHeldFill ?: context.getColor(R.color.modifier) else border
    val choice = if (mode == StudioPalette.System) set?.accentSelectFill ?: context.getColor(R.color.ink)
        else studioBlend(popup, popupInk, .17)
    val choiceInk = if (mode == StudioPalette.System) set?.ink ?: context.getColor(R.color.page) else popupInk

    val strip = custom[StudioColor.Strip] ?: when (mode) {
        StudioPalette.Oled -> 0xFF101010.toInt()
        StudioPalette.Contrast -> Color.BLACK
        else -> background
    }
    val stripInk = custom[StudioColor.StripInk] ?: if (mode == StudioPalette.System) context.getColor(R.color.ink) else studioInk(strip)
    val stripQuiet = if (mode == StudioPalette.System) context.getColor(R.color.quiet) else stripInk
    val stripChip = if (mode == StudioPalette.System) context.getColor(R.color.key) else studioBlend(strip, stripInk, .13)
    val stripPressed = if (mode == StudioPalette.System) context.getColor(R.color.pressed) else studioBlend(strip, stripInk, .18)
    val stripRule = if (mode == StudioPalette.System) context.getColor(R.color.rule) else studioBlend(strip, stripInk, .35)
    val swipeColor = custom[StudioColor.Swipe] ?: when (mode) {
        StudioPalette.Oled, StudioPalette.Contrast -> 0xFFF5DE69.toInt()
        StudioPalette.Wallpaper -> wallpaper?.takeIf { studioContrast(it, key) >= 3 } ?: ink
        else -> null
    }
    val disabled = studioBlend(key, background, .42)
    val disabledInk = studioBlend(studioInk(disabled), disabled, .32)

    private val actionFill = set?.actionFill ?: if (mode != StudioPalette.System) 0xFF174D90.toInt() else null
    fun action(editorAction: Int): Int? = actionFill?.takeIf { isAction(editorAction) }
    val actionPressed = set?.actionPressedFill ?: if (actionFill != null) 0xFF143D70.toInt() else pressed

    fun studioIsCurrent(context: Context): Boolean =
        studio == StudioTheme.style(context) && (mode != StudioPalette.Wallpaper || wallpaper == StudioTheme.wallpaper.value)

    fun swatch(role: StudioColor): Int = when (role) {
        StudioColor.Background -> background
        StudioColor.Key -> key
        StudioColor.Modifier -> modifier
        StudioColor.Pressed -> pressed
        StudioColor.Ink -> ink
        StudioColor.Hint -> quiet
        StudioColor.Border -> border
        StudioColor.Strip -> strip
        StudioColor.StripInk -> stripInk
        StudioColor.Popup -> popup
        StudioColor.PopupInk -> popupInk
        StudioColor.Swipe -> swipeColor ?: ink
    }

    fun contrastReadings(): List<StudioContrast> = buildList {
        add(StudioContrast("Key labels", studioContrast(ink, key)))
        add(StudioContrast("Modifier labels", studioContrast(ink, modifier)))
        add(StudioContrast("Pressed labels", studioContrast(ink, pressed)))
        if (!studioEnabled || studio.hints) add(StudioContrast("Hints", minOf(studioContrast(quiet, key),
            studioContrast(quiet, modifier), studioContrast(quiet, pressed))))
        add(StudioContrast("Suggestion strip", minOf(studioContrast(stripInk, strip), studioContrast(stripQuiet, strip),
            studioContrast(stripInk, stripChip), studioContrast(stripInk, stripPressed))))
        add(StudioContrast("Popup labels", minOf(studioContrast(popupInk, popup), studioContrast(choiceInk, choice))))
        actionFill?.let { add(StudioContrast("Action key", minOf(studioContrast(Color.WHITE, it),
            studioContrast(Color.WHITE, actionPressed)))) }
        if (studioEnabled && studio.border > 0) add(StudioContrast("Key outline", studioContrast(border, background), 3.0))
        swipeColor?.let { add(StudioContrast("Swipe trail", minOf(studioContrast(it, key),
            studioContrast(it, modifier), studioContrast(it, background)), 3.0)) }
    }

    companion object {
        fun isAction(editorAction: Int) = editorAction == EditorInfo.IME_ACTION_SEND || editorAction == EditorInfo.IME_ACTION_GO ||
            editorAction == EditorInfo.IME_ACTION_SEARCH || editorAction == EditorInfo.IME_ACTION_DONE
    }
}

internal data class StudioContrast(val label: String, val ratio: Double, val target: Double = 4.5)