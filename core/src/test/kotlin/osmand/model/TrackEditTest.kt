package osmand.model

import osmand.model.gpx.TrackEdit
import osmand.model.gpx.TrackProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrackEditTest {
    private fun line(n: Int, lat0: Double = 41.0, t0: Long = 1_700_000_000_000L) = TrackProfile(
        DoubleArray(n) { lat0 + it * 0.001 }, DoubleArray(n) { 44.0 }, DoubleArray(n) { 500.0 + it },
        LongArray(n) { t0 + it * 60_000L }, intArrayOf(0))

    @Test
    fun sliceSplitJoin() {
        val p = line(100)
        val s = TrackEdit.slice(p, 10, 19)
        assertEquals(10, s.size); assertEquals(p.lat[10], s.lat[0])
        val (a, b) = TrackEdit.split(p, 40)
        assertEquals(41, a.size); assertEquals(60, b.size); assertEquals(a.lat.last(), b.lat.first())
        val j = TrackEdit.join(a, b)
        assertEquals(101, j.size); assertEquals(listOf(0), j.segStart.toList())
        val far = TrackEdit.join(a, line(5, lat0 = 45.0))
        assertEquals(listOf(0, 41), far.segStart.toList())
    }

    @Test
    fun reverseIntervalsHeights() {
        val p = TrackEdit.join(line(10), line(5, lat0 = 42.0))
        assertEquals(listOf(0, 10), p.segStart.toList())
        val r = TrackEdit.reverse(p)
        assertEquals(p.lat.toList().reversed(), r.lat.toList())
        assertEquals(listOf(0, 5), r.segStart.toList())
        assertEquals(p.length, r.length, 1e-6)
        assertTrue(!r.hasTime)
        val one = line(50)
        val parts = TrackEdit.intervals(one, one.length / 4.5)
        assertEquals(5, parts.size)
        assertEquals(0.0, parts.first().from); assertEquals(one.length, parts.last().to, 1e-6)
        parts.zipWithNext { a, b -> assertEquals(a.to, b.from) }
        assertEquals(one.time.last() - one.time.first(), parts.sumOf { it.timeMs!! })
        val h = TrackEdit.withHeights(one, List(50) { if (it == 3) null else 700f })
        assertEquals(700.0, h.ele[0]); assertEquals(one.ele[3], h.ele[3])
    }

    @Test
    fun sampleKeepsEnds() {
        val p = line(1000) // ~111 км
        val s = TrackEdit.sample(p, 500.0, 60)
        assertTrue(s.size <= 60, "${s.size}")
        assertEquals(p.lat[0] to p.lon[0], s.first()); assertEquals(p.lat[999] to p.lon[999], s.last())
    }

    @Test
    fun writeReadsBack() {
        val f = kotlin.io.path.createTempFile("edit", ".gpx").toFile()
        val p = TrackEdit.join(line(5), line(5, lat0 = 45.0))
        TrackEdit.write("Тест & <проба>", p, f)
        val r = f.inputStream().use { TrackProfile.read(it) }
        assertEquals(10, r.size); assertEquals(listOf(0, 5), r.segStart.toList())
        assertEquals(p.time[3], r.time[3]); assertEquals(503.0, r.ele[3])
        f.delete()
    }
}
