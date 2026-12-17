package ly.anoma.hex.typing

import android.content.Context

object PersonalDictionary {
    data class Entry(val word: String, val shortcut: String?, val language: String?, val learned: Boolean)

    @Suppress("UNUSED_PARAMETER")
    fun entries(context: Context, profile: String): List<Entry> =
        throw AssertionError("No private dictionary")
}
