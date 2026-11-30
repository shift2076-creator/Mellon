package app.kotibot.mellon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PromptSoundTest {
    private val samples = chirpSamples()
    private val peak = samples.maxOf { abs(it.toInt()) }

    private fun peakOf(from: Int, until: Int) = (from until until).maxOf { abs(samples[it].toInt()) }

    private fun crossings(from: Int, until: Int) =
        (from + 1 until until).count { (samples[it - 1] < 0) != (samples[it] < 0) }

    @Test
    fun toneIsShortAndGentle() {
        assertEquals(CHIRP_RATE * CHIRP_MS / 1000, samples.size)
        assertTrue(samples.size < CHIRP_RATE) // under a second
        assertTrue(peak > Short.MAX_VALUE / 5 && peak < Short.MAX_VALUE / 2)
    }

    @Test
    fun toneSwellsInAndTrailsOff() {
        val edge = CHIRP_RATE / 50 // 20 ms
        assertTrue(peakOf(0, edge) < peak / 4)
        assertTrue(peakOf(samples.size - edge, samples.size) < peak / 20)
        assertEquals(0, samples.first().toInt())
        assertEquals(0, samples.last().toInt())
    }

    @Test
    fun itIsOneSoundThatRises() {
        val window = CHIRP_RATE / 100 // 10 ms
        // No break between the swell and the tail.
        for (start in samples.size / 10 until samples.size * 3 / 4 step window) {
            assertTrue(peakOf(start, start + window) > peak / 10)
        }
        val third = samples.size / 3
        assertTrue(crossings(2 * third, 3 * third) > 1.2 * crossings(0, third))
    }
}
