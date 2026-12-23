package osmand.app

import osmand.bridge.MercatorMath
import kotlin.test.Test
import kotlin.test.assertEquals

/** Увеличение карты по масштабу — как в ядре: степень на целых, линейно между ними. */
class MapScaleTest {
    @Test
    fun scaleMatchesCore() {
        assertEquals(131072.0, MercatorMath.scale(17f))
        assertEquals(131072 * 1.4, MercatorMath.scale(17.4f), 1.0)
        assertEquals(131072 * 0.85, MercatorMath.scale(16.7f), 1.0)
    }

    @Test
    fun zoomOfIsInverse() {
        var z = 2f
        while (z < 21.9f) { assertEquals(z, MercatorMath.zoomOf(MercatorMath.scale(z)), 0.001f); z += 0.13f }
    }
}
