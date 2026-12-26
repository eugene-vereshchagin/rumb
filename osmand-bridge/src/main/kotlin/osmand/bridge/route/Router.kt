package osmand.bridge.route

import net.osmand.PlatformUtil
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.LatLon
import net.osmand.router.GeneralRouter
import net.osmand.router.RoutePlannerFrontEnd
import net.osmand.router.RoutingConfiguration
import net.osmand.router.RoutingContext
import net.osmand.util.MapUtils
import osmand.bridge.maps.Regions
import java.io.File
import java.io.RandomAccessFile

/** Дорога, которую объезжаем: id в картах, название, точка щелчка и её линия (для подсветки). */
data class RoadRef(val id: Long, val name: String, val lat: Double, val lon: Double, val lats: DoubleArray = DoubleArray(0), val lons: DoubleArray = DoubleArray(0))

/** Параметр профиля маршрута из routing.xml (только да/нет). */
data class RouteParam(val id: String, val name: String, val description: String, val group: String?, val default: Boolean)

/**
 * Участок маршрута: точки по дорогам, длина, время в пути (с), высоты (если есть в карте),
 * доли покрытий (грунт/асфальт), метры по типам дорог.
 */
class RouteLeg(
    val lats: DoubleArray, val lons: DoubleArray,
    val distance: Double, val timeSec: Double,
    /** Высоты в точках (м) или null — в картах нет высот. */
    val heights: DoubleArray?,
    /** Метры по покрытию: «paved», «unpaved», «unknown». */
    val surfaces: Map<String, Double>,
    /** Метры по классу дороги (highway=…). */
    val highways: Map<String, Double>,
    /** Прямая (не по дорогам): маршрут не найден или выбран режим «по прямой». */
    val straight: Boolean = false,
) {
    companion object {
        fun straight(a: LatLon, b: LatLon) = RouteLeg(doubleArrayOf(a.latitude, b.latitude), doubleArrayOf(a.longitude, b.longitude),
            MapUtils.getDistance(a, b), 0.0, null, emptyMap(), emptyMap(), straight = true)
    }
}

/**
 * Маршруты по картам OsmAnd (тот же движок, что в OsmAnd: OsmAnd-java, routing.xml).
 * Карты — .obf из папки (без высот и Википедии). Потокобезопасность — снаружи: вызывать
 * из одного потока.
 */
class Router(private val regions: Regions?) {
    private val readers = LinkedHashMap<File, BinaryMapIndexReader>()
    private val builder: RoutingConfiguration.Builder by lazy { RoutingConfiguration.getDefault() }

    init {
        RoutePlannerFrontEnd.CALCULATE_MISSING_MAPS = false
        regions?.let { PlatformUtil.setOsmandRegions(it.osm) }
        net.osmand.router.RouteResultPreparation.PRINT_TO_CONSOLE_ROUTE_INFORMATION = false
    }

    /** Профили routing.xml, по которым строится путь между точками: car, bicycle, pedestrian, … */
    fun profiles(): List<String> = builder.allRouters.keys.filter { it !in SERVICE_PROFILES }

    /** Параметры да/нет профиля (без служебных и грузовых). */
    fun params(profile: String): List<RouteParam> {
        val r: GeneralRouter = builder.getRouter(profile) ?: return emptyList()
        return r.parameters.values.filter { it.type == GeneralRouter.RoutingParameterType.BOOLEAN && !HIDDEN.any { h -> it.id.startsWith(h) } }
            .map { RouteParam(it.id, it.name ?: it.id, it.description.orEmpty(), it.group, it.defaultBoolean) }
    }

    /** Открыть карты из папки [dir] (повторный вызов — только изменения). */
    fun setMaps(dir: File, off: Set<String> = emptySet()) {
        val files = osmand.bridge.maps.MapFolders.allObfs(dir, off).filter { !it.name.contains(".srtm") && !it.name.contains(".wiki") }.toSet()
        (readers.keys - files).forEach { readers.remove(it)?.close() }
        for (f in files) if (f !in readers) runCatching {
            val r = BinaryMapIndexReader(RandomAccessFile(f, "r"), f)
            if (r.routingIndexes.isNotEmpty()) readers[f] = r else r.close()
        }
    }

    /** Почему последний маршрут не построился (для отладки). */
    @Volatile var lastError: String? = null

    fun close() { readers.values.forEach { runCatching { it.close() } }; readers.clear() }

