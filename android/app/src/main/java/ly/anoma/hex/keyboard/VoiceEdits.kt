package ly.anoma.hex.keyboard

import android.content.Context
import ly.anoma.hex.Profiles
import ly.anoma.hex.VoiceStudioStore
import ly.anoma.hex.speech.SpeechOptions
import ly.anoma.hex.speech.SpeechPreferences
import ly.anoma.hex.speech.WordReplacements
import java.util.Locale

/** Returns full replacements for the given target. The editor owns review, undo and the final recheck. */
internal object VoiceEdits {
    private val replace = Regex("^replace\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val separator = Regex("\\s+with\\s+", RegexOption.IGNORE_CASE)
    private val delete = Regex("^(?:delete|remove)\\s+(.+)$", RegexOption.IGNORE_CASE)
    private val lineBreak = Regex("\\R")
    private val join = Regex("[\\t\\p{Zs}]*(?:\\R[\\t\\p{Zs}]*)+")
    private val itemMarker = Regex("^(?:[-*•]|\\p{N}+[.)])\\h+")
    private val letter = Regex("\\p{L}")
    private val word = Regex("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}'’]*")
    private val quotationMarks = mapOf('"' to '"', '“' to '”', '\'' to '\'', '‘' to '’')
    private const val WORD_EXTENDER = "[\\p{L}\\p{M}\\p{N}_]|['’](?=[\\p{L}\\p{M}\\p{N}_])"
    private const val WORD_START = "[\\p{L}\\p{M}\\p{N}_]"
    // shortcut: cap alternatives for the IME review, add paging if more than 24 must be shown.
    private const val MAX_CHOICES = 24

    fun choices(command: String, original: String): List<String> {
        if (original.isBlank() || command.length > 512) return emptyList()
        val spoken = commandText(command)
        val replaced = replace.matchEntire(spoken)
        if (replaced != null) {
            val arguments = replaced.groupValues[1]
            // Try each separator; the source text or quotes can disambiguate a literal “with”.
            return separator.findAll(arguments).flatMap { between ->
                val from = operand(arguments.substring(0, between.range.first))
                val to = operand(arguments.substring(between.range.last + 1))
                if (from == null || to == null) emptySequence() else matches(original, from, to)
            }.distinct().take(MAX_CHOICES).toList()
        }

        val result = when (spoken.lowercase(Locale.ROOT)) {
            "delete that", "delete this", "delete selection", "delete the selection",
            "remove that", "remove this", "remove selection", "remove the selection" -> ""
            "join lines", "join the lines" -> join.replace(original, " ")
            "capitalize", "capitalize that", "capitalize this", "capitalize the selection" ->
                letter.find(original)?.let { original.replaceRange(it.range, it.value.uppercase(Locale.ROOT)) }
            "title case", "make that title case" ->
                word.replace(original) { it.value.replaceFirstChar { char -> char.titlecase() } }
            "uppercase", "upper case", "all caps", "make that uppercase" -> original.uppercase(Locale.ROOT)
            "lowercase", "lower case", "make that lowercase" -> original.lowercase(Locale.ROOT)
            "quote", "quote that", "quote this", "put that in quotes" -> "“$original”"
            "make a list", "make a bullet list", "make a bulleted list" -> list(original, numbered = false)
            "make a numbered list", "number the list" -> list(original, numbered = true)
            else -> {
                val phrase = delete.matchEntire(spoken)?.groupValues?.get(1)?.let(::operand) ?: return emptyList()
                return matches(original, phrase, null).distinct().take(MAX_CHOICES).toList()
            }
        }
        return listOfNotNull(result?.takeIf { it != original })
    }

    /** Undo needs checked editor history, which is deliberately not part of [choices]. */
    fun isUndo(command: String): Boolean =
        commandText(command).lowercase(Locale.ROOT) in setOf("undo", "undo that", "undo last edit", "undo the last edit")

    fun format(context: Context, transcript: String): String =
        format(context, transcript, SpeechPreferences(context).spoken.code)

    fun format(context: Context, transcript: String, options: SpeechOptions): String =
        if (options.translate || Profiles.shielded || options.studioProfile != Profiles.active) transcript
        else WordReplacements.apply(VoiceStudioStore(context, Profiles.active).cards, transcript)

    private fun format(context: Context, transcript: String, language: String): String =
        if (Profiles.shielded) transcript else VoiceStudioStore(context, Profiles.active).format(transcript, language)

    fun review(context: Context): Boolean =
        !Profiles.shielded && VoiceStudioStore(context, Profiles.active).review

    fun review(context: Context, options: SpeechOptions): Boolean =
        options.studioTranslation || options.studioReview || review(context)

    private fun commandText(command: String) =
        command.trim().trimEnd('.', '?', '!').trimEnd()

    private fun operand(raw: String): String? {
        val value = raw.trim()
        val close = value.firstOrNull()?.let(quotationMarks::get)
        if (close != null) {
            if (value.length < 3 || value.last() != close || close in value.substring(1, value.lastIndex)) return null
            return value.substring(1, value.lastIndex).takeIf { it.isNotBlank() }
        }
        return value.takeIf { it.isNotEmpty() && it.none { c -> c in "\"“”" } }
    }

    private fun matches(text: String, from: String, to: String?): Sequence<String> {
        val token = from.split(Regex("\\h+")).joinToString("\\h+", transform = Regex::escape)
        // Report overlapping occurrences too: “ha ha” occurs twice in “ha ha ha”.
        val pattern = Regex("(?iu)(?<!$WORD_START)(?<!$WORD_START['’])(?=($token)(?!$WORD_EXTENDER))")
        return pattern.findAll(text).mapNotNull { match ->
            val part = match.groups[1] ?: return@mapNotNull null
            val result = if (to == null) remove(text, part.range) else {
                val like = part.value.firstOrNull(Char::isLetter)
                val written = if (like?.isUpperCase() == true && to.none(Char::isUpperCase)) {
                    letter.find(to)?.let { to.replaceRange(it.range, it.value.uppercase(Locale.ROOT)) } ?: to
                } else to
                text.replaceRange(part.range, written)
            }
            result.takeIf { it != text }
        }
    }

    private fun remove(text: String, part: IntRange): String {
        val from = part.first
        val to = part.last + 1
        val left = text.substring(0, from)
        val right = text.substring(to)
        val trimmedLeft = left.trimEnd(' ', '\t')
        val trimmedRight = right.trimStart(' ', '\t')
        return when {
            right.isEmpty() || right.first() in ",.;:!?)]}" -> trimmedLeft + right
            left.isEmpty() || left.last() in "\r\n([{“" -> left + trimmedRight
            trimmedLeft.length < left.length -> left + trimmedRight
            else -> left + right
        }
    }

    private fun list(text: String, numbered: Boolean): String? {
        val items = when {
            lineBreak.containsMatchIn(text) -> text.split(lineBreak)
            ';' in text -> text.split(';')
            else -> text.split(Regex(",\\h+"))
        }.map { it.trim().replaceFirst(itemMarker, "") }.filter(String::isNotBlank)
        if (items.size < 2) return null
        return items.mapIndexed { index, item -> if (numbered) "${index + 1}. $item" else "- $item" }.joinToString("\n")
    }
}
