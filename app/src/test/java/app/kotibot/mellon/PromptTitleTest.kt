package app.kotibot.mellon

import org.junit.Assert.assertEquals
import org.junit.Test

class PromptTitleTest {
    @Test
    fun registerAndSignInReadDifferently() {
        assertEquals("Register a new key", promptTitle(1))
        assertEquals("Sign in", promptTitle(2))
    }
}
