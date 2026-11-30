package app.kotibot.mellon

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val START_DEGREES = 135f
private const val SWEEP_DEGREES = 270f

/** The 0..100 level for a touch at ([dx], [dy]) from the centre. */
internal fun dialLevel(dx: Float, dy: Float): Int {
    val degrees = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat() - START_DEGREES
    var angle = degrees.mod(360f)
    if (angle > SWEEP_DEGREES) { // the gap at the bottom snaps to the nearer end
        angle = if (angle < SWEEP_DEGREES + (360f - SWEEP_DEGREES) / 2f) SWEEP_DEGREES else 0f
    }
    return (angle / SWEEP_DEGREES * 100f).roundToInt()
}

/**
 * A 270-degree level dial with an icon in the middle. Drag around the ring to set the
 * level; tap the centre to click (used for mute).
 */
@SuppressLint("ViewConstructor") // created in code only
internal class LevelDialView(
    context: Context,
    private val color: Int,
    private val iconFor: (level: Int, muted: Boolean) -> Drawable,
    private val onDrag: (level: Int, done: Boolean) -> Unit,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val oval = RectF()
    private val density = resources.displayMetrics.density
    private var level = 0
    private var muted = false
    private var dragging = false
    private var pressedCentre = false

    /** Size of the centre icon, px. */
    var iconSize = 0f
        set(value) {
            field = value
            invalidate()
        }

    init {
        isClickable = true
    }

    /** Follows the PC, but never fights the finger. */
    fun show(newLevel: Int, isMuted: Boolean) {
        if (!dragging) level = newLevel.coerceIn(0, 100)
        muted = isMuted
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val side = min(width, height).toFloat()
        val x = width / 2f
        val y = height / 2f
        val thickness = RING_THICKNESS_DP * density
        // The gauges' outer diameter, shrunk if needed so the halo still fits in the view.
        val radius = min(
            RING_DIAMETER_DP * density / 2f - thickness / 2,
            side / 2f - thickness / 2 - Glow.OVERHANG_DP * density,
        )
        oval.set(x - radius, y - radius, x + radius, y + radius)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = thickness
        paint.color = MellonColors.TRACK
        canvas.drawArc(oval, START_DEGREES, SWEEP_DEGREES, false, paint)

        val sweep = SWEEP_DEGREES * level / 100f
        if (level > 0) {
            val strength = level / 100f
            paint.color = if (muted) MellonColors.INACTIVE else Glow.neon(color, strength)
            if (!muted) {
                canvas.drawHalo(oval, START_DEGREES, sweep, strength, thickness, density, paint)
            }
            canvas.drawArc(oval, START_DEGREES, sweep, false, paint)
        }

        val knobAngle = Math.toRadians((START_DEGREES + sweep).toDouble())
        val foreground = if (muted) MellonColors.DIM_TEXT else MellonColors.TEXT
        paint.style = Paint.Style.FILL
        paint.color = foreground
        canvas.drawCircle(
            x + radius * cos(knobAngle).toFloat(),
            y + radius * sin(knobAngle).toFloat(),
            thickness / 2.1f * 1.5f,
            paint,
        )
        iconFor(level, muted).drawCentered(canvas, x, y, iconSize, foreground)
    }

    @SuppressLint("ClickableViewAccessibility") // performClick is called for centre taps
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val dx = event.x - width / 2f
        val dy = event.y - height / 2f
        val inCentre = hypot(dx, dy) < CENTRE_RADIUS * min(width, height)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressedCentre = inCentre
                dragging = !inCentre
                if (dragging) { // a drag on the ring is ours, not the pager's
                    parent.requestDisallowInterceptTouchEvent(true)
                    drag(dx, dy, done = false)
                }
            }
            MotionEvent.ACTION_MOVE -> if (dragging) drag(dx, dy, done = false)
            MotionEvent.ACTION_UP -> {
                if (dragging) drag(dx, dy, done = true)
                else if (pressedCentre && inCentre) performClick()
                dragging = false
            }
            MotionEvent.ACTION_CANCEL -> dragging = false
            else -> return super.onTouchEvent(event)
        }
        return true
    }

    private fun drag(dx: Float, dy: Float, done: Boolean) {
        level = dialLevel(dx, dy)
        invalidate()
        onDrag(level, done)
    }

    private companion object {
        const val CENTRE_RADIUS = 0.28f // tap radius, as a share of the dial's size
    }
}
