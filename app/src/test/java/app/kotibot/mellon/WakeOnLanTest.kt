package app.kotibot.mellon

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WakeOnLanTest {
    private val mac = byteArrayOf(0x00, 0x1A.toByte(), 0x2B, 0x3C, 0x4D.toByte(), 0x5E)

    @Test
    fun parsesColonDashAndBareForms() {
        assertArrayEquals(mac, WakeOnLan.parseMac("00:1A:2B:3C:4D:5E"))
        assertArrayEquals(mac, WakeOnLan.parseMac("00-1a-2b-3c-4d-5e")) // case-insensitive
        assertArrayEquals(mac, WakeOnLan.parseMac("001A2B3C4D5E"))
        assertArrayEquals(mac, WakeOnLan.parseMac("  00:1A:2B:3C:4D:5E  ")) // trims
    }

    @Test
    fun refusesAnythingThatIsNotSixBytesOfHex() {
        assertNull(WakeOnLan.parseMac("00:1A:2B:3C:4D")) // short
        assertNull(WakeOnLan.parseMac("00:1A:2B:3C:4D:5E:6F")) // long
        assertNull(WakeOnLan.parseMac("00:1A:2B:3C:4D:ZZ")) // not hex
        assertNull(WakeOnLan.parseMac(""))
    }

    @Test
    fun magicPacketIsSixFfBytesThenTheMacSixteenTimes() {
        val packet = WakeOnLan.magicPacket(mac)
        assertArrayEquals(ByteArray(6) { 0xFF.toByte() }, packet.copyOfRange(0, 6))
        repeat(16) { i ->
            assertArrayEquals(mac, packet.copyOfRange(6 + i * 6, 6 + i * 6 + 6))
        }
    }
}
