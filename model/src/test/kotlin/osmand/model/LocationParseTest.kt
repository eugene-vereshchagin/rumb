package osmand.model

import osmand.model.location.GpsdParser
import osmand.model.location.NmeaParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LocationParseTest {
    @Test
    fun nmeaRmcAndGga() {
        val p = NmeaParser()
        // пример из описания NMEA (контрольные суммы настоящие)
        assertNull(p.feed("\$GPGGA,123519,4807.038,N,01131.000,E,1,08,0.9,545.4,M,46.9,M,,*47"))
        val f = assertNotNull(p.feed("\$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W*6A"))
        assertEquals(48.1173, f.lat, 1e-4)
        assertEquals(11.516667, f.lon, 1e-5)
        assertEquals(22.4 * NmeaParser.KNOT, f.speed!!, 1e-6)
        assertEquals(84.4, f.bearing!!, 1e-9)
        assertEquals(545.4, f.altitude!!, 1e-9)
        assertEquals(8, f.satellites)
        assertEquals(java.time.Instant.parse("1994-03-23T12:35:19Z").toEpochMilli(), f.time)
    }

    @Test
    fun nmeaRejectsBadChecksumAndVoid() {
        val p = NmeaParser()
        assertNull(p.feed("\$GPRMC,123519,A,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W*00"))
        assertNull(p.feed("\$GPRMC,123519,V,4807.038,N,01131.000,E,022.4,084.4,230394,003.1,W"))
        val south = p.feed("\$GNRMC,000000,A,3352.120,S,15112.560,E,0.0,,010125,,")!!
        assertEquals(-33.8687, south.lat, 1e-4)
        assertNull(south.bearing) // стоит — курса нет
    }

    @Test
    fun gpsdTpv() {
        val p = GpsdParser()
        p.feed("""{"class":"SKY","uSat":7}""")
        assertNull(p.feed("""{"class":"TPV","mode":1}"""))
        val f = assertNotNull(p.feed("""{"class":"TPV","mode":3,"time":"2026-12-18T10:00:00.000Z","lat":41.7,"lon":44.8,"altMSL":500.5,"speed":13.9,"track":271.0,"eph":4.5}"""))
        assertEquals(41.7, f.lat); assertEquals(271.0, f.bearing); assertEquals(7, f.satellites); assertEquals(4.5, f.accuracy)
    }
}
