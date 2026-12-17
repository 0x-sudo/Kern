package ly.anoma.hex.keyboard

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.animation.DecelerateInterpolator
import kotlin.math.roundToInt

/** Only the background moves; the label, key bounds, and touch target stay in place. */
internal class KeyFace(private val paints: KeyPaints, private val density: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val radii = FloatArray(8)
    private val border = if (paints.studioEnabled && paints.studio.border > 0)
        (paints.studio.border * density).roundToInt().coerceAtLeast(1).toFloat() else 0f
    private val radius = paints.studio.radius(KeyboardMetrics.CORNER) * density
    private var resting = paints.key
    private var held = paints.pressed
    private var pressed = false
    private var enabled = true
    private var dirty = true
    private var opacity = 255
    private var progress = 0f
    private var start = 0f
    private var target = 0f
    private var scaleFace = false
    private var animator: ValueAnimator? = null
    private var outerLeft = false
    private var outerRight = false
    var space = false
        set(value) {
            if (field != value) { field = value; redrawShape() }
        }

    fun colors(resting: Int, held: Int) {
        if (this.resting == resting && this.held == held) return
        this.resting = resting
        this.held = held
        invalidateSelf()
    }

    fun edges(left: Boolean, right: Boolean) {
        if (outerLeft == left && outerRight == right) return
        outerLeft = left
        outerRight = right
        redrawShape()
    }

    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val enabled = android.R.attr.state_enabled in state
        val pressed = enabled && android.R.attr.state_pressed in state
        if (this.enabled == enabled && this.pressed == pressed) return false
        this.enabled = enabled
        if (this.pressed != pressed) {
            this.pressed = pressed
            target = if (pressed) 1f else 0f
            animator?.cancel()
            scaleFace = !paints.reducedMotion && isVisible && ValueAnimator.areAnimatorsEnabled()
            if (scaleFace && progress != target) {
                start = progress
                val motion = animator ?: ValueAnimator.ofFloat(0f, 1f).apply {
                    interpolator = DecelerateInterpolator()
                    addUpdateListener {
                        progress = start + (target - start) * it.animatedFraction
                        if (paints.grouped) redrawShape() else invalidateSelf()
                    }
                    animator = this
                }
                motion.duration = if (pressed) 60L else 145L
                motion.start()
            } else jumpToCurrentState()
        }
        invalidateSelf()
        return true
    }

    override fun jumpToCurrentState() {
        animator?.cancel()
        progress = target
        redrawShape()
    }

    override fun onBoundsChange(bounds: Rect) { dirty = true }

    private fun redrawShape() {
        dirty = true
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        if (dirty) {
            dirty = false
            rect.set(bounds)
            val inset = minOf(border, rect.width(), rect.height()) / 2
            rect.inset(inset, inset)
            if (paints.grouped) {
                groupedRadii(radii, minOf(rect.width(), rect.height()) / 2, density, outerLeft, outerRight, space, progress)
            } else radii.fill(radius)
            path.rewind()
            path.addRoundRect(rect, radii, Path.Direction.CW)
        }
        val scale = if (scaleFace) 1f - 0.05f * progress else 1f
        val save = if (scale == 1f) -1 else canvas.save()
        if (save != -1) canvas.scale(scale, scale, rect.centerX(), rect.centerY())
        paint.style = Paint.Style.FILL
        color(when {
            !enabled && paints.studioEnabled -> paints.disabled
            pressed -> held
            else -> resting
        })
        canvas.drawPath(path, paint)
        if (border > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = border
            color(paints.border)
            canvas.drawPath(path, paint)
        }
        if (save != -1) canvas.restoreToCount(save)
    }

    private fun color(color: Int) {
        paint.color = color
        paint.alpha = Color.alpha(color) * opacity / 255
    }
    override fun setAlpha(alpha: Int) { opacity = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Radii are clockwise from the top left. A seam in a split row creates two new outer edges. */
internal fun groupedRadii(out: FloatArray, limit: Float, density: Float, left: Boolean, right: Boolean,
                          space: Boolean, pressed: Float) {
    val inner = (4.5f * density).coerceAtMost(limit)
    val outer = (16f * density).coerceAtMost(limit)
    val down = (5f * density).coerceAtMost(limit)
    val l = if (space) limit else if (left) outer else inner
    val r = if (space) limit else if (right) outer else inner
    out[0] = l + (down - l) * pressed
    out[1] = out[0]
    out[2] = r + (down - r) * pressed
    out[3] = out[2]
    out[4] = out[2]
    out[5] = out[2]
    out[6] = out[0]
    out[7] = out[0]
}
