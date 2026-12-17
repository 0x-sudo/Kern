package android.content

import android.content.res.AssetManager

class Context {
    val applicationContext: Context get() = throw AssertionError("No Android application")
    val assets: AssetManager get() = throw AssertionError("No Android assets")

    @Suppress("UNUSED_PARAMETER")
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        throw AssertionError("No Android preferences")

    companion object { const val MODE_PRIVATE = 0 }
}

interface SharedPreferences {
    fun getString(key: String, default: String?): String?
    fun getStringSet(key: String, default: Set<String>?): Set<String>?
    fun edit(): Editor

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putStringSet(key: String, value: Set<String>?): Editor
        fun apply()
    }
}

// No system or user dictionary is available to the replay.
class ContentResolver {
    @Suppress("UNUSED_PARAMETER")
    fun query(uri: String, projection: Array<String>, selection: String?, args: Array<String>?, order: String?): Cursor? =
        throw AssertionError("No Android dictionary")

    class Cursor : AutoCloseable {
        fun moveToNext(): Boolean = throw AssertionError("No Android dictionary")
        fun getString(column: Int): String? = throw AssertionError("No Android dictionary (column $column)")
        override fun close() = throw AssertionError("No Android dictionary")
    }
}
