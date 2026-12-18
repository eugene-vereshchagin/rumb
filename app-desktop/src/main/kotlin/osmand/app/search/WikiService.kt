package osmand.app.search

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import osmand.bridge.MercatorMath
import osmand.bridge.search.WikiFinder
import osmand.bridge.search.WikiHit
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.hypot

/** Слой «Википедия»: статьи из скачанных `.wiki.obf` в видимой области (самые важные). */
class WikiService {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "wiki-layer").apply { isDaemon = true } }
    private val finder = WikiFinder()
    private var mapsKey: List<Pair<String, Long>>? = null
    private val gen = AtomicInteger()
    private val _hits = MutableStateFlow<List<WikiHit>>(emptyList())
    val hits: StateFlow<List<WikiHit>> = _hits

    fun clear() { gen.incrementAndGet(); _hits.value = emptyList() }

    fun query(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, maps: List<File>, lang: String, limit: Int = 80) {
        val my = gen.incrementAndGet()
        worker.execute {
            if (gen.get() != my) return@execute
            val mk = maps.map { it.absolutePath to it.lastModified() }
            if (mk != mapsKey) { finder.setMaps(maps); mapsKey = mk }
            val r = runCatching { finder.find(minLat, minLon, maxLat, maxLon, lang, 2000) { gen.get() != my } }.getOrNull() ?: return@execute
            // прорежение: в клетке ~1/30 ширины экрана — одна статья, самая важная (список уже по важности)
            val cell = (MercatorMath.x31(maxLon) - MercatorMath.x31(minLon)).toDouble() / 30
            val seen = HashSet<Long>()
            val thin = r.filter { h ->
                val cx = (MercatorMath.x31(h.lon) / cell).toLong(); val cy = (MercatorMath.y31(h.lat) / cell).toLong()
                seen.add(cx * 1_000_003L + cy)
            }.take(limit)
            if (gen.get() == my) _hits.value = thin
        }
    }

    /** Текст статьи (язык, HTML) — в потоке слоя, ответ в [onDone]. */
    fun article(id: Long, lang: String, onDone: (Pair<String, String>?) -> Unit) = worker.execute { onDone(runCatching { finder.article(id, lang) }.getOrNull()) }

    fun at(lat: Double, lon: Double, upp: Double, radiusPx: Double): WikiHit? {
        val x = MercatorMath.x31(lon).toDouble(); val y = MercatorMath.y31(lat).toDouble()
        return _hits.value.map { h -> h to hypot(MercatorMath.x31(h.lon) - x, MercatorMath.y31(h.lat) - y) / upp }
            .filter { it.second <= radiusPx }.minByOrNull { it.second }?.first
    }
}
