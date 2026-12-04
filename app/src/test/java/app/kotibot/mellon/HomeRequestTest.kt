package app.kotibot.mellon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRequestTest {
    @Test
    fun asksOnlyOnceAndOnlyWhenNotAlreadyHome() {
        assertTrue(shouldAskForHome(available = true, held = false, asked = false))
        assertFalse(shouldAskForHome(available = true, held = false, asked = true))
        assertFalse(shouldAskForHome(available = true, held = true, asked = false))
        assertFalse(shouldAskForHome(available = false, held = false, asked = false))
    }
}
