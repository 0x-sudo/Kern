package ly.anoma.hex.keyboard

/** Review candidates are hints from spelling and punctuation, not acoustic confidence. */
internal object ReviewWords {
    private val candidate = Regex("""\p{N}+(?:[.,:/–-]\p{N}+)*|\p{Lu}[\p{L}\p{M}'’-]*""")
    fun ranges(text: String) = candidate.findAll(text).take(24).map { it.range }.toList()

    fun replace(text: String, range: IntRange, spoken: String): String {
        val replacement = spoken.trim().trimEnd('.', '!', '?')
        if (replacement.isEmpty() || replacement.length > 160) return text
        return text.replaceRange(range, replacement).takeIf { it.length <= EditAnchor.LIMIT } ?: text
    }
}