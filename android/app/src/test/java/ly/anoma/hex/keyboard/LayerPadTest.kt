package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LayerPadTest {
    @Test fun tapUsesOneKeyAndDoubleTapLocksUntilUnlocked() {
        val layers = LayerSwitch(300)
        assertEquals(KeyLayer.Code, layers.active)
        layers.tap(KeyLayer.Math, 100)
        assertEquals(KeyLayer.Math, layers.active)
        layers.used()
        assertEquals(KeyLayer.Code, layers.active)
        layers.tap(KeyLayer.Math, 200)
        layers.tap(KeyLayer.Math, 400)
        layers.used()
        assertEquals(KeyLayer.Math, layers.active)
        assertEquals(KeyLayer.Math, layers.locked)

        layers.tap(KeyLayer.Navigation, 500)
        assertEquals(KeyLayer.Navigation, layers.active)
        layers.used()
        assertEquals(KeyLayer.Math, layers.active)
        layers.toggleLock()
        assertEquals(KeyLayer.Code, layers.active)
        assertNull(layers.locked)
    }

    @Test fun holdingUsesMultipleKeysAndRestoresPreviousLayerOnRelease() {
        val layers = LayerSwitch(300)
        layers.tap(KeyLayer.Symbols, 100)
        layers.toggleLock()
        layers.hold(KeyLayer.Numbers)
        layers.used()
        layers.used()
        layers.release(KeyLayer.Code)
        assertEquals(KeyLayer.Numbers, layers.active)
        layers.release(KeyLayer.Numbers)
        assertEquals(KeyLayer.Symbols, layers.active)
    }

    @Test fun slowTapsDoNotLock() {
        val layers = LayerSwitch(300)
        layers.tap(KeyLayer.Math, 100)
        layers.tap(KeyLayer.Math, 401)
        assertNull(layers.locked)
        layers.used()
        assertEquals(KeyLayer.Code, layers.active)
    }

    @Test fun selectsWordThenExpandsToIdentifierWithoutChangingText() {
        val text = " 👋 foo_bar --flag"
        val foo = text.indexOf("foo")
        val offset = 20
        assertEquals((offset + foo) until (offset + foo + 3),
            LayerSelection.range(text, offset, foo + 1, foo + 1, identifier = false))
        assertEquals((offset + foo) until (offset + foo + 7),
            LayerSelection.range(text, offset, foo, foo + 3, identifier = false))
        assertEquals((offset + foo) until (offset + foo + 7),
            LayerSelection.range(text, offset, foo + 4, foo + 4, identifier = true))
        assertNull(LayerSelection.range(text, offset, foo, foo + 7, identifier = true))
    }

    @Test fun selectionHandlesCombiningMarksAndSupplementaryLetters() {
        val text = " e\u0301_𐐀2"
        assertEquals(1 until 3, LayerSelection.range(text, 0, 2, 2, identifier = false))
        assertEquals(1 until text.length, LayerSelection.range(text, 0, 4, 4, identifier = true))
        assertNull(LayerSelection.range(text, 0, 5, 5, identifier = true))
    }

    @Test fun selectionRejectsUnknownOffsetsClippedWordsAndSelectionsAcrossTokens() {
        assertNull(LayerSelection.range("foo", -1, 1, 1, identifier = false))
        assertNull(LayerSelection.range("foo ", 3, 1, 1, identifier = false))
        assertNull(LayerSelection.range(" " + "a".repeat(132), 0, 2, 2, identifier = false))
        assertNull(LayerSelection.range("foo bar", 0, 0, 7, identifier = true))
        assertNull(LayerSelection.range("foo", 0, 1, 4, identifier = true))
    }

    @Test fun customPresetsAcceptOnlyBoundedLiteralKeys() {
        assertEquals(listOf(LayerKey.Text("--foo"), LayerKey.Text("https://anoma.ly"), LayerKey.Text("a b")),
            LayerPreset.keys("--foo\r\nhttps://anoma.ly\r\n\r\na b"))
        assertNull(LayerPreset.keys(" \n "))
        assertNull(LayerPreset.keys("a\tb"))
        assertNull(LayerPreset.keys("x".repeat(LayerPreset.maxLength + 1)))
        assertNull(LayerPreset.keys(List(LayerPreset.maxKeys + 1) { "x" }.joinToString("\n")))
        LayerPreset.entries.forEach { checkNotNull(LayerPreset.keys(it.defaults)) }
    }
}