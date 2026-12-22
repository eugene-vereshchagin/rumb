package osmand.app.places

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MarkerColorTest {
    @Test
    fun parseColor() {
        assertEquals(0xFFFF0000.toInt(), MarkerIcons.parseColor("#ff0000"))
        assertEquals(0x80FF0000.toInt(), MarkerIcons.parseColor("#80ff0000"))   // OsmAnd: ARGB
        assertEquals(0xFF00FF00.toInt(), MarkerIcons.parseColor(" 00ff00 "))
        for (bad in listOf(null, "", "#fff", "red", "#gg0000", "#1234567")) assertNull(MarkerIcons.parseColor(bad), "$bad")
    }

    @Test
    fun slugForRepoNames() {
        assertEquals(Translit.slug("Сванети 2024"), Translit.slug("  Сванети 2024 "))
        assert(Translit.slug("Сванети 2024").all { it.isLetterOrDigit() && it.code < 128 || it == '-' }) { Translit.slug("Сванети 2024") }
    }

    @org.junit.Test
    fun archivedIsGrayAndTranslucent() {
        fun px(archived: Boolean): List<Int> {
            val m = MarkerIcons.marker("special_star", 0xFFD00D0D.toInt(), "circle", 40, archived = archived)
            // внутри круга, левее символа
            val i = ((m.height / 2) * m.width + m.width / 2 - 14) * 4
            return (0..3).map { m.rgbaPremul[i + it].toInt() and 255 }
        }
        val (r, _, _, a) = px(false)
        org.junit.Assert.assertEquals(255, a)
        org.junit.Assert.assertTrue(r > 180)
        val (ar, ag, ab, aa) = px(true)
        org.junit.Assert.assertTrue("полупрозрачный: $aa", aa in 120..200)
        org.junit.Assert.assertTrue("серый: $ar $ag $ab", ar == ag && ag == ab)
    }
}
