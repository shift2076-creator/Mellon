package app.kotibot.mellon

import org.junit.Assert.assertEquals
import org.junit.Test

class ControlsLayoutLogicTest {
    @Test
    fun volumeIconSteps() {
        assertEquals(R.drawable.ic_volume_muted, volumeIcon(50, true))
        assertEquals(R.drawable.ic_volume_muted, volumeIcon(0, false))
        assertEquals(R.drawable.ic_volume_low, volumeIcon(1, false))
        assertEquals(R.drawable.ic_volume_low, volumeIcon(33, false))
        assertEquals(R.drawable.ic_volume, volumeIcon(34, false))
        assertEquals(R.drawable.ic_volume, volumeIcon(65, false))
        assertEquals(R.drawable.ic_volume_high, volumeIcon(66, false))
    }

    @Test
    fun gaugesPollOnBothPages() {
        assertEquals(listOf("NOW", "STATS"), pollCommands(true, 0))
        assertEquals(listOf("STATS"), pollCommands(true, 1))
        assertEquals(emptyList<String>(), pollCommands(false, 0))
    }
}
