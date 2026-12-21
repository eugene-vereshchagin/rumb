package osmand.model

import osmand.model.gpx.GpxReader
import osmand.model.gpx.GpxWriter
import osmand.model.gpx.TrackProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Чтение GPX на XmlPullParser (kxml2) — то же, что было на StAX, и на Android. */
class GpxReaderTest {
    private fun s(x: String, charset: String = "UTF-8") = x.toByteArray(charset(charset)).inputStream()

    private val favorites = """<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1" creator="OsmAnd" xmlns="http://www.topografix.com/GPX/1/1" xmlns:osmand="https://osmand.net/docs/technical/osmand-file-formats/osmand-gpx">
  <metadata><name>favorites</name></metadata>
  <wpt lat="55.75" lon="37.61">
    <ele>150.5</ele>
    <time>2026-12-18T14:16:09Z</time>
    <name><![CDATA[Кафе «Ромашка»]]> &amp; бар</name>
    <desc>первая
вторая</desc>
    <type>Еда</type>
    <extensions>
      <osmand:icon>special_star</osmand:icon>
      <osmand:background>square</osmand:background>
      <osmand:color>#ffeecc22</osmand:color>
      <osmand:amenity_opening_hours>Mo-Fr 09:00-18:00</osmand:amenity_opening_hours>
      <osmand:nested><a>x</a></osmand:nested>
    </extensions>
  </wpt>
  <wpt lat="-1.5" lon="2"><name>Вторая</name></wpt>
  <extensions>
    <osmand:points_groups>
      <group name="Еда" color="#ffeecc22" icon="special_star" background="circle" pinned="true"/>
      <group name="Plans_%_Сванети" hidden="true"/>
    </osmand:points_groups>
  </extensions>
</gpx>
"""

    @Test fun favoritesAsBefore() {
        val f = GpxReader.readFavorites(s(favorites))
        assertEquals("favorites", f.name)
        assertEquals(2, f.waypoints.size)
        val w = f.waypoints[0]
        assertEquals(55.75, w.lat); assertEquals(37.61, w.lon); assertEquals(150.5, w.ele)
        assertEquals("2026-12-18T14:16:09Z", w.time)
        assertEquals("Кафе «Ромашка» & бар", w.name)
        assertEquals("первая\nвторая", w.desc)
        assertEquals("Еда", w.type)
        assertEquals(
            mapOf("icon" to "special_star", "background" to "square", "color" to "#ffeecc22",
                "amenity_opening_hours" to "Mo-Fr 09:00-18:00"),
            w.extensions,
        )
        assertEquals("Вторая", f.waypoints[1].name)
        assertEquals(2, f.groups.size)
        assertEquals("Еда", f.groups[0].name); assertTrue(f.groups[0].pinned); assertEquals("circle", f.groups[0].background)
        assertEquals("Plans_%_Сванети", f.groups[1].name); assertTrue(f.groups[1].hidden)
    }

    @Test fun bomAndUndeclaredPrefix() {
        // BOM в начале и префикс osmand: без xmlns — читаем как есть
        val x = "\uFEFF<gpx><wpt lat=\"1\" lon=\"2\"><name>A</name><extensions><osmand:icon>x</osmand:icon></extensions></wpt></gpx>"
        val f = GpxReader.readFavorites(s(x))
        assertEquals(1, f.waypoints.size)
        assertEquals(mapOf("icon" to "x"), f.waypoints[0].extensions)
    }

    @Test fun declaredEncoding() {
        val x = "<?xml version=\"1.0\" encoding=\"windows-1251\"?><gpx><wpt lat=\"1\" lon=\"2\"><name>Привет</name></wpt></gpx>"
        assertEquals("Привет", GpxReader.readFavorites(s(x, "windows-1251")).waypoints[0].name)
    }

    private val track = """<gpx><trk><trkseg>
<trkpt lat="55.0" lon="37.0"><ele>100</ele><time>2026-07-01T08:00:00Z</time></trkpt>
<trkpt lat="55.001" lon="37.0"><ele>101</ele><time>2026-07-01T08:01:00Z</time></trkpt>
</trkseg><trkseg>
<trkpt lat="55.002" lon="37.0"><time>2026-07-01T08:02:00Z</time></trkpt>
</trkseg></trk><wpt lat="55.5" lon="37.5"><name>w</name></wpt></gpx>"""

    @Test fun trackStats() {
        val st = GpxReader.readTrackStats(s(track))
        assertEquals(3, st.points); assertEquals(2, st.segments); assertEquals(1, st.waypoints)
        assertEquals("2026-07-01T08:00:00Z", st.start); assertEquals("2026-07-01T08:02:00Z", st.end)
        assertEquals(55.5, st.maxLat); assertFalse(st.damaged)
        assertTrue(st.lengthMeters in 110.0..112.0, "${st.lengthMeters}")
    }

    @Test fun truncatedTailIsDamaged() {
        val cut = track.substring(0, track.indexOf("</trkseg><trkseg>") + 40)
        val st = GpxReader.readTrackStats(s(cut))
        assertTrue(st.damaged)
        assertTrue(st.points >= 2)
        assertEquals(2, GpxReader.readTimeline(s(cut)).size.coerceAtMost(2))
        assertTrue(TrackProfile.read(s(cut)).size >= 2)
    }

    @Test fun extraGpxCloseInTheMiddle() {
        // OsmAnd иногда пишет лишний «</gpx>» посреди записи, дальше идут точки
        val x = "<gpx><trk><trkseg><trkpt lat=\"1\" lon=\"2\"/></trkseg></trk></gpx>\n<trkpt lat=\"1.1\" lon=\"2\"/></trkseg></trk></gpx>"
        val st = GpxReader.readTrackStats(s(x))
        assertTrue(st.damaged)
        assertEquals(1, st.points)
    }

    @Test fun timelineAndRouteFallback() {
        val t = GpxReader.readTimeline(s(track))
        assertEquals(3, t.size)
        assertEquals(java.time.Instant.parse("2026-07-01T08:01:00Z").toEpochMilli(), t.time[1])
        val plan = "<gpx><rte><type>car</type><rtept lat=\"1\" lon=\"2\"><type>x</type></rtept><rtept lat=\"3\" lon=\"4\"/></rte></gpx>"
        assertEquals(0, GpxReader.readTimeline(s(plan)).size)
        assertEquals(2, GpxReader.readTimeline(s(plan), routeFallback = true).size)
        val (profile, pts) = GpxWriter.readPlanPoints(s(plan))!!
        assertEquals("car", profile)
        assertEquals(listOf(1.0 to 2.0, 3.0 to 4.0), pts)
        assertNull(GpxWriter.readPlanPoints(s(track)))
    }

    @Test fun noExternalEntities() {
        val f = java.io.File.createTempFile("secret", ".txt").apply { writeText("SECRET"); deleteOnExit() }
        val x = "<?xml version=\"1.0\"?><!DOCTYPE gpx [<!ENTITY e SYSTEM \"${f.toURI()}\">]><gpx><wpt lat=\"1\" lon=\"2\"><name>&e;</name></wpt></gpx>"
        val name = runCatching { GpxReader.readFavorites(s(x)).waypoints.firstOrNull()?.name }.getOrNull()
        assertFalse(name?.contains("SECRET") == true)
    }
}
