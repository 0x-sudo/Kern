package ly.anoma.hex.typing

import android.content.Context
import android.content.SharedPreferences
import java.io.IOException
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.Executors
import ly.anoma.hex.Profiles

/** Opt-in suggestions only. Neither these words nor their settings change the primary decoder or layout. */
internal object ExtraWords {
    val languages = listOf("en", "es", "fr", "de", "it", "nb", "pt", "pl")

    data class Settings(
        val secondary: String = "",
        val transliteration: String = "",
        val names: Set<String> = emptySet(),
        val blocked: Set<String> = emptySet(),
        val contextRerank: Boolean = false,
    )

    private data class Secondary(val words: SecondaryWords? = null, val contextModel: TypingModel? = null,
                                 val polish: PolishWords? = null)
    private data class State(
        val settings: Settings = Settings(),
        val secondary: Secondary? = null,
        val aliases: Map<String, String> = emptyMap(),
        val swipe: Map<String, PrivateSwipeIndex> = emptyMap(),
    )

    @Volatile private var state = State()
    @Volatile private var secondaryLoad: Any? = null
    private var started = false
    private var configured = false
    private val worker by lazy {
        Executors.newSingleThreadExecutor { Thread(it, "Hex language studio").apply { isDaemon = true } }
    }
    private val contextScorer = ContextScorer({ worker.execute(it) }) { model ->
        state.secondary?.contextModel === model && !Profiles.shielded
    }

    @Synchronized fun prepare(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        if (configured) {
            loadSecondary(app)
            return
        }
        worker.execute {
            val stored = settings(app)
            synchronized(this) {
                if (!configured) activate(app, stored)
            }
        }
    }

    fun settings(context: Context, profile: String = Profiles.active): Settings = prefs(context).let {
        Settings(
            it.getString("secondary", "").orEmpty().takeIf { code -> code in languages }.orEmpty(),
            it.getString("transliteration", "").orEmpty().takeIf { code -> code in Romanized.languages }.orEmpty(),
            names(it, "$profile.names"), names(it, "$profile.blocked"),
            it.getBoolean("context_rerank", false),
        )
    }

    @Synchronized fun save(context: Context, settings: Settings, profile: String = Profiles.active) {
        val app = context.applicationContext
        prefs(app).edit().putString("secondary", settings.secondary)
            .putString("transliteration", settings.transliteration)
            .putBoolean("context_rerank", settings.contextRerank)
            .putStringSet("$profile.names", settings.names).putStringSet("$profile.blocked", settings.blocked).apply()
        activate(app, settings)
    }

    private fun activate(context: Context, settings: Settings) {
        configured = true
        val sameLanguage = settings.secondary == state.settings.secondary
        val changed = !sameLanguage || settings.contextRerank != state.settings.contextRerank
        val existing = state.secondary.takeIf { sameLanguage }
        val secondary = if (settings.contextRerank) existing else existing?.copy(contextModel = null)
        val prefs = prefs(context)
        val paths = listOf("Chat", "Work", "Code").associateWith { profile ->
            PrivateSwipeIndex(names(prefs, "$profile.names"), names(prefs, "$profile.blocked"))
        }
        state = State(settings, secondary, Romanized.aliases(settings.transliteration), paths)
        if (!changed) return
        secondaryLoad = null
        clearContext()
        if (started) loadSecondary(context)
    }

    @Synchronized fun dictionaryPackChanged(context: Context, language: String?): Boolean {
        val selected = state.settings.secondary
        if (selected.isEmpty() || selected == "en" || selected == "pl" ||
            (language != null && language != selected)) return false
        dropSecondary()
        if (started) loadSecondary(context.applicationContext)
        return true
    }

    @Synchronized fun release() {
        started = false
        dropSecondary()
    }

    private fun dropSecondary() {
        secondaryLoad = null
        state = state.copy(secondary = null)
        clearContext()
    }

