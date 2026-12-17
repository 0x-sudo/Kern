package ly.anoma.hex.keyboard

import java.io.ByteArrayInputStream
import ly.anoma.hex.speech.Spoken
import ly.anoma.hex.words.JsonRefusal
import org.junit.Assert.*
import org.junit.Test

class DesignedLayoutTest {
    @Test fun presetsHaveValidRowsAndTheirOwnModel() {
        for (preset in LayoutPreset.entries) {
            val layout = preset.layout()
            assertNull(preset.label, layout.problem())
            assertTrue(preset.label, layout.supportsTyping)
            assertEquals(layout, LayoutFile.decode(LayoutFile.encode(layout)))
        }
        assertEquals("qwfpgjluy;", LayoutPreset.Colemak.layout().lines.first())
        assertEquals("',.pyfgcrl", LayoutPreset.Dvorak.layout().lines.first())
        assertEquals(Spoken.French, LayoutPreset.Azerty.layout().language)
        assertFalse(DesignedLayout.from(Spoken.Arabic).supportsTyping)
    }

    @Test fun allRowsKeepTheSameKeysWhenMovingOrSwapping() {
        val design = LayoutPreset.Qwerty.layout()
        val moved = design.move('q', 2)
        assertEquals("wertyuiop", moved.lines.first())
        assertEquals("zxcvbnmq", moved.lines.last())
        assertEquals(moved, moved.move('q', 2))
        val swapped = moved.swap('w', 'q')
        assertEquals('q', swapped.lines.first().first())
        assertEquals('w', swapped.lines.last().last())
        assertEquals(design.keys, swapped.keys)
        assertTrue(swapped.supportsTyping)
    }

    @Test fun widthAndOrderUseTheSameRowSpansForPreviewAndIme() {
        val design = LayoutPreset.Dvorak.layout()
        val weighted = design.copy(rows = design.rows.mapIndexed { row, keys ->
            if (row == 2) keys.map { if (it.key == 'q') it.copy(width = 150) else it } else keys
        })
        val page = KeyboardPage(Spoken.English, symbols = false, more = false, shifted = false,
            locked = false, enter = EnterKey(null, EnterKey.RETURN), design = weighted)
        val columns = page.columns(page.lines)
        val spans = page.rowSpans(page.lines, 2, columns)
        assertEquals(12f, columns, 0f)
        assertEquals(1f, spans.start, 0f)
        assertEquals(10f, spans.widths.sum(), .0001f)
        assertEquals(spans.widths[0] * 1.5f, spans.widths[1], .0001f)
        assertNotEquals(design.geometrySignature, weighted.geometrySignature)
        assertNotEquals(design.geometrySignature, design.swap('o', 'q').geometrySignature)
    }

    @Test fun holdsAndDirectionalFlicksRoundTripWithoutChangingGeometry() {
        val design = LayoutPreset.Colemak.layout()
        val text = listOf("\\", "\"", "👩‍💻", "<=")
        val customized = design.copy(rows = design.rows.map { row -> row.map { key ->
            when (key.key) {
                'q' -> key.copy(holds = text, flicks = mapOf("left" to "←", "down" to "&&"))
                'w' -> key.copy(holds = emptyList())
                else -> key
            }
        } })
        val reloaded = LayoutFile.decode(LayoutFile.encode(customized))
        assertEquals(customized, reloaded)
        assertEquals(design.geometrySignature, reloaded.geometrySignature)
        assertEquals(text, reloaded.hold('q'))
        assertEquals(emptyList<String>(), reloaded.hold('w'))
        assertNull(reloaded.hold('f'))
        assertEquals("&&", reloaded.flick('q', "down"))
        assertNull(reloaded.flick('q', "up"))
        assertNull(reloaded.copy(flicksEnabled = false).flick('q', "down"))
    }

    @Test fun malformedOrExecutableLayoutFieldsNeverImport() {
        val valid = LayoutFile.encode(LayoutPreset.Qwerty.layout())
        assertThrows(IllegalArgumentException::class.java) { LayoutFile.decode(valid.replace("\"width\":100", "\"width\":0")) }
        assertThrows(IllegalArgumentException::class.java) { LayoutFile.decode(valid.replace("\"key\":\"q\"", "\"key\":\"w\"")) }
        assertThrows(IllegalArgumentException::class.java) { LayoutFile.decode(valid.replace("\"version\": 1", "\"version\": 2")) }
        assertThrows(IllegalArgumentException::class.java) { LayoutFile.decode(valid.replace("\"version\": 1", "\"version\": 1, \"script\": \"code\"")) }
        assertThrows(JsonRefusal::class.java) { LayoutFile.decode(valid.replace("\"version\": 1", "\"version\": 1, \"version\": 1")) }
        assertThrows(IllegalArgumentException::class.java) { LayoutFile.read(ByteArrayInputStream(ByteArray(LayoutFile.LIMIT + 1))) }
        assertFalse(DesignedLayout.action("bad\u202Etext"))
        assertFalse(DesignedLayout.action("\u200D"))
        assertFalse(DesignedLayout.action("x\ny"))
    }

    @Test fun incompleteAlphabetRemainsEditableButDoesNotOfferWordSwipes() {
        val design = LayoutPreset.Qwerty.layout()
        val custom = design.copy(rows = design.rows.map { row -> row.filter { it.key != 'z' } })
        assertNull(custom.problem())
        assertFalse(custom.supportsTyping)
    }

    @Test fun differentRowSeamsMapToTheSamePhysicalGap() {
        for (seam in listOf(120, 175, 245)) {
            val split = KeyRowSplit(logicalWidth = 351, gap = 41, seam = seam)
            assertEquals(0, split.physical(0, rightHalf = false))
            assertEquals(175, split.physical(seam, rightHalf = false))
            assertEquals(216, split.physical(seam, rightHalf = true))
            assertEquals(392, split.physical(351, rightHalf = true))
            assertEquals(seam.toDouble(), split.continuous(195.0), 0.0)
            for (x in listOf(40, 280)) {
                val drawn = split.physical(x, rightHalf = x >= seam)
                assertEquals(x.toDouble(), split.continuous(drawn.toDouble()), 1.0)
            }
        }
    }
}
