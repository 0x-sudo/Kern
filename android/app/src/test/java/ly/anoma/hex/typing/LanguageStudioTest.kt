package ly.anoma.hex.typing

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class LanguageStudioTest {
    @Test fun contextAcceptsOnlyCompletedStandaloneWords() {
        assertEquals("there", standaloneWord("hello there "))
        assertNull(standaloneWord("https://example.com/path "))
        assertNull(standaloneWord("hello @name "))
        assertNull(standaloneWord("a@company.com "))
        assertNull(standaloneWord("unfinished"))
    }

    private fun model(language: String) = TypingModel.file(File("src/main/assets/typing/$language.hextm"), language)

    @Test fun secondaryUsesTheSelectedDictionaryAndCanRestoreAccents() {
        val spanish = model("es").secondaryWords(8192, setOf("agua"))
        val words = SecondaryWords(spanish)
        assertTrue("Mañana" in words.suggest("manan", "Manan"))
        assertFalse(spanish.any { it.text == "agua" })
        assertTrue(model("en").secondaryWords(8192, emptySet()).none { it.text == "fuck" })
        val fixture = listOf("he", "hey", "hero").map { TypingModel.SecondaryWord(it, 0) }
        assertEquals(listOf("hey", "hero"), SecondaryWords(fixture).suggest("he", "he"))
    }

    @Test fun contextCanRerankOnlyMatchingSecondaryWordsAndIsOffByDefault() {
        assertFalse(ExtraWords.Settings().contextRerank)
        val english = model("en")
        val words = SecondaryWords(english.secondaryWords(8192, emptySet()))
        val scores = english.contextCosts("united") { false }

        assertEquals("State", words.suggest("sta", "Sta").first())
        assertEquals("States", words.suggest("sta", "Sta", scores).first())
        assertTrue(words.suggest("sta", "Sta", scores).all { it.startsWith("Sta") })
        assertTrue(scores.size <= 128)
        assertTrue(english.contextCosts("united") { true }.isEmpty())
        assertFalse(english.contextCosts("blow") { false }.containsKey("job"))
    }

    @Test fun scorerReturnsFallbackUntilReadyAndDiscardsStaleOrShieldedWork() {
        val english = model("en")
        val queue = ArrayDeque<Runnable>()
        var allowed = false
        val scorer = ContextScorer(queue::addLast) { allowed }

        assertTrue(scorer.costs(english, "united").isEmpty())
        assertTrue(queue.isEmpty())
        allowed = true
        assertTrue(scorer.costs(english, "someone@example.com").isEmpty())
        assertTrue(queue.isEmpty())
        assertTrue(scorer.costs(english, "united").isEmpty())
        assertTrue(scorer.costs(english, "new").isEmpty())
        assertEquals(1, queue.size)
        queue.removeFirst().run()
        assertTrue(scorer.costs(english, "NEW").containsKey("york"))

        scorer.costs(english, "united")
        allowed = false
        queue.removeFirst().run()
        assertTrue(scorer.costs(english, "united").isEmpty())
        assertTrue(queue.isEmpty())
        allowed = true
        assertTrue(scorer.costs(english, "united").isEmpty())
        scorer.clear()
        queue.removeFirst().run()
        assertTrue(scorer.costs(english, "united").isEmpty())
        queue.removeFirst().run()
        assertTrue(scorer.costs(english, "united").containsKey("states"))
    }

    @Test fun aliasesAreSpecificToTheSelectedScriptAndUnknownWordsStayLiteral() {
        val hindi = Romanized.aliases("hi")
        assertEquals("नमस्ते", hindi["namaste"])
        assertNull(hindi["nomoshkar"])
        assertNull(hindi["namast"])
        assertEquals("নমস্কার", Romanized.aliases("bn")["nomoshkar"])
        assertEquals("привет", Romanized.aliases("ru")["privet"])
        assertTrue(Romanized.aliases("").isEmpty())
    }

    @Test fun combiningMarksRemainPartOfTheWord() {
        for (text in listOf("नमस्ते", "বাড়ি", "abcनमस्ते", "שמָ")) {
            assertEquals(text, TypingWord.currentToken("test $text"))
            assertEquals(text, TypingWord.previousWord("test $text "))
            assertTrue(TypingWord.endsBareWord(text))
            assertNull(TypingWord.currentToken("@$text"))
        }
        assertEquals("नमस्", TypingWord.currentToken("नमस्"))
        assertNull(TypingWord.currentToken("\uFE0F"))
        assertEquals("key", TypingWord.currentToken("☀️key"))
    }

    @Test fun privateNamesAreExplicitAndBlockedWordsCannotReenterThroughTheModel() {
        val name = "Zaqir"
        val grid = KeyGrid(buildMap {
            for ((y, row) in listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").withIndex())
                for ((x, key) in row.withIndex()) put(key, KeyPoint(x + y * .35, y.toDouble()))
        }, 1.0, 1.0)
        val decoder = SwipeDecoder(model("en"))
        fun read(word: String, index: PrivateSwipeIndex): List<SwipeDecoder.Candidate> {
            val points = word.lowercase().map { grid.centres.getValue(it) }
            return decoder.read(points.map { it.x }.toDoubleArray(), points.map { it.y }.toDoubleArray(),
                null, points.size, grid, null, privateWords = index).candidates
        }

        assertFalse(read(name, PrivateSwipeIndex.Empty).any { it.privateName })
        val approved = PrivateSwipeIndex(setOf(name))
        assertTrue(read(name, approved).any { it.privateName && it.text == name })
        val blocked = PrivateSwipeIndex(setOf(name), setOf("zaqir", "HELLO"))
        assertFalse(read(name, blocked).any { it.privateName })
        assertEquals("hello", read("hello", approved).first().text)
        assertFalse(read("hello", blocked).any { it.text == "hello" })
        assertFalse(read("nigger", PrivateSwipeIndex(setOf("Nigger"))).any { it.privateName })
    }

    @Test fun privateIndexAcceptsOneLatinWordAndNormalizesItsPath() {
        assertEquals("D’Arcy", PrivateSwipeIndex.word(" D’Arcy "))
        assertEquals("darcy", PrivateSwipeIndex(setOf("D’Arcy")).names.single().path)
        for (text in listOf("Alex Kim", "acct42", "'Alex", "A''lex", "नमस्ते", "é".repeat(65))) {
            assertNull(text, PrivateSwipeIndex.word(text))
        }
    }
}
