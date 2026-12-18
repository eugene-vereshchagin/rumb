package osmand.bridge.route

import net.osmand.data.LatLon
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** «Объехать дорогу»: после запрета дороги с середины маршрута он идёт иначе. Нужны карты: -PsearchObf=папка. */
class AvoidRoadTest {
    @Test
    fun avoidChangesRoute() {
        val dir = System.getProperty("osmand.searchObf")?.let(::File)?.takeIf { it.isDirectory } ?: return
        val r = Router(null)
        r.setMaps(dir)
        // Тбилиси: от площади Свободы к Ортачале
        val a = LatLon(41.6934, 44.8015); val b = LatLon(41.6745, 44.8270)
        val base = r.route(a, b, "car", emptyMap())
        assertNotNull(base)
        val mid = base.lats.size / 2
        val road = r.roadAt(base.lats[mid], base.lons[mid], "car")
        assertNotNull(road, "дорога у середины маршрута")
        val t0 = System.currentTimeMillis()
        val alt = r.route(a, b, "car", emptyMap(), avoid = setOf(road.id))
        assertNotNull(alt)
        println("AVOID road='${road.name}' base=${base.distance.toInt()} m alt=${alt.distance.toInt()} m in ${System.currentTimeMillis() - t0} ms")
        // новая линия не проходит через точку запрещённой дороги
        val hit = alt.lats.indices.any { Math.abs(alt.lats[it] - base.lats[mid]) < 1e-6 && Math.abs(alt.lons[it] - base.lons[mid]) < 1e-6 }
        assertTrue(!hit, "маршрут обходит запрещённую дорогу")
        r.close()
    }
}
