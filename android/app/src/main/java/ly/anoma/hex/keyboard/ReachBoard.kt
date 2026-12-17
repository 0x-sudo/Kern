package ly.anoma.hex.keyboard

import android.content.SharedPreferences
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/** Applies reach geometry to the actual row bounds so drawing, touch dispatch and accessibility agree. */
internal class ReachBoard(
    private val plane: ViewGroup,
    private val rows: LinearLayout,
    private val bottom: KeyRowLayout,
    landscape: Boolean,
    private val ink: Int,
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
    private val controlsHeight get() = maxOf(dp(48), move.lineHeight * 2 + dp(4))
    private val floatingTravel = dp(42)
    val floatingExtra get() = when {
        mode == ReachMode.Floating -> controlsHeight + floatingTravel
        mode.otherHand != null -> controlsHeight
        else -> 0
    }
    private fun control() = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
        gravity = Gravity.CENTER
        isAllCaps = false
        isFocusable = true
        textSize = 13f
        setTextColor(ink)
        setPadding(dp(4), 0, dp(4), 0)
        includeFontPadding = false
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }
    private val move = control().apply {
        text = "Drag to move · Tap to reset"
        contentDescription = "Move floating keyboard. Activate to return to bottom center."
    }
    private fun changeMode(next: ReachMode) {
        settle()
        prefs.mode = next
    }
    private val switchHand = control().apply {
        setOnClickListener { mode.otherHand?.let(::changeMode) }
    }
    private val fullWidth = control().apply {
        text = ReachMode.Full.label
        setOnClickListener { changeMode(ReachMode.Full) }
    }
    private val controls = listOf(switchHand, fullWidth, move)
    val handle = LinearLayout(context).apply {
        visibility = View.GONE
        orientation = LinearLayout.HORIZONTAL
        for (button in controls) {
            addView(button, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
    }
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }

    init { bindHandle() }

    fun attach() {
        val background = (plane.parent as? View)?.background as? ColorDrawable
        val labelColor = background?.let { studioInk(it.color) } ?: ink
        for (button in controls) button.setTextColor(labelColor)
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
        val otherHand = layout.otherHand
        handle.visibility = if (floating || otherHand != null) View.VISIBLE else View.GONE
        plane.clipToPadding = !floating
        val params = handle.layoutParams
        if (params.height != controlsHeight) {
            params.height = controlsHeight
            handle.layoutParams = params
        }
        handle.layoutDirection = if (layout == ReachMode.Right) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        move.visibility = if (floating) View.VISIBLE else View.GONE
        val handVisibility = if (otherHand != null) View.VISIBLE else View.GONE
        switchHand.visibility = handVisibility
        fullWidth.visibility = handVisibility
        if (otherHand != null && switchHand.text != otherHand.label) {
            switchHand.text = otherHand.label
            switchHand.contentDescription = "Switch to ${otherHand.label.lowercase()}"
        }
        // Ten common columns cannot all be 48 dp on a phone. Keep at least about 24 dp per column
        // when the window permits, and leave the saved calibration and gap intact.
        val bounds = ReachPreferences.bounds(layout, width, (prefs.splitGap * density).roundToInt(), calibration,
            prefs.floatingX, floatingLimit = dp(400), minimumKeysWidth = dp(240))
        val travel = if (floating) floatingTravel else 0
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
        var moved = false
        fun translate(horizontal: Float, vertical: Float) {
            handle.translationX = horizontal; handle.translationY = vertical
            rows.translationX = horizontal; rows.translationY = vertical
            bottom.translationX = horizontal; bottom.translationY = vertical
        }
        fun drag(e: MotionEvent, index: Int) {
            val horizontal = e.getRawX(index) - x
            val vertical = e.getRawY(index) - y
            moved = moved || abs(horizontal) >= slop || abs(vertical) >= slop
            if (!moved) return
            dx = horizontal.coerceIn(-plane.paddingLeft.toFloat(), plane.paddingRight.toFloat())
            dy = vertical.coerceIn(-plane.paddingTop.toFloat(), plane.paddingBottom.toFloat())
            translate(dx, dy)
        }
        move.setOnClickListener { prefs.resetFloating() }
        move.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pointer = e.getPointerId(0); x = e.rawX; y = e.rawY
                    dx = 0f; dy = 0f; moved = false; dragging = true; settle()
                }
                MotionEvent.ACTION_MOVE -> e.findPointerIndex(pointer).takeIf { it >= 0 }?.let { drag(e, it) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pointer) {
                    drag(e, e.actionIndex)
                    pointer = MotionEvent.INVALID_POINTER_ID; dragging = false
                    translate(0f, 0f)
                    if (moved) {
                        val free = plane.paddingLeft + plane.paddingRight
                        val nextX = if (free > 0) (plane.paddingLeft + dx) / free else prefs.floatingX
                        prefs.moveFloating(nextX, (plane.paddingTop + dy) / floatingTravel)
                    } else v.performClick()
                }
                MotionEvent.ACTION_CANCEL -> { pointer = MotionEvent.INVALID_POINTER_ID; dragging = false; translate(0f, 0f) }
            }
            true
        }
    }
}
