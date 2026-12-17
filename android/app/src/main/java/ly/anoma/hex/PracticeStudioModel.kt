package ly.anoma.hex

import ly.anoma.hex.typing.AdaptiveTouchModel
import ly.anoma.hex.typing.KeyPoint

internal enum class PracticeTrack(val swipe: Boolean = false, val adaptive: Boolean = false) {
    Tap,
    AdaptedTap(adaptive = true),
    Swipe(swipe = true),
    AdaptedSwipe(swipe = true, adaptive = true),
}

internal data class PracticeRound(val track: PracticeTrack, val phrase: String) {
    val targets = if (track.swipe) phrase.split(' ') else phrase.map(Char::toString)
}

internal val practiceRounds = listOf(
    PracticeRound(PracticeTrack.Tap, "blue sky"),
    PracticeRound(PracticeTrack.AdaptedTap, "blue sky"),
    PracticeRound(PracticeTrack.AdaptedTap, "soft rain"),
    PracticeRound(PracticeTrack.Tap, "soft rain"),
    PracticeRound(PracticeTrack.Swipe, "fresh wind"),
    PracticeRound(PracticeTrack.AdaptedSwipe, "fresh wind"),
    PracticeRound(PracticeTrack.AdaptedSwipe, "warm light"),
    PracticeRound(PracticeTrack.Swipe, "warm light"),
)

internal data class PracticeTotals(
    val rounds: Long = 0,
    val targets: Long = 0,
    val firstTry: Long = 0,
    val errors: Long = 0,
    val corrections: Long = 0,
    val skipped: Long = 0,
    val characters: Long = 0,
    val milliseconds: Long = 0,
) {
    val accuracy: Double get() = if (targets == 0L) 0.0 else 100.0 * firstTry / targets
    val wpm: Double get() = if (milliseconds == 0L) 0.0 else 12_000.0 * characters / milliseconds

    operator fun plus(other: PracticeTotals) = PracticeTotals(
        rounds + other.rounds, targets + other.targets, firstTry + other.firstTry, errors + other.errors,
        corrections + other.corrections, skipped + other.skipped, characters + other.characters,
        milliseconds + other.milliseconds,
    )
}

internal class PracticeScore(private val round: PracticeRound) {
    var position = 0
        private set
    var totals = PracticeTotals()
        private set
    private var startedAt: Long? = null
    private var missed = false

    val target get() = round.targets.getOrNull(position)

    fun attempt(correct: Boolean, downAt: Long, upAt: Long, skip: Boolean = false) {
        val target = target ?: return
        val start = startedAt ?: downAt.also { startedAt = it }
        val elapsed = (upAt - start).coerceAtLeast(1_000)
        if (skip || !correct) {
            totals = totals.copy(errors = totals.errors + 1)
            if (!skip) {
                missed = true
                return
            }
        }
        // A recognized swipe enters its word and the following separator, if any.
        val characters = target.length + if (round.track.swipe && position < round.targets.lastIndex) 1 else 0
        totals = totals.copy(
            targets = totals.targets + 1,
            firstTry = totals.firstTry + if (correct && !missed && !skip) 1 else 0,
            corrections = totals.corrections + if (correct && missed && !skip) 1 else 0,
            skipped = totals.skipped + if (skip) 1 else 0,
            characters = totals.characters + if (skip) 0 else characters,
            milliseconds = elapsed,
        )
        missed = false
        position++
        if (this.target == null) totals = totals.copy(rounds = 1)
    }
}

internal object PracticeBoardGeometry {
    val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    val letters = rows.joinToString("")
    val centres = rows.flatMapIndexed { row, keys ->
        keys.indices.map { column -> KeyPoint((10 - keys.length) / 2.0 + column + .5, row + .5) }
    }
    val rowIndices = centres.map { it.y.toInt() }.toIntArray()
    const val WIDTH = 10.0
    const val HEIGHT = 3.0

    private fun distance(a: KeyPoint, b: KeyPoint) = Math.hypot(a.x - b.x, a.y - b.y)

    fun readTap(point: KeyPoint, calibration: PracticeCalibration?): Char? {
        if (point.x !in 0.0..WIDTH || point.y !in 0.0..HEIGHT) return null
        val centres = calibration?.adjusted ?: centres
        val slot = centres.indices.minBy { distance(centres[it], point) }
        return letters[slot].takeIf { distance(centres[slot], point) <= .76 }
    }

    fun swipe(word: String, first: KeyPoint) = PracticeSwipe(word.map { centres[letters.indexOf(it)] }, first)
}

// Supervised practice samples use the production model's shrinkage and bounds on a private table.
// The keyboard's activation requirements are for unsupervised learning and do not apply to this board.
internal class PracticeCalibration {
    private val model = AdaptiveTouchModel()
    private val table = model.ensureContext(1, 0)
    val target get() = PracticeBoardGeometry.letters.getOrNull(model.contexts[table].accepted)
    var adjusted = PracticeBoardGeometry.centres
        private set

    fun record(point: KeyPoint) {
        val target = target ?: return
        val slot = PracticeBoardGeometry.letters.indexOf(target)
        val centre = PracticeBoardGeometry.centres[slot]
        val dx = point.x - centre.x
        val dy = point.y - centre.y
        if (Math.hypot(dx, dy) > .8) return
        model.add(table, slot, dx.toFloat(), dy.toFloat(), 4f)
        if (this.target != null) return

        model.promote(table, PracticeBoardGeometry.rowIndices)
        adjusted = PracticeBoardGeometry.centres.mapIndexed { index, key ->
            KeyPoint(key.x + model.offsetX(table, index), key.y + model.offsetY(table, index))
        }
    }
}

// A guided swipe checks ordered letter visits and the end key. It keeps only the previous point.
internal class PracticeSwipe(private val centres: List<KeyPoint>, first: KeyPoint) {
    private var next = if (near(centres.first(), first)) 1 else 0
    private val validStart = next == 1
    private var previous = first

    fun move(point: KeyPoint) {
        val dx = point.x - previous.x
        val dy = point.y - previous.y
        val squared = dx * dx + dy * dy
        if (validStart && squared > 0.0 && next < centres.size) {
            var along = 0.0
            while (next < centres.size) {
                val target = centres[next]
                along = (((target.x - previous.x) * dx + (target.y - previous.y) * dy) / squared)
                    .coerceIn(along, 1.0)
                if (!near(target, KeyPoint(previous.x + along * dx, previous.y + along * dy))) break
                next++
            }
        }
        previous = point
    }

    fun finish(point: KeyPoint): Boolean {
        move(point)
        return next == centres.size && near(centres.last(), point)
    }

    private fun near(a: KeyPoint, b: KeyPoint) = Math.hypot(a.x - b.x, a.y - b.y) <= .62
}
