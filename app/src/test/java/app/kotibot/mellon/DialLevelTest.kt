package app.kotibot.mellon

import org.junit.Assert.assertEquals
import org.junit.Test

class DialLevelTest {
    @Test
    fun endsAndMiddle() {
        assertEquals(0, dialLevel(-1f, 1f)) // 135 degrees: start of the arc
        assertEquals(50, dialLevel(0f, -1f)) // straight up
        assertEquals(100, dialLevel(1f, 1f)) // 45 degrees: end of the arc
    }

    @Test
    fun bottomGapSnapsToTheNearerEnd() {
        assertEquals(0, dialLevel(-0.2f, 1f))
        assertEquals(100, dialLevel(0.2f, 1f))
    }
}
