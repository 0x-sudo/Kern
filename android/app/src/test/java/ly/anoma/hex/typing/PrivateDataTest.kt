package ly.anoma.hex.typing

import ly.anoma.hex.keyboard.ClipboardPersistence
import ly.anoma.hex.keyboard.ClipboardRules
import ly.anoma.hex.keyboard.Shelf
import java.io.File
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrivateDataTest {
    @Test fun privateDictionaryEntriesKeepShortcutPhrasesAndNormalizeLookupKeys() {
        val entry = PersonalDictionary.entry(" Let’s talk.\nTomorrow? ", " LT ", "en_US")
        assertEquals(DictionaryEntry("Let’s talk.\nTomorrow?", "lt", "en"), entry)
        assertNull(PersonalDictionary.entry("Let’s talk.", ""))
        assertNull(PersonalDictionary.entry("Phrase", "two words"))
        assertNull(PersonalDictionary.entry("Phrase", "x".repeat(65)))
        assertEquals("don't", PersonalDictionary.entry("don’t", "")?.word)
        assertNotEquals(PersonalDictionary.entry("GitHub", "")?.key,
            PersonalDictionary.entry("Open a GitHub issue", "github")?.key)
    }

    @Test fun clipboardPersistenceCoalescesPerProfileAndNeverLosesAnotherProfilesErase() {
        val queue = ArrayDeque<Runnable>()
        val events = mutableListOf<String>()
        val chat = File("chat.json")
        val work = File("work.json")
        val persistence = ClipboardPersistence<String>(
            Executor { queue.addLast(it) },
            write = { file, value -> events.add("${file.name}:$value") },
            remove = { events.add("${it.name}:erased") },
        )

        persistence.save(chat, "one")
        persistence.save(work, "two")
        persistence.delete(chat)
        persistence.save(work, "three")
        queue.removeFirst().run()

        assertEquals(listOf("chat.json:erased", "work.json:three"), events)
    }

    @Test fun shelfMovesAnExistingItemToTheTopAndBoundsTheSession() {
        val entries = List(ClipboardRules.RECENT) { "item $it" }
        val repeated = Shelf.insert(entries, entries.last())
        assertEquals(listOf(entries.last()) + entries.dropLast(1), repeated)
        assertEquals(listOf("new") + entries.dropLast(1), Shelf.insert(entries, "new"))
    }
}
