package ly.anoma.hex.keyboard

internal object LayerSelection {
    const val reach = 128

    /** Offsets in the editor use UTF-16. Treat underscores as identifier joiners but not as word characters. */
    fun range(text: String, offset: Int, start: Int, end: Int, identifier: Boolean): IntRange? {
        if (offset < 0 || offset > Int.MAX_VALUE - text.length ||
            start !in 0..end || end > text.length || splitsPair(text, start) || splitsPair(text, end)
        ) return null

        val word = token(text, start, end, joinUnderscores = false)
        val expand = identifier || (start != end && word != null && word.first == start && word.last + 1 == end)
        val range = (if (expand) token(text, start, end, joinUnderscores = true) else word) ?: return null
        if (range.first == 0 && offset > 0 || range.last == text.lastIndex && text.length - end >= reach) return null
        if (range.first == start && range.last + 1 == end) return null
        return (range.first + offset)..(range.last + offset)
    }

    private fun token(text: String, start: Int, end: Int, joinUnderscores: Boolean): IntRange? {
        fun accepts(codePoint: Int): Boolean = Character.isLetterOrDigit(codePoint) ||
            Character.getType(codePoint) in marks || (joinUnderscores && codePoint == '_'.code)

        var left = start
        var right = start
        if (start != end && (start == text.length || !accepts(text.codePointAt(start)))) return null
        while (left > 0 && accepts(text.codePointBefore(left))) {
            left -= Character.charCount(text.codePointBefore(left))
        }
        while (right < text.length && accepts(text.codePointAt(right))) {
            right += Character.charCount(text.codePointAt(right))
        }
        return if (left < right && right >= end) left until right else null
    }

    private fun splitsPair(text: String, at: Int) =
        at in 1 until text.length && text[at - 1].isHighSurrogate() && text[at].isLowSurrogate()

    private val marks = setOf(Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(),
        Character.ENCLOSING_MARK.toInt())
}