package ly.anoma.hex.speech

import java.io.RandomAccessFile
import ly.anoma.hex.speech.ModelStore.Problem
import ly.anoma.hex.speech.ModelStore.State
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelStoreTest {
    @get:Rule val files = TemporaryFolder()
    private val good = "GGUFtrusted".encodeToByteArray()
    private val store = ModelStore("test", good.size.toLong(),
        "7bcec9a7cf8a8556de07619e6c365766a457120a54cf0b6939dc7ae6ce843b57", "test.gguf", "GGUF")

    @Test fun permissionGateOnlyCountsActiveFilesOfThePinnedLength() {
        val dir = files.newFolder()
        assertFalse(ModelStore.hasVoiceIn(dir))
        for (pack in listOf(ModelStore.tiny, ModelStore.small, ModelStore.english)) {
            val active = dir.resolve(pack.fileName)
            active.writeText("invalid model")
            assertFalse(ModelStore.hasVoiceIn(dir))
            RandomAccessFile(active, "rw").use { it.setLength(pack.size) }
            // Even with an invalid header, the permission gate only reads file metadata.
            assertTrue(ModelStore.hasVoiceIn(dir))
            assertEquals(pack != ModelStore.english, ModelStore.hasVoiceIn(dir, fasterEnglish = false))
            assertNull(pack.rollbackIn(dir))
            assertFalse(ModelStore.hasVoiceIn(dir))
            assertNull(pack.deleteIn(dir))
        }
    }

    @Test fun tinyImportRejectsWrongBytesBeforeOpeningTheModel() {
        assertEquals("ggml-tiny-q5_1.bin", ModelStore.tiny.sourceName)
        assertEquals(32_152_673L, ModelStore.tiny.size)
        val dir = files.newFolder()
        assertEquals(Problem.Size, ModelStore.tiny.importIn(dir, { "lmgg".byteInputStream() }) {
            error("must not open native model")
        })
        assertFalse(ModelStore.hasVoiceIn(dir))
        assertEquals(0L, ModelStore.tiny.storageBytesIn(dir))
    }

    @Test fun checksPinnedBytesBeforeTryingTheModel() {
        val dir = files.newFolder()
        val wrong = listOf("RIFFtrusted" to Problem.Format, "GGUFshort" to Problem.Size,
            "GGUFoversized" to Problem.Size, "GGUFuntrust" to Problem.Digest)
        for ((bytes, expected) in wrong) {
            assertEquals(expected, store.importIn(dir, { bytes.byteInputStream() }) { error("must not open native model") })
            assertEquals(0L, store.storageBytesIn(dir))
            assertEquals(State.Available, store.state.value)
        }
    }

    @Test fun priorPackSurvivesFailedImportAndRemainsActiveDuringTheTestPhrase() {
        val dir = files.newFolder()
        assertNull(store.importIn(dir, { good.inputStream() }) {
            assertNull(store.installedIn(dir))
            true
        })
        val active = store.installedIn(dir)!!
        assertEquals(Problem.Check, store.importIn(dir, { good.inputStream() }) { staged ->
            assertNotEquals(active, staged)
            assertArrayEquals(good, active.readBytes())
            assertEquals(Problem.Busy, store.deleteIn(dir))
            false
        })
        assertArrayEquals(good, active.readBytes())
        assertEquals(good.size.toLong(), store.storageBytesIn(dir))
        assertEquals(State.Ready, store.state.value)
    }

    @Test fun rollbackRetainsThePackAndFailedReactivationLeavesItInactive() {
        val dir = files.newFolder()
        assertNull(store.importIn(dir, { good.inputStream() }) { true })
        assertNull(store.rollbackIn(dir))
        assertEquals(State.Inactive, store.state.value)
        assertNull(store.verifiedIn(dir))
        assertEquals(good.size.toLong(), store.storageBytesIn(dir))
        assertEquals(Problem.Check, store.restoreIn(dir) { false })
        assertEquals(State.Inactive, store.state.value)
        assertNull(store.restoreIn(dir) { true })
        assertArrayEquals(good, store.verifiedIn(dir)!!.readBytes())
        assertNull(store.deleteIn(dir))
        assertEquals(State.Available, store.state.value)
        assertEquals(0L, store.storageBytesIn(dir))
    }

    @Test fun aLegacyFileWithTheRightSizeButWrongDigestNeverReachesNativeCode() {
        val dir = files.newFolder()
        val active = dir.resolve(store.fileName)
        active.writeText("GGUFuntrust")
        assertNotNull(store.installedIn(dir))
        assertNull(store.verifiedIn(dir))
        assertFalse(active.exists())
    }

    @Test fun testPhraseToleratesPunctuationAndCaseButRejectsUnrelatedSpeech() {
        assertTrue(packPhraseMatches("Ask not what your COUNTRY can do for you."))
        assertFalse(packPhraseMatches("Ask not what your city can do for you."))
    }
}
