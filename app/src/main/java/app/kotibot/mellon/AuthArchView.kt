package app.kotibot.mellon

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.core.animation.doOnCancel
import androidx.core.animation.doOnEnd
import kotlin.math.max
import kotlin.math.min

/** The glowing white arch shown over the screen while the fingerprint prompt is open. */
internal class AuthArchView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val doorFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val outerArch = Path()
    private val innerArch = Path()
    private val door = Path()
    private val baseLine = Path()
    private val oval = RectF()
    private val running = mutableListOf<ValueAnimator>()
    private var visibleAmount = 0f
    private var glow = DIM_GLOW
    private var dotX = 0f
    private var dotY = 0f

    init {
        visibility = GONE
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Fades in and pulses until [flare] or [fail]. */
    fun show() {
        stop()
        visibility = VISIBLE
        glow = DIM_GLOW
        start(glowAnimator(DIM_GLOW, BRIGHT_GLOW, 1300, AccelerateDecelerateInterpolator()).apply {
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
        })
        fade(visibleAmount, 1f, duration = 250)
    }

    /** Accepted: full glow, hold, fade out. */
    fun flare() {
        stop()
        visibility = VISIBLE
        start(glowAnimator(glow, 1f, 220, DecelerateInterpolator()))
        fade(visibleAmount, 1f, duration = 150)
        fade(1f, 0f, duration = 600, delay = 900)
    }

    /** Refused or cancelled: dip and fade out. */
    fun fail() {
        if (visibility != VISIBLE) return
        stop()
        start(glowAnimator(glow, FAILED_GLOW, 120, DecelerateInterpolator()))
        fade(visibleAmount, 0f, duration = 380, delay = 120)
    }

    private fun glowAnimator(from: Float, to: Float, millis: Long, curve: TimeInterpolator) =
        ValueAnimator.ofFloat(from, to).apply {
            duration = millis
            interpolator = curve
            addUpdateListener {
                glow = it.animatedValue as Float
                invalidate()
            }
        }

    private fun fade(from: Float, to: Float, duration: Long, delay: Long = 0) {
        val animator = ValueAnimator.ofFloat(from, to)
        animator.duration = duration
        animator.startDelay = delay
        animator.addUpdateListener {
            visibleAmount = it.animatedValue as Float
            invalidate()
        }
        if (to == 0f) {
            var cancelled = false
            animator.doOnCancel { cancelled = true }
            animator.doOnEnd { if (!cancelled) visibility = GONE }
        }
        start(animator)
    }

    private fun start(animator: ValueAnimator) {
        running += animator
        animator.start()
    }

    private fun stop() {
        val old = running.toList()
        running.clear()
        old.forEach { it.cancel() }
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        super.onSizeChanged(w, h, oldW, oldH)
        val edge = EDGE_DP * density
        val gap = GAP_DP * density
        val left = edge
        val right = w - edge
        val bottom = h - edge
        val dome = min((right - left) / 2f, 0.45f * h)
        val spring = edge + dome // where the straight sides meet the curve
        val innerRise = max(1f, dome - gap)
        outerArch.trace(left, right, spring, dome, bottom)
        innerArch.trace(left + gap, right - gap, spring, innerRise, bottom)
        door.set(innerArch)
        door.close()
        baseLine.rewind()
        baseLine.moveTo(0f, bottom)
        baseLine.lineTo(w.toFloat(), bottom)
        dotX = w / 2f
        dotY = edge + gap / 2f
        doorFill.shader = LinearGradient(
            0f, spring - innerRise, 0f, bottom,
            Color.argb(10, 255, 255, 255), Color.argb(66, 255, 255, 255), Shader.TileMode.CLAMP,
        )
    }

    private fun Path.trace(left: Float, right: Float, spring: Float, rise: Float, bottom: Float) {
        rewind()
        moveTo(left, bottom)
        lineTo(left, spring)
        oval.set(left, spring - rise, right, spring + rise)
        arcTo(oval, 180f, 180f)
        lineTo(right, bottom)
    }

    override fun onDraw(canvas: Canvas) {
        if (visibleAmount <= 0f) return
        val strength = glow * visibleAmount
        canvas.drawColor(Color.argb((255 * SCRIM * visibleAmount).toInt(), 0, 0, 0))
        doorFill.alpha = (255 * strength).toInt()
        canvas.drawPath(door, doorFill)
        for (i in Glow.WIDTHS_DP.indices) {
            val widthDp = Glow.WIDTHS_DP[i]
            stroke.alpha = (255 * Glow.ALPHAS[i] * strength).toInt()
            stroke.strokeWidth = widthDp * density
            canvas.drawPath(outerArch, stroke)
            canvas.drawPath(baseLine, stroke)
            stroke.strokeWidth = widthDp * INNER_SCALE * density
            canvas.drawPath(innerArch, stroke)
        }
        dot.alpha = (255 * 0.25f * strength).toInt()
        canvas.drawCircle(dotX, dotY, 9 * density, dot)
        dot.alpha = (255 * strength).toInt()
        canvas.drawCircle(dotX, dotY, 3.4f * density, dot)
    }

    private companion object {
        const val EDGE_DP = 13f
        const val GAP_DP = 16f
        const val INNER_SCALE = 0.7f
        const val SCRIM = 0.85f
        const val DIM_GLOW = 0.38f
        const val BRIGHT_GLOW = 0.72f
        const val FAILED_GLOW = 0.12f
    }
}
