package app.kotibot.mellon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun pagesSwipeAlongTheirAxisOnly() {
        assertTrue(isPageDrag(30f, 5f, false, 10))
        assertFalse(isPageDrag(5f, 30f, false, 10))
        assertTrue(isPageDrag(5f, -30f, true, 10))
        assertFalse(isPageDrag(30f, 5f, true, 10))
        assertEquals(1, swipeStep(-50f, 0f, false, 10))
        assertEquals(1, swipeStep(0f, -50f, true, 10))
        assertEquals(-1, swipeStep(0f, 50f, true, 10))
        assertEquals(0, swipeStep(50f, 0f, true, 10))
        assertEquals(0, swipeStep(0f, 40f, true, 10))
    }
}
