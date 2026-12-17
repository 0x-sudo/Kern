package ly.anoma.hex.keyboard

import java.io.InputStream
import ly.anoma.hex.speech.Spoken
import ly.anoma.hex.words.Json
import ly.anoma.hex.words.StrictJson

internal data class DesignedKey(
    val key: Char,
    val width: Int = 100,
    val holds: List<String>? = null,
    val flicks: Map<String, String> = emptyMap(),
)

internal data class DesignedLayout(
    val language: Spoken,
    val rows: List<List<DesignedKey>>,
    val flicksEnabled: Boolean = true,
) {
    val lines = rows.map { row -> row.joinToString("") { it.key.toString() } }
    val keys = rows.flatten().associateBy { it.key }
    val rowWeights = rows.map { row ->
        val total = row.sumOf { it.width }.toFloat()
        row.map { it.width / total }
    }
    val geometrySignature = rows.joinToString("/") { row -> row.joinToString(",") { "${it.key.code}:${it.width}" } }
    val supportsTyping = language.hasModel && typingAlphabet()

    private fun typingAlphabet(): Boolean {
        val letters = keys.keys.filter(Char::isLetter).toSet()
        val standard = KeyboardLetters.rows(language.layoutCode).joinToString("").filter(Char::isLetter).toSet()
        return letters == standard || language == Spoken.German && letters == standard - setOf('ä', 'ö', 'ü')
    }

    fun hold(key: Char): List<String>? = keys[key]?.holds
    fun flick(key: Char, direction: String): String? = if (flicksEnabled) keys[key]?.flicks?.get(direction) else null
    fun hint(key: Char): String? =
        DIRECTIONS.firstNotNullOfOrNull { flick(key, it) } ?: hold(key)?.firstOrNull()

    fun swap(first: Char, second: Char): DesignedLayout {
        val a = keys.getValue(first)
        val b = keys.getValue(second)
        return copy(rows = rows.map { row -> row.map { when (it.key) { first -> b; second -> a; else -> it } } })
    }

    fun move(key: Char, destination: Int): DesignedLayout {
        val source = rows.indexOfFirst { row -> row.any { it.key == key } }
        if (source < 0 || source == destination || destination !in rows.indices) return this
        val moved = copy(rows = rows.mapIndexed { index, row -> when (index) {
            source -> row.filterNot { it.key == key }
            destination -> row + keys.getValue(key)
            else -> row
        } })
        return if (moved.problem() == null) moved else this
    }

    fun problem(): String? = when {
        rows.size != 3 || rows.any { it.size !in 2..12 || it.none { key -> key.key.isLetter() } } ->
            "Use three rows with 2–12 keys and at least one letter per row."
        rows.sumOf { it.size } != keys.size -> "Each key must appear only once."
        keys.keys.any { !primary(it) } -> "Use lowercase letters or the supported punctuation for primary keys."
        keys.values.any { it.width !in MIN_WIDTH..MAX_WIDTH } -> "Key widths must be $MIN_WIDTH–$MAX_WIDTH%."
        keys.values.any { key -> key.holds?.let { it.size > MAX_HOLDS || it.distinct().size != it.size || it.any { text -> !action(text) } } == true } ->
            "Use up to $MAX_HOLDS distinct, short text options for each hold."
        keys.values.any { key -> key.flicks.any { (direction, text) -> direction !in DIRECTIONS || !action(text) } } ->
            "Flicks must use a direction and short text."
        else -> null
    }

    companion object {
        const val MIN_WIDTH = 75
        const val MAX_WIDTH = 150
        const val MAX_HOLDS = 8
        val DIRECTIONS = listOf("up", "down", "left", "right")

        fun from(language: Spoken, layout: String = language.layoutCode) =
            DesignedLayout(language, KeyboardLetters.rows(layout).map { row -> row.map { DesignedKey(it) } })

        fun primary(key: Char): Boolean = (key.isLetter() && !key.isUpperCase() && key.lowercaseChar() == key) ||
            key in "'\",.;:/?-"

        fun action(text: String): Boolean {
            if (text.isEmpty() || text.length > 16 || text != text.trim()) return false
            val points = text.codePoints().toArray()
            return points.size <= 8 && points.any { Character.isLetterOrDigit(it) ||
                !Character.isWhitespace(it) && Character.getType(it) !in setOf(
                    Character.FORMAT.toInt(), Character.NON_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt(),
                    Character.COMBINING_SPACING_MARK.toInt())
            } && points.none {
                Character.isISOControl(it) || Character.getType(it) in setOf(
                    Character.SURROGATE.toInt(), Character.LINE_SEPARATOR.toInt(), Character.PARAGRAPH_SEPARATOR.toInt(),
                    Character.UNASSIGNED.toInt()) ||
                    Character.getType(it) == Character.FORMAT.toInt() && it != 0x200C && it != 0x200D
            }
        }
    }
}

