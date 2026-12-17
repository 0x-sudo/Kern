package ly.anoma.hex.keyboard

import kotlin.math.abs

internal data class DwellPoint(val x: Float, val y: Float) {
    fun moved(to: DwellPoint, slop: Int) = abs(x - to.x) > slop || abs(y - to.y) > slop
}

/** A completed hover cannot select the same key again, or select a new key that replaced it in place. */
internal class AccessHover(private val slop: Int) {
    private var target: Int? = null
    private var point: DwellPoint? = null

    fun blocked(id: Int, at: DwellPoint) = target == id || point?.moved(at, slop) == false

    fun fired(id: Int, at: DwellPoint) {
        target = id
        point = at
    }

    fun left(id: Int) {
        if (target == id) target = null
    }

    fun clear() {
        target = null
        point = null
    }
}
