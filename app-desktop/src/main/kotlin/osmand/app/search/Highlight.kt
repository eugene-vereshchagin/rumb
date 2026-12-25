package osmand.app.search

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import osmand.bridge.MercatorMath
import osmand.bridge.search.PoiFinder
import osmand.bridge.search.PoiHit
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.hypot

/** Что подсвечивать: тип места OsmAnd или частый набор (с названием [titleKey]). */
data class HighlightType(val id: String, val keys: Set<String>, val titleKey: String? = null)

object HighlightTypes {
    /** Частое — сразу в меню. */
    val FREQUENT = listOf(
        HighlightType("caves", setOf("cave_entrance"), "app_poi_caves"),
        HighlightType("waterfalls", setOf("waterfall"), "app_hl_waterfalls"),
        HighlightType("hot_springs", setOf("hot_spring", "geyser"), "app_hl_hot_springs"),
        HighlightType("castles", setOf("castle"), "app_hl_castles"),
        HighlightType("passes", setOf("mountain_pass", "saddle"), "app_hl_passes"),
        HighlightType("springs", setOf("spring", "drinking_water"), "app_hl_springs"),
        HighlightType("huts", setOf("alpine_hut", "wilderness_hut", "shelter"), "app_hl_huts"),
        HighlightType("viewpoints", setOf("viewpoint"), "app_hl_viewpoints"),
        HighlightType("peaks", setOf("peak", "volcano"), "app_hl_peaks"),
    )
    /** Больше стольких сразу — уже каша. */
    const val MAX = 5
    /** Яркие, различимые и на карте, и на снимке. */
    val COLORS = listOf(0xFFE6004C, 0xFF2962FF, 0xFFFF6D00, 0xFFAA00FF, 0xFF00897B).map { it.toInt() }

    fun of(id: String): HighlightType = FREQUENT.firstOrNull { it.id == id } ?: HighlightType(id, setOf(id))

    private fun plain(s: String) = s.lowercase().replace('ё', 'е').trim()

    /**
     * Типы по запросу: ищем во всех названиях типа на языке [lang] и по-английски. Ничего не нашлось —
     * без последних букв запроса («пещеры» → «пещер»). Сначала те, чьё название с этого начинается.
     */
    fun search(query: String, lang: String, all: List<String>, limit: Int = 30): List<HighlightType> {
        val q = plain(query)
        if (q.length < 2) return emptyList()
        val local = SearchService.phrases(lang); val en = SearchService.phrases("en")
        val names = all.map { k -> k to (local["poi_$k"].orEmpty() + ";" + en["poi_$k"].orEmpty()).split(';').map(::plain).filter { it.isNotEmpty() } }
        fun find(q: String) = names.mapNotNull { (k, ns) ->
            val rank = when {
                ns.any { it == q } -> 0
                ns.any { it.startsWith(q) } -> 1
                ns.any { n -> n.split(' ', '-', '(').any { it.startsWith(q) } } -> 2
                else -> return@mapNotNull null
            }
            k to rank
        }.sortedWith(compareBy({ it.second }, { SearchService.poiName(lang, it.first).length })).take(limit).map { HighlightType(it.first, setOf(it.first)) }
        for (cut in 0..2) if (q.length - cut >= (if (cut == 0) 2 else 4)) find(q.dropLast(cut)).ifEmpty { null }?.let { return it }
        return emptyList()
    }
}

/** Найденное место и id подсвеченного типа, к которому оно относится. */
data class HighlightHit(val hit: PoiHit, val type: String,
                        /** Что об этом месте есть в Викиданных. */
                        val wd: WdPlace? = null,
                        /** То же место в Викимапии. */
                        val wm: WmSpot? = null) {
    /** Есть только в Викиданных, в картах OSM такого места нет. */
    val onlyWikidata get() = hit.id < 0 && wd != null && hit.id == -wd.q
    val onlyWikimapia get() = hit.id < 0 && wm != null && hit.id == wm.hitId
    /** В картах OSM такого места нет. */
    val outer get() = onlyWikidata || onlyWikimapia
}

data class HighlightResult(val hits: List<HighlightHit> = emptyList(), val complete: Boolean = true, val busy: Boolean = false,
                           /** Викиданные ещё загружаются / не ответили. */
                           val wdBusy: Boolean = false, val wdFailed: Boolean = false,
                           /** Викимапия: загружается; не ответила; сколько участков из скольких загружено. */
                           val wmBusy: Boolean = false, val wmFailed: Boolean = false, val wmDone: Int = 0, val wmTotal: Int = 0)

/** Где искать: рамка и границы страны (многоугольники, широта и долгота парами); без границ — вся рамка. */
class HighlightArea(val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double, val polygons: List<FloatArray> = emptyList()) {
    fun contains(lat: Double, lon: Double) = polygons.isEmpty() || polygons.any { inside(it, lat, lon) }

