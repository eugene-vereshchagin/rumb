package osmand.app.places

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlacesHelpersTest {
    @Test
    fun periodFilter() {
        val now = java.time.Instant.parse("2026-12-18T12:00:00Z")
        val p = osmand.app.ui.PlacesSelection.PERIOD_ALL
        assertTrue(osmand.app.ui.periodMatches(p, null, now))
        assertFalse(osmand.app.ui.periodMatches("30d", null, now))
        assertTrue(osmand.app.ui.periodMatches("30d", "2026-12-01T00:00:00Z", now))
        assertFalse(osmand.app.ui.periodMatches("30d", "2026-10-01T00:00:00Z", now))
        assertTrue(osmand.app.ui.periodMatches("365d", "2026-01-01T00:00:00Z", now))
        assertTrue(osmand.app.ui.periodMatches("y2023", "2023-06-15T10:00:00Z", now))
        assertFalse(osmand.app.ui.periodMatches("y2023", "2024-06-15T10:00:00Z", now))
        assertFalse(osmand.app.ui.periodMatches("y2023", "мусор", now))
    }

    @Test
    fun translitSearch() {
        fun m(text: String, q: String) = Translit.matches(text, q, Translit.key(q))
        assertTrue(m("Перевал Лантпахи", "lantpahi"))
        assertTrue(m("Сванети", "svaneti"))
        assertTrue(m("Kazbegi", "Казбеги"))
        assertTrue(m("Хевсурети", "khevsureti"))
        assertFalse(m("Тушети", "svaneti"))
    }

    @Test
    fun simplifyKeepsShape() {
        // прямая с одним выбросом: остаются концы и выброс
        val xs = IntArray(101) { it * 1000 }
        val ys = IntArray(101) { if (it == 50) 50_000 else 0 }
        val (rx, ry) = TrackGeometry.simplify(xs, ys, TrackGeometry.TOLERANCE)
        assertEquals(listOf(0, 49_000, 50_000, 51_000, 100_000), rx.toList())
        assertEquals(50_000, ry[2])
    }

    @Test
    fun geometryFromGpxAndCache() {
        val dir = Files.createTempDirectory("geom").toFile()
        try {
            val gpx = File(dir, "t.gpx")
            gpx.writeText("""<?xml version="1.0"?><gpx><trk><trkseg>
                <trkpt lat="41.0" lon="44.0"/><trkpt lat="41.001" lon="44.001"/><trkpt lat="41.002" lon="44.0"/>
                </trkseg><trkseg><trkpt lat="42.0" lon="45.0"/><trkpt lat="42.1" lon="45.1"/></trkseg></trk>
                <rte><rtept lat="1" lon="1"/><rtept lat="2" lon="2"/></rte></gpx>""")
            val g = TrackGeometry(File(dir, "cache"))
            val a = g.load(gpx, "abc")
            assertEquals(2, a.segments.size, "трек есть — маршрут rte не берём")
            assertEquals(3, a.segments[0].first.size)
            gpx.delete() // второй раз — из кэша
            val b = g.load(gpx, "abc")
            assertEquals(a.segments.map { it.first.toList() }, b.segments.map { it.first.toList() })
        } finally {
            dir.deleteRecursively()
        }
    }
}
