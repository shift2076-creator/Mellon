package app.kotibot.mellon

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/** Layout helpers and the two-page pager shared by the Controls files. */

internal const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
internal const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

// Icon sizes on the dials and large buttons, dp.
internal const val PORTRAIT_GLYPH_DP = 40f
internal const val LANDSCAPE_GLYPH_DP = 38f

// A dial or large button in landscape, dp.
internal const val SLOT_WIDTH_DP = 150f
internal const val SLOT_HEIGHT_DP = 148f

// Portrait pairs: the view is bigger than its 140 dp ring, and the margins take that back.
private const val PAIR_VIEW_DP = RING_DIAMETER_DP / 0.87f
private const val PAIR_GAP_DP = 16f
private const val PAIR_PAD_DP = 4f

internal fun Context.dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()

internal fun Context.dp(value: Int): Int = dp(value.toFloat())

/** Adds a view, first removing it from wherever the other orientation put it. */
internal fun ViewGroup.place(
    child: View,
    width: Int,
    height: Int,
    weight: Float = 0f,
    params: LinearLayout.LayoutParams.() -> Unit = {},
) {
    (child.parent as? ViewGroup)?.removeView(child)
    addView(child, LinearLayout.LayoutParams(width, height, weight).apply(params))
}

internal fun Context.row(vararg children: View, build: LinearLayout.(View) -> Unit): LinearLayout =
    LinearLayout(this).apply {
        gravity = Gravity.CENTER
        children.forEach { build(it) }
    }

/** The portrait bottom row of both pages: two ring-sized views, so they line up across pages. */
internal fun Context.ringPair(left: View, right: View): LinearLayout {
    val size = dp(PAIR_VIEW_DP)
    val pull = (size - dp(RING_DIAMETER_DP)) / 2
    val gap = dp(PAIR_GAP_DP) - pull
    val edge = dp(PAIR_PAD_DP) - pull
    return LinearLayout(this).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        place(left, size, size) { setMargins(-pull, edge, gap, edge) }
        place(right, size, size) { setMargins(gap, edge, -pull, edge) }
    }
}

/** Full-width pages side by side; swipe or call [go]. Dial drags are left to the dials. */
@SuppressLint("ViewConstructor") // created in code only
internal class Pager(context: Context, private val onPage: (Int) -> Unit) : FrameLayout(context) {
    var page = 0
        private set
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    fun go(target: Int) {
        val next = target.coerceIn(0, childCount - 1)
        val changed = next != page
        page = next
        for (i in 0 until childCount) {
            getChildAt(i).animate().translationX((i - page) * width.toFloat()).setDuration(220)
        }
        if (changed) onPage(page)
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        super.onSizeChanged(w, h, oldW, oldH)
        for (i in 0 until childCount) {
            getChildAt(i).run {
                animate().cancel()
                translationX = (i - page) * w.toFloat()
            }
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(event.x - downX)
                return dx > slop && dx > 1.5f * abs(event.y - downY)
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility") // performClick is called for taps
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            MotionEvent.ACTION_UP -> {
                val dx = event.x - downX
                if (abs(dx) > 4 * slop) go(if (dx < 0) page + 1 else page - 1)
                else performClick()
            }
        }
        return true
    }
}