    companion object {
        fun of(polygons: List<FloatArray>): HighlightArea? {
            val p = polygons.filter { it.size >= 6 }
            if (p.isEmpty()) return null
            val lats = p.flatMap { a -> a.filterIndexed { i, _ -> i % 2 == 0 } }; val lons = p.flatMap { a -> a.filterIndexed { i, _ -> i % 2 == 1 } }
            return HighlightArea(lats.min().toDouble(), lons.min().toDouble(), lats.max().toDouble(), lons.max().toDouble(), p)
        }

        private fun inside(p: FloatArray, lat: Double, lon: Double): Boolean {
            var odd = false
            val n = p.size / 2
            var j = n - 1
            for (i in 0 until n) {
                val la = p[2 * i]; val lo = p[2 * i + 1]; val lb = p[2 * j]; val lp = p[2 * j + 1]
                if ((la > lat) != (lb > lat) && lon < (lp - lo) * (lat - la) / (lb - la) + lo) odd = !odd
                j = i
            }
            return odd
        }
    }
}

/** Подсветка мест выбранных типов: поиск в скачанных картах своим потоком; новый запрос отменяет старый. */
class HighlightService(val wikidata: Wikidata = Wikidata(File(osmand.app.AppPaths.cacheDir, "wikidata")),
                       val wikimapia: Wikimapia? = null) {
    private val online = Executors.newSingleThreadExecutor { Thread(it, "poi-highlight-wikidata").apply { isDaemon = true } }
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "poi-highlight").apply { isDaemon = true } }
    private val finder by lazy { PoiFinder() }
    private var mapsKey: List<Pair<String, Long>>? = null
    private val gen = AtomicInteger()
    private val _state = MutableStateFlow(HighlightResult())
    val state: StateFlow<HighlightResult> = _state
    /** Все типы мест OsmAnd (ключи). */
    val allTypes: List<String> by lazy { PoiFinder.allTypes() }
    /** Что сейчас нарисовано (с учётом «только с названием») — для щелчка. */
    @Volatile var shown: List<HighlightHit> = emptyList()

    fun clear() { gen.incrementAndGet(); shown = emptyList(); _state.value = HighlightResult() }

    fun query(types: List<HighlightType>, area: HighlightArea, maps: List<File>, lang: String, translit: Boolean, limit: Int = 20000,
              /** Дополнить из Викиданных; [offline] — только из сохранённого. */
              withWikidata: Boolean = false, offline: Boolean = false,
              /** Дополнить из Викимапии с этим ключом, начиная с мест около [near]. */
              wikimapiaKey: String? = null, near: Pair<Double, Double>? = null) {
        val my = gen.incrementAndGet()
        if (types.isEmpty()) { clear(); return }
        _state.value = _state.value.copy(busy = true)
        worker.execute {
            if (gen.get() != my) return@execute
            val r = runCatching {
                val mk = maps.map { it.absolutePath to it.lastModified() }
                if (mk != mapsKey) { finder.setMaps(maps); mapsKey = mk }
                val byKey = HashMap<String, String>()
                types.forEach { t -> t.keys.forEach { byKey.putIfAbsent(it, t.id) } }
                val f = finder.find(area.minLat, area.minLon, area.maxLat, area.maxLon, byKey.keys, limit, { gen.get() != my }, lang, translit, readable = true)
                HighlightResult(f.hits.filter { area.contains(it.lat, it.lon) }.mapNotNull { h -> byKey[h.key]?.let { HighlightHit(h, it) } }, f.complete)
            }.onFailure { osmand.model.log.Log.w("poi", "подсветка: $it") }.getOrElse { HighlightResult() }
            if (gen.get() != my) return@execute
            val wm = wikimapia?.takeIf { !wikimapiaKey.isNullOrEmpty() }
            if (!withWikidata && wm == null) { _state.value = r; return@execute }
            // места OSM показываем сразу, остальные добавляем, когда ответят
            _state.value = r.copy(wdBusy = withWikidata, wmBusy = wm != null)
            online.execute {
                fun inside(p: OuterPlace) = area.contains(p.lat, p.lon) && p.lat in area.minLat..area.maxLat && p.lon in area.minLon..area.maxLon
                var res = r.copy(wmBusy = wm != null)
                if (withWikidata) for (t in types) {
                    if (gen.get() != my) return@execute
                    val p = runCatching { wikidata.places(t, area, lang, offline) }.onFailure { osmand.model.log.Log.w("poi", "Викиданные: $it") }.getOrNull()
                    res = if (p == null) res.copy(wdFailed = true) else res.copy(hits = Wikidata.merge(res.hits, p.filter(::inside), t, lang, translit))
                    if (gen.get() == my) _state.value = res.copy(wdBusy = true)
                }
                if (wm != null) {
                    val budget = AtomicInteger(Wikimapia.BUDGET)
                    var shownAt = 0L
                    for (t in types) {
                        if (gen.get() != my) return@execute
                        val base = res
                        fun add(p: Wikimapia.Spots) = base.copy(hits = Wikidata.merge(base.hits, p.list.filter(::inside), t, lang, translit),
                            wmDone = base.wmDone + p.done, wmTotal = base.wmTotal + p.total, wmFailed = base.wmFailed || p.failed)
                        val p = runCatching {
                            wm.spots(t, area, near ?: ((area.minLat + area.maxLat) / 2 to (area.minLon + area.maxLon) / 2), wikimapiaKey!!, lang, offline, budget, { gen.get() != my }) { part ->
                                // участков много: карту перерисовываем не чаще раза в полторы секунды
                                if (System.currentTimeMillis() - shownAt > 1500 && gen.get() == my) { _state.value = add(part); shownAt = System.currentTimeMillis() }
                            }
                        }.onFailure { osmand.model.log.Log.w("poi", "Викимапия: ${it.javaClass.simpleName}") }.getOrElse { Wikimapia.Spots(emptyList(), 0, 1, true) }
                        res = add(p)
                    }
                }
                if (gen.get() == my) _state.value = res.copy(wmBusy = false)
            }
        }
    }

    /** Подсвеченное место у точки щелчка в пределах [radiusPx]; [upp] — единиц сетки на пиксель. */
    fun at(lat: Double, lon: Double, upp: Double, radiusPx: Double): HighlightHit? {
        val x = MercatorMath.x31(lon).toDouble(); val y = MercatorMath.y31(lat).toDouble()
        return shown.asSequence().map { it to hypot(MercatorMath.x31(it.hit.lon) - x, MercatorMath.y31(it.hit.lat) - y) / upp }
            .filter { it.second <= radiusPx }.minByOrNull { it.second }?.first
    }
}

