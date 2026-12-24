package osmand.model

import osmand.model.store.DataStore
import osmand.model.visits.VisitCheck
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VisitCheckTest {
    /** Трек: подъезд, 45 минут у родника (точка p1), уезд; мимо p2 — далеко. */
    private fun gpx(): String {
        val pts = StringBuilder()
        var t = java.time.Instant.parse("2026-12-20T08:00:00Z")
        fun add(lat: Double, lon: Double) { pts.append("<trkpt lat=\"$lat\" lon=\"$lon\"><time>$t</time></trkpt>\n"); t = t.plusSeconds(60) }
        for (i in 0 until 10) add(42.0 + i * 0.001, 44.0)
        repeat(45) { add(42.0100, 44.0001) }
        for (i in 0 until 10) add(42.0100 + i * 0.001, 44.0)
        return "<?xml version=\"1.0\"?><gpx version=\"1.1\"><trk><trkseg>\n$pts</trkseg></trk></gpx>"
    }

    @Test fun suggestApplyReject() {
        val root = Files.createTempDirectory("visit-check").toFile()
        try {
            DataStore.open(File(root, "s")).use { s ->
                val f = File(root, "t.gpx").apply { writeText(gpx()) }
                val t = Track(id = "t1", name = "Поездка", sha256 = "x", sizeBytes = f.length())
                s.change("данные") {
                    put(t, gpx = f)
                    put(Point("p1", 42.0100, 44.0, "Родник"))
                    put(Point("p2", 43.0, 45.0, "Далеко"))
                    put(Point("p3", 42.0050, 44.0005, "Проезжал"))
                }
                val st = VisitCheck.stats(s, listOf("t1"))
                val sg = VisitCheck.suggestions(s, st)
                assertEquals(setOf("p1", "p3"), sg.map { it.pointId }.toSet(), sg.toString())
                // «Игнор»: ни его точек, ни его треков в предложениях нет
                s.change("игнор") { put(Group("i", "Чулан", role = FolderRole.IGNORED)); put(s.point("p3")!!.copy(groupId = "i")) }
                assertEquals(listOf("p1"), VisitCheck.suggestions(s, st).map { it.pointId })
                assertEquals(setOf("p1"), VisitCheck.stats(s, listOf("t1")).getValue("t1").keys)
                s.change("игнор") { put(s.point("p3")!!.copy(groupId = null)); put(TrackFolders.record("Чулан").copy(role = FolderRole.IGNORED)); put(t.copy(folder = "Чулан/x")) }
                assertTrue(VisitCheck.suggestions(s, st).isEmpty() && VisitCheck.stats(s, listOf("t1")).isEmpty())
                s.change("обратно") { put(t) }
                val p1 = sg.first { it.pointId == "p1" }
                assertEquals(PointStatus.VERIFIED, p1.to); assertTrue(p1.confident)
                val before = VisitCheck.apply(s, listOf(p1), "Был тут", { "Был рядом" })
                assertEquals("p1", before.single().id)
                assertEquals(PointStatus.VERIFIED, s.point("p1")!!.status)
                assertEquals("t1", s.point("p1")!!.log.single().trackId)
                // применённое и отклонённое больше не предлагается
                VisitCheck.reject(s, sg.filter { it.pointId == "p3" }, "Не был")
                assertEquals(emptyList(), VisitCheck.suggestions(s, st))
            }
        } finally { root.deleteRecursively() }
    }
}
