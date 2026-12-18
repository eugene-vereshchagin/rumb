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
