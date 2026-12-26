package osmand.app.route

import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import net.osmand.data.LatLon
import osmand.app.AppPaths
import osmand.bridge.maps.Regions
import osmand.bridge.route.RouteLeg
import osmand.bridge.route.RouteParam
import osmand.bridge.route.Router
import java.io.File
import java.util.concurrent.Executors

/**
 * Маршруты по скачанным картам (движок OsmAnd-java) — в своём потоке; участки кэшируются,
 * так что правка одной точки пересчитывает только два соседних участка.
 */
class RouteService(private var mapsDir: File, private val regions: () -> Regions?) {
    private val thread = Executors.newSingleThreadExecutor { r -> Thread(r, "router").apply { isDaemon = true } }.asCoroutineDispatcher()
    private var router: Router? = null
    private var mapsDirty = true
    private var mapsOff: Set<String> = emptySet()

    private data class Key(val a: Pair<Double, Double>, val b: Pair<Double, Double>, val profile: String, val params: Set<String>, val avoid: Set<Long>)
    private val cache = object : LinkedHashMap<Key, RouteLeg?>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Key, RouteLeg?>) = size > 300
    }

    /** Карты поменялись (скачаны, удалены, другая папка): участки посчитать заново. */
    fun mapsChanged(dir: File = mapsDir, off: Set<String> = mapsOff) {
        mapsDir = dir
        mapsOff = off
        mapsDirty = true
    }

    private fun router(): Router {
        val r = router ?: Router(regions() ?: runCatching { Regions.load(AppPaths.cacheDir, "en") }.getOrNull()).also { router = it }
        if (mapsDirty) { r.setMaps(mapsDir, mapsOff); synchronized(cache) { cache.clear() }; mapsDirty = false }
        return r
    }

    /** Профили, которые умеет движок (routing.xml). */
    suspend fun profiles(): List<String> = withContext(thread) { router().profiles() }

    suspend fun params(profile: String): List<RouteParam> = withContext(thread) { router().params(profile) }

    /** Дорога у точки (для «Объехать эту дорогу»). */
    suspend fun roadAt(lat: Double, lon: Double, profile: String): osmand.bridge.route.RoadRef? =
        withContext(thread) { runCatching { router().roadAt(lat, lon, profile) }.getOrNull() }

    /** Участок по дорогам; null — не построился (нет карт или пути). */
    suspend fun leg(a: Pair<Double, Double>, b: Pair<Double, Double>, profile: String, params: Set<String>, avoid: Set<Long> = emptySet()): RouteLeg? {
        val key = Key(a, b, profile, params, avoid)
        synchronized(cache) { if (cache.containsKey(key)) return cache[key] }
        return withContext(thread) {
            val r = router()
            synchronized(cache) { if (cache.containsKey(key)) return@withContext cache[key] }
            val leg = runCatching {
                r.route(LatLon(a.first, a.second), LatLon(b.first, b.second), profile, params.associateWith { "true" }, avoid = avoid)
            }.getOrNull()
            synchronized(cache) { cache[key] = leg }
            leg
        }
    }
}
