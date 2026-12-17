package ly.anoma.hex.typing

import java.util.Locale

/** One completed-word request at a time. Only ready data is visible when the strip asks. */
internal class ContextScorer(private val enqueue: (Runnable) -> Unit, private val allowed: (TypingModel) -> Boolean) {
    private data class Request(val model: TypingModel, val previous: String)

    @Volatile private var requested: Request? = null
    private var ready: Map<String, Int> = emptyMap()
    private var running = false

    @Synchronized fun costs(model: TypingModel, previous: String?): Map<String, Int> {
        if (!allowed(model) || previous == null || previous.length !in 1..32 ||
            !previous.first().isLetter() || !previous.last().isLetter() ||
            previous.any { !it.isLetter() && it != '\'' && it != '’' }) {
            clear()
            return emptyMap()
        }
        val word = previous.lowercase(Locale.ROOT).replace('’', '\'')
        if (requested?.model === model && requested?.previous == word) return ready
        requested = Request(model, word)
        ready = emptyMap()
        if (!running) {
            running = true
            enqueue(Runnable(::drain))
        }
        return emptyMap()
    }

    @Synchronized fun clear() {
        requested = null
        ready = emptyMap()
    }

    private fun drain() {
        while (true) {
            val work = synchronized(this) {
                requested ?: run { running = false; return }
            }
            val scores = try {
                work.model.contextCosts(work.previous) { requested !== work || !allowed(work.model) }
            } catch (_: IndexOutOfBoundsException) {
                emptyMap()
            }
            synchronized(this) {
                if (requested === work) {
                    if (allowed(work.model)) ready = scores else clear()
                    running = false
                    return
                }
            }
        }
    }
}
/** Do not extract context from a URL, email address, handle or partial word. */
internal fun standaloneWord(before: String): String? {
    if (before.lastOrNull()?.isWhitespace() != true) return null
    val end = before.indexOfLast { !it.isWhitespace() } + 1
    var start = end
    while (start > 0 && !before[start - 1].isWhitespace()) {
        val c = before[--start]
        if (end - start > 32 || (!c.isLetter() && c != '\'' && c != '’')) return null
    }
    return if (start == end) null else before.substring(start, end)
}
