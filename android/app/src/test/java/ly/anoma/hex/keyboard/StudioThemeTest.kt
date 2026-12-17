package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioThemeTest {
    @Test fun `only two built in fonts and a local import are supported`() {
        assertEquals(listOf("Google Sans Flex", "System", "Imported"), StudioFont.entries.map { it.label })
        for (saved in listOf(null, "unknown", "Default", "Inter", "Serif", "Monospace")) {
            assertEquals(StudioFont.GoogleSansFlex, StudioFont.appChoice(saved))
        }
        for (font in StudioFont.entries) assertEquals(font, StudioFont.appChoice(font.name))
    }

    @Test fun `hex colors are validated and normalized as opaque`() {
        val color = parseStudioColor(" #3c5274 ")
        assertEquals(0xFF3C5274.toInt(), color)
        assertEquals("#3C5274", formatStudioColor(requireNotNull(color)))
        for (input in listOf("#fff", "#803c5274", "0x3c5274", "red", "3C 274", "#+12345", "")) {
            assertNull(input, parseStudioColor(input))
        }
    }

    @Test fun `contrast uses linear light and composites transparent text`() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        assertEquals(21.0, studioContrast(black, white), 0.001)
        assertEquals(4.48, studioContrast(0xFF777777.toInt(), white), 0.01)
        assertEquals(5.32, studioContrast(0x80FFFFFF.toInt(), black), 0.01)
        assertEquals(1.0, studioContrast(0x00FFFFFF, black), 0.001)
        assertEquals(white, studioInk(0xFF303030.toInt()))
        assertEquals(black, studioInk(0xFFE5E8EC.toInt()))
    }

    @Test fun `grouped is the default and disabling Studio only suspends the saved shape`() {
        assertEquals(StudioShape.Grouped, StudioStyle().effectiveShape)
        assertEquals(StudioShape.Grouped, StudioStyle(enabled = true).effectiveShape)
        for (saved in listOf(StudioShape.Rounded, StudioShape.Square, StudioShape.Pill)) {
            val style = StudioStyle(enabled = true, shape = saved)
            val off = style.copy(enabled = false)
            assertEquals(saved, style.effectiveShape)
            assertEquals(StudioShape.Grouped, off.effectiveShape)
            assertEquals(saved, off.copy(enabled = true).effectiveShape)
        }
    }

    @Test fun `custom waveforms have short bounded durations`() {
        val custom = StudioPulse.entries.filter { it != StudioPulse.System && it != StudioPulse.Off }
        assertEquals(custom.size, custom.map { it.timings }.distinct().size)
        for (pulse in custom) {
            assertTrue(pulse.label, pulse.timings.all { it > 0 })
            assertTrue(pulse.label, pulse.timings.sum() <= 40)
        }
    }
}
