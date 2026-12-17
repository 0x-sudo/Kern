package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceEditsTest {
    @Test fun repeatsAreAlternativesInDocumentOrder() {
        assertEquals(listOf("Thursday or Tuesday?", "Tuesday or Thursday?"),
            VoiceEdits.choices("Replace Tuesday with Thursday.", "Tuesday or Tuesday?"))
        assertEquals(listOf("Go ha", "Ha go"), VoiceEdits.choices("replace ha ha with go", "Ha ha ha"))
    }

    @Test fun matchesWholePhrasesAndPreservesTheUntouchedText() {
        assertEquals(listOf("PLANET; plan B; plan_a; planner"),
            VoiceEdits.choices("replace plan a with plan B", "PLANET; plan\tA; plan_a; planner"))
        assertEquals(listOf("Café, cafetería"),
            VoiceEdits.choices("replace école with café", "École, cafetería"))
        assertEquals(emptyList<String>(), VoiceEdits.choices("replace don with do", "don't"))
    }

    @Test fun quotedOperandsKeepLiteralSeparatorsAndPunctuation() {
        assertEquals(listOf("Stay."), VoiceEdits.choices("replace “go with me” with “Stay.”.", "Go with me"))
        assertEquals(listOf("Guests and staff"), VoiceEdits.choices("replace visitors with \"Guests and staff\"", "Visitors"))
        assertEquals(listOf("Price: $100"), VoiceEdits.choices("replace \"TBD\" with \"$100\"", "Price: TBD"))
    }

    @Test fun canDeleteTheTargetOrOfferEachNamedOccurrence() {
        assertEquals(listOf(""), VoiceEdits.choices("delete that.", "Selected text"))
        assertEquals(listOf("Tuesday"), VoiceEdits.choices("delete Thursday", "Tuesday Thursday"))
        assertEquals(listOf("Call or Tuesday.", "Call Tuesday or."), VoiceEdits.choices("delete Tuesday", "Call Tuesday or Tuesday."))
        assertEquals(listOf("See Friday."), VoiceEdits.choices("remove Tuesday", "See Tuesday Friday."))
    }

    @Test fun joinsCasesQuotesAndLists() {
        assertEquals(listOf("Get milk  and eggs"), VoiceEdits.choices("join lines", "Get milk  and\r\n \teggs"))
        assertEquals(listOf(" “Hello there”"), VoiceEdits.choices("capitalize", " “hello there”"))
        assertEquals(listOf("HELLO THERE"), VoiceEdits.choices("upper case", "Hello there"))
        assertEquals(listOf("hello there"), VoiceEdits.choices("lowercase", "Hello THERE"))
        assertEquals(listOf("“Hello there”"), VoiceEdits.choices("quote that", "Hello there"))
        assertEquals(listOf("- milk\n- eggs"), VoiceEdits.choices("make a list", "milk, eggs"))
        assertEquals(listOf("1. milk\n2. eggs"), VoiceEdits.choices("make a numbered list", "- milk\n\n• eggs"))
        assertEquals(emptyList<String>(), VoiceEdits.choices("make a list", "1,234"))
    }

    @Test fun rejectsUnknownUnchangedAndIncompleteCommands() {
        listOf("send it", "delete", "replace it with", "replace it with it", "join lines", "undo").forEach {
            assertEquals(it, emptyList<String>(), VoiceEdits.choices(it, "it"))
        }
        assertEquals(emptyList<String>(), VoiceEdits.choices("replace \"it with that", "it"))
        assertTrue(VoiceEdits.isUndo("Undo that!"))
        assertFalse(VoiceEdits.isUndo("Please undo all changes"))
    }
}
