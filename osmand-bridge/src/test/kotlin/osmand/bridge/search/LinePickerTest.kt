package osmand.bridge.search

import osmand.bridge.MercatorMath
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Сборка линии по настоящей карте — только если задана -Dosmand.searchObf=<папка с .obf>. */
class LinePickerTest {
    private val dir = System.getProperty("osmand.searchObf")?.let(::File)

    @Test
    fun riverAndTrail() {
        val d = dir ?: return
        val p = LinePicker()
        p.setMaps(d.listFiles { f -> f.name.endsWith(".obf") && !f.name.contains("srtm") && !f.name.contains("wiki") }!!.sorted())
        fun at(lat: Double, lon: Double, r: Double = 400.0): PickedLine? {
            val t0 = System.nanoTime()
            val l = p.pick(MercatorMath.x31(lon), MercatorMath.y31(lat), r)
            println("$lat,$lon → ${l?.tag}=${l?.value} «${l?.name}» ref=${l?.ref} маршрут=${l?.route} кусков=${l?.chains?.size} " +
                "${"%.1f".format((l?.lengthM ?: 0.0) / 1000)} км, полная=${l?.complete}, ${l?.info}; ${(System.nanoTime() - t0) / 1_000_000} мс")
            return l
        }
        // Кура в Тбилиси (у Сухого моста)
        val kura = assertNotNull(at(41.6905, 44.8100, 20000.0))
        assertTrue(kura.tag == "waterway" && kura.lengthM > 50_000, "Кура: ${kura.tag} ${kura.lengthM}")
        // Военно-Грузинская дорога у Пасанаури
        at(42.3496, 44.6884, 20000.0)
        // тропы у Местии
        // тропа у Местии — собирается целым пешим маршрутом
        val trail = assertNotNull(at(43.0560, 42.7200, 30000.0))
        assertTrue(trail.route != null && trail.lengthM > 5_000, "маршрут: ${trail.route} ${trail.lengthM}")
        at(42.6600, 44.6400, 30000.0)

    }
}
