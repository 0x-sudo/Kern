package ly.anoma.hex.speech

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LongSpeechTest {
    private val block = 640
    private val voiced = ShortArray(block) { 1000 }
    private val quiet = ShortArray(block)
    private val english = DictationLanguage.English
    private val spanish = DictationLanguage.Spanish
    private val french = DictationLanguage.French
    private val options = SpeechOptions(Style.Verbatim, english, clean = false, translate = false,
        fastEnglish = true, learnFixes = true, vocabulary = listOf("iPhone"),
        candidates = listOf(english, spanish, french))

    @Test fun pauseCutsOnePhraseAndDoesNotEndDictation() {
        val chunks = LongSpeechChunks()
        repeat(40) { assertNull(chunks.append(voiced, block, voiced = true)) }
        repeat(16) { assertNull(chunks.append(quiet, block, voiced = false)) }
        val first = checkNotNull(chunks.append(quiet, block, voiced = false))
        assertEquals((40 * block) + 8000, first.samples)
        assertFalse(first.continued)
        repeat(400) { assertNull(chunks.append(quiet, block, voiced = false)) }
        repeat(10) { assertNull(chunks.append(voiced, block, voiced = true)) }
        assertNotNull(chunks.finish())
    }

    @Test fun forcedCutKeepsBoundedAudioAndCarriesTheExactTail() {
        val chunks = LongSpeechChunks()
        repeat(299) { assertNull(chunks.append(voiced, block, voiced = true)) }
        val lastBlock = ShortArray(block) { 2000 }
        val first = checkNotNull(chunks.append(lastBlock, block, voiced = true))
        assertEquals(12 * 16_000, first.samples)
        repeat(285) { i ->
            val next = chunks.append(voiced, block, voiced = true)
            if (i < 284) assertNull(next)
            else {
                val second = checkNotNull(next)
                assertTrue(second.continued)
                assertEquals(first.samples, second.samples)
                assertArrayEquals(first.pcm.takeLast(9600).toShortArray(), second.pcm.copyOf(9600))
            }
        }
        assertNull(chunks.finish())
    }

    @Test fun aBriefSpokenTailAfterAForcedCutIsKeptButOverlapAloneIsNot() {
        fun afterCut() = LongSpeechChunks().also { chunks ->
            repeat(300) { chunks.append(voiced, block, voiced = true) }
        }
        val quietEnd = afterCut()
        repeat(20) { assertNull(quietEnd.append(quiet, block, voiced = false)) }
        assertNull(quietEnd.finish())

        val briefEnd = afterCut()
        briefEnd.append(voiced, block, voiced = true)
        val tail = checkNotNull(briefEnd.finish())
        assertTrue(tail.continued)
        assertEquals(9600 + block, tail.samples)
    }

    @Test fun neverDecodesSilenceOrAClick() {
        val chunks = LongSpeechChunks()
        repeat(298) { assertNull(chunks.append(quiet, block, voiced = false)) }
        repeat(2) { assertNull(chunks.append(voiced, block, voiced = true)) }
        assertNull(chunks.finish())
    }

    @Test fun automaticReconsidersOnlyChosenLanguagesAtAPhraseBoundary() {
        val translated = options.copy(translate = true)
        val phrase = phraseOptions(translated, french, continued = false)
        assertEquals(listOf(french, english, spanish), phrase.languages)
        assertTrue(phrase.translate)
        assertEquals(listOf("iPhone"), phrase.recognitionHints)
        val continued = phraseOptions(translated, english, continued = true)
        assertEquals(listOf(english), continued.languages)
        assertFalse(continued.translate)
        assertEquals(Engine.Standard, engineFor(continued))
        assertTrue(phraseOptions(translated, spanish, continued = true).translate)
        assertEquals(options, phraseOptions(options, DictationLanguage.German, continued = false))
        val manual = options.copy(candidates = emptyList())
        assertEquals(manual, phraseOptions(manual, spanish, continued = false))
    }

    @Test fun onlyForcedSeamsDeduplicateAndMixedTextStaysInOrder() {
        val draft = LongSpeechTranscript(options)
        draft.add("Please check the inbox", options, continued = false)
        draft.add("the inbox again", options, continued = true)
        val inSpanish = options.writtenIn(spanish)
        draft.add("Abre el mapa", inSpanish, continued = false)
        draft.add("el mapa del centro", inSpanish, continued = false)
        val result = checkNotNull(draft.result())
        assertEquals("Please check the inbox again Abre el mapa el mapa del centro", result.text)
        assertEquals(result.text, result.heard)
        assertEquals(english, result.options.spoken)
        assertFalse(result.options.learnFixes)
        assertEquals("yes please", withoutSpeechOverlap("say yes", "yes please"))
        assertEquals("continues", withoutSpeechOverlap("Check Hex Today.", "hex today continues"))
    }

    @Test fun failedChunkDoesNotJoinAPhraseToStaleOverlap() {
        val draft = LongSpeechTranscript(options)
        draft.add("Check the inbox", options, continued = false)
        draft.add("", options, continued = true)
        assertEquals(options.languages, draft.options(continued = true).languages)
        draft.add("the inbox is full", options, continued = true)
        val result = checkNotNull(draft.result())
        assertEquals("Check the inbox the inbox is full", result.heard)
        assertTrue(result.options.learnFixes)
    }

    @Test fun sharedVocabularyKeepsTheSameSpellingAfterASwitch() {
        val draft = LongSpeechTranscript(options)
        draft.add("I took my Iphone", options, continued = false)
        draft.add("Traje mi IPHONE", options.writtenIn(spanish), continued = false)
        val result = checkNotNull(draft.result())
        assertEquals("I took my iPhone Traje mi iPhone", result.text)
        assertEquals("I took my Iphone Traje mi IPHONE", result.heard)
    }

    @Test fun bufferBudgetStopsBeforeTakingMoreAndCanBeReused() {
        val slots = LongSpeechSlots()
        repeat(4) { assertTrue(slots.reserve()) }
        assertFalse(slots.reserve())
        slots.release()
        assertTrue(slots.reserve())
        assertFalse(slots.reserve())
    }
}
