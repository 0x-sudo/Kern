package ly.anoma.hex.keyboard

import android.content.SharedPreferences
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/** Applies reach geometry to the actual row bounds so drawing, touch dispatch and accessibility agree. */
internal class ReachBoard(
    private val plane: View,
    private val rows: LinearLayout,
    private val bottom: KeyRowLayout,
    landscape: Boolean,
    ink: Int,
    private val settle: () -> Unit,
    private val geometryChanged: () -> Unit,
) {
    private val context = plane.context
    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).roundToInt()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val prefs = ReachPreferences(context, landscape)
    var mode = prefs.mode
        private set
    var calibration = prefs.calibration(mode)
        private set
    var filterMotion = prefs.motorFilter
        private set
    var trackpad = prefs.trackpad
        private set
    var sensitivity = prefs.sensitivity
        private set
    var flicks = prefs.flicks
        private set
    var dragging = false
        private set
    var splitGap = 0
        private set
    val floatingExtra get() = if (mode == ReachMode.Floating) dp(28) + dp(42) else 0
    val handle = TextView(context).apply {
        gravity = Gravity.CENTER
        text = "⠿"
        setTextColor(ink)
        contentDescription = "Move floating keyboard. Activate to return to bottom center."
    }
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }

    init { bindHandle() }

    fun attach() {
        prefs.store.registerOnSharedPreferenceChangeListener(changed)
        refresh()
    }

    fun detach() { prefs.store.unregisterOnSharedPreferenceChangeListener(changed) }

    private fun refresh() {
        val nextMode = prefs.mode
        val nextCalibration = prefs.calibration(nextMode)
        if (nextMode != mode || nextCalibration != calibration) {
            mode = nextMode
            calibration = nextCalibration
            geometryChanged()
        }
        filterMotion = prefs.motorFilter
        trackpad = prefs.trackpad
        sensitivity = prefs.sensitivity
        flicks = prefs.flicks
        plane.requestLayout()
    }

    fun measure(width: Int, emojiOpen: Boolean) {
        val layout = if (emojiOpen) ReachMode.Full else mode
        val floating = layout == ReachMode.Floating
        val visibility = if (floating) View.VISIBLE else View.GONE
        if (handle.visibility != visibility) handle.visibility = visibility
        val bounds = ReachPreferences.bounds(layout, width, (prefs.splitGap * density).roundToInt(), calibration,
            prefs.floatingX, dp(400))
        val travel = if (floating) dp(42) else 0
        val top = (travel * prefs.floatingY).roundToInt()
        if (plane.paddingLeft != bounds.left || plane.paddingRight != bounds.right ||
            plane.paddingTop != top || plane.paddingBottom != travel - top)
            plane.setPadding(bounds.left, top, bounds.right, travel - top)
        splitGap = bounds.splitGap
        bottom.centerGap = splitGap
        for (i in 0 until rows.childCount) (rows.getChildAt(i) as? KeyRowLayout)?.centerGap = splitGap
    }

    private fun bindHandle() {
        var pointer = MotionEvent.INVALID_POINTER_ID
        var x = 0f
        var y = 0f
        var dx = 0f
        var dy = 0f
        fun translate(horizontal: Float, vertical: Float) {
            handle.translationX = horizontal; handle.translationY = vertical
            rows.translationX = horizontal; rows.translationY = vertical
            bottom.translationX = horizontal; bottom.translationY = vertical
        }
        handle.setOnClickListener {
            prefs.floatingX = .5f; prefs.floatingY = 1f
        }
        handle.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pointer = e.getPointerId(0); x = e.rawX; y = e.rawY
                    dx = 0f; dy = 0f; dragging = true; settle()
                }
                MotionEvent.ACTION_MOVE -> if (e.getPointerId(0) == pointer) {
                    dx = (e.rawX - x).coerceIn(-plane.paddingLeft.toFloat(), plane.paddingRight.toFloat())
                    dy = (e.rawY - y).coerceIn(-plane.paddingTop.toFloat(), plane.paddingBottom.toFloat())
                    translate(dx, dy)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pointer) {
                    pointer = MotionEvent.INVALID_POINTER_ID; dragging = false
                    translate(0f, 0f)
                    if (abs(dx) >= slop || abs(dy) >= slop) {
                        val free = plane.paddingLeft + plane.paddingRight
                        if (free > 0) prefs.floatingX = (plane.paddingLeft + dx) / free
                        prefs.floatingY = (plane.paddingTop + dy) / dp(42)
                    } else v.performClick()
                }
                MotionEvent.ACTION_CANCEL -> { pointer = MotionEvent.INVALID_POINTER_ID; dragging = false; translate(0f, 0f) }
            }
            true
        }
    }
}
