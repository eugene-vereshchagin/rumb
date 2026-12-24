package osmand.model

import osmand.model.bridge.TracksBridge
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
        assertEquals("Импорт/Точки из треков", store.group(pts.first().groupId!!)!!.name)
        assertFalse("<wpt" in File(osm, "rec/Запись.gpx").readText())
        assertTrue("<wpt" in store.trackFile(t.id).readText(), "в хранилище GPX — как был")
        assertTrue(bridge().sync().isEmpty)
    }

    @Test fun waypointAddedInOsmAndToFinishedTrackBecomesPoint() {
        // трек без точек: в OsmAnd добавили путевую точку
        val a = addTrack("Прогулка", n = 2)
        // трек с точкой (в файле OsmAnd <wpt> нет): добавили ещё одну
        val b = addTrack("С родником", n = 3, wpt = true)
        store.change("точки") {
            put(Point(id = newId(), lat = 1.5, lon = 2.5, name = "Родник", source = PointSource(trackId = b.id)))
            put(Point(id = newId(), lat = 1.6, lon = 2.6, name = "С родником", source = PointSource(trackId = b.id)))
        }
        bridge().sync()
        fun addWpt(path: String, lat: String, name: String) {
            val f = File(osm, path)
            f.writeText(f.readText().replace("  <trk>", "  <wpt lat=\"$lat\" lon=\"3.0\"><name>$name</name></wpt>\n  <trk>"))
        }
        addWpt("Прогулка.gpx", "1.7", "Скамейка")
        addWpt("С родником.gpx", "1.8", "Мостик")
        val r = bridge().sync()
        assertEquals(2, r.trackPoints, r.toString())
        val pa = store.allPoints.single { it.source?.trackId == a.id }
        assertEquals("Скамейка", pa.name); assertEquals(1.7, pa.lat)
        assertEquals("Импорт/Точки из треков", store.group(pa.groupId!!)?.name)
        assertEquals(3, store.allPoints.count { it.source?.trackId == b.id })
        // в файлах OsmAnd <wpt> больше нет (они теперь избранное), сам трек в хранилище не тронут
        assertFalse("<wpt" in File(osm, "Прогулка.gpx").readText())
        assertFalse("<wpt" in File(osm, "С родником.gpx").readText())
        assertFalse("Скамейка" in store.trackFile(a.id).readText())
        assertTrue(bridge().sync().isEmpty)
        // правка без новых точек (OsmAnd дописал оформление) — ничего
        File(osm, "Прогулка.gpx").appendText("<!-- osmand -->\n")
        val r2 = bridge().sync()
        assertEquals(0, r2.trackPoints, r2.toString())
        assertEquals(1, store.allPoints.count { it.source?.trackId == a.id })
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

    /** Больше [TracksBridge.MAX_DELETES] треков уходят в «Игнор» и возвращаются; в хранилище все целы. */
    @Test fun ignoredFolderLeavesOsmAndAndComesBack() {
        val ts = (1..5).map { addTrack("Т$it", "Импорт/Чужое", n = it) }
        val own = addTrack("Свой", "rec", n = 6)
        bridge().sync()
        store.change("в игнор") { trackRoot(store, FolderRole.IGNORED); Ignored.moveTracks(store, "Импорт", "Игнор/Импорт").forEach { put(it) } }
        assertEquals("Игнор/Импорт/Чужое", store.track(ts[0].id)!!.folder)
        val r = bridge().sync()
        assertEquals(5, r.removed, r.toString()); assertEquals(0, r.storeDeleted + r.storeNew)
        assertEquals(listOf("rec/Свой.gpx"), files()); assertTrue(bridge().sync().isEmpty)
        assertTrue(store.allTracks.none { it.deleted }); assertEquals("rec", store.track(own.id)!!.folder)
        store.change("обратно") { Ignored.moveTracks(store, "Игнор/Импорт", "Импорт").forEach { put(it) } }
        assertEquals(5, bridge().sync().written); assertEquals(6, files().size)
    }

    /** Файл не удалился — в следующий раз он не новый трек. */
    @Test fun fileThatWouldNotGoIsNotANewTrack() {
        val t = addTrack("Т", "Чужое"); bridge().sync()
        store.change("в игнор") { trackRoot(store, FolderRole.IGNORED); put(t.copy(folder = "Игнор/Чужое")) }
        val stuck = object : TracksBridge.Files by TracksBridge.Files.PLAIN { override fun remove(file: File) = false }
        assertEquals(1, TracksBridge(store, osm, baseFile, stuck).sync().errors.size)
        val r = bridge().sync()
        assertEquals(0, r.storeNew); assertEquals(1, r.removed); assertEquals(1, store.allTracks.size)
    }

    /** Папка точек туда и обратно; если прежнее имя за это время занято — точки сливаются в неё. */
    @Test fun groupsMoveWithNestedAndMergeOnReturn() {
        val a = Group("a", "Импорт/Чужое"); val b = Group("b", "Импорт/Чужое/Ладога", from = "Друг"); val other = Group("o", "Импорт/Чужоеземье")
        store.change("г") { groupRoot(store, FolderRole.IGNORED); put(a); put(b); put(other); put(Point("p", 1.0, 2.0, "П", groupId = "b")) }
        fun move(f: String, to: String) { val (g, p) = Ignored.moveGroups(store, f, to); store.change("м") { g.forEach { put(it) }; p.forEach { put(it) } } }
        move("Импорт/Чужое", "Игнор/Импорт/Чужое")
        assertEquals("Игнор/Импорт/Чужое/Ладога", store.group("b")!!.name); assertEquals("Импорт/Чужоеземье", store.group("o")!!.name)
        assertTrue(Roots.of(store).ignored(store.point("p")!!))
        store.change("новая") { put(Group("n", "Импорт/Чужое/Ладога")) }
        move("Игнор/Импорт/Чужое", "Импорт/Чужое")
        assertEquals("n", store.point("p")!!.groupId); assertTrue(store.group("b")!!.deleted); assertEquals("Импорт/Чужое", store.group("a")!!.name)
    }

    @Test fun lookGoesBothWays() {
        val db = HashMap<String, TracksBridge.Look>()       // база треков OsmAnd: имя файла → оформление
        var ready = false
        val osmAnd = object : TracksBridge.Files by TracksBridge.Files.PLAIN {
            override fun look(file: File) = db[file.name]
            override fun setLook(file: File, look: TracksBridge.Look): Boolean { if (ready) db[file.name] = look; return ready }
        }
        fun sync() = TracksBridge(store, osm, baseFile, osmAnd).sync()
        fun look(color: String?, width: String?) = TracksBridge.Look(color, width)
        val t = addTrack("А")
        val u = addTrack("Б", n = 2)
        store.change("цвет") { put(store.track(t.id)!!.copy(color = "#FF0000", width = "bold")) }

        assertEquals(0, sync().looks)                       // база OsmAnd ещё не прочитана — позже
        ready = true
        assertEquals(1, sync().looks)
        assertEquals(look("#ff0000", "bold"), db["А.gpx"])
        assertTrue(sync().isEmpty)

        // правка в OsmAnd — в хранилище; «medium» — обычная толщина
        db["А.gpx"] = look("#FF00AA00", "medium")
        db["Б.gpx"] = look("#ff0000ff", "")
        assertEquals(2, sync().storeLooks)
        assertEquals("#00aa00" to null, store.track(t.id)!!.let { it.color to it.width })
        assertEquals("#0000ff" to null, store.track(u.id)!!.let { it.color to it.width })
        assertTrue(sync().isEmpty)

        // база OsmAnd пересоздана: «не задано» цвет хранилища не стирает
        db["А.gpx"] = look(null, null)
        val r = sync()
        assertEquals(1 to 0, r.looks to r.storeLooks)
        assertEquals("#00aa00", db["А.gpx"]!!.color)

        // оба изменили — хранилище; цвет убран в хранилище — убран и в OsmAnd
        db["А.gpx"] = look("#111111", "thin")
        store.change("цвет") { put(store.track(t.id)!!.copy(color = "#222222")) }
        sync()
        assertEquals("#222222" to "thin", store.track(t.id)!!.let { it.color to it.width })
        assertEquals(look("#222222", "thin"), db["А.gpx"])
        store.change("цвет") { put(store.track(t.id)!!.copy(color = null)) }
        sync()
        assertEquals(look(null, "thin"), db["А.gpx"])
        assertTrue(sync().isEmpty)

        // толщина числом — только на устройстве, смена цвета её не трогает
        db["Б.gpx"] = look("#0000ff", "12")
        store.change("цвет") { put(store.track(u.id)!!.copy(color = "#333333")) }
        sync()
        assertEquals(look("#333333", "12"), db["Б.gpx"])
        assertEquals(null, store.track(u.id)!!.width)
        assertTrue(sync().isEmpty)
    }
}
