package ly.anoma.hex.keyboard

import android.content.Context
import androidx.emoji2.emojipicker.RecentEmojiProvider
import ly.anoma.hex.Profiles

/** Read on demand so even a live picker gets the selected profile's list after an erase. */
internal class RecentEmoji(context: Context, private val learning: () -> Boolean = { true }) : RecentEmojiProvider {
    private val app = context.applicationContext

    override suspend fun getRecentEmojiList(): List<String> = recent()

    fun recent(): List<String> {
        val profile = Profiles.active
        return if (Profiles.shielded || !learning()) emptyList() else inspect(app, profile)
    }

    override fun recordSelection(emoji: String) {
        synchronized(Companion) {
            if (emoji.isEmpty() || Profiles.shielded || !learning()) return
            val profile = Profiles.active
            val current = inspect(app, profile)
            save(app, profile, (listOf(emoji) + current.filterNot { it == emoji }).take(LIMIT))
        }
    }

    companion object {
        private const val FILE = "hex-emoji"
        private const val LEGACY_FILE = "androidx.emoji2.emojipicker.preferences"
        private const val LEGACY_KEY = "pref_key_recent_emoji"
        private const val LIMIT = 50

        fun preferences(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        private fun legacy(context: Context) = context.getSharedPreferences(LEGACY_FILE, Context.MODE_PRIVATE)
        private fun split(value: String?) = value?.split(',')?.filter(String::isNotEmpty).orEmpty()

        @Synchronized fun inspect(context: Context, profile: String) = split(preferences(context).getString(profile, null))
        @Synchronized fun delete(context: Context, profile: String, emoji: String) =
            save(context, profile, inspect(context, profile).filterNot { it == emoji })
        @Synchronized fun clear(context: Context, profile: String) = save(context, profile, emptyList())

        fun pinned(context: Context): List<String> =
            if (Profiles.shielded) emptyList() else inspectPins(context, Profiles.active)
        fun inspectPins(context: Context, profile: String) = split(preferences(context).getString("$profile.pins", null))
        @Synchronized fun togglePin(context: Context, emoji: String) {
            if (Profiles.shielded) return
            val profile = Profiles.active
            save(context, "$profile.pins", EmojiFavourites.toggle(inspectPins(context, profile), emoji))
        }
        @Synchronized fun deletePin(context: Context, profile: String, emoji: String) =
            save(context, "$profile.pins", inspectPins(context, profile).filterNot { it == emoji })
        @Synchronized fun clearPins(context: Context, profile: String) = save(context, "$profile.pins", emptyList())

        fun legacyRecents(context: Context) = split(legacy(context).getString(LEGACY_KEY, null))
        fun eraseLegacy(context: Context) { legacy(context).edit().remove(LEGACY_KEY).apply() }

        private fun save(context: Context, key: String, items: List<String>) {
            val edit = preferences(context).edit()
            if (items.isEmpty()) edit.remove(key) else edit.putString(key, items.joinToString(","))
            edit.apply()
        }
    }
}
