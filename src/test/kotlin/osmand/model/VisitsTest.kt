package osmand.model

import osmand.model.gpx.GpxReader
import osmand.model.gpx.TrackTimeline
import osmand.model.store.DataStore
import osmand.model.visits.VisitDecisions
import osmand.model.visits.VisitFinder
import osmand.model.visits.VisitRules
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VisitsTest {
    private val t0 = 1_700_000_000_000L
    private fun pt(id: String, lat: Double, lon: Double, status: PointStatus? = null, icon: String? = null) =
        Point(id = id, lat = lat, lon = lon, name = id, status = status, icon = icon)

    /** Трек на восток по широте 60°: шаг [stepDeg] по долготе, [stepMs] между точками. */
    private fun line(from: Double, to: Double, stepDeg: Double, stepMs: Long, lat: Double = 60.0): TrackTimeline {
        val n = ((to - from) / stepDeg).toInt() + 1
        return TrackTimeline(DoubleArray(n) { lat }, DoubleArray(n) { from + it * stepDeg }, LongArray(n) { t0 + it * stepMs })
    }

    @Test
    fun passingByBetweenSparsePoints() {
        // точки трека через ~1,1 км (0.02° на 60° с.ш.), точка в 50 м севернее середины отрезка
        val t = line(30.0, 30.2, 0.02, 60_000)
        val p = pt("a", 60.0 + 50 / 111_320.0, 30.01)
        val v = VisitFinder.find(listOf(p), t) { 150.0 }.getValue("a")
        assertEquals(50.0, v.minDistance, 1.0)
        assertEquals(0L, v.stayMillis)
        assertNotNull(v.nearTime)
        val s = VisitRules.suggest(p, "tr", v)!!
        assertEquals(PointStatus.PLANNED, s.from)
        assertEquals(PointStatus.VERIFIED, s.to)
        assertTrue(s.confident)
    }

    @Test
    fun farPointIgnored() {
        val t = line(30.0, 30.2, 0.001, 10_000)
        val p = pt("far", 60.01, 30.1) // ~1,1 км
        assertTrue(VisitFinder.find(listOf(p), t) { 150.0 }.isEmpty())
    }

    @Test
    fun longStayGivesVerified() {
        // стоянка: 60 точек раз в минуту в 20 м от точки, потом уехал
        val n = 60
        val lat = DoubleArray(n + 2) { 60.0 }; val lon = DoubleArray(n + 2) { 30.0 + 20 / 55_660.0 }
        lon[n] = 30.05; lon[n + 1] = 30.1
        val time = LongArray(n + 2) { t0 + it * 60_000L }
        val v = VisitFinder.find(listOf(pt("camp", 60.0, 30.0, PointStatus.PLANNED)), TrackTimeline(lat, lon, time)) { 150.0 }.getValue("camp")
        assertTrue(v.stayMillis!! >= 58 * 60_000L, "stay ${v.stayMillis}")
        val s = VisitRules.suggest(pt("camp", 60.0, 30.0, PointStatus.PLANNED), "tr", v)!!
        assertEquals(PointStatus.VERIFIED, s.to)
        assertTrue(s.confident)
    }

    @Test
    fun verifiedGetsJournalOnlyAndArchivedNothing() {
        val t = line(30.0, 30.2, 0.001, 10_000)
        val v = VisitFinder.find(listOf(pt("v", 60.0, 30.1)), t) { 150.0 }.getValue("v")
        val s = VisitRules.suggest(pt("v", 60.0, 30.1, PointStatus.VERIFIED), "tr", v)!!
        assertNull(s.to)
        assertNull(VisitRules.suggest(pt("x", 60.0, 30.1, PointStatus.ARCHIVED), "tr", v))
    }

    @Test
    fun noTimeMeansNoStay() {
        val t = line(30.0, 30.2, 0.001, 10_000).let { TrackTimeline(it.lat, it.lon, LongArray(it.size) { TrackTimeline.NO_TIME }) }
        val v = VisitFinder.find(listOf(pt("a", 60.0, 30.1)), t) { 150.0 }.getValue("a")
        assertNull(v.stayMillis)
        assertNull(v.nearTime)
    }

    @Test
    fun radiusByIcon() {
        assertEquals(100.0, VisitRules.radius("shop_food"))
        assertEquals(400.0, VisitRules.radius("park"))
        assertEquals(150.0, VisitRules.radius(null))
    }

    @Test
    fun timelineFromGpxAcrossSegments() {
        val gpx = """<?xml version="1.0"?><gpx><trk><trkseg>
            <trkpt lat="60" lon="30"><time>2024-07-01T10:00:00Z</time></trkpt>
            <trkpt lat="60" lon="30.001"><time>2024-07-01T10:01:00Z</time></trkpt></trkseg>
            <trkseg><trkpt lat="60" lon="30.002"></trkpt></trkseg></trk></gpx>"""
        val t = GpxReader.readTimeline(gpx.byteInputStream())
        assertEquals(3, t.size)
        assertEquals(java.time.Instant.parse("2024-07-01T10:01:00Z").toEpochMilli(), t.time[1])
        assertEquals(TrackTimeline.NO_TIME, t.time[2])
    }

    @Test
    fun decisionsPersist() {
        val dir = Files.createTempDirectory("visits").toFile()
        try {
            DataStore.open(dir).use { it.change("rej") { put(VisitDecisions(setOf("p|t"))) } }
            DataStore.open(dir).use { assertEquals(setOf("p|t"), it.visitDecisions.rejected) }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun configurableRules() {
        val c = osmand.model.visits.VisitConfig(smallRadius = 50.0, areaRadius = 1000.0, stayVerifiedMin = 5, promoteSeen = false, logOthers = false)
        assertEquals(50.0, VisitRules.radius("shop_food", c))
        assertEquals(1000.0, VisitRules.radius("park", c))
        // 10 минут рядом: «был» и по умолчанию (проезд), и при пороге 5 мин (задержка)
        val t = line(30.0, 30.002, 0.0001, 30_000)
        val p = pt("a", 60.0, 30.001)
        val v = VisitFinder.find(listOf(p), t) { 150.0 }.getValue("a")
        assertEquals(PointStatus.VERIFIED, VisitRules.suggest(p, "tr", v)!!.to)
        assertEquals(PointStatus.VERIFIED, VisitRules.suggest(p, "tr", v, c)!!.to)
        // проезд без задержки при promoteSeen=false — только журнал
        val fast = line(30.0, 30.2, 0.02, 60_000)
        val vf = VisitFinder.find(listOf(p), fast) { 150.0 }.getValue("a")
        assertNull(VisitRules.suggest(p, "tr", vf, c)!!.to)
        // logOthers=false — проверенные не трогаем
        assertNull(VisitRules.suggest(pt("b", 60.0, 30.001, PointStatus.VERIFIED), "tr", vf, c))
    }
}

class GpxWriterTest {
    @Test
    fun planRoundTrip() {
        val f = Files.createTempFile(java.nio.file.Path.of("build"), "plan", ".gpx").toFile()
        val plan = osmand.model.gpx.RoutePlanGpx("Путь <1>", "horsebackriding", listOf(42.0 to 44.0, 42.1 to 44.1, 42.2 to 44.0),
            listOf(Triple(doubleArrayOf(42.0, 42.05, 42.1), doubleArrayOf(44.0, 44.05, 44.1), doubleArrayOf(500.0, 600.0, 700.0)),
                Triple(doubleArrayOf(42.1, 42.2), doubleArrayOf(44.1, 44.0), null)))
        osmand.model.gpx.GpxWriter.writePlan(plan, f)
        val stats = f.inputStream().use { GpxReader.readTrackStats(it) }
        assertEquals(4, stats.points)
        assertEquals(3, stats.routePoints)
        val (profile, pts) = f.inputStream().use { osmand.model.gpx.GpxWriter.readPlanPoints(it) }!!
        assertEquals("horsebackriding", profile)
        assertEquals(plan.points, pts)
        f.delete()
    }
}
