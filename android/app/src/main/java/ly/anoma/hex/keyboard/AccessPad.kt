package ly.anoma.hex.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import ly.anoma.hex.R

/** Large keys with an on-demand scan or dwell controller. No editor contents are read. */
internal class AccessPad(
    context: Context,
    private val type: (String) -> Unit,
    private val delete: () -> Unit,
    private val close: () -> Unit,
) : LinearLayout(context) {
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val cursor = AccessCursor()
    private var settings = AccessSettings.read(context)
    private var previewSettings: AccessSettings? = null
    private var visible = false
    private var closing = false
    private val palette = resources.configuration.studioDark().let { systemColors(context, it).keyboardPalette(it) }
    private val keyGrid = LinearLayout(context)
    private val viewport = ScrollView(context)
    private val cancel = keyButton(action = true)
    private val select = keyButton(action = true)
    private val buttons = mutableMapOf<AccessKey, Button>()
    private var highlighted: Button? = null
    private var switchKey: Int? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val hoverGuard = AccessHover(slop)
    private var dwellButton: Button? = null
    private var dwellPoint: DwellPoint? = null
    private var dwellingWithHover = false

    private val explorationChanged = AccessibilityManager.TouchExplorationStateChangeListener { render() }
    private val scanTick = object : Runnable {
        override fun run() {
            if (!canInteract() || method() != AccessMethod.Scan || switchKey != null) return
            cursor.advance()
            showHighlight()
            scheduleScan()
        }
    }
    private val dwellTick = Runnable {
        val button = dwellButton ?: return@Runnable
        if (!canInteract() || method() != AccessMethod.Dwell) return@Runnable
        if (dwellingWithHover) dwellPoint?.let { hoverGuard.fired(button.id, it) }
        cancelDwell()
        button.performClick()
    }

    init {
        orientation = VERTICAL
        accessibilityPaneTitle = context.getString(R.string.access_pad_title)
        isMotionEventSplittingEnabled = false
        val padding = dp(4)
        setPadding(padding, padding, padding, padding)
        keyGrid.orientation = VERTICAL
        viewport.addView(keyGrid)
        addView(viewport, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 1f))
        addView(row().apply { addKey(select); addKey(cancel) })
        bind(cancel, AccessKey.Cancel)
        select.setText(R.string.access_select)
        select.setOnClickListener { activate(cursor.selected) }
        render()
    }

    internal fun setPracticeSettings(settings: AccessSettings) {
        if (previewSettings == settings) return
        previewSettings = settings
        this.settings = settings
        hoverGuard.clear()
        cursor.reset()
        render()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        closing = false
        settings = previewSettings ?: AccessSettings.read(context)
        accessibility?.addTouchExplorationStateChangeListener(explorationChanged)
        render()
    }

    override fun onDetachedFromWindow() {
        visible = false
        stop()
        hoverGuard.clear()
        cursor.reset()
        accessibility?.removeTouchExplorationStateChangeListener(explorationChanged)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (visible == isVisible) return
        visible = isVisible
        if (isVisible) render() else {
            stop()
            hoverGuard.clear()
            cursor.reset()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        handleSwitch(event.keyCode, event) || super.dispatchKeyEvent(event)

    /** Called by the IME for physical switch events that its window does not receive. */
    internal fun handleSwitch(keyCode: Int, event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP && switchKey == keyCode) {
            switchKey = null
            if (!event.isCanceled && canInteract()) {
                activate(if (keyCode == KeyEvent.KEYCODE_ESCAPE) AccessKey.Cancel else cursor.selected)
            } else {
                scheduleScan()
            }
            return true
        }
        if (!canInteract() || !event.hasNoModifiers() || event.action != KeyEvent.ACTION_DOWN) return false
        val selects = keyCode == KeyEvent.KEYCODE_SPACE || keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
        if (keyCode != KeyEvent.KEYCODE_ESCAPE && !(selects && method() == AccessMethod.Scan)) return false
        if (switchKey == null && event.repeatCount == 0) {
            switchKey = keyCode
            removeCallbacks(scanTick)
        }
        return true
    }

    private fun render() {
        stop()
        val restoreFocus = keyGrid.hasFocus()
        keyGrid.removeAllViews()
        viewport.scrollTo(0, 0)
        buttons.clear()
        for (keys in cursor.keys.dropLast(1).chunked(2)) {
            keyGrid.addView(row().apply {
                for (key in keys) {
                    val button = keyButton()
                    buttons[key] = button
                    bind(button, key)
                    addKey(button)
                }
            })
        }
        buttons[AccessKey.Cancel] = cancel
        cancel.setText(if (cursor.inGroup) R.string.access_back else R.string.access_close)
        select.visibility = if (method() == AccessMethod.Scan) VISIBLE else GONE
        if (restoreFocus) (if (select.visibility == VISIBLE) select else cancel).requestFocus()
        showHighlight()
        scheduleScan()
    }

    private fun activate(key: AccessKey) {
        if (!canInteract()) return
        val wasInGroup = cursor.inGroup
        when (val result = cursor.select(key)) {
            AccessKey.Cancel -> {
                closing = true
                stop()
                close()
            }
            is AccessKey.Text -> {
                if (wasInGroup) render() else restartSelection()
                type(result.value)
            }
            AccessKey.Delete -> {
                restartSelection()
                delete()
            }
            else -> render()
        }
    }

    private fun restartSelection() {
        stop()
        showHighlight()
        scheduleScan()
    }

    private fun method() = if (accessibility?.isTouchExplorationEnabled == true) AccessMethod.Tap else settings.method

    private fun canInteract() = visible && isAttachedToWindow && !closing

    private fun scheduleScan() {
        removeCallbacks(scanTick)
        if (canInteract() && switchKey == null && method() == AccessMethod.Scan) {
            postDelayed(scanTick, AccessMethod.Scan.interval(settings))
        }
    }

    private fun showHighlight() {
        highlighted?.foreground = null
        highlighted = if (canInteract() && method() == AccessMethod.Scan) buttons[cursor.selected] else null
        highlighted?.let { button ->
            button.foreground = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(3), button.currentTextColor)
            }
            if (button !== cancel && button.isLaidOut) {
                val bounds = Rect(0, 0, button.width, button.height)
                keyGrid.offsetDescendantRectToMyCoords(button, bounds)
                viewport.requestChildRectangleOnScreen(keyGrid, bounds, true)
            }
        }
    }

    private fun stop() {
        removeCallbacks(scanTick)
        switchKey = null
        highlighted?.foreground = null
        highlighted = null
        cancelDwell()
    }

    private fun bind(button: Button, key: AccessKey) {
        val label = when (key) {
            is AccessKey.Group -> if (key.range.isEmpty()) context.getString(key.name) else key.range
            is AccessKey.Text -> if (key.value == " ") context.getString(R.string.access_space) else key.value
            AccessKey.Delete -> context.getString(R.string.access_delete)
            AccessKey.Cancel -> context.getString(R.string.access_close)
        }
        button.text = label
        button.contentDescription = when (key) {
            is AccessKey.Group -> if (key.range.isEmpty()) null else
                context.getString(key.name, key.range.first(), key.range.last())
            is AccessKey.Text -> key.name?.let(context::getString)
            else -> null
        }
        button.setOnClickListener { activate(key) }
        if (key != AccessKey.Cancel) button.setOnTouchListener { _, event -> dwellTouch(button, event) }
        button.setOnHoverListener { _, event ->
            dwellHover(button, event)
            false
        }
    }

    private fun dwellTouch(button: Button, event: MotionEvent): Boolean {
        if (!canInteract() || method() != AccessMethod.Dwell) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val point = DwellPoint(event.rawX, event.rawY)
                if (!pointer(event) || !hoverGuard.blocked(button.id, point)) {
                    armDwell(button, point, hover = false)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val point = DwellPoint(event.rawX, event.rawY)
                if (dwellButton === button && (dwellPoint?.moved(point, slop) != false ||
                        event.x !in 0f..button.width.toFloat() || event.y !in 0f..button.height.toFloat())) cancelDwell()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> cancelDwell()
        }
        return true
    }

    private fun dwellHover(button: Button, event: MotionEvent) {
        if (!canInteract() || method() != AccessMethod.Dwell || !pointer(event)) return
        if (event.actionMasked == MotionEvent.ACTION_HOVER_EXIT) {
            if (dwellButton === button && dwellingWithHover) cancelDwell()
            hoverGuard.left(button.id)
            return
        }
        if (event.actionMasked != MotionEvent.ACTION_HOVER_ENTER && event.actionMasked != MotionEvent.ACTION_HOVER_MOVE) return
        if (dwellButton != null && !dwellingWithHover) return
        val point = DwellPoint(event.rawX, event.rawY)
        if (hoverGuard.blocked(button.id, point)) return
        hoverGuard.clear()
        if (dwellButton !== button || dwellPoint?.moved(point, slop) != false) {
            armDwell(button, point, hover = true)
        }
    }

    private fun pointer(event: MotionEvent) =
        event.isFromSource(InputDevice.SOURCE_MOUSE) || event.isFromSource(InputDevice.SOURCE_STYLUS)

    private fun armDwell(button: Button, point: DwellPoint, hover: Boolean) {
        cancelDwell()
        dwellButton = button
        dwellPoint = point
        dwellingWithHover = hover
        button.isPressed = true
        postDelayed(dwellTick, AccessMethod.Dwell.interval(settings))
    }

    private fun cancelDwell() {
        removeCallbacks(dwellTick)
        dwellButton?.isPressed = false
        dwellButton = null
        dwellPoint = null
    }

    private fun keyButton(action: Boolean = false) = Button(context).apply {
        fun shape(color: Int) = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(color) }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(palette.primary))
            addState(intArrayOf(android.R.attr.state_focused), shape(palette.modifier).apply {
                setStroke(dp(3), palette.modifierInk)
            })
            addState(intArrayOf(), shape(if (action) palette.modifier else palette.key))
        }
        setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf(android.R.attr.state_focused), intArrayOf()),
            intArrayOf(palette.onPrimary, palette.modifierInk, if (action) palette.modifierInk else palette.ink)))
        setPadding(dp(8), dp(8), dp(8), dp(8))
        isAllCaps = false
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        minHeight = dp(52)
        minimumHeight = dp(52)
        textSize = 20f
        id = generateViewId()
    }

    private fun row() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        isMotionEventSplittingEnabled = false
    }

    private fun LinearLayout.addKey(button: Button) {
        addView(button, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
            setMargins(dp(2), dp(2), dp(2), dp(2))
        })
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
