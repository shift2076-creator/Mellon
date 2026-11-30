package app.kotibot.mellon

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class BigEndianTest {
    @Test
    fun statusWordAndLength() {
        assertArrayEquals(byteArrayOf(0x69, 0x85.toByte()), bigEndian(0x6985, 2))
        assertArrayEquals(byteArrayOf(0x01, 0x02), bigEndian(258, 2))
    }

    @Test
    fun counter() {
        assertArrayEquals(byteArrayOf(0, 0, 0, 1), bigEndian(1, 4))
        assertArrayEquals(ByteArray(4) { 0xFF.toByte() }, bigEndian(-1, 4))
    }
}
