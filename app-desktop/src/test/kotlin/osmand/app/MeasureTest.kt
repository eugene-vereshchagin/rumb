package osmand.app

import osmand.app.ui.climbOf
import osmand.app.ui.distanceMeters
import osmand.app.ui.pathLength
import osmand.app.ui.samplePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeasureTest {
    @Test
    fun distances() {
        // градус меридиана ≈ 111,2 км
        assertEquals(111_195.0, distanceMeters(0.0 to 0.0, 1.0 to 0.0), 50.0)
        // Тбилиси — Батуми ≈ 266 км по прямой
        assertEquals(266_000.0, distanceMeters(41.6941 to 44.8337, 41.6500 to 41.6300), 2_000.0)
        assertEquals(2 * 111_195.0, pathLength(listOf(0.0 to 0.0, 1.0 to 0.0, 2.0 to 0.0)), 100.0)
    }

    @Test
    fun samplingAndClimb() {
        val s = samplePath(listOf(0.0 to 0.0, 0.01 to 0.0), step = 100.0)
        assertTrue(s.size in 11..13, "точек ${s.size}")
        assertEquals(0.01 to 0.0, s.last())
        val c = climbOf(listOf(100f, 150f, 120f, 200f))!!
        assertEquals(130.0, c.ascent, 0.01); assertEquals(30.0, c.descent, 0.01)
        assertNull(climbOf(listOf(null, null, 5f)))
    }
}
