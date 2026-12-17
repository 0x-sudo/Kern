package ly.anoma.hex.keyboard

import android.graphics.Color
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpressivePaletteTest {
    @Test fun `only automatic keys use the Android color scheme`() {
        for (dark in listOf(true, false)) {
            val system = expressivePalette(StudioPalette.Iris, dark)!!
            fun fromPhone(style: StudioStyle, color: KeyColor = KeyColor.Automatic) =
                KeyPaints(color, style, dark, null, system) { Color.WHITE }
            assertEquals(system.primary, fromPhone(StudioStyle()).primary)
            val lagoon = StudioStyle(enabled = true, palette = StudioPalette.Lagoon)
            assertEquals(system.background, fromPhone(lagoon.copy(enabled = false)).background)
            assertEquals(expressivePalette(dark).primary, fromPhone(lagoon).primary)
            assertEquals(KeyColor.Navy.keys?.keyFill, fromPhone(StudioStyle(), KeyColor.Navy).key)
            assertEquals(Color.BLACK, fromPhone(lagoon.copy(palette = StudioPalette.Oled)).background)
        }
    }

    @Test fun `automatic falls back to Lagoon without a system palette`() {
        assertEquals(0xFFD8EAF0.toInt(), expressivePalette(dark = false).background)
        assertEquals(0xFF101E25.toInt(), expressivePalette(dark = true).background)
        for (dark in listOf(false, true)) {
            val colors = expressivePalette(dark)
            val paints = paints(StudioStyle(), dark)
            assertTrue(paints.expressive)
            assertTrue(paints.grouped)
            assertEquals(colors.background, paints.background)
            assertEquals(colors.primary, paints.action(EditorInfo.IME_ACTION_NONE))
            assertEquals(colors.primary, paints.action(EditorInfo.IME_ACTION_SEND))
            assertEquals(colors.onPrimary, paints.actionInk)
            assertEquals(colors.primary, paints.pressed)
            assertEquals(colors.onPrimary, paints.pressedInk)
            assertEquals(colors.accent, paints.actionPressed)
            assertEquals(colors.onAccent, paints.onAccent)
        }
    }

    @Test fun `named palettes and wallpaper keep readable labels in both phone modes`() {
        val presets = listOf(StudioPalette.Lagoon, StudioPalette.Iris, StudioPalette.Fern,
            StudioPalette.Orchard, StudioPalette.Periwinkle, StudioPalette.Apricot)
        val wallpaperSamples = listOf(Color.WHITE, Color.BLACK, Color.RED, Color.CYAN,
            Color.MAGENTA, Color.GREEN, Color.YELLOW, Color.BLUE)
        for (dark in listOf(false, true)) {
            val colors = presets.map { mode ->
                val paints = paints(StudioStyle(enabled = true, palette = mode), dark)
                assertReadable(mode.label, paints)
                paints.primary
            }
            assertEquals(presets.size, colors.toSet().size)
            val wallpaper = StudioStyle(enabled = true, palette = StudioPalette.Wallpaper)
            assertEquals(expressivePalette(dark).primary, paints(wallpaper, dark).primary)
            for (sample in wallpaperSamples) {
                val paints = paints(wallpaper, dark, sample)
                assertNotEquals(expressivePalette(dark).primary, paints.primary)
                assertReadable("Wallpaper ${formatStudioColor(sample)}", paints)
            }
        }
    }

    @Test fun `legacy key colors and Studio overrides still take effect`() {
        val legacy = KeyPaints(KeyColor.Navy, StudioStyle(), false, null) { Color.WHITE }
        assertFalse(legacy.expressive)
        assertEquals(KeyColor.Navy.keys?.keyFill, legacy.key)
        assertEquals(KeyColor.Navy.keys?.actionFill, legacy.action(EditorInfo.IME_ACTION_SEND))
        assertEquals(Color.WHITE, legacy.actionInk)
        assertNull(legacy.action(EditorInfo.IME_ACTION_NONE))

        val style = StudioStyle(enabled = true, palette = StudioPalette.Custom,
            colors = mapOf(StudioColor.Key to Color.BLUE, StudioColor.Ink to Color.WHITE))
        val custom = KeyPaints(KeyColor.Navy, style, false, null) { Color.BLACK }
        assertFalse(custom.expressive)
        assertEquals(Color.BLUE, custom.key)
        assertEquals(Color.WHITE, custom.ink)
        assertEquals(Color.BLACK, paints(style.copy(palette = StudioPalette.Oled), true).background)
    }

    private fun paints(style: StudioStyle, dark: Boolean, wallpaper: Int? = null) =
        KeyPaints(KeyColor.Automatic, style, dark, wallpaper) { error("Unexpected color resource: $it") }

    private fun assertReadable(name: String, paints: KeyPaints) {
        for (reading in paints.contrastReadings()) {
            assertTrue("$name: ${reading.label} ${reading.ratio} < ${reading.target}", reading.ratio >= reading.target)
        }
    }
}
