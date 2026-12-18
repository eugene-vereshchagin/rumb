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
}
