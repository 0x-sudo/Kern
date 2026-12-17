package ly.anoma.hex.keyboard

import android.icu.text.Transliterator
import java.text.BreakIterator
import java.util.Locale

/** Pure previews for the explicit selection. The caller owns preview, replacement and undo. */
internal object TextTools {
    private const val MAX_INPUT = 16_384
    private const val MAX_OUTPUT = 65_536
    private val tools = linkedMapOf(
        "Case" to tools(
            "Uppercase" to { it.uppercase() },
            "Lowercase" to { it.lowercase() },
            "Title case" to ::titleCase,
            "Sentence case" to ::sentenceCase,
        ),
        "Identifiers" to tools(
            "camelCase" to { identifier(it, "", firstLower = true) },
            "PascalCase" to { identifier(it, "", firstLower = false) },
            "snake_case" to { identifier(it, "_") },
            "SCREAMING_SNAKE_CASE" to { identifier(it, "_")?.uppercase() },
            "kebab-case" to { identifier(it, "-") },
            "dot.case" to { identifier(it, ".") },
        ),
        "Wrap" to tools(
            "Double quotes" to { "\"$it\"" },
            "Single quotes" to { "'$it'" },
            "Parentheses" to { "($it)" },
            "Square brackets" to { "[$it]" },
            "Braces" to { "{$it}" },
            "Reflow paragraphs (80 columns)" to ::reflow,
        ),
        "Markdown" to tools(
            "Bold" to { markdownEmphasis(it, "**") },
            "Italic" to { markdownEmphasis(it, "*") },
            "Block quote" to { it.lines().joinToString("\n") { line -> if (line.isEmpty()) ">" else "> $line" } },
            "Inline code" to ::inlineCode,
            "Code block" to ::codeBlock,
            "Markdown link" to TextToolLinks::markdownLink,
            "Escape Markdown" to ::escapeMarkdown,
        ),
        "Lists" to tools(
            "Bullets from lines" to { formatList(it) { "- " } },
            "Number lines" to { formatList(it) { index -> "$index. " } },
            "Checklist from lines" to { formatList(it) { "- [ ] " } },
            "Remove list markers" to { mapLines(it) { lines -> lines.map { line -> listMarker.replaceFirst(line, "") } } },
            "Join lines with commas" to { it.lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString(", ") },
        ),
        "Clean up" to tools(
            "Trim selection" to String::trim,
            "Trim line endings" to { mapLines(it) { lines -> lines.map { line -> line.trimEnd() } } },
            "Dedent" to ::dedent,
            "Remove blank lines" to { mapLines(it) { lines -> lines.filterNot(String::isBlank) } },
            "Remove duplicate lines" to { mapLines(it, List<String>::distinct) },
            "Sort lines A–Z" to { mapLines(it) { lines -> lines.sortedBy(String::lowercase) } },
            "Sort lines Z–A" to { mapLines(it) { lines -> lines.sortedByDescending(String::lowercase) } },
            "Normalize spaces" to ::normalizeSpaces,
            "Clean plain text" to ::cleanPlainText,
        ),
        "Code and links" to tools(
            "Format JSON" to { TextToolJson.format(it, pretty = true) },
            "Minify JSON" to { TextToolJson.format(it, pretty = false) },
            "Remove link trackers" to TextToolLinks::withoutTrackers,
            "Extract link host" to TextToolLinks::host,
        ),
        "Numbers and conversions" to tools(
            "Calculate" to TextToolNumbers::calculate,
            "Add digit grouping" to TextToolNumbers::group,
            "Remove digit grouping" to TextToolNumbers::ungroup,
            "Convert units (US measures)" to TextToolNumbers::convertUnits,
            "Convert time zone" to TextToolNumbers::convertTime,
        ),
        "Privacy" to tools(
            "Redact email addresses" to TextToolLinks::redactEmails,
            "Redact phone numbers" to TextToolLinks::redactPhones,
            "Redact card numbers" to TextToolLinks::redactCards,
            "Redact web links" to TextToolLinks::redactLinks,
            "Redact common personal data" to TextToolLinks::redact,
        ),
        "Writing" to tools(
            "Make concise" to { editLead(it, conciseLeads) },
            "Make clearer" to { editLead(it, clearerLeads, cleanSpaces = true) },
            "Make more formal" to { editLead(it, formalLeads) },
            "Keep first two sentences" to ::shortSummary,
        ),
        "Transliteration" to tools(
            "Romanize to Latin" to { transliterate(it, "Any-Latin") },
            "Strip Latin accents" to { transliterate(it, "Latin-ASCII") },
        ),
    )

