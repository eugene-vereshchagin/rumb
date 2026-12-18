package osmand.bridge.search

import net.osmand.util.LocationParser
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Поиск по координатам в разных форматах (разбор OsmAnd-java). */
class CoordParseTest {
    private fun near(s: String, lat: Double, lon: Double) {
        val p = assertNotNull(LocationParser.parseLocation(s), "не разобрано: «$s»")
        assertTrue(kotlin.math.abs(p.latitude - lat) < 0.01 && kotlin.math.abs(p.longitude - lon) < 0.01, "«$s» → $p")
    }

    @Test
    fun formats() {
        near("41.6941, 44.8015", 41.6941, 44.8015)
        near("41.6941 44.8015", 41.6941, 44.8015)
        near("41°41'38.8\"N 44°48'05.4\"E", 41.6941, 44.8015)
        near("N 41° 41.633 E 44° 48.090", 41.6941, 44.8015)
        near("38T 483442 4615822", 41.6941, 44.8015)
        near("38TMM8344215822", 41.6941, 44.8015)
        val olc = assertNotNull(LocationParser.parseOpenLocationCode(com.google.openlocationcode.OpenLocationCode.encode(41.6941, 44.8015))?.latLon)
        assertTrue(kotlin.math.abs(olc.latitude - 41.6941) < 0.001)
    }
}
