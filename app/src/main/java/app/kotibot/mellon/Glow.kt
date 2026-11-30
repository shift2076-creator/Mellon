package app.kotibot.mellon

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF

/** The neon look shared by the fingerprint arch, the dials and the system gauges. */
internal object Glow {
    /** Stroke layers in dp, widest first; the last one is the bright core. */
    val WIDTHS_DP = floatArrayOf(26f, 18f, 12f, 7f, 3.4f)
    val ALPHAS = floatArrayOf(0.05f, 0.09f, 0.16f, 0.35f, 1f)

    /** How far the widest layer spills past a stroke's edge, dp. */
    val OVERHANG_DP = (WIDTHS_DP.first() - WIDTHS_DP.last()) / 2f

    private const val WHITEN = 0.75f // share of the way to white at full strength

    /** [base] at strength 0, its white-neon version (hue kept) at strength 1. */
    fun neon(base: Int, strength: Float): Int {
        fun lift(channel: Int) = (channel + (255 - channel) * WHITEN * strength).toInt()
        return Color.rgb(lift(Color.red(base)), lift(Color.green(base)), lift(Color.blue(base)))
    }
}

/** Ring size shared by the gauges, dials and session buttons, dp. */
internal const val RING_DIAMETER_DP = 140f
internal const val RING_THICKNESS_DP = 12f

/** The halo around an arc, in [paint]'s colour. Leaves [paint] opaque at [thickness]. */
internal fun Canvas.drawHalo(
    oval: RectF,
    start: Float,
    sweep: Float,
    strength: Float,
    thickness: Float,
    density: Float,
    paint: Paint,
) {
    val core = Glow.WIDTHS_DP.last()
    for (i in 0 until Glow.WIDTHS_DP.lastIndex) {
        paint.alpha = (255 * Glow.ALPHAS[i] * strength).toInt()
        paint.strokeWidth = thickness + (Glow.WIDTHS_DP[i] - core) * density
        drawArc(oval, start, sweep, false, paint)
    }
    paint.alpha = 255
    paint.strokeWidth = thickness
}
