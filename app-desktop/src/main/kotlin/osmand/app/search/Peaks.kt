package osmand.app.search

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import osmand.bridge.search.PoiFinder
import osmand.bridge.search.PoiHit
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor

/** Вершина с высотой из OSM (метры). */
data class Peak(val hit: PoiHit, val ele: Double)

/** Флажок на экране: остриё древка — в ([x], [y]), полотнище [w]×[h] поднято на [lift] и летит вправо. */
data class PeakFlag(val peak: Peak, val x: Float, val y: Float, val named: Boolean, val w: Float, val h: Float, val lift: Float) {
    fun contains(px: Float, py: Float) = px in x - 4..x + w + 4 && py in y - lift - h - 2..y + 6
}

/**
 * Какие флажки показать: высокие вершины — первыми, следующие — где осталось место. Полотнище с названием не влезло —
 * только высота. [pos] — где вершины на экране (null — не видны), [size] — размер полотнища с названием и без.
 */
fun peakLayout(peaks: List<Peak>, pos: List<Pair<Float, Float>?>, width: Float, height: Float, lift: Float, limit: Int = 120,
               size: (Peak, Boolean) -> Pair<Float, Float>): List<PeakFlag> {
    val out = ArrayList<PeakFlag>()
    val gap = lift // просторно: иначе высокие горы вдали заняли бы всё, а ближним места не осталось
    fun free(f: PeakFlag) = out.none { o -> f.x - gap < o.x + o.w && o.x - gap < f.x + f.w && f.y - f.lift - f.h - gap < o.y && o.y - o.lift - o.h - gap < f.y }
    for (i in peaks.indices.sortedWith(compareByDescending<Int> { peaks[it].ele }.thenBy { peaks[it].hit.id })) {
        if (out.size >= limit) break
        val (x, y) = pos[i] ?: continue
        if (x < 0 || x > width || y < 0 || y > height) continue
        for (named in if (peaks[i].hit.name.isBlank()) listOf(false) else listOf(true, false)) {
            val (w, h) = size(peaks[i], named)
            val f = PeakFlag(peaks[i], x, y, named, w, h, lift)
            if (free(f)) { out += f; break }
        }
    }
    return out
}

/** Вершины вокруг: поиск в скачанных картах своим потоком. */
class PeakService {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "peaks").apply { isDaemon = true } }
    private val finder by lazy { PoiFinder() }
    private var mapsKey: List<Pair<String, Long>>? = null
    private val gen = AtomicInteger()
    private var asked: List<Any>? = null
    private val _peaks = MutableStateFlow<List<Peak>>(emptyList())
    val peaks: StateFlow<List<Peak>> = _peaks
    /** Флажки на экране — для щелчка. */
    @Volatile var shown: List<PeakFlag> = emptyList()

    fun clear() { gen.incrementAndGet(); asked = null; shown = emptyList(); _peaks.value = emptyList() }

    /** Вершины в видимой области, но не дальше [RADIUS_KM] от центра: на наклонённой карте видно до горизонта. */
    fun query(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, lat: Double, lon: Double, maps: List<File>, lang: String, translit: Boolean) {
        val dLat = RADIUS_KM / 111.0; val dLon = dLat / cos(Math.toRadians(lat)).coerceAtLeast(0.1)
        // до половины градуса: небольшой сдвиг карты нового поиска не требует
        fun down(v: Double) = floor(v * 2) / 2
        fun up(v: Double) = ceil(v * 2) / 2
        val box = listOf(down(maxOf(minLat, lat - dLat)), down(maxOf(minLon, lon - dLon)), up(minOf(maxLat, lat + dLat)), up(minOf(maxLon, lon + dLon)))
        val mk = maps.map { it.absolutePath to it.lastModified() }
        val key = listOf(box, mk, lang, translit)
        if (key == asked) return
        asked = key
        val my = gen.incrementAndGet()
        worker.execute {
            if (gen.get() != my) return@execute
            val r = runCatching {
                if (mk != mapsKey) { finder.setMaps(maps); mapsKey = mk }
                finder.find(box[0], box[1], box[2], box[3], setOf("peak", "volcano"), 30000, { gen.get() != my }, lang, translit, readable = true)
            }.onFailure { osmand.model.log.Log.w("poi", "вершины: $it") }.getOrNull() ?: return@execute
            if (gen.get() == my) _peaks.value = r.hits.mapNotNull { h -> metres(h.tags["ele"])?.let { Peak(h, it) } }
        }
    }

    fun at(px: Float, py: Float): PoiHit? = shown.lastOrNull { it.contains(px, py) }?.peak?.hit

    companion object {
        const val MIN_ZOOM = 9f
        private const val RADIUS_KM = 150.0

        /** Высота из тега OSM: «4811», «4811.2 m», «15774 ft», «4 811». */
        fun metres(s: String?): Double? {
            val m = Regex("^\\s*(-?\\d[\\d \u00A0]*(?:[.,]\\d+)?)\\s*(m|м|ft|')?", RegexOption.IGNORE_CASE).find(s ?: return null) ?: return null
            val v = m.groupValues[1].replace(Regex("[ \u00A0]"), "").replace(',', '.').toDoubleOrNull() ?: return null
            return (if (m.groupValues[2].lowercase() in listOf("ft", "'")) v * 0.3048 else v).takeIf { it in -500.0..9000.0 && it != 0.0 }
        }
    }
}
