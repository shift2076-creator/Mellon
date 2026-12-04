package app.kotibot.mellon

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.core.animation.doOnCancel
import androidx.core.animation.doOnEnd

/** The app icon, large and glowing, shown above the fingerprint prompt while it is open. */
internal class AuthArchView(context: Context) : View(context) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val mark = MellonMark.STROKES.map { toPath(it) }
    private var placement = MellonMark.place(0f, 0f)
    private val running = mutableListOf<ValueAnimator>()
    private var visibleAmount = 0f
    private var glow = DIM_GLOW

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
        placement = MellonMark.place(w.toFloat(), h.toFloat())
    }

    private fun toPath(data: String) = Path().apply {
        MellonMark.segments(data).forEach { n ->
            if (n.size == 2) moveTo(n[0], n[1]) else cubicTo(n[0], n[1], n[2], n[3], n[4], n[5])
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (visibleAmount <= 0f) return
        val strength = glow * visibleAmount
        canvas.drawColor(Color.argb((255 * SCRIM * visibleAmount).toInt(), 0, 0, 0))
        canvas.save()
        canvas.translate(placement.dx, placement.dy)
        canvas.scale(placement.scale, placement.scale) // paths and stroke widths are in icon units
        for (i in MellonMark.WIDTHS.indices) {
            stroke.color = if (i == MellonMark.WIDTHS.lastIndex) MellonMark.CORE_COLOR else MellonMark.HALO_COLOR
            stroke.alpha = (255 * MellonMark.ALPHAS[i] * strength).toInt()
            stroke.strokeWidth = MellonMark.WIDTHS[i]
            mark.forEach { canvas.drawPath(it, stroke) }
        }
        canvas.restore()
    }

    private companion object {
        const val SCRIM = 0.85f
        const val DIM_GLOW = 0.38f
        const val BRIGHT_GLOW = 0.72f
        const val FAILED_GLOW = 0.12f
    }
}
