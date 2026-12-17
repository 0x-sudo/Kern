package ly.anoma.hex.keyboard

import ly.anoma.hex.R

internal sealed interface AccessKey {
    data class Group(val range: String, val keys: List<AccessKey>, val name: Int = R.string.access_letters) : AccessKey
    data class Text(val value: String, val name: Int? = null) : AccessKey
    data object Delete : AccessKey
    data object Cancel : AccessKey
}

internal class AccessCursor {
    private val path = mutableListOf<AccessKey.Group>()
    private var index = 0
    val inGroup get() = path.isNotEmpty()
    val keys get() = (path.lastOrNull()?.keys ?: root) + AccessKey.Cancel
    val selected get() = keys[index]

    fun advance() { index = (index + 1) % keys.size }

    fun select(key: AccessKey): AccessKey? {
        if (key !in keys) return null
        index = 0
        return when (key) {
            is AccessKey.Group -> { path.add(key); null }
            AccessKey.Cancel -> if (inGroup) { path.removeAt(path.lastIndex); null } else key
            else -> { path.clear(); key }
        }
    }

    fun reset() {
        path.clear()
        index = 0
    }

    private companion object {
        fun group(chars: String, name: Int = R.string.access_letters) =
            AccessKey.Group("${chars.first()}–${chars.last()}", chars.map { AccessKey.Text(it.toString()) }, name)

        val root = listOf(
            group("abcde"), group("fghij"), group("klmno"), group("pqrst"), group("uvwxyz"),
            AccessKey.Group("", listOf(
                group("01234", R.string.access_digits), group("56789", R.string.access_digits),
                AccessKey.Text(".", R.string.access_period), AccessKey.Text(",", R.string.access_comma),
                AccessKey.Text("?", R.string.access_question_mark), AccessKey.Text("!", R.string.access_exclamation_mark),
                AccessKey.Text("'", R.string.access_apostrophe),
            ), R.string.access_numbers_symbols),
            AccessKey.Text(" ", R.string.access_space), AccessKey.Delete,
        )
    }
}
