package ly.anoma.hex.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import ly.anoma.hex.R
import ly.anoma.hex.speech.SpeechPhase
import kotlin.math.roundToInt

/** Labs › Keyboard › Voice-only mode: the whole keyboard while its voice subtype is current. The well,
 * waveform and round keys are the strip's, so dictating from another keyboard's voice key looks the same:
 * the status and level while it records, ✓ to finish (or to start again), ✕ to go back without it.
 * [collapsed]: Labs › Keyboard › Voice bar from the Hex menu's bar in the full keyboard's place instead. It waits
 * idle with the Hex mark to start, and its first key is Show keyboard, which brings the keys back in the same field. */
internal class VoiceBarView(context: Context, private val tap: () -> Unit, private val cancel: () -> Unit,
                            val collapsed: Boolean = false,
                            private val paints: KeyPaints = KeyPaints(context, KeyColor.Automatic)) : LinearLayout(context) {
    val surfaceColor get() = paints.strip
    private val density = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).roundToInt()
    private fun px(value: Float) = (value * density).roundToInt()
    private val pill = px(KeyboardMetrics.PILL)
    private val grouped = paints.grouped
    private val wellColor = if (grouped || paints.studioEnabled) paints.stripChip else context.getColor(R.color.sheet)
    private val ink = paints.stripInk.takeIf { studioContrast(it, wellColor) >= 4.5 } ?: studioInk(wellColor)
    private val scope = DotScopeView(context, ink)
    private val statusText = TextView(context)
    private val check = ImageView(context)
    private val spinner = ProgressBar(context, null, 0, android.R.style.Widget_Material_ProgressBar_Small)
    private val idleFace by lazy { paints.micFace(context, pill) }
    private val finishFace by lazy {
        if (grouped) toolbarFace(context, paints.primary, paints.pressed, pill / 2f)
        else toolbarFace(context, paints.stripChip, paints.stripPressed, pill / 2f)
    }
    private val doneFace = View(context).apply { isDuplicateParentStateEnabled = true }
    private val idleInk = paints.micInk()
    private val finishInk = if (grouped) toolbarInk(paints.onPrimary, paints.pressedInk) else ColorStateList.valueOf(ink)
    private val cancelKey = FrameLayout(context).apply {
        contentDescription = context.getString(if (collapsed) R.string.voice_bar_show_keyboard else R.string.voice_only_back)
        isFocusable = true
        val fill = if (grouped) paints.modifier else if (paints.studioEnabled) paints.stripChip else context.getColor(R.color.modifier)
        val pressed = if (grouped) paints.primary else paints.stripPressed
        addView(View(context).apply {
            isDuplicateParentStateEnabled = true
            background = toolbarFace(context, fill, pressed, pill / 2f)
        },
            FrameLayout.LayoutParams(pill, pill, Gravity.CENTER))
        addView(ImageView(context).apply {
            setImageResource(if (collapsed) R.drawable.ic_keyboard else R.drawable.ic_cancel)
            isDuplicateParentStateEnabled = true
            imageTintList = if (grouped) toolbarInk(paints.modifierInk, paints.onPrimary) else ColorStateList.valueOf(ink)
        },
            FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER))
        setOnClickListener { cancel() }
    }
    private val doneKey = FrameLayout(context).apply {
        contentDescription = context.getString(R.string.keyboard_finish_dictation); isFocusable = true
        addView(doneFace, FrameLayout.LayoutParams(pill, pill, Gravity.CENTER))
        check.isDuplicateParentStateEnabled = true
        val iconSize = dp(if (grouped) 22 else 19)
        addView(check, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))
        spinner.isDuplicateParentStateEnabled = true
        spinner.indeterminateTintList = finishInk
        spinner.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        spinner.visibility = GONE
        addView(spinner, FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        setOnClickListener { tap() }
    }

    init {
        orientation = HORIZONTAL
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(paints.strip)
        setPadding(dp(12), dp(12), dp(12), dp(12))
        // The system's back and switcher buttons and gesture handle sit at the bottom of the IME window.
        setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            setPadding(dp(12) + bars.left, dp(12), dp(12) + bars.right, dp(12) + bars.bottom)
            insets
        }
        statusText.apply {
            paints.studio.type(this, 500); setTextColor(ink); textSize = 14f
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(6), 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        scope.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        scope.contentDescription = context.getString(R.string.keyboard_recording)
        val well = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor(wellColor); cornerRadius = pill / 2f }
            clipToOutline = true
        }
        well.addView(statusText, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        well.addView(scope, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(8) })
        addView(cancelKey, LayoutParams(dp(40), pill))
        addView(well, LayoutParams(0, pill, 1f).apply { marginStart = dp(8); marginEnd = dp(8) })
        addView(doneKey, LayoutParams(dp(40), pill))
        status(SpeechPhase.Idle, context.getString(if (collapsed) R.string.voice_bar_hint else R.string.voice_only_hint))
    }

    /** [message] in the well, with the level while [phase] records and a spinner while it transcribes.
     * ✓ waits only while transcribing: idle it starts a dictation, so a blocked or failed start can retry. */
    fun status(phase: SpeechPhase, message: String) {
        statusText.text = message
        statusText.contentDescription = message
        val recording = phase == SpeechPhase.Opening || phase == SpeechPhase.Listening
        val idle = phase == SpeechPhase.Idle
        val processing = phase == SpeechPhase.Transcribing
        scope.visibility = if (recording) VISIBLE else GONE
        if (!recording) scope.clear()
        check.visibility = if (processing && !paints.reducedMotion) GONE else VISIBLE
        // The collapsed bar starts nothing by itself: idle, its mic starts a dictation.
        doneFace.background = if (idle && grouped) idleFace else finishFace
        check.imageTintList = if (idle && grouped) idleInk else finishInk
        check.setImageResource(when {
            idle && grouped -> R.drawable.ic_mic
            idle && collapsed || processing -> R.drawable.kern_mark
            else -> R.drawable.ic_check
        })
        doneKey.contentDescription = context.getString(when {
            recording -> R.string.keyboard_finish_dictation
            phase == SpeechPhase.Transcribing -> R.string.keyboard_transcribing
            else -> R.string.keyboard_hex
        })
        spinner.visibility = if (processing && !paints.reducedMotion) VISIBLE else GONE
    }

    fun setLevel(value: Float) { if (!paints.reducedMotion) scope.push(value) }
}
