package ly.anoma.hex.keyboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager

/** Some clipboard policies return null; others reject the call. Both mean unavailable to Hex. */
internal inline fun <T> clipboardAccess(operation: () -> T): T? = try {
    operation()
} catch (_: SecurityException) {
    null
}

internal fun allowsClipboardPreview(secure: Boolean, learns: Boolean, shielded: Boolean): Boolean =
    !secure && learns && !shielded

/** Decide before requesting clip data, and check again in case the clip changed between the calls. */
internal fun ClipDescription.canPreviewText(): Boolean =
    hasMimeType("text/*") && !ClipboardRules.sensitive { extras?.getBoolean(it) == true }

internal fun ClipboardManager.readableDescription(): ClipDescription? =
    clipboardAccess { primaryClipDescription }

internal fun ClipboardManager.matchingTextClip(description: ClipDescription): ClipData? =
    if (!description.canPreviewText()) null else clipboardAccess { primaryClip }?.takeIf {
        it.itemCount > 0 && it.description.timestamp == description.timestamp && it.description.canPreviewText()
    }
