package osmand.app

import java.time.Instant
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Высота Солнца над горизонтом (упрощённый алгоритм, точность ~1°) — для «авто» дня и ночи. */
object SunPosition {
    fun elevationDeg(lat: Double, lon: Double, at: Instant = Instant.now()): Double {
        val d = at.toEpochMilli() / 86_400_000.0 + 2440587.5 - 2451545.0 // дни от J2000
        val g = Math.toRadians(357.529 + 0.98560028 * d)
        val q = 280.459 + 0.98564736 * d
        val l = Math.toRadians(q + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val e = Math.toRadians(23.439 - 0.00000036 * d)
        val ra = Math.toDegrees(atan2(cos(e) * sin(l), cos(l)))
        val dec = asin(sin(e) * sin(l))
        val gmst = 18.697374558 + 24.06570982441908 * d
        val h = Math.toRadians(((gmst * 15 + lon - ra) % 360 + 360) % 360)
        val la = Math.toRadians(lat)
        return Math.toDegrees(asin(sin(la) * sin(dec) + cos(la) * cos(dec) * cos(h)))
    }

    /** Ночь — Солнце ниже горизонта (с учётом рефракции, как восход/закат). */
    fun isNight(lat: Double, lon: Double, at: Instant = Instant.now()) = elevationDeg(lat, lon, at) < -0.833
}
