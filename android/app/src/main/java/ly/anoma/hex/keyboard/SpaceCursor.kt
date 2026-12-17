package ly.anoma.hex.keyboard

import android.view.KeyEvent
import java.text.BreakIterator
import kotlin.math.abs
import kotlin.math.sign

/** The space bar's touch, as Gboard's (black box, Pixel 8 emulator, API 36): a slide moves the cursor
 * along the line at once, one character after [start] of travel and one more each [step]; a press
 * that lifts within [QUICK_MS] types a space however far it drifted (Gboard: 150 ms always, 200 ms
 * for short drifts), and so does any press that never
 * moved the cursor. Only Hex's long press differs: held still, it opens the dictation-language menu, or with
 * Labs › Keyboard › Hold space to move the cursor it becomes a trackpad ([hold]), as iPhone Hex's space bar. */
internal class SpaceGesture(private val start: Float, private val step: Float, private val stillSlop: Float) {
    companion object { const val QUICK_MS = 180L }
    var sliding = false
        private set
    /** Held still past the hold delay with Labs › Keyboard › Hold space to move the cursor on ([hold]). */
    var held = false
        private set
    private var originX = 0f
    private var lastX = 0f
    private var originY = 0f
    private var downAt = 0L
    private var moved = 0f

    fun down(x: Float, y: Float, time: Long) { sliding = false; held = false; originX = x; lastX = x; originY = y; downAt = time; moved = 0f }

    /** The finger moved: how many characters the cursor should be from where it was, or null until it slides. */
    fun move(x: Float, y: Float, time: Long, twoDimensional: Boolean = false): Int? {
        val dx = x - originX
        lastX = x
        if (held) return dx.sign.toInt() * (abs(dx) / step).toInt()
        moved = maxOf(moved, abs(dx), abs(y - originY))
        if (!sliding && maxOf(abs(dx), if (twoDimensional) abs(y - originY) else 0f) >= start && time - downAt >= QUICK_MS) sliding = true
        return if (sliding) dx.sign.toInt() * characters(abs(dx)) else null
    }

    fun characters(distance: Float) = if (distance < start) 0 else ((distance - start) / step).toInt() + 1

    /** The press was held still past the hold delay: the bar is a trackpad from where the finger is now, as iPhone
     * Hex's (one character each [step], no [start] to travel first), and lifting types nothing, moved or not. */
    fun hold() { held = true; sliding = true; originX = lastX }

    /** Still enough for a long press to mean the menu. */
    val still get() = moved < stillSlop

    /** The finger lifted: true when the press types its space. */
    fun up() = !sliding
}

/** Moves the cursor whole characters (grapheme clusters, so 👍🏽 is one) from where a slide began: left
 * from the selection's start, right from its end. Without a known position, or in a password field
 * whose text it shouldn't read, it steps with arrow keys instead. */
internal class CursorSlide(private val target: KeyboardTextTarget, start: Int, end: Int, readable: Boolean) {
    private val window = 2000
    private val left: IntArray
    private val right: IntArray
    private val beforeText = if (readable && start >= 0 && end >= 0) target.before(window) else null
    private val afterText = if (beforeText != null) target.after(window) else null
    private val arrows = beforeText == null || afterText == null
    private val originStart: Int
    private val originEnd: Int
    private var at = 0

    init {
        originStart = if (arrows) 0 else maxOf(start, beforeText.orEmpty().length)
        originEnd = if (arrows) 0 else maxOf(end, originStart)
        left = boundaries(beforeText.orEmpty(), backwards = true)
        right = boundaries(afterText.orEmpty(), backwards = false)
    }

    /** Moves to [characters] from the origin; true when the cursor moved (false at the text's start or end, or
     * already there). With arrow keys the text's ends can't be read, so any step counts as a move. */
    fun moveTo(characters: Int): Boolean {
        if (arrows) {
            if (characters == at) return false
            while (at > characters) { target.sendKey(KeyEvent.KEYCODE_DPAD_LEFT); at-- }
            while (at < characters) { target.sendKey(KeyEvent.KEYCODE_DPAD_RIGHT); at++ }
            return true
        }
        val next = characters.coerceIn(-left.size, right.size)
        if (next == at) return false
        at = next
        when {
            next < 0 -> {
                val pos = (originStart - left[-next - 1]).coerceIn(0, originStart)
                target.setSelection(pos, pos)
            }
            next > 0 -> {
                val pos = originEnd + right[next - 1]
                target.setSelection(pos, pos)
            }
            else -> target.setSelection(originStart, originEnd)
        }
        return true
    }

    private var trackpad: TrackpadCursor? = null
    private var trackpadArrows = arrows

