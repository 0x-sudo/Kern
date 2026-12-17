package ly.anoma.hex

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import ly.anoma.hex.typing.Dictionary
import ly.anoma.hex.typing.DictionaryPacks
import org.junit.Assert.*
import org.junit.Test

class PackTest {
    @Test fun downloadsAreLimitedToGithubReleaseHosts() {
        assertTrue(allowedPackUrl(URL("https://github.com/0x-sudo/Kern/releases/download/packs-v1/de.zip")))
        assertTrue(allowedPackUrl(URL("https://release-assets.githubusercontent.com/download")))
        for (address in listOf("http://github.com", "https://evil.github.com", "https://github.com.example.org",
            "https://user@github.com", "https://github.com:9999", "file:///tmp/de.zip")) {
            assertFalse(address, allowedPackUrl(URL(address)))
        }
        assertEquals(10, packs.map { it.name }.distinct().size)
        assertEquals(11699227L, DictionaryPacks.catalog.sumOf { it.bytes })
    }

    @Test fun verifyBeforeExtractionAndKeepExistingPackOnFailure() {
        val dir = Files.createTempDirectory("dictionary").toFile()
        try {
            fun archive(vararg names: String) = ByteArrayOutputStream().also { bytes ->
                ZipOutputStream(bytes).use { zip ->
                    for (name in names) {
                        zip.putNextEntry(ZipEntry(name))
                        zip.write(name.toByteArray())
                        zip.closeEntry()
                    }
                }
            }.toByteArray()
            fun pin(data: ByteArray) = Dictionary("nb", data.size.toLong(),
                MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) })
            val target = File(dir, "installed")
            val valid = archive("nb.valid", "nb.hextm")
            val pack = pin(valid)
            DictionaryPacks.unpack(pack, valid.inputStream(), target)
            val damaged = valid.clone().apply { this[0] = 0 }
            for (invalid in listOf(damaged, archive("nb.valid"), archive("../escape", "nb.valid", "nb.hextm"))) {
                val spec = if (invalid === damaged) pack else pin(invalid)
                assertThrows(IllegalArgumentException::class.java) { DictionaryPacks.unpack(spec, invalid.inputStream(), target) }
                assertEquals("nb.valid", File(target, "nb.valid").readText())
                assertEquals(listOf("installed"), dir.list()!!.toList())
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
