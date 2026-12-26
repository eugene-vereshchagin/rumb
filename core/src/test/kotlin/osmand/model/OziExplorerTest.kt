package osmand.model

import osmand.model.gpx.GpxReader
import osmand.model.importer.OziExplorer
import osmand.model.share.FriendImport
import osmand.model.store.DataStore
import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OziExplorerTest {
    private val root = Files.createTempDirectory("ozi").toFile()
    @AfterTest fun clean() { root.deleteRecursively() }

    private val cp1251 = Charset.forName("windows-1251")
    private fun plt(name: String) = """OziExplorer Track Point File Version 2.1
WGS 84
Altitude is in Feet
Reserved 3
0,2,255,$name ,1,0,2,8421376
4
  59.949183,  30.657250,1,  328.1,39482.7143560, 04-фев-08, 17:08:40
  59.949700,  30.657083,0, -777,39482.7150000, 04-фев-08, 17:09:36
  59.950200,  30.656950,1,  244.0,0, , 
  bad line
""".replace("\n", "\r\n")

    private val wpt = """OziExplorer Waypoint File Version 1.1
WGS 84
Reserved 2
garmin
   1,Родник      ,  59.945830,  30.505450,38134.7301183, 70, 1, 3,         0,     65535,Вода есть, 0, 0,    0,    328, 6, 0,17
   2,002,  59.970380,  30.654290,0, 70, 1, 3,         0,     65535,, 0, 0,    0,   -777, 6, 0,17
""".replace("\n", "\r\n")

    @Test fun pltAndWptInCp1251() {
        val p = File(root, "su1.plt").apply { writeBytes(plt("Воейково(2004)").toByteArray(cp1251)) }
        val t = OziExplorer.readPlt(p)
        assertEquals("Воейково(2004)", t.name)
        assertEquals(listOf(2, 1), t.segments.map { it.size })
        assertEquals(100.0, t.segments[0][0].ele!!, 0.1)
        assertNull(t.segments[0][1].ele)
        assertEquals(Instant.parse("2008-02-04T17:08:40Z"), t.segments[0][0].time)
        assertNull(t.segments[1][0].time)
        val stats = GpxReader.readTrackStats(OziExplorer.toGpx(t).byteInputStream())
        assertEquals(3, stats.points)

        val w = OziExplorer.readWpt(File(root, "p.wpt").apply { writeBytes(wpt.toByteArray(cp1251)) })
        assertEquals(listOf("Родник", "002"), w.map { it.name })
        assertEquals("Вода есть", w[0].desc)
        assertEquals(100.0, w[0].ele!!, 0.1)
        assertNull(w[1].time); assertNull(w[1].ele)
    }

    @Test fun folderImportIsIdempotent() {
        val src = File(root, "Чужие").apply { mkdirs() }
        File(src, "Ladoga2004").mkdirs()
        File(src, "Ladoga2004/su1.plt").writeBytes(plt("su1").toByteArray(cp1251))
        File(src, "Ladoga2004/копия.plt").writeBytes(plt("su1").toByteArray(cp1251))   // то же содержимое
        File(src, "Ladoga2004/points.wpt").writeBytes(wpt.toByteArray(cp1251))
        File(src, "x.gdb").writeBytes(byteArrayOf(1, 2, 3))
        DataStore.open(File(root, "store")).use { s ->
            val r = FriendImport(s).import(src, "Ралли")
            assertEquals(1, r.tracks, r.toString()); assertEquals(1, r.tracksSkipped)
            assertEquals(2, r.points); assertEquals(1, r.unsupported.size)
            val t = s.allTracks.single()
            assertEquals("Импорт/Ралли/Ladoga2004", t.folder); assertEquals(TrackKind.PLAN, t.kind)
            assertTrue(s.allGroups.any { it.name == "Импорт/Ралли/Ladoga2004/points" && it.from == "Ралли" })
            val again = FriendImport(s).import(src, "Ралли")
            assertEquals(0, again.tracks); assertEquals(0, again.points); assertEquals(2, again.skipped)
        }
    }

    @Test fun garminGdbThroughGpsBabel() {
        val exe = osmand.model.importer.GpsBabel.path
        org.junit.jupiter.api.Assumptions.assumeTrue(exe != null, "нет GPSBabel")
        val gpx = File(root, "in.gpx").apply { writeText("""<?xml version="1.0"?><gpx version="1.1" creator="t" xmlns="http://www.topografix.com/GPX/1/1">
<wpt lat="60.5" lon="30.25"><name>Брод</name></wpt>
<trk><name>T</name><trkseg><trkpt lat="60.5" lon="30.25"><time>2008-06-01T10:00:00Z</time></trkpt><trkpt lat="60.51" lon="30.26"><time>2008-06-01T10:05:00Z</time></trkpt></trkseg></trk></gpx>""") }
        val src = File(root, "garmin").apply { mkdirs() }
        val gdb = File(src, "Open-All.gdb")
        assertEquals(0, ProcessBuilder(exe!!, "-i", "gpx", "-f", gpx.path, "-o", "gdb,ver=3", "-F", gdb.path).inheritIO().start().waitFor())
        DataStore.open(File(root, "store")).use { s ->
            val r = FriendImport(s).import(src, "Ралли")
            assertEquals(emptyList(), r.unsupported); assertEquals(1, r.points); assertEquals(1, r.tracks)
            assertEquals("Импорт/Ралли/Open-All", s.group(s.allPoints.single().groupId!!)!!.name)
            assertEquals("Open-All", s.allTracks.single().name)
        }
    }
}
