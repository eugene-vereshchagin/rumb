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
        val DEFAULT = setOf(CAVES, WATER, VIEWS)
    }
}

/** Что показано слоем: места, обрезан ли список, идёт ли поиск. */
data class PoiLayerState(val hits: List<Pair<PoiHit, PoiPreset>> = emptyList(), val complete: Boolean = true, val busy: Boolean = false)

/** Слой мест выбранных типов на любом масштабе: поиск в своём потоке, новый запрос отменяет старый. */
class PoiService {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "poi-layer").apply { isDaemon = true } }
    private var finder: PoiFinder? = null
    private var mapsKey: List<Pair<String, Long>>? = null
    private val gen = AtomicInteger()
    private val _state = MutableStateFlow(PoiLayerState())
    val state: StateFlow<PoiLayerState> = _state

    fun clear() { gen.incrementAndGet(); _state.value = PoiLayerState() }

    fun query(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, presets: Set<PoiPreset>, maps: List<File>, limit: Int = 1500) {
        val my = gen.incrementAndGet()
        if (presets.isEmpty()) { _state.value = PoiLayerState(); return }
        _state.value = _state.value.copy(busy = true)
        worker.execute {
            if (gen.get() != my) return@execute
            val f = finder ?: PoiFinder().also { finder = it }
            val mk = maps.map { it.absolutePath to it.lastModified() }
            if (mk != mapsKey) { f.setMaps(maps); mapsKey = mk }
            val bySub = HashMap<String, PoiPreset>()
            presets.forEach { p -> p.subtypes.forEach { bySub.putIfAbsent(it, p) } }
            val r = runCatching { f.find(minLat, minLon, maxLat, maxLon, bySub.keys, limit) { gen.get() != my } }.getOrNull() ?: return@execute
            if (gen.get() == my) _state.value = PoiLayerState(r.hits.mapNotNull { h -> (bySub[h.key] ?: bySub[h.subtype])?.let { h to it } }, r.complete, busy = false)
        }
    }

    /** Место слоя у точки щелчка в пределах [radiusPx]; [upp] — единиц сетки на пиксель. */
    fun at(lat: Double, lon: Double, upp: Double, radiusPx: Double): PoiHit? {
        val x = MercatorMath.x31(lon).toDouble(); val y = MercatorMath.y31(lat).toDouble()
        return _state.value.hits.asSequence().map { it.first }
            .map { h -> h to hypot(MercatorMath.x31(h.lon) - x, MercatorMath.y31(h.lat) - y) / upp }
            .filter { it.second <= radiusPx }.minByOrNull { it.second }?.first
    }
}
