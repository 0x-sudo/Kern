package ly.anoma.hex.keyboard

import ly.anoma.hex.R
import ly.anoma.hex.keyboard.LayerKey.Command

internal sealed interface LayerKey {
    data class Text(val value: String, val paired: Boolean = false) : LayerKey
    enum class Command(val label: Int, val spoken: Int = label) : LayerKey {
        Tab(R.string.layer_tab), Escape(R.string.layer_escape), Indent(R.string.layer_indent),
        Left(R.string.layer_left, R.string.layer_move_left), Right(R.string.layer_right, R.string.layer_move_right),
        Up(R.string.layer_up, R.string.layer_move_up), Down(R.string.layer_down, R.string.layer_move_down),
        Home(R.string.layer_home), End(R.string.layer_end),
        Word(R.string.layer_word), Identifier(R.string.layer_identifier),
    }
}

private fun literals(vararg values: String) = values.map { LayerKey.Text(it) }

private val pairs = listOf("()", "[]", "{}", "\"\"", "''", "``").map { LayerKey.Text(it, paired = true) }

internal enum class KeyLayer(val label: Int, val keys: List<LayerKey> = emptyList()) {
    Code(R.string.layer_code, pairs + literals("_", "=", "=>", "->", ".", ":", ";", "/", "\\", "--", "://", "`")),
    Numbers(R.string.layer_numbers, literals("1", "2", "3", "4", "5", "6", "7", "8", "9", "0", ".", ",")),
    Navigation(R.string.layer_navigation, listOf(Command.Left, Command.Up, Command.Down, Command.Right,
        Command.Home, Command.End, Command.Word, Command.Identifier)),
    Math(R.string.layer_math, literals("+", "−", "×", "÷", "=", "≠", "≤", "≥", "√", "π", "∞", "∑", "²", "³", "%", "±")),
    Symbols(R.string.layer_symbols, literals("!", "@", "#", "$", "%", "^", "&", "*", "~", "|", "<", ">", "©", "®", "™", "…")),
    Developer(R.string.layer_developer, listOf(Command.Tab, Command.Escape, Command.Indent,
        Command.Left, Command.Up, Command.Down, Command.Right) + pairs),
    Custom(R.string.layer_custom),
}

/** A held layer wins over a one-shot choice, then a lock, then Code. */
internal class LayerSwitch(private val doubleTapMillis: Long) {
    var locked: KeyLayer? = null
        private set
    var held: KeyLayer? = null
        private set
    private var next: KeyLayer? = null
    private var tappedAt = 0L

    val active get() = held ?: next ?: locked ?: KeyLayer.Code

    fun tap(layer: KeyLayer, now: Long) {
        if (held != null) return
        if (next == layer && now - tappedAt in 0..doubleTapMillis) {
            toggleLock()
        } else {
            next = layer
            tappedAt = now
        }
    }

    fun toggleLock() {
        val layer = active
        locked = if (locked == layer) null else layer
        next = null
    }

    fun hold(layer: KeyLayer) {
        if (held == null) held = layer
    }

    fun release(layer: KeyLayer) {
        if (held == layer) held = null
    }

    fun used() {
        if (held == null) next = null
    }
}

internal enum class LayerPreset(val label: Int, val defaults: String) {
    Web(R.string.layer_preset_web, "https://\nwww.\n.com\n.org\n/\n?"),
    Code(R.string.layer_preset_code, "val\nfun\nreturn\nnull\ntrue\nfalse"),
    Shell(R.string.layer_preset_shell, "cd\nls\n--\n~/\n&&\n||");

    companion object {
        const val maxKeys = 12
        const val maxLength = 32

        fun keys(source: String): List<LayerKey.Text>? {
            if (source.length > maxKeys * (maxLength + 2)) return null
            val rows = source.lineSequence().map { it.trim(' ') }.filter { it.isNotEmpty() }.toList()
            if (rows.size !in 1..maxKeys || rows.any { it.length > maxLength || it.any(Char::isISOControl) }) return null
            return rows.map { LayerKey.Text(it) }
        }
    }
}