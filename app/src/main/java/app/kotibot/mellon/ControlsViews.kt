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

// Icon size on the dials and large buttons, dp.
internal const val GLYPH_DP = 40f

// Pairs: the view is bigger than its 140 dp ring, and the margins take that back.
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

/** The bottom row of both pages: two ring-sized views, so they line up across pages. */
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

/** Whether a finger moved ([dx], [dy]) is swiping along the paging axis rather than across it. */
internal fun isPageDrag(dx: Float, dy: Float, vertical: Boolean, slop: Int): Boolean {
    val along = abs(if (vertical) dy else dx)
    val across = abs(if (vertical) dx else dy)
    return along > slop && along > 1.5f * across
}

/** Pages to move when a swipe ends: 1 for left or up, -1 for right or down, 0 if too short. */
internal fun swipeStep(dx: Float, dy: Float, vertical: Boolean, slop: Int): Int {
    val along = if (vertical) dy else dx
    return when {
        abs(along) <= 4 * slop -> 0
        along < 0 -> 1
        else -> -1
    }
}

/**
 * Full-size pages side by side, or stacked when [vertical]; swipe or call [go]. Dial drags
 * are left to the dials.
 */
@SuppressLint("ViewConstructor") // created in code only
internal class Pager(context: Context, private val onPage: (Int) -> Unit) : FrameLayout(context) {
    var page = 0
        private set
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    /** Swipe up and down instead of left and right. */
    var vertical = false
        set(value) {
            field = value
            snap(width, height)
        }

    fun go(target: Int) {
        val next = target.coerceIn(0, childCount - 1)
        val changed = next != page
        page = next
        for (i in 0 until childCount) {
            val move = getChildAt(i).animate().setDuration(220)
            if (vertical) move.translationY((i - page) * height.toFloat())
            else move.translationX((i - page) * width.toFloat())
        }
        if (changed) onPage(page)
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        super.onSizeChanged(w, h, oldW, oldH)
        snap(w, h)
    }

    /** Puts every page in its place at once, for a pager of [w] by [h]. */
    private fun snap(w: Int, h: Int) {
        for (i in 0 until childCount) {
            getChildAt(i).run {
                animate().cancel()
                translationX = if (vertical) 0f else (i - page) * w.toFloat()
                translationY = if (vertical) (i - page) * h.toFloat() else 0f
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
                return isPageDrag(event.x - downX, event.y - downY, vertical, slop)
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
                val step = swipeStep(event.x - downX, event.y - downY, vertical, slop)
                if (step != 0) go(page + step) else performClick()
            }
        }
        return true
    }
}
