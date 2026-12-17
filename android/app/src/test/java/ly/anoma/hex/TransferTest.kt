package ly.anoma.hex

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import ly.anoma.hex.keyboard.LayoutFile
import ly.anoma.hex.keyboard.LayoutPreset
import ly.anoma.hex.keyboard.SolarStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferTest {
    private val password = "eleven rivers and a bridge".toCharArray()

    @Test fun backupUsesRandomEnvelopesAndAuthenticatesCiphertextAndHeader() {
        val backup = TransferFile(TransferKind.Backup, mapOf(
            "typing/layout" to null, "typing/swipe" to false, "typing/holdDelayCustom" to 390,
            "speech/vocabularyTerms" to "Río Colorado\nHex Studio",
        ))
        val wire = TransferCodec.seal(backup, password)
        assertEquals(backup, TransferCodec.open(wire, password))
        assertFalse(wire.contentEquals(TransferCodec.seal(backup, password)))
        assertFalse(wire.decodeToString().contains("Río Colorado"))
        rejected(TransferProblem.Password) { TransferCodec.open(wire, "a different long password".toCharArray()) }
        rejected(TransferProblem.Password) { TransferCodec.open(flipped(wire, 9), password) }
        rejected(TransferProblem.Password) { TransferCodec.open(flipped(wire, wire.lastIndex), password) }
        rejected(TransferProblem.Version) { TransferCodec.open(flipped(wire, 8), password) }
        rejected(TransferProblem.Format) { TransferCodec.open(wire.copyOf(12), password) }
    }

    @Test fun oversizedDocumentIsRefusedOnRead() {
        val oversized = ByteArray(TransferCodec.MAX_BYTES + 1)
        rejected(TransferProblem.TooLarge) { TransferCodec.read(ByteArrayInputStream(oversized)) }
        assertEquals(TransferCodec.MAX_BYTES,
            TransferCodec.read(ByteArrayInputStream(oversized, 0, TransferCodec.MAX_BYTES)).size)
    }

    @Test fun schemaRejectsUnknownFieldsAndUnsafePackValues() {
        val pack = TransferFile(TransferKind.Pack, mapOf("typing/layout" to "en", "typing/keyColor" to "forest",
            "typing/voiceButton" to false, "typing/appFont" to "GoogleSansFlex"))
        assertEquals(pack, TransferCodec.unpack(TransferCodec.pack(pack)))
        listOf(
            "speech/signatureText" to "Private",
            "typing/clipboardHistory" to true,
            "typing/profile.app.com.example" to "Work",
            "typing/layout" to "../payload",
            "typing/keyColor" to "file:///payload",
            "typing/holdDelayCustom" to Int.MAX_VALUE,
            "typing/numberRow" to "true",
            "typing/voiceButton" to 1,
            "typing/appFont" to "../font.ttf",
        ).forEach { entry ->
            rejected(TransferProblem.Format) { TransferCodec.pack(pack.copy(values = mapOf(entry))) }
        }
        rejected(TransferProblem.Format) {
            TransferCodec.pack(TransferFile(TransferKind.Backup, mapOf("speech/wordReplacements" to "bogus")))
        }
    }

    @Test fun parserRejectsDuplicateFieldsTruncatedStringsAndTrailingData() {
        val duplicate = payload {
            writeByte(2)
            writeShort(2)
            repeat(2) {
                writeUTF("typing/layout")
                writeByte(0)
            }
        }
        val truncated = payload {
            writeByte(2)
            writeShort(1)
            writeUTF("typing/layout")
            writeByte(4)
            writeInt(Int.MAX_VALUE)
        }
        val invalidUtf8 = payload {
            writeByte(2)
            writeShort(1)
            writeUTF("typing/layout")
            writeByte(4)
            writeInt(2)
            writeByte(0xc0)
            writeByte(0xaf)
        }
        val valid = TransferCodec.pack(TransferFile(TransferKind.Pack, mapOf("typing/layout" to "en")))
        for (invalid in listOf(duplicate, truncated, invalidUtf8, valid + 0.toByte()))
            rejected(TransferProblem.Format) { TransferCodec.unpack(invalid) }
    }

    @Test fun exportOptInAndPackScopeNeverCopyUnknownKeys() {
        val state = MemoryPreferences()
        state.store("typing").putAll(mapOf("layout" to "fr", "clipboardHistory" to true, "profile.app.some.app" to "Work"))
        state.store("speech")["vocabularyTerms"] = "Private Words"
        state.store("voice_studio")["Work/cards"] = "acme\tAcme"
        val normal = state.repo.capture(TransferKind.Backup, personal = false)
        val personal = state.repo.capture(TransferKind.Backup, personal = true)
        val pack = state.repo.capture(TransferKind.Pack, personal = true)
        assertEquals("fr", normal.values["typing/layout"])
        assertFalse("speech/vocabularyTerms" in normal.values)
        assertFalse("voice_studio/Work/cards" in normal.values)
        assertEquals("Private Words", personal.values["speech/vocabularyTerms"])
        assertEquals("acme\tAcme", personal.values["voice_studio/Work/cards"])
        assertFalse("typing/clipboardHistory" in personal.values)
        assertFalse(personal.values.keys.any { it.startsWith("typing/profile.app.") })
        assertTrue(pack.values.keys.all { transferFields.getValue(it).pack })
        assertFalse("speech/vocabularyTerms" in pack.values)
    }

    @Test fun previewDoesNotWriteAndUndoRestoresAbsenceWithoutRevertingSkippedKeys() {
        val state = MemoryPreferences()
        state.store("typing")["layout"] = "fr"
        val source = TransferFile(TransferKind.Backup, mapOf(
            "typing/layout" to "en", "typing/autocorrect" to false, "speech/clean" to false,
        ))
        val changes = state.repo.preview(source)
        assertEquals(mapOf("layout" to "fr"), state.store("typing"))
        val selected = changes.filter { it.field.key != "layout" }
        assertEquals(TransferWrite.Saved, state.repo.apply(selected))
        assertEquals(mapOf("layout" to "fr", "autocorrect" to false), state.store("typing"))
        assertEquals(false, state.store("speech")["clean"])
        state.store("typing")["layout"] = "de"
        assertEquals(TransferWrite.Saved, state.repo.apply(selected.map(TransferChange::reverse)))
        assertEquals(mapOf("layout" to "de"), state.store("typing"))
        assertFalse(state.store("speech").containsKey("clean"))
    }

    @Test fun staleApplyAndUndoDoNotOverwriteThePersonsEdits() {
        val state = MemoryPreferences()
        val source = TransferFile(TransferKind.Pack, mapOf("typing/layout" to "en", "typing/keyColor" to "forest"))
        val preview = state.repo.preview(source)
        state.store("typing")["layout"] = "de"
        assertEquals(TransferWrite.Stale, state.repo.apply(preview))
        assertFalse(state.store("typing").containsKey("keyColor"))
        val fresh = state.repo.preview(source)
        assertEquals(TransferWrite.Saved, state.repo.apply(fresh))
        state.store("typing")["layout"] = "fr"
        assertEquals(TransferWrite.Stale, state.repo.apply(fresh.map(TransferChange::reverse)))
        assertEquals("fr", state.store("typing")["layout"])
        assertEquals("forest", state.store("typing")["keyColor"])
    }

    @Test fun aFailedCommitCompensatesBothStoresAndKeepsUnrelatedSettings() {
        val state = MemoryPreferences()
        state.store("typing")["layout"] = "fr"
        state.store("typing")["clipboardHistory"] = true
        state.store("speech")["wordsUndo"] = "old undo"
        state.store("speech")["wordsImports"] = 2
        state.failNext = "speech"
        val preview = state.repo.preview(TransferFile(TransferKind.Backup,
            mapOf("typing/layout" to "de", "speech/vocabularyTerms" to "New Terms")))
        assertEquals(TransferWrite.RolledBack, state.repo.apply(preview))
        assertEquals(mapOf("layout" to "fr", "clipboardHistory" to true), state.store("typing"))
        assertEquals(mapOf("wordsUndo" to "old undo", "wordsImports" to 2), state.store("speech"))

        assertEquals(TransferWrite.Saved, state.repo.apply(preview))
        assertEquals(3, state.store("speech")["wordsImports"])
        assertFalse(state.store("speech").containsKey("wordsUndo"))
        assertEquals(TransferWrite.Saved, state.repo.apply(preview.map(TransferChange::reverse)))
        assertEquals(4, state.store("speech")["wordsImports"])
        assertFalse(state.store("speech").containsKey("vocabularyTerms"))
    }

    @Test fun customDesignsAreOnlyInOptedInPacksAndDoNotResetMissingProfiles() {
        val state = MemoryPreferences()
        val layout = LayoutFile.encode(LayoutPreset.Colemak.layout())
        state.store("key_layout")["Work"] = layout
        state.store("keyboard_studio")["Work"] = customTheme
        val optOut = state.repo.capture(TransferKind.Pack, personal = false)
        val pack = state.repo.capture(TransferKind.Pack, personal = false, custom = true)
        val backup = state.repo.capture(TransferKind.Backup, personal = true, custom = true)
        assertFalse("key_layout/Work" in optOut.values)
        assertFalse("keyboard_studio/Work" in optOut.values)
        assertFalse("key_layout/Work" in backup.values)
        assertFalse("keyboard_studio/Work" in backup.values)
        assertFalse("key_layout/Chat" in pack.values)
        assertEquals(layout, pack.values["key_layout/Work"])
        assertEquals(customTheme, pack.values["keyboard_studio/Work"])
        assertEquals(pack, TransferCodec.unpack(TransferCodec.pack(pack)))
        rejected(TransferProblem.Format) {
            TransferCodec.pack(TransferFile(TransferKind.Pack, mapOf("key_layout/Work" to null)))
        }
        rejected(TransferProblem.Format) {
            TransferCodec.pack(TransferFile(TransferKind.Backup, mapOf("key_layout/Work" to layout)))
        }
    }

    @Test fun customDesignSchemaRejectsUnknownOptionsAndExecutableFields() {
        val layout = LayoutFile.encode(LayoutPreset.Qwerty.layout())
        val corruptions = listOf(
            "key_layout/Chat" to layout.replace("\"rows\":", "\"run\":\"any command\",\"rows\":"),
            "key_layout/Chat" to layout.replace("\"width\":100", "\"width\":999"),
            "key_layout/unknown" to layout,
            "keyboard_studio/Work" to customTheme.replace("\"radius\":8", "\"radius\":999"),
            "keyboard_studio/Work" to customTheme.replace("\"radius\":8", "\"radius\":8,\"wallpaperFile\":\"file:///tmp/payload\""),
            "keyboard_studio/Work" to customTheme.replace("\"radius\":8", "\"radius\":8,\"radius\":10"),
            "keyboard_studio/Work" to customTheme.replace("#000000", "file://a"),
            "keyboard_studio/Work" to customTheme.replace("\"enabled\":true", "\"enabled\":\"true\""),
        )
        for (entry in corruptions) rejected(TransferProblem.Format) {
            TransferCodec.pack(TransferFile(TransferKind.Pack, mapOf(entry)))
        }
    }

    @Test fun customPreviewAndRollbackKeepPreviousDesignsAndUnselectedProfiles() {
        val state = MemoryPreferences()
        val oldLayout = LayoutFile.encode(LayoutPreset.Qwerty.layout())
        val newLayout = LayoutFile.encode(LayoutPreset.Dvorak.layout())
        state.store("key_layout").putAll(mapOf("Chat" to oldLayout, "Work" to newLayout))
        val pack = TransferFile(TransferKind.Pack, mapOf("key_layout/Chat" to newLayout, "keyboard_studio/Chat" to customTheme))
        val preview = state.repo.preview(pack)
        assertEquals(oldLayout, preview.first().before)
        assertEquals(newLayout, preview.first().after)
        state.failNext = "keyboard_studio"
        assertEquals(TransferWrite.RolledBack, state.repo.apply(preview))
        assertEquals(oldLayout, state.store("key_layout")["Chat"])
        assertEquals(newLayout, state.store("key_layout")["Work"])
        assertFalse("Chat" in state.store("keyboard_studio"))
        assertEquals(TransferWrite.Saved, state.repo.apply(preview))
        assertEquals(TransferWrite.Saved, state.repo.apply(preview.map(TransferChange::reverse)))
        assertEquals(oldLayout, state.store("key_layout")["Chat"])
        assertFalse("Chat" in state.store("keyboard_studio"))
    }

    @Test fun retiredContrastThemeKeepsReadingPreferencesWithoutItsOutline() {
        val style = requireNotNull(transferTheme(customTheme.replace("Custom", "Contrast")))
        assertEquals("System", style.palette.name)
        assertEquals(0, style.border)
        assertEquals(110, style.labelPercent)
        assertTrue(style.reducedMotion)
    }

    @Test fun solarStylesRoundTripAndUnknownStylesFallBack() {
        assertEquals(SolarStyle.BoldDuotone, SolarStyle.saved(null))
        assertEquals(SolarStyle.BoldDuotone, SolarStyle.saved("unknown"))
        for (style in SolarStyle.entries) {
            assertEquals(style, SolarStyle.saved(style.name))
            val file = TransferFile(TransferKind.Backup, mapOf("typing/iconStyle" to style.name))
            assertEquals(file, TransferCodec.unpack(TransferCodec.pack(file)))
        }
    }

    @Test fun soundsAndHapticsTransferIndependently() {
        val backup = TransferFile(TransferKind.Backup, mapOf("typing/keySounds" to false, "typing/haptics" to true,
            "typing/keyClickVolume" to true, "typing/keyClickPercent" to 35))
        assertEquals(backup, TransferCodec.unpack(TransferCodec.pack(backup)))
    }

    private val customTheme = """
        {
            "enabled":true,"palette":"Custom","shape":"Rounded","radius":8,"border":1,"font":"Inter",
            "labelPercent":110,"weight":600,"hints":true,"hintPercent":120,"boldHints":true,"stripSize":18,
            "reducedMotion":true,"silent":false,"intensity":30,"colors":{"Background":"#000000"},
            "patterns":{"Layer":"Tick"}
        }
    """.trimIndent()

    private fun rejected(reason: TransferProblem, block: () -> Unit) {
        assertEquals(reason, assertThrows(TransferInvalid::class.java) { block() }.problem)
    }

    private fun flipped(wire: ByteArray, offset: Int) = wire.copyOf().apply {
        this[offset] = (this[offset].toInt() xor 1).toByte()
    }

    private fun payload(write: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).use(write)
    }.toByteArray()

    private class MemoryPreferences {
        private val stores = mutableMapOf<String, MutableMap<String, Any>>()
        var failNext: String? = null
        fun store(name: String) = stores.getOrPut(name) { mutableMapOf() }

        val repo = TransferRepository({ name, _ -> store(name).toMap() }) { name, values ->
            val store = store(name)
            for ((key, value) in values) {
                if (value == null) store.remove(key) else store[key] = value
            }
            // SharedPreferences changes its in-memory map even when its disk commit fails.
            if (failNext == name) {
                failNext = null
                false
            } else true
        }
    }
}
