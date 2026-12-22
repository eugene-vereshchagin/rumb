package osmand.app.search

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import osmand.bridge.MercatorMath
import osmand.bridge.search.PoiFinder
import osmand.bridge.search.PoiHit
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.hypot

/** Наборы типов мест для слоя «POI на любом масштабе»: подпись, цвет значка, типы OsmAnd. */
enum class PoiPreset(val titleKey: String, val color: Int, val subtypes: Set<String>) {
    CAVES("app_poi_caves", 0xFF5D4037.toInt(), setOf("cave_entrance")),
    WATER("app_poi_water", 0xFF1E88E5.toInt(), setOf("drinking_water", "spring", "water_point", "water_well", "fountain")),
    LODGING("app_poi_lodging", 0xFF8E24AA.toInt(), setOf("hotel", "guest_house", "hostel", "motel", "chalet", "apartment",
        "camp_site", "caravan_site", "alpine_hut", "wilderness_hut", "shelter")),
    FUEL("app_poi_fuel", 0xFFE53935.toInt(), setOf("fuel", "charging_station")),
    SHOPS("app_poi_shops", 0xFFF57C00.toInt(), setOf("supermarket", "convenience", "marketplace", "general", "bakery")),
    FOOD("app_poi_food", 0xFFD81B60.toInt(), setOf("restaurant", "cafe", "fast_food")),
    VIEWS("app_poi_views", 0xFF2E7D32.toInt(), setOf("viewpoint", "waterfall", "peak", "volcano", "rock", "glacier")),
    SIGHTS("app_poi_sights", 0xFF6D4C41.toInt(), setOf("attraction", "castle", "ruins", "archaeological_site", "monastery",
        "fort", "tower", "monument", "memorial")),
    MEDICAL("app_poi_medical", 0xFFC62828.toInt(), setOf("pharmacy", "hospital", "clinic", "doctors"));

    companion object {
        /** Места, не попавшие ни в один набор. */
        const val OTHER_COLOR = 0xFF546E7A.toInt()
        val DEFAULT = setOf(CAVES, WATER, VIEWS)
    }
}

/** Место вдоль маршрута: где на маршруте (м от начала) и как далеко от него (м). */
data class AlongHit(val hit: PoiHit, val preset: PoiPreset, val atM: Double, val offM: Double)

/** Что показано слоем: места, обрезан ли список, идёт ли поиск. */
data class PoiLayerState(val hits: List<Pair<PoiHit, PoiPreset?>> = emptyList(), val complete: Boolean = true, val busy: Boolean = false)

