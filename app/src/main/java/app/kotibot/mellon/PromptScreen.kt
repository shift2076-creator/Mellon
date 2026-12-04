package app.kotibot.mellon

/**
 * Gets Mellon on screen for a fingerprint prompt: turns the screen on and lets the app show
 * over the lock screen while a prompt is pending, and no longer. UI thread only.
 */
internal class PromptScreen(private val host: Host) {
    interface Host {
        val resumed: Boolean
        fun overLockScreen(on: Boolean)
        /** Turns the screen on if it is off. */
        fun wake()
        fun post(delayMs: Long, task: Runnable)
        fun remove(task: Runnable)
    }

    private var current: Any? = null
    private var waiting: (() -> Unit)? = null
    private var expired: () -> Unit = {}
    private val start = Runnable { start() }
    private val close = Runnable { host.overLockScreen(false) }
    private val expire = Runnable {
        expired()
        close.run()
    }

    /**
     * Runs [show] once the app is resumed, or after [RESUME_WAIT_MS] regardless, so the prompt
     * can report why it failed. [expire] cancels a prompt still open after [LIMIT_MS].
     */
    fun open(prompt: Any, expire: () -> Unit, show: () -> Unit) {
        removeTasks()
        current = prompt
        waiting = show
        expired = expire
        host.overLockScreen(true)
        host.wake()
        host.post(LIMIT_MS, this.expire)
        if (host.resumed) start() else host.post(RESUME_WAIT_MS, start)
    }

    fun onResume() = start()

    /**
     * [prompt] ended. An accepted one stays up long enough to show the flare. Late reports
     * from a replaced prompt are ignored.
     */
    fun done(prompt: Any, accepted: Boolean) {
        if (prompt !== current) return
        removeTasks()
        waiting = null
        host.post(if (accepted) FLARE_MS else FAIL_MS, close)
    }

    fun destroy() {
        removeTasks()
        waiting = null
    }

    private fun start() {
        val show = waiting ?: return
        waiting = null
        host.remove(start)
        show()
    }

    private fun removeTasks() {
        host.remove(start)
        host.remove(expire)
        host.remove(close)
    }

    companion object {
        const val RESUME_WAIT_MS = 3_000L
        const val LIMIT_MS = 60_000L
        const val FLARE_MS = 900L
        const val FAIL_MS = 500L
    }
}
