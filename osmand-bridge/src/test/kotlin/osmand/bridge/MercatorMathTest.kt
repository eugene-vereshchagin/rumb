package osmand.bridge

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class MercatorMathTest {
    @Test
    fun roundTrip() {
        for ((lat, lon) in listOf(41.6941 to 44.8015, 55.75 to 37.62, -33.9 to 151.2, 0.0 to 0.0)) {
            val lat2 = MercatorMath.lat(MercatorMath.y31(lat))
            val lon2 = MercatorMath.lon(MercatorMath.x31(lon))
            assertTrue(abs(lat - lat2) < 1e-6 && abs(lon - lon2) < 1e-6, "$lat,$lon -> $lat2,$lon2")
        }
    }
}

class TriangulateTest {
    @kotlin.test.Test
    fun concaveAndClockwise() {
        // «Г»-образный (вогнутый) контур по часовой, замкнутый: площадь 3 → 4 треугольника
        val lonLat = listOf(0 to 0, 0 to 2, 1 to 2, 1 to 1, 2 to 1, 2 to 0, 0 to 0)
        val poly = FloatArray(lonLat.size * 2).also { a -> lonLat.forEachIndexed { i, (lon, lat) -> a[2 * i] = lat.toFloat(); a[2 * i + 1] = lon.toFloat() } }
        val t = MapOverlays.triangulate(poly)
        kotlin.test.assertEquals(4, t.size)
        val area = t.sumOf { (a, b, c) ->
            fun x(i: Int) = poly[2 * i + 1].toDouble()
            fun y(i: Int) = poly[2 * i].toDouble()
            ((x(b) - x(a)) * (y(c) - y(a)) - (y(b) - y(a)) * (x(c) - x(a))) / 2
        }
        kotlin.test.assertEquals(3.0, area, 1e-9)
    }
}