internal enum class LayoutPreset(val label: String, val language: Spoken, val code: String) {
    Qwerty("QWERTY", Spoken.English, "en"),
    Colemak("Colemak", Spoken.English, "colemak"),
    Dvorak("Dvorak", Spoken.English, "dvorak"),
    Azerty("AZERTY", Spoken.French, "fr");

    fun layout() = DesignedLayout.from(language, code)
}

/** Versioned, text-only layout data. Only exact schema fields are accepted. */
internal object LayoutFile {
    private const val FORMAT = "hex-key-layout"
    const val LIMIT = 32 * 1024

    fun read(input: InputStream): String {
        val bytes = ByteArray(LIMIT + 1)
        var size = 0
        while (size < bytes.size) {
            val count = input.read(bytes, size, bytes.size - size)
            if (count < 0) return bytes.decodeToString(0, size, throwOnInvalidSequence = true)
            if (count == 0) throw java.io.IOException("The layout file could not be read.")
            size += count
        }
        throw IllegalArgumentException("The layout file is larger than 32 KB.")
    }

    fun decode(text: String): DesignedLayout {
        require(text.length <= LIMIT) { "The layout file is larger than 32 KB." }
        val fields = StrictJson.parse(text.removePrefix("\uFEFF"), maxDepth = 5).members("format", "version", "language", "rows", "flicksEnabled")
        require(fields["format"] == Json.Str(FORMAT) && fields["version"] == Json.Num("1")) { "Unsupported layout file version." }
        val language = Spoken.entries.firstOrNull { fields["language"] == Json.Str(it.layoutCode) }
            ?: throw IllegalArgumentException("Unknown layout language.")
        val enabled = (fields["flicksEnabled"] as? Json.Bool)?.value ?: badFields()
        val rows = fields["rows"].items().map { row -> row.items().map { item ->
            val key = item.members("key", "width", "holds", "flicks")
            val mark = key["key"].string().singleOrNull() ?: badFields()
            val width = (key["width"] as? Json.Num)?.text?.toIntOrNull() ?: badFields()
            val holds = key["holds"].takeUnless { it == Json.Null }?.items()?.map { it.string() }
            val flicks = (key["flicks"] as? Json.Obj)?.members?.mapValues { it.value.string() } ?: badFields()
            DesignedKey(mark, width, holds, flicks)
        } }
        val layout = DesignedLayout(language, rows, enabled)
        layout.problem()?.let { throw IllegalArgumentException(it) }
        return layout
    }

    fun encode(layout: DesignedLayout): String {
        require(layout.problem() == null)
        return buildString {
            append("{\n  \"format\": \"$FORMAT\", \"version\": 1, \"language\": \"${layout.language.layoutCode}\",")
            append("\n  \"flicksEnabled\": ${layout.flicksEnabled},\n  \"rows\": [\n")
            layout.rows.forEachIndexed { index, row ->
                if (index > 0) append(",\n")
                append("    ").append(row.joinToString(",", "[", "]") { key ->
                    val holds = key.holds?.joinToString(",", "[", "]", transform = ::quote) ?: "null"
                    val flicks = key.flicks.entries.joinToString(",", "{", "}") { (direction, text) ->
                        "${quote(direction)}:${quote(text)}"
                    }
                    "{\"key\":${quote(key.key.toString())},\"width\":${key.width},\"holds\":$holds,\"flicks\":$flicks}"
                })
            }
            append("\n  ]\n}\n")
        }
    }

    // Validated keys and actions cannot contain JSON control characters.
    private fun quote(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    private fun badFields(): Nothing = throw IllegalArgumentException("Invalid layout file fields.")
    private fun Json?.members(vararg names: String) =
        (this as? Json.Obj)?.members?.takeIf { it.keys == names.toSet() } ?: badFields()
    private fun Json?.items() = (this as? Json.Arr)?.items ?: badFields()
    private fun Json?.string() = (this as? Json.Str)?.value ?: badFields()
}
