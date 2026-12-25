package osmand.model

import osmand.model.importer.Kml
import osmand.model.share.FriendImport
import osmand.model.share.Share
import osmand.model.store.DataStore
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KmlTest {
    private val root = Files.createTempDirectory("kml").toFile()
    @AfterTest fun clean() { root.deleteRecursively() }

    private val kml = """<?xml version="1.0" encoding="UTF-8"?>
<kml xmlns="http://www.opengis.net/kml/2.2" xmlns:gx="http://www.google.com/kml/ext/2.2"><Document><name>Поход</name>
<Style id="a"><IconStyle><color>ff0000ff</color></IconStyle></Style>
<Placemark><name>Без папки</name><Point><coordinates>30.5,60.25,0</coordinates></Point></Placemark>
<Folder><name>Стоянки</name>
 <Placemark><name>Родник &amp; брод</name><description><![CDATA[Вода <b>есть</b><br>см. <a href="https://a.b/c">тут</a><img src="https://a.b/1.jpg"/>]]></description>
  <TimeStamp><when>2008-06-01T10:00:00+03:00</when></TimeStamp><styleUrl>#a</styleUrl><Point><coordinates> 30.1, 60.2, 125.5 </coordinates></Point></Placemark>
 <Folder><name>День 1</name><Placemark><name>Линия</name><LineString><coordinates>30.1,60.1,0 30.2,60.2,0
   30.3,60.3,0</coordinates></LineString></Placemark></Folder>
</Folder>
<Placemark><MultiGeometry><Polygon><outerBoundaryIs><LinearRing><coordinates>1,1 2,1 2,2 1,1</coordinates></LinearRing></outerBoundaryIs>
 <innerBoundaryIs><LinearRing><coordinates>1.1,1.1 1.2,1.1 1.2,1.2 1.1,1.1</coordinates></LinearRing></innerBoundaryIs></Polygon></MultiGeometry></Placemark>
<Placemark><name>Запись</name><gx:Track><when>2010-01-01T00:00:00Z</when><when>2010-01-01T00:01:00Z</when>
 <gx:coord>40.0 50.0 100</gx:coord><gx:coord>40.1 50.1 0</gx:coord></gx:Track></Placemark>
</Document></kml>"""

    @Test fun pointsLinesFoldersAndTime() {
        val d = Kml.parse(kml.byteInputStream())
        assertEquals(listOf("Без папки" to null, "Родник & брод" to "Стоянки"), d.points.map { it.name to it.type })
        assertNull(d.points[0].ele)
        val p = d.points[1]
        assertEquals(listOf(60.2, 30.1, 125.5), listOf(p.lat, p.lon, p.ele)); assertEquals("2008-06-01T07:00:00Z", p.time)
        assertEquals("Вода есть\nсм. тут (https://a.b/c)\nhttps://a.b/1.jpg", p.desc)
        assertEquals(listOf("Линия" to "Стоянки/День 1", "" to "", "Запись" to ""), d.lines.map { it.track.name to it.folder })
        assertEquals(listOf(3, 4, 2), d.lines.map { it.track.points })
        assertNull(d.lines[0].track.segments[0][0].ele)
        assertEquals(listOf(100.0, 0.0), d.lines[2].track.segments[0].map { it.ele })
        assertEquals("2010-01-01T00:01:00Z", d.lines[2].track.segments[0][1].time.toString())
    }

    @Test fun kmzImportIsIdempotent() {
        val src = File(root, "Карелия.kmz")
        ZipOutputStream(src.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("files/icon.png")); z.write(1); z.closeEntry()
            z.putNextEntry(ZipEntry("doc.kml")); z.write(kml.toByteArray()); z.closeEntry()
        }
        DataStore.open(File(root, "store")).use { s ->
            val r = FriendImport(s).import(src, "Ралли")
            assertEquals(emptyList(), r.unsupported); assertEquals(2, r.points); assertEquals(3, r.tracks)
            assertTrue(s.allGroups.any { it.name == "Импорт/Ралли/Стоянки" })
            assertEquals(setOf("Линия" to "Импорт/Ралли/Стоянки/День 1", "Карелия" to "Импорт/Ралли", "Запись" to "Импорт/Ралли"), s.allTracks.map { it.name to it.folder }.toSet())
            val again = FriendImport(s).import(src, "Ралли")
            assertEquals(listOf(0, 0, 3), listOf(again.points, again.tracks, again.tracksSkipped))
        }
    }

    @Test fun ownExportComesBackAndEmptyIsExplained() {
        val f = File(root, "my.kml")
        Share.writeKml(listOf(Point("1", 60.5, 30.25, "Мыс", description = "a < b")), emptyMap(), f)
        val p = Kml.read(f).points.single()
        assertEquals(listOf<Any?>("Мыс", 60.5, 30.25, "a < b"), listOf(p.name, p.lat, p.lon, p.desc))
        val e = assertFailsWith<IllegalStateException> { Kml.parse("<kml><NetworkLink><Link><href>http://x</href></Link></NetworkLink></kml>".byteInputStream()) }
        assertTrue("интернете" in e.message!!)
    }
}
