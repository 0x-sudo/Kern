package ly.anoma.hex.keyboard

/** Formats strict JSON without converting numbers, sorting names or discarding repeated names. */
internal object TextToolJson {
    fun format(text: String, pretty: Boolean): String? = try {
        Formatter(text, pretty).format()
    } catch (_: IllegalArgumentException) {
        null
    }

    private val number = Regex("""-?(?:0|[1-9][0-9]*+)(?:\.[0-9]++)?(?:[eE][+-]?[0-9]++)?""")

    private class Formatter(private val text: String, private val pretty: Boolean) {
        private val output = StringBuilder(text.length)
        private var index = 0

        fun format(): String {
            value(0)
            skipSpace()
            require(index == text.length)
            return output.toString()
        }

        private fun value(depth: Int) {
            require(depth <= 32)
            skipSpace()
            when (text.getOrNull(index) ?: throw IllegalArgumentException()) {
                '{' -> container(depth, objectValue = true)
                '[' -> container(depth, objectValue = false)
                '"' -> string()
                't' -> literal("true")
                'f' -> literal("false")
                'n' -> literal("null")
                '-', in '0'..'9' -> {
                    val token = number.matchAt(text, index) ?: throw IllegalArgumentException()
                    output.append(token.value)
                    index += token.value.length
                }
                else -> throw IllegalArgumentException()
            }
        }

        private fun container(depth: Int, objectValue: Boolean) {
            val close = if (objectValue) '}' else ']'
            output.append(text[index++])
            skipSpace()
            if (!consume(close)) {
                do {
                    skipSpace()
                    indent(depth + 1)
                    if (objectValue) {
                        string()
                        skipSpace()
                        require(consume(':'))
                        output.append(if (pretty) ": " else ":")
                    }
                    value(depth + 1)
                    skipSpace()
                    val comma = consume(',')
                    if (comma) output.append(',')
                } while (comma)
                require(consume(close))
                indent(depth)
            }
            output.append(close)
        }

        private fun string() {
            val start = index
            require(consume('"'))
            while (index < text.length) {
                val char = text[index++]
                when {
                    char == '"' -> {
                        output.append(text, start, index)
                        return
                    }
                    char == '\\' -> {
                        val escape = text.getOrNull(index++)
                        if (escape == 'u') repeat(4) {
                            val digit = text.getOrNull(index++)
                            require(digit != null && (digit in '0'..'9' || digit in 'a'..'f' || digit in 'A'..'F'))
                        } else require(escape != null && escape in "\"\\/bfnrt")
                    }
                    else -> require(char >= ' ')
                }
            }
            throw IllegalArgumentException()
        }

        private fun literal(token: String) {
            require(text.startsWith(token, index))
            index += token.length
            output.append(token)
        }

        private fun skipSpace() {
            while (index < text.length && text[index] in " \t\r\n") index++
        }

        private fun consume(char: Char): Boolean {
            if (text.getOrNull(index) != char) return false
            index++
            return true
        }

        private fun indent(depth: Int) {
            if (pretty) output.append('\n').append("  ".repeat(depth))
            require(output.length <= 65_536)
        }
    }
}
