package app.kotibot.mellon

import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Only one fingerprint prompt may be open: a second one would cancel the first.
 * Sign-in and wallet requests take the turn before prompting and release it after.
 * Not tied to a thread, because the prompt's callback releases it on the UI thread.
 */
internal class PromptTurn {
    private val lock = ReentrantLock()
    private val freed = lock.newCondition()
    private var holder: Any? = null

    /** True if [who] now holds the turn, or already did. Never blocks on another prompt. */
    fun tryTake(who: Any): Boolean = take(who, 0)

    /** Like [tryTake], but waits up to [waitMs] for the other prompt to finish. */
    fun take(who: Any, waitMs: Long): Boolean = lock.withLock {
        var left = TimeUnit.MILLISECONDS.toNanos(waitMs)
        while (holder != null && holder !== who) {
            if (left <= 0) return false
            left = freed.awaitNanos(left)
        }
        holder = who
        true
    }

    /** Does nothing unless [who] holds the turn. */
    fun release(who: Any): Unit = lock.withLock {
        if (holder === who) {
            holder = null
            freed.signalAll()
        }
    }

    companion object {
        /** The app's one turn, shared by every Activity instance. */
        val shared = PromptTurn()
    }
}
