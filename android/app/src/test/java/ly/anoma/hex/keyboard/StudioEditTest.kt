package ly.anoma.hex.keyboard

import org.junit.Assert.*
import org.junit.Test

class StudioEditTest {
    @Test fun undoRequiresTheExactContextAndPosition() {
        val source = EditAnchor(9, "hello", "She said ", " today.", selected = true)
        val expected = source.after("HELLO")
        assertFalse(expected.selected)
        assertEquals(14, expected.end)
        assertNotEquals(expected, expected.copy(start = 8))
        assertNotEquals(expected, expected.copy(right = " yesterday."))
        assertNotEquals(expected, expected.copy(original = "Hello"))
    }

    @Test fun linkPreviewListsOnlyParametersActuallyRemoved() {
        val link = "https://example.org/?a=yes&utm_source=a&fbclid=xyz&utm_source=b#end"
        assertEquals(listOf("utm_source=a", "fbclid=xyz", "utm_source=b"), TextToolLinks.removedParameters(link))
        assertEquals("https://example.org/?a=yes#end", TextToolLinks.withoutTrackers(link))
        assertTrue(TextToolLinks.removedParameters(link.replace("a=yes", "sig=yes")).isEmpty())
    }

    @Test fun reviewChangesOnlyTheChosenOccurrence() {
        val line = "Meet Amy on 12/03, then Amy at 10:30."
        val choices = ReviewWords.ranges(line)
        assertEquals(listOf("Meet", "Amy", "12/03", "Amy", "10:30"), choices.map { line.substring(it) })
        assertEquals("Meet Amy on 12/03, then Eve at 10:30.", ReviewWords.replace(line, choices[3], "Eve."))
        assertEquals(line, ReviewWords.replace(line, choices[3], "   "))
        assertEquals(24, ReviewWords.ranges("One ".repeat(200)).size)
    }
}