package app.kotibot.mellon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MellonMarkTest {
    private class IconPath(val data: String, val color: Int, val alpha: Float, val width: Float)

    private fun iconPaths(): List<IconPath> {
        val xml = File("src/main/res/drawable/ic_mellon_foreground.xml").readText()
        return Regex("<path\\s[^>]*/>").findAll(xml).map { tag ->
            fun attr(name: String) = Regex("android:$name=\"([^\"]+)\"").find(tag.value)!!.groupValues[1]
            IconPath(
                attr("pathData"),
                (0xFF000000 or attr("strokeColor").drop(1).toLong(16)).toInt(),
                attr("strokeAlpha").toFloat(),
                attr("strokeWidth").toFloat(),
            )
        }.toList()
    }

    @Test
    fun matchesTheAppIcon() {
        val icon = iconPaths()
        assertEquals(MellonMark.WIDTHS.size * MellonMark.STROKES.size, icon.size)
        icon.chunked(MellonMark.STROKES.size).forEachIndexed { layer, paths ->
            assertEquals(MellonMark.STROKES, paths.map { it.data })
            val core = layer == MellonMark.WIDTHS.lastIndex
            for (path in paths) {
                assertEquals(if (core) MellonMark.CORE_COLOR else MellonMark.HALO_COLOR, path.color)
                assertEquals(MellonMark.ALPHAS[layer], path.alpha, 0f)
                assertEquals(MellonMark.WIDTHS[layer], path.width, 0f)
            }
        }
    }

    @Test
    fun readsEveryStroke() {
        for (data in MellonMark.STROKES) assertTrue(MellonMark.segments(data).size > 1)
        val first = MellonMark.segments(MellonMark.STROKES.first())
        assertEquals(listOf(33f, 76f), first.first().toList())
        assertEquals(listOf(73.8f, 68f, 75f, 76f), first.last().drop(2))
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesOtherPathCommands() {
        MellonMark.segments("M1,2 C3,4 5,6")
    }

    @Test
    fun sitsAboveThePromptOnThePixelXl() {
        val p = MellonMark.place(411f, 731f)
        assertEquals(8f, p.scale, 0.05f)
        assertEquals(50f, p.dy + MellonMark.TOP * p.scale, 1f)
        assertTrue(p.dy + MellonMark.BOTTOM * p.scale <= 410f)
        assertEquals(411f / 2, p.dx + (MellonMark.LEFT + MellonMark.RIGHT) / 2 * p.scale, 0.01f)
    }

    @Test
    fun shrinksToFitLandscape() {
        val p = MellonMark.place(731f, 411f)
        assertTrue(p.dy + MellonMark.BOTTOM * p.scale <= 0.56f * 411f + 0.01f)
        assertTrue(p.dy + MellonMark.TOP * p.scale >= 0f)
    }
}
