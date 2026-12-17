package ly.anoma.hex.typing

import android.content.Context
import android.content.SharedPreferences
import android.provider.UserDictionary
import ly.anoma.hex.Profiles
import org.json.JSONArray
import org.json.JSONObject

internal data class DictionaryEntry(
    val word: String,
    val shortcut: String? = null,
    val language: String? = null,
    val learned: Boolean = false,
) {
    val key get() = Triple(language, shortcut, if (shortcut == null) word.lowercase() else null)
}

/** Hex's dictionary, separate from Android's shared provider. The provider is read only by explicit import. */
internal object PersonalDictionary {
    private const val FILE = "hex-private-dictionary"
    private const val LIMIT = 5_000
    private val erasures = HashMap<String, Long>()

    /** Capture on the UI thread before queuing a learning write. Erasure invalidates outstanding writes. */
    data class LearnToken internal constructor(val profile: String, internal val erasure: Long)

    @Synchronized fun learnToken(): LearnToken? {
        val profile = Profiles.active
        return if (Profiles.shielded) null else LearnToken(profile, erasures[profile] ?: 0)
    }

    @Synchronized fun valid(token: LearnToken): Boolean =
        !Profiles.shielded && token.profile == Profiles.active && token.erasure == (erasures[token.profile] ?: 0L)

    fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Synchronized fun entries(context: Context, profile: String): List<DictionaryEntry> {
        val json = preferences(context).getString(profile, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(json)
            (0 until minOf(array.length(), LIMIT)).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                entry(item.optString("word"), item.optString("shortcut"), item.optString("language"), item.optBoolean("learned"))
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized fun add(context: Context, word: String, language: String, token: LearnToken): Boolean {
        if (!valid(token)) return false
        val entry = entry(word, "", language, learned = true) ?: return false
        return merge(context, token.profile, listOf(entry)) > 0
    }

    @Synchronized fun removeLearned(context: Context, word: String, language: String, token: LearnToken) {
        if (!valid(token)) return
        val entry = entry(word, "", language, learned = true) ?: return
        delete(context, token.profile, entry)
    }

    @Synchronized fun put(context: Context, profile: String, word: String, shortcut: String): Boolean {
        val entry = entry(word, shortcut) ?: return false
        val current = entries(context, profile)
        val rest = current.filterNot { it.key == entry.key }
        if (rest.size == LIMIT) return false
        if (entry !in current) save(context, profile, rest + entry)
        return true
    }

    @Synchronized fun delete(context: Context, profile: String, entry: DictionaryEntry) {
        erasures[profile] = (erasures[profile] ?: 0) + 1
        val current = entries(context, profile)
        if (entry in current) save(context, profile, current - entry)
    }

    @Synchronized fun clear(context: Context, profile: String, learned: Boolean? = null) {
        erasures[profile] = (erasures[profile] ?: 0) + 1
        val rest = if (learned == null) emptyList() else entries(context, profile).filter { it.learned != learned }
        save(context, profile, rest)
    }

    /** Copies eligible entries to [profile]. Null means Android did not permit a read. */
    fun importAndroid(context: Context, profile: String): Int? {
        val erasure = synchronized(this) { erasures[profile] }
        val imported = runCatching {
            context.contentResolver.query(
                UserDictionary.Words.CONTENT_URI,
                arrayOf(UserDictionary.Words.WORD, UserDictionary.Words.SHORTCUT, UserDictionary.Words.LOCALE),
                null, null, null,
            )?.use { cursor ->
                val entries = LinkedHashMap<Triple<String?, String?, String?>, DictionaryEntry>()
                while (cursor.moveToNext() && entries.size < LIMIT) {
                    val word = cursor.getString(0).orEmpty()
                    val shortcut = cursor.getString(1).orEmpty().takeUnless { it.trim().equals(word.trim(), true) }.orEmpty()
                    entry(word, shortcut, cursor.getString(2).orEmpty())?.let { entries.putIfAbsent(it.key, it) }
                }
                entries.values
            }
        }.getOrNull() ?: return null
        return synchronized(this) { if (erasures[profile] == erasure) merge(context, profile, imported) else null }
    }

    /** The legacy SwiftKey import is never auto-loaded across profiles. Copy it only at the person's request. */
    fun importSwiftKey(context: Context, profile: String): Int? {
        val erasure = synchronized(this) { erasures[profile] }
        val entries = ImportedWords.read(context).asSequence().mapNotNull { entry(it, "") }
        return synchronized(this) { if (erasures[profile] == erasure) merge(context, profile, entries.asIterable()) else null }
    }

    private fun merge(context: Context, profile: String, incoming: Iterable<DictionaryEntry>): Int {
        val entries = entries(context, profile).associateByTo(LinkedHashMap()) { it.key }
        val before = entries.size
        for (entry in incoming) {
            if (entries.size >= LIMIT) break
            entries.putIfAbsent(entry.key, entry)
        }
        if (entries.size != before) save(context, profile, entries.values)
        return entries.size - before
    }

    private fun save(context: Context, profile: String, entries: Collection<DictionaryEntry>) {
        val edit = preferences(context).edit()
        if (entries.isEmpty()) edit.remove(profile)
        else edit.putString(profile, JSONArray().apply {
            entries.forEach { entry ->
                put(JSONObject().put("word", entry.word).put("shortcut", entry.shortcut)
                    .put("language", entry.language).put("learned", entry.learned))
            }
        }.toString())
        edit.apply()
    }

    /** Shortcuts match the decoder's single-token, 64-character lookback. */
    internal fun entry(word: String, shortcut: String, language: String = "", learned: Boolean = false): DictionaryEntry? {
        val key = shortcut.trim().lowercase()
        val text = word.trim().let { if (key.isEmpty()) it.replace('\u2019', '\'') else it }
        val locale = language.substringBefore('_').substringBefore('-').lowercase().ifEmpty { null }
        if (key.isEmpty()) {
            if (text.length !in 2..TypingWord.MAX_LENGTH || text.none(Char::isLetter) ||
                text.any { !it.isLetter() && it != '\'' }) return null
        } else if (key.length > 64 || key.any { it.isWhitespace() || it.isISOControl() } ||
            text.isEmpty() || text.length > 1_000 || text.any { it.isISOControl() && it != '\n' && it != '\t' }) return null
        return DictionaryEntry(text, key.ifEmpty { null }, locale, learned)
    }
}
