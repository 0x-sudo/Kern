package ly.anoma.hex.typing

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TypingAssetsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun aPrivatePackUsesOptionalSidecarsAndTheBundledSuggestionFilter() {
        val assets = File("src/main/assets/typing")
        val dir = temp.newFolder()
        val model = File(assets, "fr.hextm").copyTo(File(dir, "fr.hextm"))
        fun load() = File(assets, "never-suggest.tsv").bufferedReader().use { TypingModel.file(model, "fr", it) }

        val withoutSidecars = load()
        assertTrue(withoutSidecars.index("bonjour") >= 0)
        assertTrue(withoutSidecars.neverSuggest.blocks("merde", swears = false, previous = -1))
        assertFalse(withoutSidecars.validLiteral("aaaaah"))
        assertNull(withoutSidecars.capitals)

        File(assets, "fr.valid").copyTo(File(dir, "fr.valid"))
        File(assets, "fr.capitals").copyTo(File(dir, "fr.capitals"))
        val withSidecars = load()
        assertTrue(withSidecars.validLiteral("aaaaah"))
        assertEquals(100, withSidecars.capitals?.percent("aachen"))
    }

    /** TypingModel.asset maps every model file with openFd, which throws on a compressed asset, and the keyboard
     * then quietly types letters as tapped (#2998). Every file it maps must be stored uncompressed. */
    @Test fun everyMappedTypingFileIsStoredUncompressed() {
        val line = File("build.gradle.kts").readLines().single { "noCompress" in it }
        val stored = Regex("\"([a-z0-9]+)\"").findAll(line).map { it.groupValues[1] }.toSet()
        val read = setOf("never-suggest.tsv", "SHA256SUMS") // Streamed with open(), or not read at all.
        val mapped = File("src/main/assets/typing").listFiles().orEmpty().map { it.name }.filter { it !in read }
        assertTrue(mapped.isNotEmpty())
        for (name in mapped) assertTrue("$name would be compressed; add its extension to noCompress",
            name.substringAfterLast('.') in stored)
    }
}
