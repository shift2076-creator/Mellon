package app.kotibot.mellon

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.PowerManager

private const val WAKE_MS = 5_000L

/** [PromptScreen.Host] for a real activity. */
internal class ActivityPromptHost(private val activity: Activity) : PromptScreen.Host {
    private val handler = Handler(Looper.getMainLooper())

    override var resumed = false

    override fun overLockScreen(on: Boolean) {
        activity.setShowWhenLocked(on)
        activity.setTurnScreenOn(on)
    }

    // setTurnScreenOn only acts when the activity resumes, which a stopped activity behind a
    // dark screen does not do by itself, so the deprecated wake lock flag is still needed.
    @Suppress("DEPRECATION")
    override fun wake() {
        val power = activity.getSystemService(PowerManager::class.java)
        if (power.isInteractive) return
        power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "mellon:prompt",
        ).acquire(WAKE_MS) // releases itself; FLAG_KEEP_SCREEN_ON holds the screen after that
    }

    override fun post(delayMs: Long, task: Runnable) {
        handler.postDelayed(task, delayMs)
    }

    override fun remove(task: Runnable) = handler.removeCallbacks(task)
}
