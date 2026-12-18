package osmand.app

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoordFormatTest {
    @Test
    fun olc() {
        // пример из спецификации Open Location Code
        assertEquals("8FVC2222+22", Olc.encode(47.0000625, 8.0000625))
        // туда и обратно: центр кода не дальше половины шага (1/16000°)
        for ((la, lo) in listOf(41.6941 to 44.8015, -33.8688 to 151.2093, 64.1 to -21.9, 0.0 to 0.0)) {
            val (dla, dlo) = Olc.decodeCenter(Olc.encode(la, lo))
            assertTrue(abs(dla - la) <= 1.0 / 16000 + 1e-9 && abs(dlo - lo) <= 1.0 / 16000 + 1e-9, "$la,$lo")
        }
    }

    @Test
    fun utmAndMgrs() {
        // на центральном меридиане: восток 500 000, север = k0 · дуга меридиана (до 45° — 4 984 944,4 м)
        val e = Utm.of(0.0, 3.0)!!
        assertTrue(abs(e.easting - 500000) < 0.01 && abs(e.northing) < 0.01, "$e")
        val m45 = Utm.of(45.0, 9.0)!!
        assertEquals(32, m45.zone); assertEquals('T', m45.band)
        assertTrue(abs(m45.northing - 0.9996 * 4984944.378) < 0.5, "N ${m45.northing}")
        // юг — с ложным севером 10 000 000; восток симметричен относительно меридиана
        val s1 = Utm.of(-45.0, 9.0 + 1)!!
        val s2 = Utm.of(-45.0, 9.0 - 1)!!
        val s0 = Utm.of(-45.0, 9.0)!!
        assertTrue(abs(s0.northing - (10000000 - 0.9996 * 4984944.378)) < 0.5, "S ${s0.northing}")
        assertTrue(abs((s1.easting - 500000) + (s2.easting - 500000)) < 0.01)
        // MGRS: зона, полоса, квадрат 100 км, 5+5 цифр
        val g = Utm.mgrs(41.6941, 44.8015)!!
        assertTrue(Regex("38T [A-Z]{2} \\d{5} \\d{5}").matches(g), g)
    }

    @Test
    fun degrees() {
        assertEquals("41.69410, 44.80150", CoordFormat.DD.format(41.6941, 44.8015))
        assertEquals("41°41.646′N 44°48.090′E", CoordFormat.DM.format(41.6941, 44.8015))
        assertEquals("33°52′07.7″S 151°12′33.5″E", CoordFormat.DMS.format(-33.8688, 151.2093))
    }
}
