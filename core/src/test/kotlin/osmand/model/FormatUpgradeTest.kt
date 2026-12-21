package osmand.model

import osmand.model.store.DataStore
import osmand.model.store.FormatUpgrade
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FormatUpgradeTest {
    @Test
    fun upgradesOnce() {
        val dir = Files.createTempDirectory("store").toFile()
        try {
            DataStore.open(dir).use { s ->
                val gpx = Files.createTempFile("t", ".gpx").toFile()
                gpx.writeText("""<?xml version="1.0"?><gpx xmlns="http://www.topografix.com/GPX/1/1">
                    <wpt lat="41.0" lon="44.0"><name>Родник</name></wpt><wpt lat="42.0" lon="44.0"><name>Мост</name></wpt>
                    <trk><trkseg><trkpt lat="41" lon="44"/><trkpt lat="41.001" lon="44"/></trkseg></trk></gpx>""")
                val t = Track("t1", "2013-08-17 Рыбалка", folder = "Рыбалка", kind = TrackKind.RECORDED, sha256 = "x", stats = TrackStats(points = 2, waypoints = 2))
                s.change("до") {
                    put(Point("a", 1.0, 1.0, "A", status = PointStatus.VERIFIED, background = "octagon"))
                    put(Point("b", 1.0, 2.0, "B", background = "octagon"))
                    put(Point("c", 1.0, 3.0, "C", status = PointStatus.PLANNED, background = "circle", description = "Яндекс › Еда\nвкусно"))
                    put(Point("d", 42.0001, 44.0, "Мост"))
                    put(t, gpx = gpx)
                }
                val r = FormatUpgrade.run(s, mapOf("c" to "https://example.org/c"))
                assertEquals("square", s.point("a")!!.background)
                assertEquals("octagon", s.point("b")!!.background)
                val c = s.point("c")!!
                assertNull(c.background)
                assertEquals("вкусно", c.description)
                assertEquals(PointSource(url = "https://example.org/c", from = "Яндекс › Еда"), c.source)
                assertEquals("t1", s.point("d")!!.source?.trackId)
                val spring = s.allPoints.single { it.name == "Родник" }
                assertEquals(PointSource(trackId = "t1", from = "Трек › Рыбалка"), spring.source)
                assertEquals(1, r.trackPoints); assertEquals(1, r.linkedExisting)
                val n = s.history().size
                assertEquals(osmand.model.store.UpgradeReport(), FormatUpgrade.run(s))
                assertEquals(n, s.history().size)
            }
        } finally { dir.deleteRecursively() }
    }
}