    /**
     * Маршрут [from] → [to] по профилю [profile] с параметрами [params] (id → "true").
     * null — дорог не нашлось (нет карт или нет пути).
     */
    fun route(from: LatLon, to: LatLon, profile: String, params: Map<String, String>, hh: Boolean = true, avoid: Set<Long> = emptySet()): RouteLeg? {
        if (readers.isEmpty()) return null
        // с объездами — без HH: её сеть посчитана заранее и запреты учитывает не везде
        if (hh && avoid.isNotEmpty()) return route(from, to, profile, params, hh = false, avoid = avoid)
        // на десктопе памяти больше, чем на телефоне: до половины кучи JVM (не меньше 256 МБ)
        val mb = (Runtime.getRuntime().maxMemory() / 1024 / 1024 / 2).toInt().coerceIn(256, 2048)
        val limits = RoutingConfiguration.RoutingMemoryLimits(mb, RoutingConfiguration.DEFAULT_NATIVE_MEMORY_LIMIT)
        val config = builder.build(profile, limits, LinkedHashMap(params))
        if (avoid.isNotEmpty()) config.router.setImpassableRoads(HashSet(avoid))
        val fe = RoutePlannerFrontEnd()
        if (hh) fe.setDefaultHHRoutingConfig() else fe.disableHHRoutingConfig()
        val ctx: RoutingContext = fe.buildRoutingContext(config, null, readers.values.toTypedArray(), RoutePlannerFrontEnd.RouteCalculationMode.NORMAL)
        ctx.leftSideNavigation = false
        val res = runCatching { fe.searchRoute(ctx, from, to, null) }.onFailure { lastError = it.toString() }.getOrNull()
        if (res != null && !res.isCorrect) lastError = res.error
        if (res == null || !res.isCorrect) return if (hh) route(from, to, profile, params, hh = false, avoid = avoid) else null
        val segs = res.list
        val lat = ArrayList<Double>(); val lon = ArrayList<Double>(); val h = ArrayList<Double>()
        var hasH = true
        var dist = 0.0; var time = 0.0
        val surfaces = HashMap<String, Double>(); val highways = HashMap<String, Double>()
        for (s in segs) {
            val o = s.`object`
            val step = if (s.endPointIndex >= s.startPointIndex) 1 else -1
            var i = s.startPointIndex
            val hv = s.heightValues
            var k = 0
            while (true) {
                val la = MapUtils.get31LatitudeY(o.getPoint31YTile(i)); val lo = MapUtils.get31LongitudeX(o.getPoint31XTile(i))
                if (lat.isEmpty() || lat.last() != la || lon.last() != lo) {
                    lat += la; lon += lo
                    if (hv != null && hv.size >= 2 * (k + 1)) h += hv[2 * k + 1].toDouble() else hasH = false
                }
                if (i == s.endPointIndex) break
                i += step; k++
            }
            val d = s.distance.toDouble()
            dist += d; time += s.segmentTime.toDouble()
            highways.merge(o.highway ?: "other", d, Double::plus)
            surfaces.merge(surfaceClass(o.getValue("surface"), o.getValue("tracktype"), o.highway), d, Double::plus)
        }
        if (lat.size < 2) return null
        return RouteLeg(lat.toDoubleArray(), lon.toDoubleArray(), dist, time,
            if (hasH && h.size == lat.size) h.toDoubleArray() else null, surfaces, highways)
    }

    /** Ближайшая к точке дорога, по которой ездит профиль [profile]; null — рядом нет. */
    fun roadAt(lat: Double, lon: Double, profile: String): RoadRef? {
        if (readers.isEmpty()) return null
        val config = builder.build(profile, RoutingConfiguration.RoutingMemoryLimits(256, RoutingConfiguration.DEFAULT_NATIVE_MEMORY_LIMIT), LinkedHashMap())
        val fe = RoutePlannerFrontEnd()
        val ctx = fe.buildRoutingContext(config, null, readers.values.toTypedArray(), RoutePlannerFrontEnd.RouteCalculationMode.NORMAL)
        val seg = runCatching { fe.findRouteSegment(lat, lon, ctx, null) }.getOrNull() ?: return null
        val o = seg.road
        // не дальше ~150 м от щелчка
        val near = MapUtils.getDistance(lat, lon, MapUtils.get31LatitudeY(seg.preciseY), MapUtils.get31LongitudeX(seg.preciseX))
        if (near > 150) return null
        val n = o.pointsLength
        val name = o.name?.takeIf { it.isNotBlank() } ?: o.getRef("", false, true)?.takeIf { it.isNotBlank() } ?: (o.highway ?: "")
        return RoadRef(o.id, name, lat, lon, DoubleArray(n) { MapUtils.get31LatitudeY(o.getPoint31YTile(it)) },
            DoubleArray(n) { MapUtils.get31LongitudeX(o.getPoint31XTile(it)) })
    }

    companion object {
        /** Поиск адреса и общественный транспорт: движок считает их иначе. */
        private val SERVICE_PROFILES = setOf("geocoding", "public_transport")
        private val HIDDEN = listOf("hazmat", "goods_", "allow_private_for_truck", "carriage_", "height", "weight", "width", "length",
            "maxaxleload", "driving_style", "allow_classic", "allow_skating", "allow_advanced", "allow_expert", "allow_intermediate")
        private val PAVED = setOf("paved", "asphalt", "concrete", "concrete:plates", "concrete:lanes", "paving_stones", "sett", "cobblestone",
            "metal", "wood", "chipseal", "unhewn_cobblestone", "bricks")

        /** «paved» / «unpaved» / «unknown» по тегам дороги. */
        fun surfaceClass(surface: String?, tracktype: String?, highway: String?): String = when {
            surface != null -> if (surface in PAVED || surface.startsWith("concrete")) "paved" else "unpaved"
            tracktype != null -> if (tracktype == "grade1") "paved" else "unpaved"
            highway in setOf("path", "track", "bridleway", "footway") -> "unpaved"
            highway in setOf("motorway", "trunk", "primary", "secondary", "tertiary", "motorway_link", "trunk_link", "primary_link",
                "secondary_link", "tertiary_link") -> "paved"
            else -> "unknown"
        }
    }
}