    private fun loadSecondary(context: Context) {
        val settings = state.settings
        val language = settings.secondary
        val existing = state.secondary
        if (language.isEmpty() || secondaryLoad != null ||
            (existing != null && (!settings.contextRerank || existing.contextModel != null || existing.polish != null))) return
        val ticket = Any()
        secondaryLoad = ticket
        worker.execute {
            if (secondaryLoad !== ticket) return@execute
            val index = try {
                val assets = context.assets
                if (language == "pl") {
                    val polish = assets.open(PolishWords.ASSET).bufferedReader().use { PolishWords(it.readLines()) }
                    Secondary(polish = polish)
                } else {
                    val model = TypingModel.installed(context, language) ?: return@execute
                    if (secondaryLoad !== ticket) return@execute
                    val words = existing?.words ?: run {
                        // Suggestions can fall back without context. Suppress restricted phrase endings in every context.
                        val excluded = assets.open(TypingModel.NEVER_SUGGEST).bufferedReader().useLines { lines ->
                            lines.filterNot { it.startsWith('#') }.mapNotNull {
                                val phrase = it.substringAfterLast('\t')
                                if (' ' in phrase) phrase.substringAfterLast(' ') else null
                            }.toSet()
                        }
                        SecondaryWords(model.secondaryWords(8192, excluded) { secondaryLoad !== ticket })
                    }
                    Secondary(words, model.takeIf { settings.contextRerank })
                }
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            synchronized(this) {
                if (index != null && secondaryLoad === ticket) state = state.copy(secondary = index)
            }
        }
    }

    /** Optional prefetch at a word boundary. Use the same completed word when showing a prefix. */
    fun prepareContext(language: String, previousWord: String?) {
        val snapshot = state
        val model = snapshot.secondary?.contextModel
        val primary = primaryLanguage(language)
        if (model == null || primary !in languages || primary == snapshot.settings.secondary) clearContext()
        else contextScorer.costs(model, previousWord)
    }

    /** Drop editor text and invalidate work when leaving an editor or entering a sensitive field. */
    fun clearContext() = contextScorer.clear()

    fun suggest(prefix: String, language: String, previousWord: String? = null): List<String> {
        val primary = primaryLanguage(language)
        if (prefix.length !in 1..32 || primary !in languages) return emptyList()
        val snapshot = state
        val secondary = snapshot.secondary.takeIf { primary != snapshot.settings.secondary }
        if (secondary == null && snapshot.aliases.isEmpty()) return emptyList()
        if (Profiles.shielded) {
            clearContext()
            return emptyList()
        }
        secondary?.polish?.let { polish ->
            val matches = polish.suggest(prefix)
            val alias = snapshot.aliases[foldLatin(prefix)]
            return if (alias == null) matches else listOf(alias) + matches.take(1)
        }
        val plain = foldLatin(prefix)
        if (plain.any { it !in 'a'..'z' && it != '\'' }) return emptyList()
        val script = snapshot.aliases[plain]
        val costs = secondary?.contextModel?.let { contextScorer.costs(it, previousWord) }.orEmpty()
        val words = secondary?.words?.suggest(plain, prefix, costs).orEmpty()
        return if (script == null) words else listOf(script) + words.take(1)
    }

    val swipe: PrivateSwipeIndex
        get() {
            return state.swipe[Profiles.active] ?: PrivateSwipeIndex.Empty
        }

    private fun prefs(context: Context) = context.getSharedPreferences("language_studio", Context.MODE_PRIVATE)
    private fun primaryLanguage(language: String) = if (language == "no") "nb" else language
    private fun names(prefs: SharedPreferences, key: String): Set<String> =
        prefs.getStringSet(key, emptySet()).orEmpty().asSequence().mapNotNull { PrivateSwipeIndex.word(it) }
            .distinctBy { PrivateSwipeIndex.key(it) }.take(PrivateSwipeIndex.LIMIT).toSet()
}

/** Read-only heap index. Binary search isolates only the words with the requested prefix. */
internal class SecondaryWords(words: List<TypingModel.SecondaryWord>) {
    private data class Word(val key: String, val text: String, val rank: Int, val backoffCost: Int)

    private val sorted = words.mapIndexed { rank, word ->
        Word(foldLatin(word.text), word.text, rank, word.frequencyCost + 7)
    }.sortedBy { it.key }

    fun suggest(plain: String, typed: String, context: Map<String, Int> = emptyMap()): List<String> {
        if (plain.isEmpty()) return emptyList()
        var at = sorted.binarySearch { it.key.compareTo(plain) }
        if (at < 0) at = -at - 1
        else while (at > 0 && sorted[at - 1].key == plain) at--
        var first: Word? = null
        var second: Word? = null
        var firstScore = Int.MAX_VALUE
        var secondScore = Int.MAX_VALUE
        while (at < sorted.size) {
            val word = sorted[at++]
            if (!word.key.startsWith(plain)) break
            if (word.key.length > plain.length + 8 || word.text.equals(typed, ignoreCase = true)) continue
            val cost = if (context.isEmpty()) 0 else minOf(word.backoffCost, context[word.text] ?: word.backoffCost)
            val score = cost * sorted.size + word.rank
            if (score < firstScore) {
                second = first
                secondScore = firstScore
                first = word
                firstScore = score
            } else if (score < secondScore) {
                second = word
                secondScore = score
            }
        }
        return listOfNotNull(first, second).map {
            when {
                typed.length > 1 && typed.all(Char::isUpperCase) -> it.text.uppercase(Locale.ROOT)
                typed.first().isUpperCase() -> it.text.replaceFirstChar { c -> c.titlecase(Locale.ROOT) }
                else -> it.text
            }
        }
    }
}

internal fun foldLatin(text: String): String {
    val lower = text.lowercase(Locale.ROOT)
    if (lower.all { it in 'a'..'z' || it == '\'' }) return lower
    return Normalizer.normalize(lower, Normalizer.Form.NFD).filterNot { it.category == CharCategory.NON_SPACING_MARK }
        .replace('’', '\'').replace("ß", "ss").replace("æ", "ae").replace("œ", "oe")
        .replace('ø', 'o').replace('ł', 'l')
}

/** Explicit entries only. The path has no touch samples, and is built once when settings change. */
internal class PrivateSwipeIndex(names: Set<String> = emptySet(), blocked: Set<String> = emptySet()) {
    data class Name(val text: String, val spelling: String, val path: String)

    private val excluded = blocked.mapTo(HashSet(), ::key)
    val names = names.map { Name(it, key(it), foldLatin(it).replace("'", "")) }.filterNot { it.spelling in excluded }

    val isEmpty get() = names.isEmpty() && excluded.isEmpty()
    fun blocks(spelling: String) = excluded.isNotEmpty() && key(spelling) in excluded

    fun contains(text: String) = names.any { it.text == text }

    companion object {
        val Empty = PrivateSwipeIndex()
        const val LIMIT = 32

        fun key(text: String) = text.lowercase(Locale.ROOT).replace('’', '\'')

        fun word(input: String): String? {
            if (input.length > 64) return null
            val word = Normalizer.normalize(input.trim(), Normalizer.Form.NFC)
            if (word.length !in 2..32 || !word.first().isLetter() || !word.last().isLetter()) return null
            val path = foldLatin(word)
            if (path.any { it !in 'a'..'z' && it != '\'' } || "''" in path) return null
            return word
        }
    }
}
