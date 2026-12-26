package osmand.app.search

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import osmand.bridge.MercatorMath
import osmand.bridge.search.BorderFinder
import osmand.bridge.search.BorderKind
import osmand.bridge.search.BorderLine
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.floor

/** С какого масштаба видны: на карте мира границы областей слились бы в кашу. */
val BorderKind.minZoom get() = when (this) { BorderKind.COUNTRY -> 0; BorderKind.REGION -> 5 }

/** Границы вокруг: поиск в скачанных картах своим потоком. */
class BorderService {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "borders").apply { isDaemon = true } }
    private val finder by lazy { BorderFinder() }
    private var mapsKey: List<Pair<String, Long>>? = null
    private val gen = AtomicInteger()
    private var asked: List<Any>? = null
    private val _lines = MutableStateFlow<List<BorderLine>>(emptyList())
    val lines: StateFlow<List<BorderLine>> = _lines

    fun clear() { gen.incrementAndGet(); asked = null; _lines.value = emptyList() }

    /** Границы в видимой области, но не дальше [RADIUS] плиток от центра: на наклонённой карте видно до горизонта. */
    fun query(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, lat: Double, lon: Double, zoom: Int, kinds: Set<BorderKind>, maps: List<File>) {
        val z = zoom.coerceIn(1, 16)
        val shown = kinds.filterTo(LinkedHashSet()) { z >= it.minZoom }
        val box = borderBox(MercatorMath.x31(minLon), MercatorMath.y31(maxLat), MercatorMath.x31(maxLon), MercatorMath.y31(minLat),
            MercatorMath.x31(lon), MercatorMath.y31(lat), z)
        val mk = maps.map { it.absolutePath to it.lastModified() }
        val key = listOf(box, z, shown, mk)
        if (key == asked) return
        asked = key
        val my = gen.incrementAndGet()
        worker.execute {
            if (gen.get() != my) return@execute
            val r = runCatching {
                if (mk != mapsKey) { finder.setMaps(maps); mapsKey = mk }
                finder.find(box[0], box[1], box[2], box[3], z, shown) { gen.get() != my }
            }.onFailure { osmand.model.log.Log.w("borders", "границы: $it") }.getOrNull() ?: return@execute
            if (gen.get() == my) _lines.value = r
        }
    }

    companion object { internal const val RADIUS = 32 }
}

/**
 * Где искать: видимое (левый, верхний, правый, нижний край), не дальше [BorderService.RADIUS] плиток от центра,
 * расширенное до клеток в 4 плитки, — небольшой сдвиг карты нового поиска не требует.
 */
internal fun borderBox(left: Int, top: Int, right: Int, bottom: Int, x: Int, y: Int, zoom: Int): List<Int> {
    val tile = 1L shl (31 - zoom); val cell = tile * 4; val max = Int.MAX_VALUE.toLong()
    // видимая область через 180-й меридиан: правый край левее — берём всю ширину вокруг центра
    val (l, r) = if (left <= right) left.toLong() to right.toLong() else 0L to max
    fun down(v: Long) = (floor(v.toDouble() / cell).toLong() * cell).coerceIn(0, max).toInt()
    fun up(v: Long) = down(v + cell - 1).toLong().let { if (v + cell - 1 >= max) max.toInt() else it.toInt() }
    val reach = tile * BorderService.RADIUS
    return listOf(down(maxOf(l, x - reach)), down(maxOf(top.toLong(), y - reach)), up(minOf(r, x + reach)), up(minOf(bottom.toLong(), y + reach)))
}
