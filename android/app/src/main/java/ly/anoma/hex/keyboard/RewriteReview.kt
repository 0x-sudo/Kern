package ly.anoma.hex.keyboard

internal object RewriteReview {
    enum class Warning { Numbers, Links, Names, Negation }

    private val links = Regex("""(?:https?://|www\.)[^\s<>()]+|[\p{L}\p{N}._%+-]+@[\p{L}\p{N}.-]+\.[\p{L}]{2,}""",
        RegexOption.IGNORE_CASE)
    private val numbers = Regex("""(?:\p{Sc}\h*)?[+\-−]?\p{N}+(?:(?:[.,:/\-–]|[\u00a0\u202f])\p{N}+)*(?:\h*[%‰\p{Sc}])?""")
    // shortcut: capitalization only finds possible names in scripts with case; use entity tagging to cover more.
    private val names = Regex("""(?<![\p{L}\p{N}])\p{Lu}[\p{L}\p{M}]+(?:[-’'][\p{L}\p{M}]+)*""")
    private val negations = Regex(
        """(?<!\p{L})(?:not|never|no|none|nothing|without|nobody|neither|cannot|sin|nunca|jamás|nadie|nada|pas|jamais|sans|nicht|nie|kein(?:e|en|em|er|es)?)(?!\p{L})|n['’]t(?!\p{L})""",
        RegexOption.IGNORE_CASE,
    )

    fun warnings(source: String, draft: String): Set<Warning> = buildSet {
        fun linkValues(text: String) = links.findAll(text).map { it.value.trimEnd('.', ',', '!', '?', ';') }.sorted().toList()
        if (linkValues(source) != linkValues(draft)) add(Warning.Links)
        val original = links.replace(source, " ")
        val edited = links.replace(draft, " ")
        fun values(pattern: Regex, text: String) = pattern.findAll(text).map { it.value }.sorted().toList()
        if (values(numbers, original) != values(numbers, edited)) add(Warning.Numbers)
        val newNames = values(names, edited).toSet()
        if (names.findAll(original).any { it.value !in newNames }) add(Warning.Names)
        if (negations.findAll(original).count() != negations.findAll(edited).count()) add(Warning.Negation)
    }

    /** A word-level comparison. Whitespace remains visible but does not count as a word change. */
    fun diff(source: String, draft: String): Pair<List<Part>, List<Part>> {
        data class Word(val text: String, val start: Int)
        fun words(text: String) = Regex("""\S+""").findAll(text).map { Word(it.value, it.range.first) }.toList()
        val left = words(source)
        val right = words(draft)
        val lengths = Array(left.size + 1) { IntArray(right.size + 1) }
        for (i in left.indices.reversed()) {
            for (j in right.indices.reversed()) {
                lengths[i][j] = if (left[i].text == right[j].text) 1 + lengths[i + 1][j + 1]
                else maxOf(lengths[i + 1][j], lengths[i][j + 1])
            }
        }
        val keepLeft = mutableSetOf<Int>()
        val keepRight = mutableSetOf<Int>()
        var i = 0
        var j = 0
        while (i < left.size && j < right.size) {
            when {
                left[i].text == right[j].text -> {
                    keepLeft += left[i++].start
                    keepRight += right[j++].start
                }
                lengths[i + 1][j] >= lengths[i][j + 1] -> i++
                else -> j++
            }
        }
        fun parts(text: String, keep: Set<Int>) = Regex("""\S+|\s+""").findAll(text).map {
            Part(it.value, it.value.isNotBlank() && it.range.first !in keep)
        }.toList()
        return parts(source, keepLeft) to parts(draft, keepRight)
    }

    data class Part(val text: String, val changed: Boolean)
}
