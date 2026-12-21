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

    /**
     * Ближайший восход ([rising]) или закат после [from] в пределах двух суток; null — полярный
     * день или ночь. Шаг 10 минут, затем деление пополам до секунды.
     */
    fun nextCrossing(lat: Double, lon: Double, rising: Boolean, from: Instant = Instant.now()): Instant? {
        fun above(t: Instant) = elevationDeg(lat, lon, t) >= HORIZON
        var a = from
        var wasAbove = above(a)
        val step = java.time.Duration.ofMinutes(10)
        repeat(48 * 6) {
            val b = a.plus(step)
            val isAbove = above(b)
            if (isAbove != wasAbove && isAbove == rising) {
                var lo = a
                var hi = b
                while (java.time.Duration.between(lo, hi).seconds > 1) {
                    val mid = lo.plusMillis(java.time.Duration.between(lo, hi).toMillis() / 2)
                    if (above(mid) == rising) hi = mid else lo = mid
                }
                return hi
            }
            a = b
            wasAbove = isAbove
        }
        return null
    }

    /** Восход и закат одного дня; оба null — полярный день ([polarDay]) или полярная ночь. */
    data class Day(val rise: Instant?, val set: Instant?, val polarDay: Boolean)

    /** Солнце в месте за сутки по местному солнечному времени (от солнечной полуночи), в которые попадает [at]. */
    fun day(lat: Double, lon: Double, at: Instant = Instant.now()): Day {
        val dayMs = 86_400_000L
        val shift = (lon / 360 * dayMs).toLong()
        val midnight = Instant.ofEpochMilli(Math.floorDiv(at.toEpochMilli() + shift, dayMs) * dayMs - shift)
        val end = midnight.plusMillis(dayMs)
        fun cross(rising: Boolean) = nextCrossing(lat, lon, rising, midnight)?.takeIf { it < end }
        return Day(cross(true), cross(false), polarDay = !isNight(lat, lon, midnight.plusMillis(dayMs / 2)))
    }

    private const val HORIZON = -0.833
}
