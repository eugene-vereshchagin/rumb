package osmand.model

import osmand.model.gpx.TrackProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrackProfileTest {
    /** Подъём 100 м на 1 км (10%), потом спуск 50 м на 1 км; время — 1 м/с. */
    private fun gpx(): String {
        val sb = StringBuilder("<gpx><trk><trkseg>")
        val t0 = java.time.Instant.parse("2026-07-01T08:00:00Z")
        for (i in 0..200) {
            val d = i * 10.0                       // м
            val lat = 42.0 + d / 111_195.0
            val ele = if (d <= 1000) d * 0.1 else 100 - (d - 1000) * 0.05
            sb.append("<trkpt lat=\"$lat\" lon=\"44.0\"><ele>$ele</ele><time>${t0.plusSeconds((d).toLong())}</time></trkpt>")
        }
        return sb.append("</trkseg></trk></gpx>").toString()
    }

    @Test
    fun profile() {
        val p = TrackProfile.read(gpx().byteInputStream())
        assertEquals(201, p.size)
        assertTrue(kotlin.math.abs(p.length - 2000) < 5, "длина ${p.length}")
        val (up, down) = p.climbDescent()
        assertTrue(up in 90.0..105.0, "набор $up")
        assertTrue(down in 40.0..55.0, "сброс $down")
        val s = p.slope()
        assertTrue(s[50] in 9.0..11.0, "уклон на подъёме ${s[50]}")
        assertTrue(s[150] in -6.0..-4.0, "уклон на спуске ${s[150]}")
        val v = p.speed()
        assertTrue(v[100] in 0.9..1.1, "скорость ${v[100]}")
        assertTrue(kotlin.math.abs(p.movingMs() - 2_000_000L) < 20_000, "в движении ${p.movingMs()}")
        assertEquals(100, p.indexAt(1000.0))
    }

    /** Быстрый отрезок и такой же медленный (0,1 м/с): медленный не входит ни в время, ни в путь средней. */
    @Test
    fun averageSpeedSkipsSlowParts() {
        fun pt(m: Double, sec: Long) = "<trkpt lat=\"${42.0 + m / 111_195.0}\" lon=\"44.0\"><time>${java.time.Instant.parse("2026-07-01T08:00:00Z").plusSeconds(sec)}</time></trkpt>"
        val p = TrackProfile.read(("<gpx><trk><trkseg>" + pt(0.0, 0) + pt(50.0, 50) + pt(100.0, 550) + "</trkseg></trk></gpx>").byteInputStream())
        assertEquals(50_000L, p.movingMs())
        assertTrue(p.movingSpeed()!! in 0.95..1.05, "средняя ${p.movingSpeed()}")
    }
}
