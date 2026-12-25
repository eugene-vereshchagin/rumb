package osmand.app.search

import osmand.bridge.search.PoiHit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PeaksTest {
    private fun peak(id: Long, ele: Double, name: String = "") = Peak(PoiHit(id, 42.0, 45.0, name, "peak", "natural", null, null), ele)
    private val size = { _: Peak, named: Boolean -> if (named) 100f to 30f else 40f to 20f }

    @Test
    fun heightIsReadFromTag() {
        assertEquals(4811.2, PeakService.metres("4811.2"))
        assertEquals(4811.0, PeakService.metres("4 811 м"))
        assertEquals(3047.5, PeakService.metres("3047,5 m"))
        assertEquals(304.8, PeakService.metres("1000 ft")!!, 1e-6)
        for (bad in listOf(null, "", "высокая", "0", "48110")) assertNull(PeakService.metres(bad), "$bad")
    }

    @Test
    fun highestWinsAndNameYieldsToSpace() {
        val p = listOf(peak(1, 3000.0, "Низкая"), peak(2, 4000.0, "Высокая"), peak(3, 3500.0, "Рядом"), peak(4, 5000.0, "За экраном"), peak(5, 2000.0))
        val r = peakLayout(p, listOf(210f to 200f, 200f to 200f, 130f to 200f, 900f to 200f, 400f to 200f), 800f, 600f, 16f, size = size)
        // вершина 1 закрыта вершиной 2; у вершины 3 слева помещается только высота; 4 — за краем
        assertEquals(listOf(2L to true, 3L to false, 5L to false), r.map { it.peak.hit.id to it.named })
        assertEquals(true, r[0].contains(250f, 160f)); assertEquals(false, r[0].contains(250f, 260f))
    }
}
