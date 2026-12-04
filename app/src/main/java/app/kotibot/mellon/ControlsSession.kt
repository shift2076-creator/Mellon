package app.kotibot.mellon

import android.app.AlertDialog
import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Space
import androidx.annotation.DrawableRes

/** Page 2: shut down, lock, log off and wake PC above restart and sleep. */
internal class ControlsSession(private val context: Context, private val send: (String) -> Unit) {
    private val lock = button(R.drawable.ic_lock, "Lock", MellonColors.BLUE, "LOCK")
    private val sleep = button(R.drawable.ic_sleep, "Sleep", MellonColors.BLUE, "SLEEP")
    private val logOff = button(R.drawable.ic_log_off, "Log off", MellonColors.ORANGE, "LOGOFF", "Log off the PC?")
    private val restart = button(R.drawable.ic_restart, "Restart", MellonColors.ORANGE, "REBOOT", "Restart the PC?")
    private val shutDown =
        button(R.drawable.ic_power, "Shut down", MellonColors.ORANGE, "SHUTDOWN", "Shut down the PC?")

    // Doesn't go through ControlsLink/send: it has to work while the PC is asleep or off.
    // Tap wakes it (or asks for its MAC address the first time); long-press edits the MAC.
    private val wakePc = SessionButtonView(context, R.drawable.ic_power, "Wake PC", MellonColors.BLUE)
        .also { WakeOnLanButton(context).attach(it) }

    /**
     * Fills [page]: four small buttons over two large ones. The large pair sits where
     * page 1 has its dials (portrait) and is the same size.
     */
    fun arrange(page: LinearLayout, landscape: Boolean) {
        page.removeAllViews()
        page.orientation = LinearLayout.VERTICAL
        page.setPadding(
            context.dp(20), context.dp(if (landscape) 12 else 20),
            context.dp(20), context.dp(if (landscape) 4 else 8),
        )

        val glyph = context.dp(if (landscape) LANDSCAPE_GLYPH_DP else PORTRAIT_GLYPH_DP).toFloat()
        listOf(shutDown, lock, logOff, wakePc, restart, sleep).forEach { it.iconSize = glyph }

        // Smaller than the three-button row's 91/140 dp: a fourth circle needs the room.
        val circle = context.dp(if (landscape) 120 else 78)
        val compact = listOf(shutDown, lock, logOff, wakePc)
        compact.forEach { it.compactDiameter = circle.toFloat() }
        val small = context.row(*compact.toTypedArray()) { view ->
            place(view, circle, circle + context.dp(36)) {
                setMargins(context.dp(8), 0, context.dp(8), 0)
            }
        }

        val large = if (landscape) {
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                listOf(restart, sleep).forEach {
                    place(it, context.dp(SLOT_WIDTH_DP), context.dp(SLOT_HEIGHT_DP))
                }
            }
        } else {
            context.ringPair(restart, sleep)
        }

        page.place(Space(context), MATCH, 0, 1f)
        page.place(small, MATCH, WRAP)
        page.place(large, MATCH, WRAP)
    }

    private fun button(
        @DrawableRes icon: Int,
        label: String,
        color: Int,
        command: String,
        question: String? = null,
    ) =
        SessionButtonView(context, icon, label, color).apply {
            setOnClickListener {
                if (question == null) send(command) else confirm(question, command)
            }
        }

    private fun confirm(question: String, command: String) {
        AlertDialog.Builder(context, android.R.style.Theme_Material_Dialog_Alert)
            .setMessage(question)
            .setPositiveButton("Yes") { _, _ -> send(command) }
            .setNegativeButton("No", null)
            .show()
    }
}
