package app.kotibot.mellon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptVibrationTest {
    @Test
    fun everyStepHasAStrengthAndPulsesAlternateWithGaps() {
        assertEquals(ROLL_TIMINGS.size, ROLL_AMPLITUDES.size)
        ROLL_AMPLITUDES.forEachIndexed { i, a ->
            assertTrue(if (i % 2 == 0) a in 1..255 else a == 0)
        }
        assertTrue(ROLL_TIMINGS.all { it > 0 })
    }

    @Test
    fun rollSpeedsUpAndGetsStronger() {
        val pulses = ROLL_AMPLITUDES.indices.step(2).map { ROLL_AMPLITUDES[it] }
        assertTrue(pulses.zipWithNext().all { (a, b) -> b > a })
        val gaps = (1 until ROLL_TIMINGS.size step 2).map { ROLL_TIMINGS[it] }
        assertTrue(gaps.zipWithNext().all { (a, b) -> b < a })
    }

    @Test
    fun rollIsShort() = assertTrue(ROLL_TIMINGS.sum() < 1000)
}
