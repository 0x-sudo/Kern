package ly.anoma.hex.keyboard

import android.view.inputmethod.InputConnection

/** An action only applies to the same position, selection and nearby text that the person reviewed. */
internal data class EditAnchor(
    val start: Int, val original: String, val left: String, val right: String, val selected: Boolean,
) {
    val end get() = start + original.length
    fun after(result: String) = copy(original = result, selected = false)

    companion object {
        const val LIMIT = 8192
        private const val CONTEXT = 24

        fun read(ic: InputConnection, fallback: Int, suffix: String? = null): EditAnchor? {
            val around = ic.getSurroundingText(CONTEXT + (suffix?.length ?: 0), CONTEXT, 0) ?: return null
            val first = minOf(around.selectionStart, around.selectionEnd)
            val last = maxOf(around.selectionStart, around.selectionEnd)
            val text = around.text
            if (first < 0 || last > text.length || last - first > LIMIT) return null
            val position = if (around.offset >= 0) around.offset + first else fallback
            val original = suffix ?: text.substring(first, last)
            val size = suffix?.length ?: 0
            if (position < size || first < size || original.length > LIMIT) return null
            if (suffix != null && (last != first || text.substring(first - size, first) != suffix)) return null
            val left = text.substring(maxOf(0, first - size - CONTEXT), first - size)
            val right = text.substring(last, minOf(text.length, last + CONTEXT))
            return EditAnchor(position - size, original, left, right, last != first)
        }
    }
}