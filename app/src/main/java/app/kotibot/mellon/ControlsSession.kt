package app.kotibot.mellon

import android.app.AlertDialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.Space
import androidx.annotation.DrawableRes

/** Page 2: shut down, lock and log off above restart and sleep. */
internal class ControlsSession(private val context: Context, private val send: (String) -> Unit) {
    private val lock = button(R.drawable.ic_lock, "Lock", MellonColors.BLUE, "LOCK")
    private val sleep = button(R.drawable.ic_sleep, "Sleep", MellonColors.BLUE, "SLEEP")
    private val logOff = button(R.drawable.ic_log_off, "Log off", MellonColors.ORANGE, "LOGOFF", "Log off the PC?")
    private val restart = button(R.drawable.ic_restart, "Restart", MellonColors.ORANGE, "REBOOT", "Restart the PC?")
    private val shutDown =
        button(R.drawable.ic_power, "Shut down", MellonColors.ORANGE, "SHUTDOWN", "Shut down the PC?")

    /**
     * Fills [page]: three small buttons over two large ones. The large pair sits where
     * page 1 has its dials and is the same size.
     */
    fun arrange(page: LinearLayout) {
        page.orientation = LinearLayout.VERTICAL
        page.setPadding(context.dp(20), context.dp(20), context.dp(20), context.dp(8))

        val glyph = context.dp(GLYPH_DP).toFloat()
        listOf(shutDown, lock, logOff, restart, sleep).forEach { it.iconSize = glyph }

        val circle = context.dp(91)
        val compact = listOf(shutDown, lock, logOff)
        compact.forEach { it.compactDiameter = circle.toFloat() }
        val small = context.row(*compact.toTypedArray()) { view ->
            place(view, circle, circle + context.dp(36)) {
                setMargins(context.dp(8), 0, context.dp(8), 0)
            }
        }

        page.place(Space(context), MATCH, 0, 1f)
        page.place(small, MATCH, WRAP)
        page.place(context.ringPair(restart, sleep), MATCH, WRAP)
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
