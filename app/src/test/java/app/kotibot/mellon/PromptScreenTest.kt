package app.kotibot.mellon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptScreenTest {
    private class FakeHost : PromptScreen.Host {
        override var resumed = false
        var overLock = false
        var wakes = 0
        private var now = 0L
        private val tasks = mutableListOf<Pair<Long, Runnable>>()

        override fun overLockScreen(on: Boolean) {
            overLock = on
        }

        override fun wake() {
            wakes++
        }

        override fun post(delayMs: Long, task: Runnable) {
            tasks.add(now + delayMs to task)
        }

        override fun remove(task: Runnable) {
            tasks.removeAll { it.second === task }
        }

        fun advance(ms: Long) {
            val end = now + ms
            while (true) {
                val next = tasks.filter { it.first <= end }.minByOrNull { it.first } ?: break
                tasks.remove(next)
                now = next.first
                next.second.run()
            }
            now = end
        }
    }

    private val host = FakeHost()
    private val screen = PromptScreen(host)
    private var shown = 0
    private var expired = 0

    private val first = Any()

    private fun open(prompt: Any = first) = screen.open(prompt, expire = { expired++ }) { shown++ }

    @Test
    fun aResumedAppPromptsAtOnce() {
        host.resumed = true
        open()
        assertEquals(1, shown)
        assertTrue(host.overLock)
        assertEquals(1, host.wakes)
    }

    @Test
    fun aSleepingAppPromptsOnceItResumes() {
        open()
        assertEquals(0, shown)
        screen.onResume()
        screen.onResume()
        host.advance(PromptScreen.RESUME_WAIT_MS)
        assertEquals(1, shown)
    }

    @Test
    fun withoutAResumeThePromptIsStillTried() {
        open()
        host.advance(PromptScreen.RESUME_WAIT_MS)
        screen.onResume()
        assertEquals(1, shown)
    }

    @Test
    fun theLockScreenReturnsAfterThePromptEnds() {
        host.resumed = true
        open()
        screen.done(first, accepted = true)
        host.advance(PromptScreen.FLARE_MS - 1)
        assertTrue(host.overLock)
        host.advance(1)
        assertFalse(host.overLock)
        host.advance(PromptScreen.LIMIT_MS)
        assertEquals(0, expired)
    }

    @Test
    fun anAbandonedPromptExpires() {
        host.resumed = true
        open()
        host.advance(PromptScreen.LIMIT_MS)
        assertEquals(1, expired)
        assertFalse(host.overLock)
    }

    @Test
    fun aNewPromptCancelsThePendingClose() {
        host.resumed = true
        open()
        screen.done(first, accepted = false)
        open()
        host.advance(PromptScreen.FAIL_MS)
        assertTrue(host.overLock)
        assertEquals(2, shown)
    }

    @Test
    fun aLateReportFromAReplacedPromptIsIgnored() {
        open()
        open(Any())
        screen.done(first, accepted = false)
        host.advance(PromptScreen.FAIL_MS)
        assertTrue(host.overLock)
        screen.onResume()
        assertEquals(1, shown)
    }

    @Test
    fun aDestroyedAppShowsNothingLater() {
        open()
        screen.destroy()
        host.advance(PromptScreen.LIMIT_MS)
        assertEquals(0, shown)
        assertEquals(0, expired)
    }
}
