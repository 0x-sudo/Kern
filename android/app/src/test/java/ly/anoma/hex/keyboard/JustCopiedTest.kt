package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Labs › Keyboard › Offer what I just copied (JustCopied.kt, #3188): which kept copy the strip offers, once, and that
 * with the lab off or the strip taken nothing is read. */
class JustCopiedTest {
    private val now = 10 * JustCopied.FRESH_MS
    private val second = 1000L
    private fun copied(text: String, ago: Long, pinned: Boolean = false) = CopiedText(text, now - ago, pinned)
    private fun fresh(items: List<CopiedText>, offered: Long = 0) =
        JustCopied.fresh(items, now, offered, currentCopyAt = items.maxOfOrNull { it.copiedAt })

    @Test fun theNewestCopyFromTheLastTwoMinutesIsOffered() {
        val items = listOf(copied("older", 60 * second), copied("newest", 30 * second))
        assertEquals("newest", fresh(items)?.text)
    }

    @Test fun aCopyTwoMinutesOldIsNotOffered() {
        assertNull(fresh(listOf(copied("old", JustCopied.FRESH_MS))))
        assertEquals("new", fresh(listOf(copied("new", JustCopied.FRESH_MS - 1)))?.text)
    }

    @Test fun onlyTheNewestCopyCountsEvenWhenAnOlderOneIsPinned() {
        // The kept list puts pinned texts first; the newest copy is what was just copied.
        val items = listOf(copied("pinned", 10 * second, pinned = true), copied("just now", 5 * second))
        assertEquals("just now", fresh(items)?.text)
        // An older copy never stands in for one already offered.
        assertNull(fresh(items, offered = now - 5 * second))
    }

    @Test fun aCopyTappedOrDismissedIsNeverOfferedAgainButTheNextCopyIs() {
        val first = copied("link", 30 * second)
        assertNull(fresh(listOf(first), offered = first.copiedAt))
        val next = copied("code", 10 * second)
        assertEquals("code", fresh(listOf(next, first), offered = first.copiedAt)?.text)
    }

    @Test fun nothingIsOfferedWhenNothingIsKept() {
        // Hex's own copies (dictations) never join the kept texts, so with only those copied there is nothing.
        assertNull(fresh(emptyList()))
    }

    @Test fun aCopyDatedAfterNowByAClockSetBackIsNotOffered() {
        assertNull(fresh(listOf(CopiedText("later", now + second))))
    }

    @Test fun anUnavailableOrReplacedClipDoesNotOfferKeptText() {
        val kept = copied("older copy", second)
        assertNull(JustCopied.fresh(listOf(kept), now, offered = 0, currentCopyAt = null))
        assertNull(JustCopied.fresh(listOf(kept), now, offered = 0, currentCopyAt = now))
    }

    @Test fun theChipShowsTheFirstLine() {
        assertEquals("https://example.com/a", JustCopied.label("\n  https://example.com/a  \nsecond line"))
    }

    private val item = CopiedText("text", now)
    private fun offer(enabled: Boolean = true, history: Boolean = true, tools: Boolean = true, busy: Boolean = false,
                      secure: Boolean = false) =
        JustCopied.offer(enabled, history, tools, busy, secure = { secure }, fresh = { item })

    @Test fun theChipTakesTheToolsPlaceOnlyWhileTheToolsWouldShow() {
        assertEquals(item, offer())
        assertNull(offer(busy = true))
        assertNull(offer(tools = false))
    }

    @Test fun neverInAPasswordField() = assertNull(offer(secure = true))

    @Test fun offTheChipNeverShows() {
        assertNull(offer(enabled = false))
        assertNull(offer(history = false))
    }

    @Test fun nothingIsReadWithTheLabOffOrWhileTheStripIsBusy() {
        var asked = 0
        JustCopied.offer(false, true, true, false, secure = { asked++; false }, fresh = { asked++; item })
        JustCopied.offer(true, false, true, false, secure = { asked++; false }, fresh = { asked++; item })
        JustCopied.offer(true, true, true, true, secure = { asked++; false }, fresh = { asked++; item })
        assertEquals(0, asked)
        // A password field reads the field only, never the kept texts.
        JustCopied.offer(true, true, true, false, secure = { asked++; true }, fresh = { asked++; item })
        assertEquals(1, asked)
    }
}
