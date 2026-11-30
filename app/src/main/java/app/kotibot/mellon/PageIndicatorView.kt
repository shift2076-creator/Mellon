package app.kotibot.mellon

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

/** The two page dots at the bottom of the screen. Tap the left or right half to go there. */
@SuppressLint("ViewConstructor") // created in code only
internal class PageIndicatorView(
    context: Context,
    private val onSelect: (page: Int) -> Unit,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    var page = 0
        set(value) {
            field = value
            invalidate()
        }

    init {
        isClickable = true
        contentDescription = "Pages: sound and now playing, session and power"
    }

    override fun onDraw(canvas: Canvas) {
        val density = resources.displayMetrics.density
        val radius = 3.5f * density
        val spacing = 2 * radius + 8f * density
        for (i in 0 until PAGES) {
            paint.color = if (i == page) Color.WHITE else MellonColors.INACTIVE
            canvas.drawCircle(width / 2f + (i - 0.5f) * spacing, height / 2f, radius, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility") // performClick is called on release
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            onSelect(if (event.x < width / 2f) 0 else 1)
            performClick()
        }
        return true
    }

    private companion object {
        const val PAGES = 2
    }
}
