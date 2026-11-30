package app.kotibot.mellon

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.View
import androidx.annotation.DrawableRes

/** A transport button: an icon, optionally on a filled circle. The view may be larger. */
internal class MediaButtonView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var icon: Drawable? = null
    private var iconId = 0
    private var iconSize = 0f
    private var circleSize = 0f
    private var circleColor = 0
    private var iconColor = MellonColors.TEXT

    init {
        isClickable = true
    }

    fun setIcon(@DrawableRes id: Int) {
        if (id == iconId) return
        iconId = id
        icon = context.icon(id)
        invalidate()
    }

    /** Sizes are in px; a [circle] of 0 draws no circle. */
    fun setSizes(glyph: Float, circle: Float = 0f, fill: Int = 0, tint: Int = MellonColors.TEXT) {
        iconColor = tint
        iconSize = glyph
        circleSize = circle
        circleColor = fill
        invalidate()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        if (circleSize > 0) {
            paint.color = pressFade(circleColor, isPressed)
            canvas.drawCircle(x, y, circleSize / 2f, paint)
        }
        icon?.drawCentered(canvas, x, y, iconSize, pressFade(iconColor, isPressed))
    }
}