    val groups: Map<String, List<String>> = tools.mapValues { (_, group) -> group.keys.toList() }
    private val byName = tools.values.flatMap { it.entries }.associate { it.key to it.value }

    /** null = unknown tool, unsupported input or exceeded limits. Empty and unchanged results are valid. */
    fun apply(name: String, text: String): String? {
        if (text.length > MAX_INPUT) return null
        return byName[name]?.invoke(text)?.takeIf { it.length <= MAX_OUTPUT }
    }

    private fun tools(vararg entries: Pair<String, (String) -> String?>) = linkedMapOf(*entries)

    private fun transliterate(text: String, id: String): String? {
        if (text.length > 4_096) return null
        return try { Transliterator.getInstance(id).transliterate(text) } catch (_: IllegalArgumentException) { null }
    }

    private val words = Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N}'’]*""")
    private val identifierWords = Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N}]*""")
    private val identifierBoundary = Regex("""(?<=[\p{Ll}\p{Nd}])(?=\p{Lu})|(?<=\p{Lu})(?=\p{Lu}\p{Ll})""")

    private fun titleCase(text: String) =
        words.replace(text) { titleWord(it.value.lowercase()) }

    private fun titleWord(word: String): String {
        val first = Character.charCount(word.codePointAt(0))
        return word.substring(0, first).uppercase() + word.substring(first)
    }

    private fun sentenceCase(text: String) = sentences(text) { iterator ->
        buildString {
            var start = iterator.first()
            var end = iterator.next()
            while (end != BreakIterator.DONE) {
                val sentence = text.substring(start, end)
                val firstWord = words.find(sentence)
                append(if (firstWord == null) sentence else {
                    sentence.replaceRange(firstWord.range, titleWord(firstWord.value))
                })
                start = end
                end = iterator.next()
            }
        }
    }

    private fun identifier(text: String, separator: String, firstLower: Boolean? = null): String? {
        val parts = identifierWords.findAll(identifierBoundary.replace(text, " "))
            .map { it.value.lowercase() }
            .toList()
        if (parts.isEmpty()) return null
        val result = if (firstLower == null) {
            parts.joinToString(separator)
        } else {
            parts.mapIndexed { index, part -> if (index == 0 && firstLower) part else titleWord(part) }
                .joinToString(separator)
        }
        return if (Character.isDigit(result.codePointAt(0)) && separator != "-") "_$result" else result
    }

    private val markdownPunctuation = Regex("""[\\`*_{}\[\]()#+\-.!|>~<]""")
    private val backticks = Regex("`+")
    internal fun escapeMarkdown(text: String) = markdownPunctuation.replace(text) { "\\${it.value}" }

    private fun markdownEmphasis(text: String, marker: String): String? {
        val content = text.trim()
        if (content.isEmpty() || content.any { it == '\r' || it == '\n' }) return null
        val start = text.indexOfFirst { !it.isWhitespace() }
        return text.substring(0, start) + marker + escapeMarkdown(content) + marker + text.substring(start + content.length)
    }

    private fun inlineCode(text: String): String? {
        if (text.isEmpty() || text.any { it == '\r' || it == '\n' }) return null
        val fence = "`".repeat(1 + (backticks.findAll(text).maxOfOrNull { it.value.length } ?: 0))
        // CommonMark removes one paired edge space from nonblank code spans.
        val pad = text.startsWith('`') || text.endsWith('`') ||
            (text.startsWith(' ') && text.endsWith(' ') && text.any { it != ' ' })
        return if (pad) "$fence $text $fence" else "$fence$text$fence"
    }

    private fun codeBlock(text: String): String {
        val fence = "`".repeat(maxOf(3, 1 + (backticks.findAll(text).maxOfOrNull { it.value.length } ?: 0)))
        val newline = if (text.endsWith('\n') || text.endsWith('\r')) "" else "\n"
        return "$fence\n$text$newline$fence"
    }

    private val listMarker = Regex("""^[ \t]*(?:(?:[-*+•]|\d{1,9}[.)])[ \t]+(?:\[[ xX]\][ \t]+)?|\[[ xX]\][ \t]+)""")

    private fun formatList(text: String, marker: (Int) -> String): String {
        var number = 0
        return mapLines(text) { lines ->
            lines.map { line ->
                val content = listMarker.replaceFirst(line, "").trim()
                if (content.isBlank()) line else marker(++number) + content
            }
        }
    }

    private fun mapLines(text: String, change: (List<String>) -> List<String>): String {
        val lines = text.lines()
        val finalBreak = text.endsWith('\n') || text.endsWith('\r')
        val changed = change(if (finalBreak) lines.dropLast(1) else lines)
        if (changed.isEmpty()) return ""
        val newline = when {
            "\r\n" in text -> "\r\n"
            '\r' in text && '\n' !in text -> "\r"
            else -> "\n"
        }
        return changed.joinToString(newline) + if (finalBreak) newline else ""
    }

    private fun dedent(text: String) = mapLines(text) { lines ->
        val indents = lines.filterNot(String::isBlank).map { it.takeWhile { char -> char == ' ' || char == '\t' } }
        val common = indents.reduceOrNull { prefix, indent -> prefix.commonPrefixWith(indent) }.orEmpty()
        lines.map { it.removePrefix(common) }
    }

    private val horizontalSpaces = Regex("""[\t\p{Zs}]+""")

    private fun normalizeSpaces(text: String) =
        mapLines(text) { lines -> lines.map { horizontalSpaces.replace(it, " ").trim(' ') } }

    private val unwantedControls = Regex("""[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F\uFEFF]""")

    private fun cleanPlainText(text: String) = unwantedControls.replace(text, "")
        .replace("\r\n", "\n").replace('\r', '\n').replace('\u00A0', ' ')

    private fun reflow(text: String): String {
        val output = StringBuilder()
        var columns = 0
        var paragraphBreak = false
        for (line in text.lineSequence()) {
            if (line.isBlank()) {
                paragraphBreak = output.isNotEmpty()
                continue
            }
            if (paragraphBreak) {
                output.append("\n\n")
                columns = 0
                paragraphBreak = false
            }
            for (word in line.trim().split(horizontalSpaces)) {
                val width = word.codePointCount(0, word.length)
                if (columns != 0 && columns + 1 + width > 80) {
                    output.append('\n')
                    columns = 0
                }
                if (columns != 0) {
                    output.append(' ')
                    columns++
                }
                output.append(word)
                columns += width
            }
        }
        return output.toString()
    }

    // shortcut: only known English openings, expand the rules when they can preserve meaning in context.
    private val conciseLeads = listOf(
        "I am writing to let you know that " to "",
        "I wanted to let you know that " to "",
        "It is worth noting that " to "",
        "For your information, " to "",
    )
    private val clearerLeads = listOf(
        "With regard to " to "About ",
        "In the event that " to "If ",
        "In order to " to "To ",
        "For the purpose of " to "For ",
    )
    private val formalLeads = listOf(
        "Hey, " to "Hello, ",
        "Thanks for " to "Thank you for ",
        "Just a heads up: " to "Please note: ",
    )

    private fun editLead(text: String, rules: List<Pair<String, String>>, cleanSpaces: Boolean = false): String {
        return mapLines(text) { lines ->
            lines.map { line ->
                val (from, to) = rules.firstOrNull { (prefix, _) -> line.startsWith(prefix, ignoreCase = true) }
                    ?: return@map line
                val rest = line.substring(from.length)
                if (rest.isBlank()) return@map line
                val edited = to + if (to.isEmpty()) titleWord(rest) else rest
                if (cleanSpaces) horizontalSpaces.replace(edited.trimEnd(), " ") + line.takeLastWhile(Char::isWhitespace)
                else edited
            }
        }
    }

    private fun shortSummary(text: String) = sentences(text) { iterator ->
        iterator.first()
        iterator.next()
        val end = iterator.next()
        if (end == BreakIterator.DONE) text.trim() else text.substring(0, end).trim()
    }

    private inline fun <T> sentences(text: String, block: (BreakIterator) -> T): T =
        block(BreakIterator.getSentenceInstance(Locale.ROOT).apply { setText(text) })
}
