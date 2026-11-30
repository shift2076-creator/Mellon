package app.kotibot.mellon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class PromptTurnTest {
    private val turn = PromptTurn()
    private val signIn = Any()
    private val wallet = Any()

    @Test
    fun onlyOneHolderAtATime() {
        assertTrue(turn.tryTake(signIn))
        assertTrue(turn.tryTake(signIn)) // a newer sign-in request replaces its own prompt
        assertFalse(turn.tryTake(wallet))
        turn.release(wallet) // not the holder: no effect
        assertFalse(turn.tryTake(wallet))
        turn.release(signIn)
        assertTrue(turn.tryTake(wallet))
    }

    @Test
    fun waitingGivesUpAfterTheTimeout() {
        turn.tryTake(signIn)
        assertFalse(turn.take(wallet, 20))
    }

    @Test
    fun aWaiterGetsTheTurnWhenAnotherThreadReleasesIt() {
        turn.tryTake(signIn)
        val done = CountDownLatch(1)
        var got = false
        thread {
            got = turn.take(wallet, 5_000)
            done.countDown()
        }
        Thread.sleep(50)
        turn.release(signIn)
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertTrue(got)
    }
}
