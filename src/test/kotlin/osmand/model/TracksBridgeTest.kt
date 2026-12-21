package osmand.model

import osmand.model.bridge.TracksBridge
import osmand.model.cleanup.ImportSort
import osmand.model.store.DataStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TracksBridgeTest {
    private val root = Files.createTempDirectory("tracks-bridge").toFile()
    private val store = DataStore.open(File(root, "store"))
    private val osm = File(root, "osmand/tracks")
    private val baseFile = File(root, "base.json")
    private fun bridge() = TracksBridge(store, osm, baseFile)

    @AfterTest fun close() { store.close(); root.deleteRecursively() }

    private fun gpx(n: Int, wpt: Boolean = false) = """<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1" creator="t">
${if (wpt) """  <wpt lat="1.5" lon="2.5"><name>Родник</name></wpt>
  <wpt lat="1.6" lon="2.6"/>
""" else ""}  <trk><name>t$n</name><trkseg>
    <trkpt lat="1.0" lon="2.0"><time>2026-01-0${n}T10:00:00Z</time></trkpt>
    <trkpt lat="1.001" lon="2.001"><time>2026-01-0${n}T10:01:00Z</time></trkpt>
  </trkseg></trk>
</gpx>
"""

    private fun addTrack(name: String, folder: String = "", n: Int = 1, kind: TrackKind = TrackKind.RECORDED, wpt: Boolean = false): Track {
        val f = File(root, "in-${newId()}.gpx").apply { writeText(gpx(n, wpt)) }
        val t = Track(id = newId(), name = name, folder = folder, kind = kind, sha256 = TracksBridge.sha256(f), sizeBytes = f.length())
        store.change("+$name") { put(t, gpx = f) }
        return t
    }

    private fun files() = osm.walkTopDown().filter { it.isFile }.map { it.relativeTo(osm).path }.sorted().toList()

    @Test fun firstRunWritesStoreTracksAndIsStable() {
        val a = addTrack("Утро на озере", "rec/2026-01")
        val b = addTrack("План", "Планирование", kind = TrackKind.PLAN)
        val r = bridge().sync()
        assertEquals(2, r.written, r.toString())
        assertEquals(listOf("rec/2026-01/Утро на озере.gpx", "Планирование/План.gpx"), files())
        assertEquals(store.trackFile(a.id).readText(), File(osm, "rec/2026-01/Утро на озере.gpx").readText())
        assertTrue(bridge().sync().isEmpty)
        assertEquals(2, store.allTracks.size)
        assertTrue(b.id in TracksBridge.loadBase(baseFile))
    }

    @Test fun waypointsOfTrackWithPointsAreNotWritten() {
        val t = addTrack("С родником", wpt = true)
        store.change("точка") { put(Point(id = newId(), lat = 1.5, lon = 2.5, name = "Родник", source = PointSource(trackId = t.id))) }
        bridge().sync()
        val text = File(osm, "С родником.gpx").readText()
        assertFalse("<wpt" in text, text)
        assertTrue("<trkpt" in text)
        assertTrue(bridge().sync().isEmpty)
    }

    @Test fun renameAndMoveInOsmAndGoToStore() {
        val t = addTrack("Старое имя")
        bridge().sync()
        File(osm, "Походы").mkdirs()
        assertTrue(File(osm, "Старое имя.gpx").renameTo(File(osm, "Походы/Новое имя.gpx")))
        val r = bridge().sync()
        assertEquals(1, r.storeRenamed, r.toString())
        val s = store.track(t.id)!!
        assertEquals("Новое имя", s.name); assertEquals("Походы", s.folder)
        assertTrue(bridge().sync().isEmpty)
    }

    @Test fun renameInStoreMovesFile() {
        val t = addTrack("A")
        bridge().sync()
        store.change("имя") { put(store.track(t.id)!!.copy(name = "B", folder = "X/Y")) }
        val r = bridge().sync()
        assertEquals(1, r.moved, r.toString())
        assertEquals(listOf("X/Y/B.gpx"), files())
        assertTrue(bridge().sync().isEmpty)
    }

    @Test fun contentInStoreOverwrites_planEditedInOsmAndGoesToStore_recordedEditIgnored() {
        val plan = addTrack("План", kind = TrackKind.PLAN)
        val rec = addTrack("Пройден", n = 2)
        bridge().sync()
        // правка плана в хранилище
        val f = File(root, "new.gpx").apply { writeText(gpx(5)) }
        store.change("план") { put(store.track(plan.id)!!.copy(sha256 = TracksBridge.sha256(f)), gpx = f) }
        assertEquals(1, bridge().sync().written)
        assertEquals(gpx(5), File(osm, "План.gpx").readText())
        // правка плана в OsmAnd — в хранилище
        File(osm, "План.gpx").apply { writeText(gpx(6)); setLastModified(lastModified() + 5000) }
        val r = bridge().sync()
        assertEquals(1, r.storeContent, r.toString())
        assertEquals(gpx(6), store.trackFile(plan.id).readText())
        // правка пройденного в OsmAnd (оформление) — хранилище не меняется
        val before = store.trackFile(rec.id).readText()
        File(osm, "Пройден.gpx").apply { writeText(gpx(2).replace("</gpx>", "<extensions><color>#ff0000</color></extensions></gpx>")); setLastModified(lastModified() + 5000) }
        assertTrue(bridge().sync().let { it.storeContent == 0 && it.written == 0 })
        assertEquals(before, store.trackFile(rec.id).readText())
        assertTrue(bridge().sync().isEmpty)
    }

    @Test fun deletesBothWaysAndGuard() {
        val a = addTrack("A"); val b = addTrack("B", n = 2)
        bridge().sync()
        File(osm, "A.gpx").delete()
        val r = bridge().sync()
        assertEquals(1, r.storeDeleted, r.toString())
        assertTrue(store.track(a.id)!!.deleted)
        store.change("del") { put(store.track(b.id)!!.copy(deleted = true)) }
        assertEquals(1, bridge().sync().removed)
        assertEquals(emptyList(), files())
        // пропала вся папка — больше MAX_DELETES: стоп, ничего не тронуто
        val many = (1..5).map { addTrack("T$it", n = it) }
        bridge().sync()
        osm.deleteRecursively()
        val stop = bridge().sync()
        assertEquals(5, stop.tooManyDeletes)
        assertTrue(many.all { !store.track(it.id)!!.deleted })
    }

    @Test fun newFileInOsmAndBecomesTrack_waypointsBecomePoints() {
        File(osm, "rec").mkdirs()
        File(osm, "rec/Запись.gpx").writeText(gpx(3, wpt = true))
        val r = bridge().sync()
        assertEquals(1, r.storeNew, r.toString())
        val t = store.allTracks.single()
        assertEquals("Запись", t.name); assertEquals("rec", t.folder)
        val pts = store.allPoints.filter { it.source?.trackId == t.id }
        assertEquals(2, pts.size)
        assertEquals(ImportSort.GROUP_NAME, store.group(pts.first().groupId!!)!!.name)
        assertFalse("<wpt" in File(osm, "rec/Запись.gpx").readText())
        assertTrue("<wpt" in store.trackFile(t.id).readText(), "в хранилище GPX — как был")
        assertTrue(bridge().sync().isEmpty)
    }

    @Test fun sameNameGetsSuffixAndStaysStable() {
        addTrack("Двойник", n = 1); addTrack("Двойник", n = 2)
        bridge().sync()
        assertEquals(listOf("Двойник (2).gpx", "Двойник.gpx"), files())
        assertTrue(bridge().sync().isEmpty)
        assertTrue(store.allTracks.all { it.name == "Двойник" })
    }

    @Test fun existingSameFileIsAdopted() {
        val t = addTrack("Есть")
        osm.mkdirs(); store.trackFile(t.id).copyTo(File(osm, "Есть.gpx"))
        val r = bridge().sync()
        assertTrue(r.isEmpty, r.toString())
        assertEquals(1, store.allTracks.size)
        assertTrue(t.id in TracksBridge.loadBase(baseFile))
    }

    @Test fun stripWaypoints() {
        fun strip(s: String): String { val o = ByteArrayOutputStream(); TracksBridge.stripWaypoints(s.byteInputStream(), o); return o.toString(Charsets.UTF_8) }
        assertEquals("<gpx><trk/></gpx>", strip("<gpx><wpt lat=\"1\"><name>a<b</name></wpt><trk/></gpx>"))
        assertEquals("<gpx></gpx>", strip("<gpx><wpt lat=\"1\" lon=\"2\"/><wpt/></gpx>"))
        assertEquals("<gpx><wpts/><<wp<w</gpx>", strip("<gpx><wpts/><<wp<w</gpx>"))
        assertEquals("<a><wpt", strip("<a><wpt"))
        assertEquals("x<", strip("x<wpt>…</wpt><"))
    }
}
