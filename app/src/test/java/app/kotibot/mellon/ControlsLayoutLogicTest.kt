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
    fun gaugesPollOnBothPagesInPortraitOnly() {
        assertEquals(listOf("NOW", "STATS"), pollCommands(true, 0, false))
        assertEquals(listOf("STATS"), pollCommands(true, 1, false))
        assertEquals(listOf("NOW"), pollCommands(true, 0, true))
        assertEquals(emptyList<String>(), pollCommands(true, 1, true))
        assertEquals(emptyList<String>(), pollCommands(false, 0, false))
    }
}
