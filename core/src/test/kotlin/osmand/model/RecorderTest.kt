package osmand.model

import osmand.model.gpx.GpxReader
import osmand.model.location.Fix
import osmand.model.record.RecordConfig
import osmand.model.record.TrackRecorder
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecorderTest {
    private val t0 = 1_766_000_000_000L
    // ~11 м на 0.0001° широты
    private fun fix(i: Int, dtSec: Long = 3, acc: Double = 5.0) =
        Fix(41.7 + i * 0.0001, 44.8, t0 + i * dtSec * 1000, altitude = 500.0 + i, speed = 4.0, accuracy = acc)

    @Test
    fun filtersSegmentsAndRecovers() {
        val dir = Files.createTempDirectory("rec").toFile()
        val j = File(dir, "current.csv")
        val r = TrackRecorder.start(j, RecordConfig(minIntervalSec = 2, minDistance = 5.0, maxAccuracy = 50.0, gapMinutes = 6))
        for (i in 0 until 10) assertTrue(r.add(fix(i)))
        // плохая точность и слишком рано — мимо
        assertFalse(r.add(fix(10, acc = 120.0)))
        assertFalse(r.add(Fix(41.7 + 9 * 0.0001, 44.8, t0 + 28_000)))
        // стоим на месте — мимо
        assertFalse(r.add(Fix(41.7 + 9 * 0.0001, 44.8, t0 + 40_000, accuracy = 5.0)))
        // перерыв 10 минут — новый отрезок
        assertTrue(r.add(Fix(41.8, 44.8, t0 + 30_000 + 600_000, accuracy = 5.0)))
        assertEquals(2, r.segmentsView.size)
        assertEquals(11, r.pointCount)
        assertTrue(r.distance in 90.0..110.0, "distance ${r.distance}")
        assertTrue(r.climb in 8.0..10.0, "climb ${r.climb}")

        // «падение»: журнал на диске, запись восстанавливается
        r.close()
        val back = assertNotNull(TrackRecorder.recover(j))
        assertEquals(11, back.pointCount)
        assertEquals(2, back.segmentsView.size)
        assertEquals(r.distance, back.distance, 0.01)
        // после восстановления — новый отрезок
        assertTrue(back.add(Fix(41.9, 44.8, t0 + 700_000, accuracy = 5.0)))
        assertEquals(3, back.segmentsView.size)

        val gpx = File(dir, "t.gpx")
        back.writeGpx(gpx, back.defaultName())
        val stats = gpx.inputStream().use { GpxReader.readTrackStats(it) }
        assertEquals(12, stats.points)
        assertEquals(3, stats.segments)
        val tl = gpx.inputStream().use { GpxReader.readTimeline(it) }
        assertEquals(t0, tl.time[0])
        assertTrue(back.defaultName().matches(Regex("""\d{4}-\d\d-\d\d_\d\d-\d\d_\w{3}""")))

        back.discard()
        assertFalse(j.exists())
        assertNull(TrackRecorder.recover(j))
        dir.deleteRecursively()
    }
}
