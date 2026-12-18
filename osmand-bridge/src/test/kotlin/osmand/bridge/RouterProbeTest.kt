package osmand.bridge

import net.osmand.data.LatLon
import osmand.bridge.maps.Regions
import osmand.bridge.route.Router
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Маршрут по настоящим картам — только по запросу: -ProuteProbe=<папка карт>. Печатает только счётчики. */
class RouterProbeTest {
    @Test
    fun surfaceClasses() {
        assertEquals("paved", Router.surfaceClass("asphalt", null, "track"))
        assertEquals("unpaved", Router.surfaceClass("gravel", null, "primary"))
        assertEquals("unpaved", Router.surfaceClass(null, "grade3", "track"))
        assertEquals("paved", Router.surfaceClass(null, null, "primary"))
        assertEquals("unknown", Router.surfaceClass(null, null, "residential"))
    }

    @Test
    fun probe() {
        val dir = System.getProperty("osmand.routeProbe")?.let(::File) ?: return
        val regions = Regions.load(File("build/tmp/regions"), "en")
        val r = Router(regions)
        var t = System.currentTimeMillis()
        r.setMaps(dir)
        println("открыто за ${System.currentTimeMillis() - t} мс; профили ${r.profiles()}")
        println("параметры bicycle: ${r.params("bicycle").map { it.id }}")
        println("параметры horse: ${r.params("horsebackriding").map { it.id }}")
        // Тбилиси → Мцхета, Тбилиси → Степанцминда (Казбеги)
        val tb = LatLon(41.6938, 44.8015)
        for ((name, to) in listOf("Мцхета" to LatLon(41.8456, 44.7186), "Казбеги" to LatLon(42.6571, 44.6430))) {
            for ((p, params) in listOf("car" to emptyMap(), "bicycle" to mapOf("avoid_unpaved" to "true"), "horsebackriding" to emptyMap(),
                    "pedestrian" to emptyMap())) {
                t = System.currentTimeMillis()
                val leg = r.route(tb, to, p, params)
                println("$name $p: ${leg?.let { "%.1f км, %.0f мин, точек ${it.lats.size}, высоты ${it.heights != null}, грунт %.1f км".format(
                    it.distance / 1000, it.timeSec / 60, (it.surfaces["unpaved"] ?: 0.0) / 1000) }} за ${System.currentTimeMillis() - t} мс ${if (leg == null) r.lastError else ""}")
            }
        }
        r.close()
    }
}
