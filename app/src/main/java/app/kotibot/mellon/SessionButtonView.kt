package app.kotibot.mellon

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import androidx.annotation.DrawableRes
import kotlin.math.min

/**
 * A round filled button with a white icon. At full size the label sits inside the disc,
 * under the icon; with a [compactDiameter] the disc is smaller and the label goes below it.
 */
@SuppressLint("ViewConstructor") // created in code only
internal class SessionButtonView(
    context: Context,
    @DrawableRes iconId: Int,
    private val label: String,
    private val color: Int,
) : View(context) {
    private val icon = context.icon(iconId)
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics)
    }

    /** Icon size, px. */
    var iconSize = 0f
        set(value) {
            field = value
            invalidate()
        }

    /** Disc diameter in px for the compact style; 0 = full size. */
    var compactDiameter = 0f
        set(value) {
            field = value
            invalidate()
        }

    init {
        isClickable = true
        contentDescription = label
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val compact = compactDiameter > 0
        val radius = if (compact) {
            min(compactDiameter / 2f, width / 2f)
        } else { // the disc matches the inner diameter of the gauge arcs
            min(
                (RING_DIAMETER_DP / 2f - RING_THICKNESS_DP) * density,
                min(width, height) / 2f,
            )
        }
        val discY = if (compact) radius else height / 2f // a compact disc hugs the top
        paint.color = pressFade(color, isPressed)
        canvas.drawCircle(x, discY, radius, paint)

        val foreground = pressFade(MellonColors.TEXT, isPressed)
        val gap = 6 * density
        val textHeight = paint.descent() - paint.ascent()
        val stackTop = discY - (iconSize + gap + textHeight) / 2f
        val iconY = if (compact) discY else stackTop + iconSize / 2f
        icon.drawCentered(canvas, x, iconY, iconSize, foreground)
        val baseline = if (compact) {
            height - textHeight * 0.3f
        } else {
            stackTop + iconSize + gap - paint.ascent()
        }
        paint.color = foreground
        canvas.drawText(label, x, baseline, paint)
    }
}
