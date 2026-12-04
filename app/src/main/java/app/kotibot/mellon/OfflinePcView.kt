package app.kotibot.mellon

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Shown instead of the controls pager whenever [ControlsLink] has no PC connected: the PC's
 * name, how long ago it was last seen, and a Wake PC button. Not a swipe page: [Controls]
 * swaps this view in and out as the connection comes and goes.
 */
internal class OfflinePcView(context: Context) : LinearLayout(context) {
    private val profile = PcProfile(context)
    private val title = TextView(context).apply {
        setTextColor(MellonColors.TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        gravity = Gravity.CENTER
    }
    private val subtitle = TextView(context).apply {
        setTextColor(MellonColors.SUBTEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gravity = Gravity.CENTER
    }
    private val wake = SessionButtonView(context, R.drawable.ic_power, "Wake PC", MellonColors.BLUE)
        .also { WakeOnLanButton(context, profile).attach(it) }
    private val ticker = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ticker.postDelayed(this, TICK_MS)
        }
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding(context.dp(32), 0, context.dp(32), 0)
        addView(title, LayoutParams(WRAP, WRAP))
        addView(subtitle, LayoutParams(WRAP, WRAP).apply { topMargin = context.dp(8) })
        val circle = context.dp(120)
        wake.compactDiameter = circle.toFloat()
        wake.iconSize = context.dp(PORTRAIT_GLYPH_DP).toFloat()
        addView(wake, LayoutParams(circle, circle + context.dp(36)).apply { topMargin = context.dp(28) })
    }

    fun refresh() {
        title.text = profile.label?.takeIf { it.isNotBlank() } ?: "This PC"
        subtitle.text = "Offline — " + timeAgo(System.currentTimeMillis(), profile.lastSeenAt)
    }

    /** [Controls] calls this instead of relying on attach/detach, since this view stays in
     * the hierarchy (GONE) rather than being added and removed. */
    fun setShown(shown: Boolean) {
        visibility = if (shown) VISIBLE else GONE
        ticker.removeCallbacks(tick)
        if (shown) {
            refresh()
            ticker.postDelayed(tick, TICK_MS)
        }
    }

    private companion object {
        const val TICK_MS = 30_000L
    }
}
