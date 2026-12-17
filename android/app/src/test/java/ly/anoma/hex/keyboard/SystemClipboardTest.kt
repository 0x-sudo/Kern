package ly.anoma.hex.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemClipboardTest {
    @Test fun anEmptyOrDeniedReadIsUnavailable() {
        assertNull(clipboardAccess<String?> { null })
        assertNull(clipboardAccess<String> { throw SecurityException("Clipboard access blocked") })
        assertEquals("text", clipboardAccess { "text" })
    }

    @Test fun privateEditorsNeverAllowClipboardPreview() {
        assertTrue(allowsClipboardPreview(secure = false, learns = true, shielded = false))
        assertFalse(allowsClipboardPreview(secure = true, learns = true, shielded = false))
        assertFalse(allowsClipboardPreview(secure = false, learns = false, shielded = false))
        assertFalse(allowsClipboardPreview(secure = false, learns = true, shielded = true))
    }
}
