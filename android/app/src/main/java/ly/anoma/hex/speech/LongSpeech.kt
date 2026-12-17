package ly.anoma.hex.speech

import android.content.Context

internal const val LONG_SPEECH_SECONDS = 5 * 60
private const val LONG_SPEECH_KEY = "longDictation"

internal var Context.longDictation: Boolean
    get() = getSharedPreferences("speech", Context.MODE_PRIVATE).getBoolean(LONG_SPEECH_KEY, false)
    set(value) { getSharedPreferences("speech", Context.MODE_PRIVATE).edit().putBoolean(LONG_SPEECH_KEY, value).apply() }

/** PCM still queued for the model, including the recorder's reserved next chunk. */
internal class LongSpeechSlots(private val capacity: Int = 4) {
    private var held = 0

    @Synchronized fun reserve(): Boolean {
        if (held == capacity) return false
        held++
        return true
    }

    @Synchronized fun release() {
        check(held > 0)
        held--
    }
}

internal class LongSpeechChunks(private val rate: Int = 16_000) {
    data class Chunk(val pcm: ShortArray, val samples: Int, val continued: Boolean)

    private val pcm = ShortArray(rate * 12)
    private var count = 0
    private var carried = 0
    private var forced = false
    private var edges = SpeechEdges(rate)
    private var firstVoice = -1
    private var lastVoice = 0

    val remaining get() = pcm.size - count

    fun append(block: ShortArray, size: Int, voiced: Boolean): Chunk? {
        require(size in 0..minOf(block.size, rate))
        // A pause can leave a partial block of free space. Keep the whole next block.
        val pending = if (size > remaining) cut(overlap()) else null
        block.copyInto(pcm, count, endIndex = size)
        edges.block(count, size, voiced)
        if (voiced && firstVoice < 0) firstVoice = count
        count += size
        if (voiced) lastVoice = count
        val paused = count - lastVoice >= rate * 650 / 1000
        return when {
            paused && edges.first >= 0 && count - carried >= rate * 2 -> cut(SPEECH_LEAD_MS)
            remaining == 0 -> cut(overlap())
            else -> pending
        }
    }

    private fun overlap() = if (count - lastVoice <= rate * SPEECH_GAP_MS / 1000) 600 else SPEECH_LEAD_MS

    fun finish(): Chunk? = cut(overlapMs = 0)

    private fun cut(overlapMs: Int): Chunk? {
        val continued = forced && firstVoice in carried..carried + rate * SPEECH_LEAD_MS / 1000
        val chunk = if (edges.first < 0 && !continued) null else {
            val span = if (edges.first >= 0) speechSpan(edges.first, edges.last, count, rate)
                else speechSpan(firstVoice, lastVoice, count, rate)
            val start = if (continued) 0 else span.first
            val kept = span.last + 1 - start
            Chunk(ShortArray(maxOf(kept, rate * 11 / 10)).also {
                pcm.copyInto(it, startIndex = start, endIndex = span.last + 1)
            }, kept, continued)
        }
        forced = overlapMs > SPEECH_LEAD_MS && chunk != null
        val carryMs = if (forced) overlapMs else minOf(overlapMs, SPEECH_LEAD_MS)
        carried = rate * carryMs / 1000
        if (carried > 0) pcm.copyInto(pcm, startIndex = count - carried, endIndex = count)
        // The carry is context only: silence after a forced cut cannot emit it again.
        count = carried
        edges = SpeechEdges(rate)
        firstVoice = -1
        lastVoice = carried
        return chunk
    }
}

/** Keep the last good choice for ambiguous phrases. A forced cut inside speech is not a new phrase. */
internal fun phraseOptions(options: SpeechOptions, last: DictationLanguage?, continued: Boolean): SpeechOptions {
    val candidates = options.candidates
    if (candidates.size < 2 || last == null || last !in candidates) return options
    if (continued) return options.writtenIn(last).copy(candidates = listOf(last), fastEnglish = false)
    // Keep translation armed for any Spanish phrase, even when the preceding phrase was another language.
    return options.copy(spoken = last, candidates = listOf(last) + (candidates - last))
}

private val speechWord = Regex("\\S+")

/** shortcut: only remove a matching multi-word seam; use model word timestamps if one-word repeats become a problem. */
internal fun withoutSpeechOverlap(previous: String, next: String): String {
    val left = speechWord.findAll(previous).map { it.value }.toList().takeLast(5)
    val right = speechWord.findAll(next).take(5).toList()
    fun key(word: String) = word.trim('.', ',', ':', ';', '!', '?', '…').lowercase()
    for (size in minOf(left.size, right.size) downTo 2) {
        val words = left.takeLast(size).map(::key)
        if (words.all { it.any(Char::isLetterOrDigit) } && words == right.take(size).map { key(it.value) }) {
            return next.substring(right[size - 1].range.last + 1).trimStart()
        }
    }
    return next
}

/** The transcription thread owns this until it posts the final result. */
internal class LongSpeechTranscript(private val options: SpeechOptions) {
    private data class Phrase(val options: SpeechOptions, val raw: StringBuilder)
    data class Result(val text: String, val heard: String, val options: SpeechOptions)

    private val phrases = mutableListOf<Phrase>()
    private var previous = ""
    private var last: DictationLanguage? = null

    fun options(continued: Boolean) = phraseOptions(options, last, continued && previous.isNotEmpty())

    fun add(text: String, written: SpeechOptions, continued: Boolean): String {
        val raw = text.trim()
        if (raw.isBlank()) {
            previous = ""
            return ""
        }
        val prior = phrases.lastOrNull()
        val sameLanguage = prior != null && written.spoken == prior.options.spoken && written.translate == prior.options.translate
        val fresh = if (continued && sameLanguage) withoutSpeechOverlap(previous, raw) else raw
        previous = raw
        last = written.spoken
        if (fresh.isNotEmpty()) {
            if (prior != null && sameLanguage) prior.raw.append(' ').append(fresh)
            else phrases += Phrase(written, StringBuilder(fresh))
        }
        return fresh
    }

    fun result(): Result? {
        val first = phrases.firstOrNull() ?: return null
        val text = phrases.map { SpokenText.format(it.raw.toString(), it.options) }
            .filter(String::isNotEmpty).joinToString(" ")
        // The editor uses one language for typing continuity and can only track single-language fixes.
        val written = if (phrases.size == 1) first.options else first.options.copy(learnFixes = false)
        return Result(text, phrases.joinToString(" ") { it.raw }, written)
    }
}
