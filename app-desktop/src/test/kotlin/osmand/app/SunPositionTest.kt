package osmand.app

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SunPositionTest {
    // Тбилиси, UTC+4
    @Test
    fun tbilisiNoonAndMidnight() {
        assertFalse(SunPosition.isNight(41.69, 44.80, Instant.parse("2026-06-21T08:00:00Z")))
        assertTrue(SunPosition.isNight(41.69, 44.80, Instant.parse("2026-06-21T20:00:00Z")))
        // Декабрь: в 17:45 местного уже темно, в 08:45 уже светло
        assertTrue(SunPosition.isNight(41.69, 44.80, Instant.parse("2026-12-18T13:45:00Z")))
        assertFalse(SunPosition.isNight(41.69, 44.80, Instant.parse("2026-12-18T04:45:00Z")))
    }

    @Test
    fun polarSummerDay() {
        assertFalse(SunPosition.isNight(69.0, 33.0, Instant.parse("2026-06-21T22:00:00Z")))
    }

    @Test
    fun sunriseSunsetTbilisi() {
        // 21.06.2026, Тбилиси: восход ≈ 05:31, закат ≈ 20:44 по местному (UTC+4)
        val from = Instant.parse("2026-06-20T20:00:00Z")
        val rise = SunPosition.nextCrossing(41.69, 44.80, rising = true, from = from)!!
        val set = SunPosition.nextCrossing(41.69, 44.80, rising = false, from = from)!!
        assertTrue(kotlin.math.abs(java.time.Duration.between(Instant.parse("2026-06-21T01:31:00Z"), rise).toMinutes()) <= 5, "$rise")
        assertTrue(kotlin.math.abs(java.time.Duration.between(Instant.parse("2026-06-21T16:44:00Z"), set).toMinutes()) <= 5, "$set")
        // полярный день: восхода нет
        kotlin.test.assertNull(SunPosition.nextCrossing(69.0, 33.0, rising = true, from = Instant.parse("2026-06-21T00:00:00Z")))
    }

    @Test
    fun dayAtPlace() {
        // день места, а не компьютера: Владивосток и Анкоридж — восход раньше заката, между ними меньше суток
        for ((la, lo) in listOf(41.69 to 44.80, 43.1 to 131.9, 61.2 to -149.9)) for (h in 0..23 step 5) {
            val at = Instant.parse("2026-12-22T00:00:00Z").plusSeconds(h * 3600L)
            val d = SunPosition.day(la, lo, at)
            assertTrue(d.rise!! < d.set!!, "$la,$lo $at: $d")
            assertTrue(kotlin.math.abs(java.time.Duration.between(at, d.rise).toHours()) < 24)
        }
        val summer = SunPosition.day(69.0, 33.0, Instant.parse("2026-06-21T12:00:00Z"))
        assertTrue(summer.rise == null && summer.set == null && summer.polarDay)
        val winter = SunPosition.day(69.0, 33.0, Instant.parse("2026-12-21T12:00:00Z"))
        assertTrue(winter.rise == null && winter.set == null && !winter.polarDay)
    }
}
