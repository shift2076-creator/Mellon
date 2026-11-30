package app.kotibot.mellon

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcProtocolTest {
    @Test
    fun hello() {
        val auth = parseHello("AUTH " + "0f".repeat(32))
        assertArrayEquals(ByteArray(32) { 0x0f }, (auth as Hello.Auth).nonce)
        assertEquals(Hello.KeyRequest, parseHello("KEY"))
        assertNull(parseHello("AUTH " + "0f".repeat(31)))
        assertNull(parseHello("AUTH " + "zz".repeat(32)))
        assertNull(parseHello("SHUTDOWN"))
    }

    @Test
    fun linkMessageIsLabelled() {
        assertArrayEquals(
            "mellon-ctl-v1".encodeToByteArray() + byteArrayOf(0, 7),
            linkMessage(byteArrayOf(7)),
        )
    }

    @Test
    fun track() {
        assertEquals(
            PcMessage.Track("playing", "Song", "Band", canNext = false),
            parsePcLine("M\tplaying\tSong\tBand\t0"),
        )
        // can_next is optional and defaults to true; empty fields survive
        assertEquals(PcMessage.Track("paused", "", "", canNext = true), parsePcLine("M\tpaused\t\t"))
        assertNull(parsePcLine("M\tplaying\tSong"))
    }

    @Test
    fun trackState() {
        assertTrue(PcMessage.Track().isIdle)
        assertTrue(PcMessage.Track("stopped").isIdle)
        assertFalse(PcMessage.Track("paused").isIdle)
        assertTrue(PcMessage.Track("playing").isPlaying)
    }

    @Test
    fun levels() {
        assertEquals(PcMessage.Levels(40, false, 75, true), parsePcLine("S 40 0 75 1"))
        assertNull(parsePcLine("S x 0 75 1"))
        assertNull(parsePcLine("S 40 0 75"))
    }

    @Test
    fun statsErrorsAndNoise() {
        assertEquals(PcMessage.Stats("{\"gpus\":[]}"), parsePcLine("G\t{\"gpus\":[]}"))
        assertEquals(PcMessage.Failed, parsePcLine("ERR"))
        assertNull(parsePcLine("OK"))
        assertNull(parsePcLine(""))
    }

    @Test
    fun throttleAlwaysSendsFinalValue() {
        val t = Throttle(60)
        assertTrue(t.allow(1000, final = false))
        assertFalse(t.allow(1059, final = false))
        assertTrue(t.allow(1059, final = true))
        assertTrue(t.allow(1060, final = false)) // a new drag starts at once
        assertTrue(t.allow(1120, final = false))
    }
}
