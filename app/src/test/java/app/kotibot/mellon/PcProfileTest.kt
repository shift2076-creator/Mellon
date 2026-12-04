package app.kotibot.mellon

import org.junit.Assert.assertEquals
import org.junit.Test

class PcProfileTest {
    private val now = 1_700_000_000_000L

    @Test
    fun neverSeenOrInTheFuture() {
        assertEquals("not seen yet", timeAgo(now, null))
        assertEquals("not seen yet", timeAgo(now, now + 1))
    }

    @Test
    fun roundsDownThroughMinutesHoursAndDays() {
        assertEquals("just now", timeAgo(now, now))
        assertEquals("just now", timeAgo(now, now - 59_000))
        assertEquals("1m ago", timeAgo(now, now - 60_000))
        assertEquals("59m ago", timeAgo(now, now - 59 * 60_000))
        assertEquals("1h ago", timeAgo(now, now - 60 * 60_000))
        assertEquals("23h ago", timeAgo(now, now - 23 * 60 * 60_000))
        assertEquals("1d ago", timeAgo(now, now - 24 * 60 * 60_000))
        assertEquals("3d ago", timeAgo(now, now - 3 * 24 * 60 * 60_000))
    }
}
