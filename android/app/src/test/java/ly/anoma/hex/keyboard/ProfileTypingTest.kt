package ly.anoma.hex.keyboard

import android.content.SharedPreferences
import android.text.InputType
import android.view.inputmethod.EditorInfo
import java.lang.reflect.Proxy
import ly.anoma.hex.ProfileField
import ly.anoma.hex.ProfileSelection
import ly.anoma.hex.TypingProfile
import ly.anoma.hex.speech.Spoken
import ly.anoma.hex.typing.TypingPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileTypingTest {
    @Test fun fieldRuleBeatsAppAndManualChoiceBeatsFieldRule() {
        val email = FieldTyping.of(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT, 0)
        assertEquals(ProfileField.Email, email.profileField)
        val rule = email.profileField?.defaultProfile
        assertEquals("Email field rule", ProfileSelection.resolve(email, false, null, rule, TypingProfile.Code).why)
        assertEquals(TypingProfile.Work, ProfileSelection.resolve(email, false, null, rule, TypingProfile.Code).profile)
        assertEquals(TypingProfile.Chat, ProfileSelection.resolve(email, false, TypingProfile.Chat, rule, TypingProfile.Code).profile)
        assertEquals(TypingProfile.Code, ProfileSelection.resolve(email, false, null, null, TypingProfile.Code).profile)
    }

    @Test fun passwordAndNoLearningAlwaysBeatAppAndManualChoice() {
        val password = FieldTyping.of(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, 0)
        val noLearning = FieldTyping.of(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        val plain = FieldTyping.of(InputType.TYPE_CLASS_TEXT, 0)
        for (field in listOf(password, noLearning)) {
            val choice = ProfileSelection.resolve(field, false, TypingProfile.Work, TypingProfile.Chat, TypingProfile.Code)
            assertTrue(choice.shielded)
            assertEquals(TypingProfile.Private, choice.profile)
        }
        assertTrue(ProfileSelection.resolve(plain, true, TypingProfile.Work, null, null).shielded)
        assertFalse(ProfileSelection.resolve(plain, false, null, null, null).shielded)
    }

    @Test fun undoableDeleteRequiresLiveSelectionAndSuccessfulCommit() {
        val editor = Target()
        val engine = engine(editor)
        engine.startInput(info())
        assertFalse(engine.deleteSelection("stale selection"))
        assertEquals(0, editor.commits)
        editor.accepts = false
        assertFalse(engine.deleteSelection("live selection"))
        editor.accepts = true
        assertTrue(engine.deleteSelection("live selection"))
        assertEquals(2, editor.commits)
    }

    @Test fun shieldAndNoLearningNeverReadSelectionOrInsertDictation() {
        val editor = Target()
        val engine = engine(editor)
        engine.startInput(info(), profile = TypingProfile.Private)
        assertTrue(engine.secure)
        assertFalse(engine.learnsTyping)
        assertFalse(engine.deleteSelection("live selection"))
        engine.insertDictation("discarded", "en")
        engine.startInput(info(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        assertTrue(engine.secure)
        assertFalse(engine.learnsTyping)
        assertFalse(engine.deleteSelection("live selection"))
        engine.insertDictation("also discarded", "en")
        assertEquals(0, editor.selectionReads)
        assertEquals(0, editor.commits)
        engine.startInput(info())
        assertFalse(engine.secure)
        assertTrue(engine.learnsTyping)
    }

    private fun info(options: Int = 0) = EditorInfo().apply {
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = options
        initialSelStart = 0
        initialSelEnd = "live selection".length
    }

    private fun engine(editor: Target): KeyboardEngine {
        val prefs = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { _, _, args -> args?.getOrNull(1) } as SharedPreferences
        return KeyboardEngine(editor, TypingPreferences(prefs), { Spoken.English }, { "en" },
            { error("Guard checks should not load a typing model") }, main = null)
    }

    private class Target : KeyboardTextTarget {
        var accepts = true
        var commits = 0
        var selectionReads = 0
        override val connected = true
        override fun before(length: Int) = ""
        override fun after(length: Int) = ""
        override fun selected(): String {
            selectionReads++
            return "live selection"
        }
        override fun capsMode(mask: Int) = 0
        override fun commit(text: String): Boolean {
            commits++
            assertEquals("", text)
            return accepts
        }
        override fun deleteBefore(length: Int) = false
        override fun deleteCodePointsBefore(count: Int) = false
        override fun beginBatch() = Unit
        override fun endBatch() = Unit
        override fun setSelection(start: Int, end: Int) = false
        override fun performEditorAction(id: Int) = false
        override fun defaultEditorAction() = false
        override fun sendKey(code: Int) = Unit
    }
}