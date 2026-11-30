package app.kotibot.mellon

import org.junit.Assert.assertEquals
import org.junit.Test

class WalletCodeTest {
    @Test
    fun shortCodeMatchesPc() {
        assertEquals("BA78 16BF", shortCode("abc".encodeToByteArray()))
    }
}
