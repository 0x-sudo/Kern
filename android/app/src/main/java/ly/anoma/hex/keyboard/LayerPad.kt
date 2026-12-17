package ly.anoma.hex.keyboard

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.InputConnection
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import ly.anoma.hex.R
import ly.anoma.hex.keyboard.LayerKey.Command
import kotlin.math.roundToInt

internal class LayerPad(context: Context, private val ime: HexKeyboard, close: () -> Unit) : LinearLayout(context) {
    private val editor = ime.currentInputEditorInfo
    private val field = editor?.let { FieldTyping.of(it.inputType, it.imeOptions) }
    private val paints = KeyPaints(context, ime.feedback.drawnKeyColor)
    private val layers = LayerSwitch(ViewConfiguration.getDoubleTapTimeout().toLong())
    private val tabs = mutableMapOf<KeyLayer, Button>()
    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private val horizontal = scroller(body)
    private val viewport = ScrollView(context).apply { addView(horizontal) }
    private val lock = button(s(R.string.layer_lock)) { layers.toggleLock(); render() }
    private var drawn: KeyLayer? = null

    init {
        orientation = VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        setMotionEventSplittingEnabled(true)
        accessibilityPaneTitle = s(R.string.layer_pad_title)
        val bar = LinearLayout(context)
        KeyLayer.entries.forEach { layer ->
            val tab = button(s(layer.label)) { layers.tap(layer, SystemClock.uptimeMillis()); render() }
            tab.setOnLongClickListener {
                // Accessibility long-click picks a one-shot layer; touch holds it until the finger is up.
                if (tab.isPressed) {
                    tab.parent.requestDisallowInterceptTouchEvent(true)
                    layers.hold(layer)
                } else layers.tap(layer, SystemClock.uptimeMillis())
                render()
                true
            }
            tab.setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    if (layers.held == layer) {
                        layers.release(layer)
                        tab.parent?.requestDisallowInterceptTouchEvent(false)
                        render()
                    }
                }
                false
            }
            tabs[layer] = tab
            bar.addView(tab)
        }
        addView(scroller(bar), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(viewport, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, 1f))
        val footer = LinearLayout(context).apply {
            addView(button("ABC", s(R.string.layer_close), close))
            addView(button(s(R.string.layer_space)) { applyKey(LayerKey.Text(" ")) }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(button("⌫", s(R.string.layer_backspace)) { connected { ime.sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) } })
            addView(lock)
        }
        addView(scroller(footer), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        render()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val limit = dp(230)
        val mode = MeasureSpec.getMode(heightMeasureSpec)
        val height = if (mode == MeasureSpec.UNSPECIFIED) limit else minOf(limit, MeasureSpec.getSize(heightMeasureSpec))
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height,
            if (mode == MeasureSpec.EXACTLY) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST))
    }

    private fun render() {
        val active = layers.active
        tabs.forEach { (layer, tab) ->
            tab.isSelected = layer == active
            tab.stateDescription = when (layer) {
                layers.held -> s(R.string.layer_held)
                layers.locked -> s(R.string.layer_locked)
                active -> s(R.string.layer_current)
                else -> null
            }
        }
        lock.isSelected = layers.locked != null
        lock.stateDescription = s(if (layers.locked == null) R.string.layer_unlocked else R.string.layer_locked)
        lock.contentDescription = s(if (layers.locked == active) R.string.layer_unlock else R.string.layer_lock_current)
        if (drawn == active) return
        drawn = active
        body.removeAllViews()
        val keys = if (active == KeyLayer.Custom) LayerPresetStore(context).activeKeys() else active.keys
        keys.chunked(6).forEach { keysInRow ->
            val row = LinearLayout(context)
            keysInRow.forEach { key ->
                val label = when (key) {
                    is LayerKey.Text -> key.value
                    is Command -> s(key.label)
                }
                val spoken = when (key) {
                    is LayerKey.Text -> if (key.paired) context.getString(R.string.layer_pair, label) else label
                    is Command -> s(key.spoken)
                }
                row.addView(button(label, spoken) { applyKey(key) })
            }
            body.addView(row, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        viewport.scrollTo(0, 0)
        horizontal.scrollTo(0, 0)
    }

    private fun applyKey(key: LayerKey) {
        connected { connection ->
            when (key) {
                is LayerKey.Text -> if (!key.paired) connection.commitText(key.value, 1) else {
                    // A separate arrow key can reach Compose before it applies the pair.
                    val start = minOf(ime.engine.selectionStart, ime.engine.selectionEnd)
                    connection.beginBatchEdit()
                    try {
                        if (connection.commitText(key.value, 1) && start >= 0) {
                            connection.setSelection(start + 1, start + 1)
                        }
                    } finally {
                        connection.endBatchEdit()
                    }
                }
                Command.Word, Command.Identifier -> select(connection, identifier = key == Command.Identifier)
                Command.Indent -> connection.commitText("    ", 1)
                else -> ime.sendDownUpKeyEvents(when (key) {
                    Command.Tab -> KeyEvent.KEYCODE_TAB
                    Command.Escape -> KeyEvent.KEYCODE_ESCAPE
                    Command.Left -> KeyEvent.KEYCODE_DPAD_LEFT
                    Command.Right -> KeyEvent.KEYCODE_DPAD_RIGHT
                    Command.Up -> KeyEvent.KEYCODE_DPAD_UP
                    Command.Down -> KeyEvent.KEYCODE_DPAD_DOWN
                    Command.Home -> KeyEvent.KEYCODE_MOVE_HOME
                    Command.End -> KeyEvent.KEYCODE_MOVE_END
                    else -> error("Not a key event: $key")
                })
            }
        }
    }

    private fun connected(action: (InputConnection) -> Unit) {
        if (!isShown || field?.secure != false || ime.engine.secure || ime.currentInputEditorInfo !== editor) return
        val connection = ime.currentInputConnection ?: return
        action(connection)
        layers.used()
        render()
    }

    /** Only the two explicit selection commands ask the editor for text. */
    private fun select(connection: InputConnection, identifier: Boolean) {
        if (field?.keyEvents != false) return
        val snapshot = connection.getSurroundingText(LayerSelection.reach, LayerSelection.reach, 0) ?: return
        if (snapshot.text.length > LayerSelection.reach * 4) return
        LayerSelection.range(snapshot.text.toString(), snapshot.offset, minOf(snapshot.selectionStart, snapshot.selectionEnd),
            maxOf(snapshot.selectionStart, snapshot.selectionEnd), identifier)?.let {
            connection.setSelection(it.first, it.last + 1)
        }
    }

    private fun button(label: String, spoken: String = label, click: () -> Unit) = Button(context).apply {
        text = label
        contentDescription = spoken
        setAllCaps(false)
        setTextColor(paints.ink)
        textSize = 14f
        minimumWidth = dp(48)
        minimumHeight = dp(48)
        maxWidth = dp(176)
        setPadding(dp(8), 0, dp(8), 0)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        fun shape(color: Int) = GradientDrawable().apply {
            cornerRadius = dp(6).toFloat()
            setColor(color)
        }
        backgroundTintList = null
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(paints.pressed))
            addState(intArrayOf(android.R.attr.state_selected), shape(paints.modifier).apply { setStroke(dp(2), paints.ink) })
            addState(intArrayOf(android.R.attr.state_focused), shape(paints.modifier).apply { setStroke(dp(2), paints.ink) })
            addState(intArrayOf(), shape(paints.key))
        }
        setOnClickListener { click() }
    }

    private fun scroller(content: View) = HorizontalScrollView(context).apply {
        isFillViewport = true
        addView(content)
    }

    private fun s(id: Int) = context.getString(id)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
}