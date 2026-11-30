package app.kotibot.mellon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PromptSoundTest {
    private val samples = chirpSamples()
    private val sweep = CHIRP_RATE * CHIRP_SWEEP_MS / 1000
    private val gap = CHIRP_RATE * CHIRP_GAP_MS / 1000

    private fun crossings(from: Int, until: Int) =
        (from + 1 until until).count { (samples[it - 1] < 0) != (samples[it] < 0) }

    @Test
    fun chirpIsShortAndLoudWithoutClipping() {
        assertEquals(CHIRP_SWEEPS * sweep + (CHIRP_SWEEPS - 1) * gap, samples.size)
        assertTrue(samples.size < CHIRP_RATE) // under a second
        val peak = samples.maxOf { abs(it.toInt()) }
        assertTrue(peak > Short.MAX_VALUE / 2 && peak < Short.MAX_VALUE)
    }

    @Test
    fun eachSweepRisesInPitchAndStartsAndEndsQuiet() {
        repeat(CHIRP_SWEEPS) { n ->
            val start = n * (sweep + gap)
            val quarter = sweep / 4
            assertTrue(crossings(start + sweep - quarter, start + sweep) > 2 * crossings(start, start + quarter))
            assertEquals(0, samples[start].toInt())
            assertEquals(0, samples[start + sweep - 1].toInt())
        }
    }

    @Test
    fun gapsAreSilent() {
        repeat(CHIRP_SWEEPS - 1) { n ->
            val start = n * (sweep + gap) + sweep
            assertTrue((start until start + gap).all { samples[it].toInt() == 0 })
        }
    }
}
