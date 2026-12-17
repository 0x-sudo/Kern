package ly.anoma.hex.keyboard

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RewriteTest {
    private val expected = "900150983cd24fb0d6963f7d28e17f72" // MD5 must not be accepted.
    private val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test fun translationNamesTheTargetWithoutChangingTheSource() {
        assertEquals("Translate into Spanish: Ana has 24 books.\nSpanish:",
            rewritePrompt("Translate from English to Spanish.", "Ana has 24 books."))
        assertEquals("Translate into English: ¡Hola!\nEnglish:", rewritePrompt("Translate to English", "¡Hola!"))
        assertEquals("Task: Shorter\nText to edit:\nHi", rewritePrompt("Shorter", "Hi"))
    }

    @Test fun verifiedPackRequiresExactSizeAndSha256() {
        val accepted = ByteArrayOutputStream()
        assertTrue(copyVerifiedRewritePack("abc".byteInputStream(), accepted, 3, digest))
        assertEquals("abc", accepted.toString("UTF-8"))

        for (wrong in listOf("ab", "abcd", "abd", "")) {
            val staged = ByteArrayOutputStream()
            assertFalse(copyVerifiedRewritePack(wrong.byteInputStream(), staged, 3, digest))
            assertTrue(staged.size() <= 3)
        }
        assertFalse(copyVerifiedRewritePack("abc".byteInputStream(), ByteArrayOutputStream(), 3, expected))
    }

    @Test fun reviewFindsChangesToFactsIncludingDuplicateAmounts() {
        val source = "Ana won't charge €19,50 on 05/06/2026. See https://hex.example/a?x=1."
        val edited = "Mia will charge €18,50 on 05/07/2026. See https://hex.example/a?x=2."
        assertEquals(RewriteReview.Warning.entries.toSet(), RewriteReview.warnings(source, edited))
        assertEquals(setOf(RewriteReview.Warning.Numbers),
            RewriteReview.warnings("pay 120 twice: 120", "pay 120 twice"))
        assertEquals(emptySet<RewriteReview.Warning>(),
            RewriteReview.warnings("Ana: do not pay €19,50.", "Ana: never pay €19,50."))
    }

    @Test fun reviewDiffRetainsBothOriginalsAndIsolatesEdits() {
        val old = "Ana   paid 19."
        val new = "Ana paid 20."
        val (before, after) = RewriteReview.diff(old, new)
        assertEquals(old, before.joinToString("") { it.text })
        assertEquals(new, after.joinToString("") { it.text })
        assertEquals(listOf("19."), before.filter { it.changed }.map { it.text })
        assertEquals(listOf("20."), after.filter { it.changed }.map { it.text })
    }
}
