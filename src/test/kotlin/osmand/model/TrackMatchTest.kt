package osmand.model

import osmand.model.gpx.TrackTimeline
import osmand.model.visits.TrackMatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrackMatchTest {
    private fun line(lat0: Double, lon0: Double, lat1: Double, lon1: Double, n: Int) = TrackTimeline(
        DoubleArray(n) { lat0 + (lat1 - lat0) * it / (n - 1) }, DoubleArray(n) { lon0 + (lon1 - lon0) * it / (n - 1) }, LongArray(n) { TrackTimeline.NO_TIME })

    @Test
    fun coverage() {
        val plan = line(41.0, 44.0, 41.01, 44.0, 20)                    // 1,1 км на север
        assertTrue(TrackMatch.coverage(plan, line(41.0, 44.0003, 41.01, 44.0003, 3)) > 0.99)   // рядом, в 25 м, редкие точки
        val half = TrackMatch.coverage(plan, line(41.0, 44.0, 41.005, 44.0, 50))
        assertTrue(half in 0.45..0.6, "половина и допуск за концом: $half")
        assertEquals(0.0, TrackMatch.coverage(plan, line(41.0, 44.01, 41.01, 44.01, 50)))   // в 840 м
    }

    @Test
    fun sameContent() {
        fun tr(id: String, pts: Int, start: String?) = Track(id = id, name = id, sha256 = id,
            stats = TrackStats(points = pts, start = start, end = start?.let { "2020-01-01T10:00:00Z" }, lengthMeters = 100.0))
        val groups = TrackMatch.sameContent(listOf(tr("a", 10, "2020-01-01T09:00:00Z"), tr("b", 10, "2020-01-01T09:00:00Z"),
            tr("c", 11, "2020-01-01T09:00:00Z"), tr("d", 10, null), tr("e", 10, null)))
        assertEquals(listOf(listOf("a", "b")), groups.map { g -> g.map { it.id } })
    }

    @Test
    fun standardName() {
        assertEquals("2013-08-17 Три Пруда", TrackMatch.standardName("000TEST!!!2013.08.17 Три Пруда", null))
        assertEquals("2020-05-01 Прогулка", TrackMatch.standardName("Прогулка", "2020-05-01"))
        assertEquals("2020-05-01 Прогулка", TrackMatch.standardName("2020_05_01 Прогулка", null))
        assertEquals("2020-05-01 3 пруда", TrackMatch.standardName("3 пруда", "2020-05-01"))
        assertTrue(TrackMatch.STANDARD_NAME.matches("2020-05-01 Прогулка"))
        assertTrue(!TrackMatch.STANDARD_NAME.matches("Прогулка 2020-05-01"))
    }
}