/** Слой мест выбранных типов на любом масштабе: поиск в своём потоке, новый запрос отменяет старый. */
class PoiService {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "poi-layer").apply { isDaemon = true } }
    private var finder: PoiFinder? = null
    private var mapsKey: List<Pair<String, Long>>? = null
    private val gen = AtomicInteger()
    private val _state = MutableStateFlow(PoiLayerState())
    val state: StateFlow<PoiLayerState> = _state

    fun clear() { gen.incrementAndGet(); _state.value = PoiLayerState() }

    /**
     * Места наборов [presets] и, если задан [allAtZoom] (масштаб карты), — места всех типов; их
     * прореживает поиск OsmAnd: не больше одного на клетку ~32 px, чтобы значки не слились.
     */
    fun query(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, presets: Set<PoiPreset>, maps: List<File>, limit: Int = 1500, allAtZoom: Int? = null) {
        val my = gen.incrementAndGet()
        if (presets.isEmpty() && allAtZoom == null) { _state.value = PoiLayerState(); return }
        _state.value = _state.value.copy(busy = true)
        worker.execute {
            if (gen.get() != my) return@execute
            val f = finder ?: PoiFinder().also { finder = it }
            val mk = maps.map { it.absolutePath to it.lastModified() }
            if (mk != mapsKey) { f.setMaps(maps); mapsKey = mk }
            val bySub = HashMap<String, PoiPreset>()
            // выбранные наборы — целиком, не прореживая; цвет по набору есть и у остальных
            val colors = if (allAtZoom != null) PoiPreset.entries else presets
            colors.forEach { p -> p.subtypes.forEach { bySub.putIfAbsent(it, p) } }
            val chosen = presets.flatMapTo(HashSet()) { it.subtypes }
            val r = runCatching {
                val a = f.find(minLat, minLon, maxLat, maxLon, chosen, limit, cancelled = { gen.get() != my })
                if (allAtZoom == null) a else {
                    val b = f.find(minLat, minLon, maxLat, maxLon, null, limit, cancelled = { gen.get() != my }, zoom = allAtZoom)
                    PoiFinder.Result((a.hits + b.hits).distinctBy { it.id }, a.complete && b.complete)
                }
            }.onFailure { osmand.model.log.Log.w("poi", "поиск мест: $it") }.getOrNull() ?: return@execute
            if (gen.get() == my) _state.value = PoiLayerState(r.hits.map { h -> h to (bySub[h.key] ?: bySub[h.subtype]) }, r.complete, busy = false)
        }
    }

    private val alongGen = AtomicInteger()

    /**
     * Места наборов [presets] не дальше [maxOffM] м от линии маршрута [lats]/[lons] — по порядку вдоль
     * маршрута. Ищем кусками по ~5 км (у длинного маршрута рамка огромна). Ответ — в [onDone].
     */
    fun along(lats: DoubleArray, lons: DoubleArray, presets: Set<PoiPreset>, maxOffM: Double, maps: List<File>,
              lang: String = "", translit: Boolean = false, onDone: (List<AlongHit>) -> Unit) {
        val my = alongGen.incrementAndGet()
        if (presets.isEmpty() || lats.size < 2) { onDone(emptyList()); return }
        worker.execute {
            if (alongGen.get() != my) return@execute
            val f = finder ?: PoiFinder().also { finder = it }
            val mk = maps.map { it.absolutePath to it.lastModified() }
            if (mk != mapsKey) { f.setMaps(maps); mapsKey = mk }
            val bySub = HashMap<String, PoiPreset>()
            presets.forEach { p -> p.subtypes.forEach { bySub.putIfAbsent(it, p) } }
            // пройденное до каждой точки
            val cum = DoubleArray(lats.size)
            for (i in 1 until lats.size) cum[i] = cum[i - 1] + osmand.model.gpx.GpxReader.distanceMeters(lats[i - 1], lons[i - 1], lats[i], lons[i])
            val found = LinkedHashMap<Long, Pair<PoiHit, PoiPreset>>()
            var start = 0
            while (start < lats.size - 1 && alongGen.get() == my) {
                var end = start + 1
                while (end < lats.size - 1 && cum[end] - cum[start] < 5000) end++
                var a = 90.0; var b = 180.0; var c = -90.0; var d = -180.0
                for (i in start..end) { a = minOf(a, lats[i]); b = minOf(b, lons[i]); c = maxOf(c, lats[i]); d = maxOf(d, lons[i]) }
                val dLat = maxOffM / 111_000.0; val dLon = maxOffM / (111_000.0 * kotlin.math.cos(Math.toRadians((a + c) / 2)).coerceAtLeast(0.1))
                val r = runCatching { f.find(a - dLat, b - dLon, c + dLat, d + dLon, bySub.keys, 3000, { alongGen.get() != my }, lang, translit) }.getOrNull()
                r?.hits?.forEach { h -> (bySub[h.key] ?: bySub[h.subtype])?.let { found.putIfAbsent(h.id, h to it) } }
                start = end
            }
            if (alongGen.get() != my) return@execute
            val out = found.values.mapNotNull { (h, p) ->
                val (at, off) = project(lats, lons, cum, h.lat, h.lon)
                if (off <= maxOffM) AlongHit(h, p, at, off) else null
            }.sortedBy { it.atM }
            if (alongGen.get() == my) onDone(out)
        }
    }

    /** Ближайшее место линии к точке: (м от начала, м до линии) — в плоском приближении. */
    private fun project(lats: DoubleArray, lons: DoubleArray, cum: DoubleArray, lat: Double, lon: Double): Pair<Double, Double> {
        val kx = 111_320.0 * kotlin.math.cos(Math.toRadians(lat)); val ky = 110_540.0
        var best = Double.MAX_VALUE; var at = 0.0
        for (i in 0 until lats.size - 1) {
            val ax = (lons[i] - lon) * kx; val ay = (lats[i] - lat) * ky
            val bx = (lons[i + 1] - lon) * kx; val by = (lats[i + 1] - lat) * ky
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val px = ax + t * dx; val py = ay + t * dy
            val dd = px * px + py * py
            if (dd < best) { best = dd; at = cum[i] + t * (cum[i + 1] - cum[i]) }
        }
        return at to kotlin.math.sqrt(best)
    }

    /** Место слоя у точки щелчка в пределах [radiusPx]; [upp] — единиц сетки на пиксель. */
    fun at(lat: Double, lon: Double, upp: Double, radiusPx: Double): PoiHit? {
        val x = MercatorMath.x31(lon).toDouble(); val y = MercatorMath.y31(lat).toDouble()
        return _state.value.hits.asSequence().map { it.first }
            .map { h -> h to hypot(MercatorMath.x31(h.lon) - x, MercatorMath.y31(h.lat) - y) / upp }
            .filter { it.second <= radiusPx }.minByOrNull { it.second }?.first
    }
}
