package ly.anoma.hex.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import ly.anoma.hex.R

private val pressedState = intArrayOf(android.R.attr.state_pressed)
private val activeState = intArrayOf(android.R.attr.state_activated)
private val normalState = intArrayOf()

internal fun toolbarFace(context: Context, fill: Int, pressed: Int, radius: Float,
                         scalloped: Boolean = false, activated: Int? = null) =
    StateListDrawable().apply {
        fun face(tint: Int) = if (scalloped) context.getDrawable(R.drawable.toolbar_mic_face)!!.mutate().apply { setTint(tint) }
            else GradientDrawable().apply { setColor(tint); cornerRadius = radius }
        addState(pressedState, face(pressed))
        if (activated != null) addState(activeState, face(activated))
        addState(normalState, face(fill))
    }

internal fun toolbarInk(normal: Int, pressed: Int, activated: Int = normal) =
    ColorStateList(arrayOf(pressedState, activeState, normalState), intArrayOf(pressed, activated, normal))

// Some custom palettes use the same color for accent and primary.
internal fun KeyPaints.micFace(context: Context, diameter: Int) =
    toolbarFace(context, accent, if (accent == primary) pressed else primary, diameter / 2f, scalloped = true)

internal fun KeyPaints.micInk() = toolbarInk(onAccent, if (accent == primary) pressedInk else onPrimary)
