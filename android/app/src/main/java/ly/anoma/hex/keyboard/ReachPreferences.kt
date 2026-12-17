package ly.anoma.hex.keyboard

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class ReachMode(val label: String) {
    Full("Full width"), Left("Left hand"), Right("Right hand"), Floating("Floating"), Split("Split");

    val otherHand: ReachMode?
        get() = when (this) {
            Left -> Right
            Right -> Left
            else -> null
        }
}

internal data class ReachCalibration(val width: Float = .76f, val inset: Float = 0f, val space: Float = 0f) {
    companion object {
        val targets = floatArrayOf(.18f, .82f, .5f, .62f, .32f)
        val rows = floatArrayOf(.25f, .25f, .8f, .45f, .6f)

        fun from(x: FloatArray, mode: ReachMode): ReachCalibration {
            val reach = abs(x[1] - x[0]) / (targets[1] - targets[0])
            val interiorBias = ((x[3] - targets[3]) + (x[4] - targets[4])) / 2
            val bias = ((x[0] - targets[0]) + (x[1] - targets[1]) + interiorBias * 2) / 4
            val width = (.76f * reach - abs(bias) / 2).coerceIn(.64f, .9f)
            val inset = when (mode) {
                ReachMode.Left -> bias
                ReachMode.Right -> -bias
                else -> abs(bias)
            }.coerceIn(0f, .08f)
            return ReachCalibration(width, inset, ((x[2] - targets[2]) * 5).coerceIn(-.7f, .7f))
        }
    }
}

internal data class ReachBounds(val left: Int, val right: Int, val splitGap: Int)

internal class ReachPreferences(context: Context, landscape: Boolean) {
    val store: SharedPreferences = context.getSharedPreferences("keyboard_reach", Context.MODE_PRIVATE)
    private val suffix = if (landscape) ".landscape" else ".portrait"
    private fun float(key: String, default: Float, low: Float, high: Float): Float =
        store.getFloat(key + suffix, default).takeIf { it.isFinite() }?.coerceIn(low, high) ?: default

    var mode: ReachMode
        get() = ReachMode.entries.firstOrNull { it.name == store.getString("mode$suffix", null) } ?: ReachMode.Full
        set(value) { store.edit().putString("mode$suffix", value.name).apply() }
    var splitGap: Float
        get() = float("gap", 42f, 18f, 100f)
        set(value) { store.edit().putFloat("gap$suffix", value).apply() }
    val floatingX: Float
        get() = float("floating_x", .5f, 0f, 1f)
    val floatingY: Float
        get() = float("floating_y", 1f, 0f, 1f)

    fun moveFloating(x: Float, y: Float) {
        store.edit().putFloat("floating_x$suffix", x).putFloat("floating_y$suffix", y).apply()
    }

    fun resetFloating() = moveFloating(.5f, 1f)

    var sensitivity: Float
        get() = float("sensitivity", 1f, .5f, 2f)
        set(value) { store.edit().putFloat("sensitivity$suffix", value).apply() }
    var motorFilter: Boolean
        get() = store.getBoolean("motor_filter$suffix", false)
        set(value) { store.edit().putBoolean("motor_filter$suffix", value).apply() }
    var trackpad: Boolean
        get() = store.getBoolean("trackpad$suffix", false)
        set(value) { store.edit().putBoolean("trackpad$suffix", value).apply() }
    var flicks: Boolean
        get() = store.getBoolean("flicks$suffix", false)
        set(value) { store.edit().putBoolean("flicks$suffix", value).apply() }

    private fun group(mode: ReachMode) = when (mode) {
        ReachMode.Left, ReachMode.Right -> mode.name
        else -> "two"
    }

    fun calibration(mode: ReachMode): ReachCalibration {
        val group = group(mode)
        return ReachCalibration(float("width.$group", .76f, .64f, .9f), float("inset.$group", 0f, 0f, .08f),
            float("space.$group", 0f, -.7f, .7f))
    }

    fun save(mode: ReachMode, calibration: ReachCalibration) {
        val group = group(mode)
        store.edit().putFloat("width.$group$suffix", calibration.width)
            .putFloat("inset.$group$suffix", calibration.inset).putFloat("space.$group$suffix", calibration.space).apply()
    }

    fun reset(mode: ReachMode) {
        val group = group(mode)
        store.edit().remove("width.$group$suffix").remove("inset.$group$suffix").remove("space.$group$suffix").apply()
    }

    companion object {
        fun bounds(mode: ReachMode, width: Int, gap: Int, calibration: ReachCalibration, floatingX: Float,
                   floatingLimit: Int = Int.MAX_VALUE, minimumKeysWidth: Int = 0): ReachBounds {
            if (mode == ReachMode.Full) return ReachBounds(0, 0, 0)
            val minWidth = minimumKeysWidth.coerceIn(0, width)
            val inset = (calibration.inset * width).roundToInt()
            if (mode == ReachMode.Split) {
                val desiredEdge = maxOf(inset, (width * (.76f - calibration.width).coerceAtLeast(0f) / 2).roundToInt())
                val usedGap = gap.coerceIn(0, minOf((width - 2 * desiredEdge) / 4, width - minWidth))
                val edge = desiredEdge.coerceAtMost((width - minWidth - usedGap) / 2)
                return ReachBounds(edge, edge, usedGap)
            }
            val compact = if (mode == ReachMode.Floating) minOf((width * minOf(.76f, calibration.width)).roundToInt(), floatingLimit)
                else (width * calibration.width).roundToInt()
            val free = width - compact.coerceAtLeast(minWidth)
            val left = when (mode) {
                ReachMode.Left -> inset
                ReachMode.Right -> free - inset
                else -> (free * floatingX).roundToInt()
            }.coerceIn(0, free)
            return ReachBounds(left, free - left, 0)
        }
    }
}
