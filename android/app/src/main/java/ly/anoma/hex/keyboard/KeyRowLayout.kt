package ly.anoma.hex.keyboard

import android.content.Context
import android.view.View
import android.view.ViewGroup
import kotlin.math.roundToInt

/** One row of keys on a grid of cells. Each key's keycap spans its cells less half the gap on each
 * side; its touch target runs to the middle of the gaps around it, and the first and last keys'
 * reach the row's ends, so every point of the row types a key. A key's padding is its keycap's
 * place inside its target. Keys are read left to right by where they start, and a gone key takes no
 * room, so [place] can move a key in place without taking it out of the row (a finger already on
 * another key keeps its press). */
internal class KeyRowLayout(context: Context, private val cells: Float, private val side: Float,
                            private val gap: Float, private val insetTop: Int, private val insetBottom: Int) : ViewGroup(context) {
    private class Span(val start: Float, val width: Float) : LayoutParams(MATCH_PARENT, MATCH_PARENT)

    var centerGap: Int = 0
        set(value) {
            val next = value.coerceAtLeast(0)
            if (field != next) { field = next; requestLayout() }
        }
    private var splitCoordinates: KeyRowSplit? = null

    /** Removes this row's gap from a row-local physical x coordinate. */
    fun continuousX(x: Double): Double = splitCoordinates?.continuous(x) ?: x

    fun add(view: View, start: Float, width: Float) = addView(view, Span(start, width))

    /** Moves [view], already in the row, to [start] and [width] cells. */
    fun place(view: View, start: Float, width: Float) {
        val span = view.layoutParams as Span
        if (span.start != start || span.width != width) view.layoutParams = Span(start, width)
    }

    private fun span(v: View) = v.layoutParams as Span
    private fun shown(): List<View> {
        val out = ArrayList<View>(childCount)
        for (i in 0 until childCount) getChildAt(i).takeIf { it.visibility != GONE }?.let(out::add)
        out.sortBy { span(it).start }
        return out
    }
    private fun capLeft(v: View, cell: Float): Int = (side + span(v).start * cell + gap / 2).roundToInt()
    private fun capRight(v: View, cell: Float): Int = span(v).let { (side + (it.start + it.width) * cell - gap / 2).roundToInt() }
    private fun hitLeft(keys: List<View>, i: Int, cell: Float) = if (i == 0) 0 else (capRight(keys[i - 1], cell) + capLeft(keys[i], cell)) / 2
    private fun hitRight(keys: List<View>, i: Int, cell: Float, width: Int) =
        if (i == keys.lastIndex) width else (capRight(keys[i], cell) + capLeft(keys[i + 1], cell)) / 2
    private fun cell(width: Int) = (width - 2 * side) / cells

    /** Move the key boundary nearest the midpoint to the physical center, then open the gap there. */
    private fun split(keys: List<View>, width: Int): Int {
        splitCoordinates = null
        if (keys.size < 2 || width < 4 || centerGap == 0) return keys.size
        val gap = centerGap.coerceAtMost(width / 2)
        val gridWidth = width - gap
        val cell = cell(gridWidth)
        val afterGap = (1..keys.lastIndex).minBy { kotlin.math.abs(hitLeft(keys, it, cell) - gridWidth / 2f) }
        val seam = hitLeft(keys, afterGap, cell)
        if (seam <= 0 || seam >= gridWidth) return keys.size
        splitCoordinates = KeyRowSplit(gridWidth, gap, seam)
        return afterGap
    }

    private fun physical(x: Int, rightHalf: Boolean) = splitCoordinates?.physical(x, rightHalf) ?: x

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        val keys = shown()
        val afterGap = split(keys, width)
        val gridWidth = splitCoordinates?.logicalWidth ?: width
        val cell = cell(gridWidth)
        for ((i, child) in keys.withIndex()) {
            val rightHalf = i >= afterGap
            val left = physical(hitLeft(keys, i, cell), rightHalf)
            val right = physical(hitRight(keys, i, cell, gridWidth), rightHalf)
            (child as? KeyCap)?.faceEdges(i == 0 || i == afterGap, i == keys.lastIndex || i == afterGap - 1)
            child.setPadding(physical(capLeft(child, cell), rightHalf) - left, insetTop,
                right - physical(capRight(child, cell), rightHalf), insetBottom)
            child.measure(MeasureSpec.makeMeasureSpec(right - left, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val keys = shown()
        val afterGap = split(keys, r - l)
        val gridWidth = splitCoordinates?.logicalWidth ?: (r - l)
        val cell = cell(gridWidth)
        for ((i, child) in keys.withIndex()) {
            val rightHalf = i >= afterGap
            child.layout(physical(hitLeft(keys, i, cell), rightHalf), 0,
                physical(hitRight(keys, i, cell, gridWidth), rightHalf), b - t)
        }
    }
}

/** Each side stretches to the same physical center gap, even when the logical seam differs by row. */
internal class KeyRowSplit(val logicalWidth: Int, gap: Int, private val seam: Int) {
    private val gapLeft = logicalWidth / 2
    private val gapRight = gapLeft + gap
    private val leftScale = gapLeft.toDouble() / seam
    private val rightScale = (logicalWidth - gapLeft).toDouble() / (logicalWidth - seam)

    fun physical(x: Int, rightHalf: Boolean): Int =
        (if (rightHalf) gapRight + (x - seam) * rightScale else x * leftScale).roundToInt()

    fun continuous(x: Double): Double = when {
        x < gapLeft -> x / leftScale
        x > gapRight -> seam + (x - gapRight) / rightScale
        else -> seam.toDouble()
    }
}
