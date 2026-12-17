package ly.anoma.hex.typing

import java.text.Normalizer
import java.util.Locale

/** Ranked completions for explicit selection in the strip. Never used to replace typed text. */
internal class PolishWords(ranked: List<String>) {
    private val buckets = ranked.groupBy { fold(it.take(2)) }

    fun suggest(typed: String): List<String> {
        // NFC can use two characters per letter before normalization.
        if (typed.length !in 2..64) return emptyList()
        val original = Normalizer.normalize(typed, Normalizer.Form.NFC)
        val prefix = original.lowercase(Locale.ROOT)
        if (prefix.length !in 2..32 || !prefix.all { it in 'a'..'z' || it in marks }) return emptyList()
        val key = fold(prefix.take(2))
        val uppercase = original.all(Char::isUpperCase)
        return buckets[key].orEmpty().asSequence()
            .filter { word ->
                word != prefix && word.length in prefix.length..(prefix.length + 8) &&
                    prefix.indices.all { i -> word[i] == prefix[i] || base(word[i]) == prefix[i] }
            }
            .take(2)
            .map { word ->
                if (uppercase) word.uppercase(Locale.ROOT)
                else word.mapIndexed { i, c -> if (original.getOrNull(i)?.isUpperCase() == true) c.uppercaseChar() else c }
                    .joinToString("")
            }
            .toList()
    }

    companion object {
        const val ASSET = "polish/words.txt"
        private const val marks = "ąćęłńóśźż"
        private const val bases = "acelnoszz"
        private fun base(letter: Char) = bases.getOrNull(marks.indexOf(letter)) ?: letter
        private fun fold(word: String) = word.map(::base).joinToString("")
    }
}
