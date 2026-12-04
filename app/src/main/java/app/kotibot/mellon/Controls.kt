package app.kotibot.mellon

import android.app.Activity
import android.app.AlertDialog
import android.content.res.Configuration
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.LinearLayout
import android.widget.Toast

/** The PC controls screen: assembles the two pages and routes messages from [ControlsLink]. */
internal class Controls(private val activity: Activity) : ControlsLink.Listener {
    private val nowPlaying = ControlsNowPlaying(activity, ControlsLink::send)
    private val volume = ControlsVolume(activity, ControlsLink::send)
    private val session = ControlsSession(activity, ControlsLink::send)
    private val pages = List(2) { LinearLayout(activity) }
    private val pager: Pager = Pager(activity) {
        dots.page = it
        updatePolling()
    }
    private val dots = PageIndicatorView(activity) { pager.go(it) }
    private val profile = PcProfile(activity)
    private val offline = OfflinePcView(activity)
    private val side = LinearLayout(activity) // pages, dots and the offline screen
    private val root by lazy { Root() }
    private var visible = false
    private var trustDialog: AlertDialog? = null

    private val poll = object : Runnable {
        override fun run() {
            requestUpdates()
            pager.postDelayed(this, POLL_MS)
        }
    }

    fun build(): View {
        pages.forEach { pager.addView(it, MATCH, MATCH) }
        side.orientation = LinearLayout.VERTICAL
        side.place(pager, MATCH, 0, 1f)
        side.place(dots, MATCH, activity.dp(24))
        side.place(offline, MATCH, 0, 1f)
        offline.setShown(false) // corrected to the real state once attached, below
        volume.setIconSize(activity.dp(GLYPH_DP).toFloat())
        nowPlaying.arrange(pages[0], volume.volume, volume.mic)
        session.arrange(pages[1])
        arrange(activity.resources.configuration)
        return root
    }

    override fun onConnected() {
        profile.recordSeenNow()
        showOffline(false)
        ControlsLink.send("GET")
        requestUpdates()
    }

    override fun onDisconnected() {
        nowPlaying.show(PcMessage.Track())
        showOffline(true)
    }

    override fun onMessage(message: PcMessage) {
        profile.recordSeenNow() // any traffic means the PC is still there
        when (message) {
            is PcMessage.Track -> nowPlaying.show(message)
            is PcMessage.Stats -> nowPlaying.showStats(message.json)
            is PcMessage.Levels -> volume.show(message)
            PcMessage.Failed -> Toast.makeText(activity, "PC: command failed", Toast.LENGTH_SHORT).show()
        }
    }

    /** Swaps the pager/dots for the offline screen (or back), rather than adding a page for it. */
    private fun showOffline(show: Boolean) {
        offline.setShown(show)
        pager.visibility = if (show) View.GONE else View.VISIBLE
        dots.visibility = if (show) View.GONE else View.VISIBLE
    }

    override fun onTrustRequested(phoneCode: String, pcCode: String, trust: () -> Unit) {
        // Never replace a dialog the owner may be about to tap.
        if (trustDialog?.isShowing == true) return
        trustDialog = AlertDialog.Builder(activity)
            .setTitle("Trust this PC?")
            .setMessage(
                "Phone key code: $phoneCode\nPC key code: $pcCode\n\n" +
                    "Trust only if you just ran enroll and both codes match the PC.",
            )
            .setPositiveButton("Trust this PC") { _, _ -> trust() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** The gauges stay put on both pages: above them in portrait, to their left in landscape,
     * where the pages swipe up and down. */
    private fun arrange(configuration: Configuration) {
        val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        pager.vertical = landscape
        if (landscape) {
            root.orientation = LinearLayout.HORIZONTAL
            root.place(nowPlaying.gauges, 0, WRAP, 1f) { gravity = Gravity.CENTER_VERTICAL }
            root.place(side, 0, MATCH, 1f)
        } else {
            root.orientation = LinearLayout.VERTICAL
            root.place(nowPlaying.gauges, MATCH, WRAP) { topMargin = activity.dp(30) }
            root.place(side, MATCH, 0, 1f)
        }
    }

    private fun requestUpdates() {
        pollCommands(visible, pager.page).forEach(ControlsLink::send)
    }

    private fun updatePolling() {
        pager.removeCallbacks(poll)
        if (pollCommands(visible, pager.page).isNotEmpty()) pager.post(poll)
    }

    private fun hideBars() {
        activity.window.insetsController?.run {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
    }

    /** Forwards the window events that only a View receives. */
    private inner class Root : LinearLayout(activity) {
        init {
            setBackgroundColor(Color.BLACK)
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            ControlsLink.listener = this@Controls
            showOffline(!ControlsLink.connected) // no onConnected()/onDisconnected() replay
        }

        override fun onDetachedFromWindow() {
            if (ControlsLink.listener === this@Controls) ControlsLink.listener = null
            visible = false
            updatePolling()
            super.onDetachedFromWindow()
        }

        override fun onWindowVisibilityChanged(visibility: Int) {
            super.onWindowVisibilityChanged(visibility)
            visible = visibility == VISIBLE
            if (visible) ControlsLink.send("GET") // levels may have changed while hidden
            updatePolling()
        }

        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (hasWindowFocus) hideBars()
        }

        override fun onConfigurationChanged(newConfig: Configuration) {
            super.onConfigurationChanged(newConfig)
            arrange(newConfig)
        }
    }

    private companion object {
        const val POLL_MS = 2000L
    }
}
