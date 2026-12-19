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
}
