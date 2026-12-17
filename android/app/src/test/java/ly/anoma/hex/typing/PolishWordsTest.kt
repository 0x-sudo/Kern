package ly.anoma.hex.typing

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolishWordsTest {
    @Test fun matchesOmittedMarksButKeepsMarksAlreadyTyped() {
        val words = PolishWords(listOf("żółw", "źle", "żle", "mały", "małą", "mala", "będę"))

        assertEquals(listOf("żółw"), words.suggest("zolw"))
        assertEquals(listOf("żółw"), words.suggest("żolw"))
        assertEquals(listOf("ŻÓŁW"), words.suggest("ZOLW"))
        assertEquals(listOf("Żółw"), words.suggest("Z\u0307olw"))
        assertEquals(listOf("MaŁy", "MaŁą"), words.suggest("MaŁ"))
        assertEquals(listOf("będę"), words.suggest("bede"))
        assertEquals(listOf("źle"), words.suggest("źl"))
        assertEquals(emptyList<String>(), words.suggest("źolw"))
        assertEquals(emptyList<String>(), words.suggest("żółw"))
        assertEquals(emptyList<String>(), words.suggest("zotl"))
    }

    @Test fun keepsRankAndReturnsOnlyTwoNearbyCompletions() {
        val words = PolishWords(listOf("małopolskiego", "mała", "mały", "malowanie", "malina"))

        assertEquals(listOf("mała", "mały"), words.suggest("ma"))
        assertEquals(listOf("mała", "mały"), words.suggest("mał"))
        assertEquals(listOf("malowanie"), words.suggest("malo"))
        for (input in listOf("", "m", "éx", "@ma", "ma2", "ma ła", "кот", "a".repeat(33))) {
            assertTrue(input, words.suggest(input).isEmpty())
        }
    }

    @Test fun bundledWordsOfferEverydayPolish() {
        val ranked = File("src/main/assets/${PolishWords.ASSET}").readLines()
        assertEquals(32_768, ranked.size)
        assertEquals(ranked.size, ranked.toSet().size)
        val word = Regex("[a-ząćęłńóśźż]{1,32}")
        assertTrue(ranked.all(word::matches))
        assertFalse(listOf("sie", "bedzie", "kurwa", "kurwy", "fuck").any { it in ranked })

        val words = PolishWords(ranked)
        for ((input, expected) in mapOf(
            "zolw" to "żółw", "szkoly" to "szkoły", "dzieku" to "dziękuję",
            "wiedzia" to "wiedział", "moze" to "może", "bede" to "będę", "postowac" to "postować",
        )) {
            assertTrue("$input: ${words.suggest(input)}", expected in words.suggest(input))
        }
    }
}
