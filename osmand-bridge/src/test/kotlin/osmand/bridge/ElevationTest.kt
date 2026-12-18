package osmand.bridge

import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** По настоящему файлу высот — только по запросу: -PgeotiffDir=<папка с Heightmap_*.tif> (Грузия). */
class ElevationTest {
    @Test
    fun heightsInGeorgia() {
        val dir = System.getProperty("osmand.geotiffDir")?.let(::File) ?: return
        OsmAndCoreRuntime.init(File(System.getProperty("osmand.coreDir")))
        val e = Elevation(File(dir.parentFile, "geotiff-cache"))
        e.setDir(dir)
        val t0 = System.nanoTime()
        val h = e.heights(listOf(41.6941 to 44.8337, 42.6625 to 44.6200, 42.6965 to 44.5179, 41.6500 to 41.6300, 52.0 to 13.0))
        println("heights: $h in ${(System.nanoTime() - t0) / 1_000_000} ms; again: " +
            "${System.nanoTime().let { s -> e.height(41.7, 44.8); (System.nanoTime() - s) / 1_000_000 }} ms")
        assertNotNull(h[0]); assertTrue(h[0]!! in 350f..700f, "Тбилиси")       // центр ~ 450–500 м
        assertTrue(h[1]!! in 1900f..2400f, "Гергети")                           // церковь Цминда Самеба ~ 2170 м
        assertTrue(h[2]!! > 4000f, "Казбек")                                    // вершина 5047 м
        assertTrue(h[3]!! in -10f..60f, "Батуми")
        assertNull(h[4], "Берлин: нет файла")
    }
}
