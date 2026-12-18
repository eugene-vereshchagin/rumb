package osmand.app

import osmand.app.location.AdbLocationParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AdbLocationTest {
    @Test
    fun parsesDumpsysLine() {
        val p = AdbLocationParser()
        val l = "      last location=Location[gps 41.693500,44.801200 hAcc=4.5 et=+5m39s530ms alt=499.0 vAcc=3.0 vel=1.25 sAcc=0.5 bear=90.5 bAcc=10.0 {Bundle[{satellites=7, maxCn0=28}]}]"
        val f = p.feed(l)!!
        assertEquals(41.6935, f.lat, 1e-9); assertEquals(44.8012, f.lon, 1e-9)
        assertEquals(499.0, f.altitude); assertEquals(1.25, f.speed); assertEquals(90.5, f.bearing)
        assertEquals(4.5, f.accuracy); assertEquals(7, f.satellites)
        assertNull(p.feed(l), "то же место (тот же et) — не новое")
        assertNull(p.feed("last location=null"))
        assertEquals(41.7, p.feed(l.replace("41.693500", "41.700000").replace("et=+5m39s530ms", "et=+5m40s530ms"))!!.lat, 1e-9)
    }
}
