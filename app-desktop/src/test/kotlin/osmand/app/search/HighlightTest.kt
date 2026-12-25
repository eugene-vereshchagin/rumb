package osmand.app.search

import osmand.app.ui.withRecentHighlight
import osmand.bridge.search.PoiFinder
import osmand.bridge.search.PoiHit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HighlightTest {
    private fun hit(id: Long, lat: Double, lon: Double, name: String = "") = HighlightHit(PoiHit(id, lat, lon, name, "cave_entrance", "natural", null, null), "caves")

    @Test
    fun typesAreFoundInRussianAndEnglish() {
        val all = PoiFinder.allTypes()
        assertTrue(HighlightTypes.FREQUENT.flatMap { it.keys }.all { it in all }, "нет типа: " + HighlightTypes.FREQUENT.flatMap { it.keys }.filter { it !in all })
        fun first(q: String) = HighlightTypes.search(q, "ru", all).map { it.id }
        assertTrue("cave_entrance" in first("пещеры"))
        assertTrue("waterfall" in first("Водопад"))
        assertTrue("waterfall" in first("waterfall"))
        assertTrue(first("ъъъ").isEmpty())
    }

    @Test
    fun crowdedPlacesBecomeDotsAndSpreadOutOnZoom() {
        val hits = (0 until 50).map { hit(it.toLong(), 42.0 + it * 0.001, 44.0, if (it % 2 == 0) "Пещера $it" else "") }
        val far = highlightLayout(hits, 200_000.0, 32f, 13f)
        assertEquals(50, far.size) // показаны все
        assertTrue(far.count { it.big } < 25)
        assertTrue(far.filter { it.caption }.all { it.big && it.at.hit.name.isNotBlank() })
        val near = highlightLayout(hits, 100.0, 32f, 13f)
        assertEquals(50, near.count { it.big })
        assertEquals(25, near.count { it.caption })
    }

    @Test
    fun countryBorderCutsNeighbours() {
        val a = HighlightArea.of(listOf(floatArrayOf(41f, 40f, 43f, 40f, 43f, 46f, 41f, 46f)))!!
        assertTrue(a.contains(42.0, 44.0))
        assertFalse(a.contains(42.0, 47.0))
        assertFalse(a.contains(40.5, 44.0))
        assertEquals(41.0, a.minLat)
    }

    @Test
    fun georgianNamesAreNotReadableInRussian() {
        assertTrue(PoiFinder.readable("Пещера Абрскила", "ru"))
        assertTrue(PoiFinder.readable("Bat Cave 2", "ru"))
        assertFalse(PoiFinder.readable("ნავენახევის მღვიმე", "ru"))
        assertTrue(PoiFinder.readable("ნავენახევის მღვიმე", "ka"))
    }

    @Test
    fun recentTypesNewestFirst() {
        val s = osmand.app.AppSettings(mapsDir = java.io.File("x")).let { it.withRecentHighlight("a").withRecentHighlight("b").withRecentHighlight("a") }
        assertEquals("a,b", s.highlightRecent)
    }
}
