package ly.anoma.hex.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolbarVoiceTest {
    @Test fun hiddenMicDoesNotRemoveActiveDictationControls() {
        assertFalse(toolbarHexVisible(recording = false, voiceButton = false,
            secure = false, choosing = false))
        assertTrue(toolbarHexVisible(recording = true, voiceButton = false,
            secure = false, choosing = false))
    }

    @Test fun micAppearsInTypingAndHidesInSecureFieldsOrTheMenu() {
        fun shown(secure: Boolean = false, choosing: Boolean = false) =
            toolbarHexVisible(recording = false, voiceButton = true,
                secure = secure, choosing = choosing)
        assertTrue(shown())
        assertFalse(shown(secure = true))
        assertFalse(shown(choosing = true))
    }

    @Test fun aTouchOutsideTheMicTargetDoesNotDictate() {
        assertTrue(toolbarMicContains(0f, 0f, 43, 44))
        assertTrue(toolbarMicContains(42.9f, 43.9f, 43, 44))
        assertFalse(toolbarMicContains(-0.1f, 10f, 43, 44))
        assertFalse(toolbarMicContains(43f, 10f, 43, 44))
        assertFalse(toolbarMicContains(12f, 44f, 43, 44))
    }
}
