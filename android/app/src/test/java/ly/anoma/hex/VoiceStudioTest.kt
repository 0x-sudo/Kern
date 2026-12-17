package ly.anoma.hex

import ly.anoma.hex.speech.DictationLanguage
import ly.anoma.hex.speech.Engine
import ly.anoma.hex.speech.SpeechOptions
import ly.anoma.hex.speech.SpokenText
import ly.anoma.hex.speech.Style
import ly.anoma.hex.speech.WordReplacements
import ly.anoma.hex.speech.engineFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceStudioTest {
    private val options = SpeechOptions(Style.Casual, DictationLanguage.English, clean = false, translate = false)

    @Test fun stylesProduceDifferentFormattingAndDefaultPreservesExistingOptions() {
        assertEquals(options, VoiceFormat().options(options))
        assertEquals("I need npm.", SpokenText.format("i need npm", VoiceFormat(VoiceStyle.Professional).options(options)))
        assertEquals("npm install --save-dev", SpokenText.format("npm install --save-dev", VoiceFormat(VoiceStyle.Developer).options(options)))
        assertEquals("- Call Mia\n- Email Dan", SpokenText.format("call Mia. email Dan.",
            VoiceFormat(VoiceStyle.Meeting).options(options)))
        assertEquals("Call Mia.", SpokenText.format("call Mia", VoiceFormat(VoiceStyle.Custom, customPolish = true).options(options)))
        assertEquals("call Mia", SpokenText.format("call Mia", VoiceFormat(VoiceStyle.Custom).options(options)))
    }

    @Test fun pronunciationCardRoundTripsAndOnlyRewritesMatchingPhrases() {
        val card = WordReplacements.cleaned("post gres", "PostgreSQL")
        assertNull(WordReplacements.problem(card, emptyList()))
        val cards = WordReplacements.decode(WordReplacements.encode(listOf(card)))
        assertEquals(listOf(card), cards)
        assertEquals("PostgreSQL and post greeting", WordReplacements.apply(cards, "post gres and post greeting"))
        assertEquals(WordReplacements.Problem.Duplicate, WordReplacements.problem(card, cards))
    }

    @Test fun expandedTranslationUsesWhisperOnlyForASingleNonEnglishSource() {
        val french = DictationLanguage.French
        val english = DictationLanguage.English
        assertTrue(voiceStudioCanTranslate(french, emptyList()))
        assertTrue(voiceStudioCanTranslate(french, listOf(french)))
        assertFalse(voiceStudioCanTranslate(french, listOf(french, english)))
        assertFalse(voiceStudioCanTranslate(english, listOf(english)))
        assertFalse(voiceStudioCanTranslate(french, listOf(english)))
        val translated = options.copy(spoken = french, translate = true, studioTranslation = true, fastEnglish = true)
        assertEquals(Engine.Standard, engineFor(translated))
        assertTrue(translated.writtenIn(french).translate)
        assertFalse(translated.writtenIn(english).translate)
        assertFalse(translated.copy(studioTranslation = false).writtenIn(french).translate)
    }
}