/** Как рисовать место: крупный значок или точка, с подписью или без. */
data class HighlightMark(val at: HighlightHit, val big: Boolean, val caption: Boolean)

/**
 * Раскладка без каши: значки, которым тесно, — цветными точками, подписи — только там, где не налезают
 * ни на значки, ни друг на друга. Считается по всем местам сразу, поэтому при сдвиге карты не меняется.
 * [upp] — единиц сетки на пиксель, [icon] — сторона значка, [text] — кегль подписи (пиксели).
 */
fun highlightLayout(hits: List<HighlightHit>, upp: Double, icon: Float, text: Float): List<HighlightMark> {
    class Box(val x0: Double, val y0: Double, val x1: Double, val y1: Double)
    val cell = 160.0
    val grid = HashMap<Long, MutableList<Box>>()
    fun cells(b: Box) = sequence {
        for (i in Math.floor(b.x0 / cell).toLong()..Math.floor(b.x1 / cell).toLong())
            for (j in Math.floor(b.y0 / cell).toLong()..Math.floor(b.y1 / cell).toLong()) yield((i shl 32) xor (j and 0xFFFFFFFFL))
    }
    fun free(b: Box) = cells(b).none { c -> grid[c]?.any { o -> b.x0 < o.x1 && o.x0 < b.x1 && b.y0 < o.y1 && o.y0 < b.y1 } == true }
    fun put(b: Box) = cells(b).forEach { grid.getOrPut(it) { ArrayList() } += b }
    // с названием — вперёд; дальше порядок постоянный, чтобы значки не прыгали
    val order = hits.sortedWith(compareBy<HighlightHit> { it.hit.name.isBlank() }.thenBy { it.hit.id })
    fun px(h: HighlightHit) = MercatorMath.x31(h.hit.lon) / upp to MercatorMath.y31(h.hit.lat) / upp
    val big = HashSet<HighlightHit>()
    val r = icon * 0.4 // чуть налезать друг на друга можно
    for (h in order) {
        val (x, y) = px(h)
        val b = Box(x - r, y - r, x + r, y + r)
        if (free(b)) { put(b); big += h }
    }
    return order.map { h ->
        if (h !in big || h.hit.name.isBlank()) return@map HighlightMark(h, h in big, false)
        val (x, y) = px(h)
        val n = h.hit.name.length
        val w = minOf(n, 20) * text * 0.58 / 2; val lines = if (n > 20) 2 else 1
        val b = Box(x - w, y + icon * 0.5, x + w, y + icon * 0.5 + lines * text * 1.3)
        val ok = free(b)
        if (ok) put(b)
        HighlightMark(h, true, ok)
    }
}

/** Есть ли своя точка на этом месте (~50 м). */
fun nearOwn(points: List<osmand.model.Point>, lat: Double, lon: Double): Boolean =
    points.any { abs(it.lat - lat) < 0.00045 && abs(it.lon - lon) < 0.00045 / Math.cos(Math.toRadians(lat)).coerceAtLeast(0.1) }
