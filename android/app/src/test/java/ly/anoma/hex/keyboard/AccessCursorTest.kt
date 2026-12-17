package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessCursorTest {
    @Test fun scanVisitsEachGroupAndActionBeforeWrapping() {
        val cursor = AccessCursor()
        val sequence = cursor.keys.map {
            cursor.selected.also { cursor.advance() }
        }

        assertEquals(cursor.keys, sequence)
        assertEquals(9, sequence.size)
        assertEquals(AccessKey.Cancel, sequence.last())
        assertEquals(sequence.first(), cursor.selected)
    }

    @Test fun selectionNarrowsToLettersAndReturnsToGroupsAfterTyping() {
        val cursor = AccessCursor()
        cursor.advance()
        assertNull(cursor.select(cursor.selected))
        assertTrue(cursor.inGroup)
        assertEquals(6, cursor.keys.size)
        assertEquals(AccessKey.Text("f"), cursor.selected)

        cursor.advance()
        assertEquals(AccessKey.Text("g"), cursor.select(cursor.selected))
        assertFalse(cursor.inGroup)
        assertEquals(cursor.keys.first(), cursor.selected)
    }

    @Test fun everyLetterAndDigitCanBeEnteredWithoutLeavingThePad() {
        val cursor = AccessCursor()
        fun values(keys: List<AccessKey>): List<String> = keys.flatMap {
            when (it) {
                is AccessKey.Group -> values(it.keys)
                is AccessKey.Text -> listOf(it.value)
                else -> emptyList()
            }
        }

        val values = values(cursor.keys)
        assertEquals(
            "abcdefghijklmnopqrstuvwxyz0123456789.,?!' ".map { it.toString() }.sorted(),
            values.sorted(),
        )

        val symbols = cursor.keys.filterIsInstance<AccessKey.Group>().last()
        assertNull(cursor.select(symbols))
        val digits = cursor.keys.filterIsInstance<AccessKey.Group>().last()
        assertNull(cursor.select(digits))
        assertEquals(AccessKey.Text("9"), cursor.select(cursor.keys[4]))
        assertEquals(AccessKey.Delete, cursor.select(AccessKey.Delete))
    }

    @Test fun cancelUnwindsOneLevelAtATimeAndCanAlwaysClose() {
        val cursor = AccessCursor()
        val symbols = cursor.keys.filterIsInstance<AccessKey.Group>().last()
        cursor.select(symbols)
        cursor.select(cursor.selected)

        assertNull(cursor.select(AccessKey.Cancel))
        assertEquals(symbols.keys.first(), cursor.selected)
        assertTrue(cursor.inGroup)
        assertNull(cursor.select(AccessKey.Cancel))
        assertFalse(cursor.inGroup)
        assertEquals(AccessKey.Cancel, cursor.select(AccessKey.Cancel))
    }

    @Test fun resetDropsTheCurrentGroupAndRejectsAStaleLetter() {
        val cursor = AccessCursor()
        cursor.select(cursor.selected)
        cursor.advance()
        val oldKey = cursor.selected
        cursor.reset()

        assertNull(cursor.select(oldKey))
        assertFalse(cursor.inGroup)
        assertEquals(cursor.keys.first(), cursor.selected)
    }
}