    /** Moves from the current caret. Prefer a bounded editor snapshot; fall back to editor arrow events. */
    fun track(dx: Int, dy: Int, selecting: Boolean, byWord: Boolean, arrow: (Int, Boolean, Boolean) -> Unit): Boolean {
        if (dx == 0 && dy == 0) return false
        if (!trackpadArrows) {
            val cursor = trackpad ?: run {
                val selection = if (originStart == originEnd) "" else target.selected()
                if (selection == null || selection.length != originEnd - originStart || selection.length > window) {
                    trackpadArrows = true
                    null
                } else {
                    TrackpadCursor(beforeText.orEmpty(), selection, afterText.orEmpty(), originStart)
                        .also { trackpad = it }
                }
            }
            if (cursor != null) {
                if (!cursor.move(dx, dy, selecting, byWord)) return false
                if (target.setSelection(cursor.start, cursor.end)) return true
                trackpadArrows = true
            }
        }
        repeat(abs(dy).coerceAtMost(16)) { arrow(if (dy < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN, selecting, false) }
        repeat(abs(dx).coerceAtMost(16)) { arrow(if (dx < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT, selecting, byWord) }
        return true
    }

    private companion object {
        /** UTF-16 distances from the cursor to each character boundary, nearest first. */
        fun boundaries(text: String, backwards: Boolean): IntArray {
            if (text.isEmpty()) return IntArray(0)
            val it = BreakIterator.getCharacterInstance().apply { setText(text) }
            val out = ArrayList<Int>()
            if (backwards) {
                var p = it.last()
                while (true) { p = it.previous(); if (p == BreakIterator.DONE) break; out.add(text.length - p) }
            } else {
                var p = it.first()
                while (true) { p = it.next(); if (p == BreakIterator.DONE) break; out.add(p) }
            }
            return out.toIntArray()
        }
    }
}

/** Relative movement accumulates sub-step motion instead of rounding each event independently. */
internal class TrackpadSteps(private val step: Float) {
    private var x = 0f
    private var y = 0f
    private var pendingX = 0f
    private var pendingY = 0f
    var horizontal = 0
        private set
    var vertical = 0
        private set

    fun reset(x: Float, y: Float) {
        this.x = x; this.y = y
        pendingX = 0f; pendingY = 0f; horizontal = 0; vertical = 0
    }

    fun move(x: Float, y: Float, sensitivity: Float, filtered: Boolean) {
        val threshold = step / sensitivity * if (filtered) 1.25f else 1f
        pendingX += x - this.x; pendingY += y - this.y
        this.x = x; this.y = y
        horizontal = (pendingX / threshold).toInt()
        vertical = (pendingY / threshold).toInt()
        pendingX -= horizontal * threshold
        pendingY -= vertical * threshold
    }
}

/** Logical text lines are available through InputConnection without querying display geometry. */
internal class TrackpadCursor(before: String, selected: String, after: String, origin: Int) {
    private val text = before + selected + after
    private val units = BreakIterator.getCharacterInstance().also { it.setText(text) }
    private val offset = origin - before.length
    private var caret = before.length + selected.length
    private var anchor = before.length
    private var initialSelection = selected.isNotEmpty()
    private var selecting = false
    private var preferredColumn = -1
    val start get() = offset + anchor
    val end get() = offset + caret

    fun move(dx: Int, dy: Int, select: Boolean, byWord: Boolean): Boolean {
        if (dx == 0 && dy == 0) return false
        val old = caret
        val oldAnchor = anchor
        // Match a horizontal Space slide: left starts at the beginning of the selection.
        if (initialSelection && !select && (dy < 0 || dy == 0 && dx < 0)) caret = anchor
        initialSelection = false
        if (select && !selecting) anchor = caret
        selecting = select
        if (dy != 0) {
            if (preferredColumn < 0) preferredColumn = column()
            repeat(abs(dy).coerceAtMost(16)) { moveLine(dy < 0) }
        }
        if (dx != 0) {
            preferredColumn = -1
            repeat(abs(dx).coerceAtMost(16)) { moveAlong(dx < 0, byWord) }
        }
        if (!select) anchor = caret
        return caret != old || anchor != oldAnchor
    }

    private fun previous(at: Int) = units.preceding(at).takeIf { it != BreakIterator.DONE } ?: 0
    private fun next(at: Int) = units.following(at).takeIf { it != BreakIterator.DONE } ?: text.length
    private fun lineStart(at: Int) = if (at == 0) 0 else text.lastIndexOf('\n', at - 1) + 1
    private fun lineEnd(at: Int) = text.indexOf('\n', at).takeIf { it >= 0 } ?: text.length
    private fun column(): Int {
        var pos = lineStart(caret)
        var column = 0
        while (pos < caret) { pos = next(pos); column++ }
        return column
    }

    private fun moveLine(up: Boolean) {
        val begin = lineStart(caret)
        val end = lineEnd(caret)
        val target = if (up) {
            if (begin == 0) return
            lineStart(begin - 1)
        } else {
            if (end == text.length) return
            end + 1
        }
        val limit = lineEnd(target)
        caret = target
        repeat(preferredColumn) {
            if (caret >= limit) return
            caret = next(caret).coerceAtMost(limit)
        }
    }

    private fun moveAlong(left: Boolean, byWord: Boolean) {
        if (!byWord) {
            caret = if (left) previous(caret) else next(caret)
        } else if (left) {
            while (caret > 0 && text[caret - 1].isWhitespace()) caret = previous(caret)
            while (caret > 0 && !text[caret - 1].isWhitespace()) caret = previous(caret)
        } else {
            while (caret < text.length && text[caret].isWhitespace()) caret = next(caret)
            while (caret < text.length && !text[caret].isWhitespace()) caret = next(caret)
        }
    }
}
