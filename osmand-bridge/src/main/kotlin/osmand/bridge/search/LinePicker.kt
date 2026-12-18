package osmand.bridge.search

import gnu.trove.list.array.TIntArrayList
import net.osmand.ResultMatcher
import net.osmand.binary.BinaryMapDataObject
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.util.MapUtils
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.hypot

/**
 * Выбранная линия карты: река, ручей, дорога, тропа — целиком, из кусков с тем же названием
 * (или, без названия, из продолжений того же вида без развилок).
 */
data class PickedLine(
    /** Тег и значение OSM: waterway/river, highway/path… */
    val tag: String,
    val value: String,
    val name: String?,
    val ref: String?,
    /** Маршрут (отношение OSM: пеший, вело…), по которому собрана линия, и его вид (hiking, bicycle…). */
    val route: String? = null,
    val routeKind: String? = null,
    /** Названия на языках: «ru» → …, «en» → … (из name:xx). */
    val names: Map<String, String> = emptyMap(),
    /** Цепочки точек (x31, y31): куски, сшитые по стыкам. */
    val chains: List<Pair<IntArray, IntArray>>,
    val lengthM: Double,
    /** Дополнительные сведения с кусков (покрытие, сложность…), самое частое значение. */
    val info: Map<String, String>,
    /** false — сборка оборвана по пределу. */
    val complete: Boolean,
)

/** Поиск линии карты под щелчком и сборка её целиком — по файлам `.obf` (OsmAnd-java). */
class LinePicker : Closeable {
    private var readers: List<BinaryMapIndexReader> = emptyList()

    @Synchronized
    fun setMaps(files: List<File>) {
        readers.forEach { runCatching { it.close() } }
        readers = files.mapNotNull { f -> runCatching { BinaryMapIndexReader(RandomAccessFile(f, "r"), f) }.getOrNull() }
            .filter { r -> r.mapIndexes.isNotEmpty().also { if (!it) runCatching { r.close() } } }
    }

    private class Obj(val id: Long, val tag: String, val value: String, val name: String?, val ref: String?,
                      val xs: IntArray, val ys: IntArray, val extra: Map<String, String>,
                      /** Маршруты, в которые входит кусок: вид (hiking…) → название. */
                      val routes: List<Pair<String, String>>,
                      val names: Map<String, String>) {
        val x0 get() = xs[0]; val y0 get() = ys[0]
        val x1 get() = xs[xs.size - 1]; val y1 get() = ys[ys.size - 1]
    }

    private fun decode(o: BinaryMapDataObject): Obj? {
        if (o.isArea || o.pointsLength < 2) return null
        val idx = o.mapIndex ?: return null
        var tag: String? = null; var value: String? = null
        for (t in o.types) {
            val p = idx.decodeType(t) ?: continue
            if (p.tag in LINE_TAGS && p.value !in SKIP_VALUES) { tag = p.tag; value = p.value; break }
        }
        if (tag == null || value == null) return null
        val extra = HashMap<String, String>()
        o.additionalTypes?.forEach { t ->
            val p = idx.decodeType(t) ?: return@forEach
            if (p.tag in INFO_TAGS) extra[p.tag] = p.value
        }
        val name = o.name?.takeIf { it.isNotBlank() }
        val ref = if (idx.refEncodingType >= 0) o.getNameByType(idx.refEncodingType)?.takeIf { it.isNotBlank() } else null
        val routes = ArrayList<Pair<String, String>>()
        val names = HashMap<String, String>()
        o.orderedObjectNames?.forEach { (k, v) ->
            val tg = idx.decodeType(k)?.tag ?: return@forEach
            if (tg.startsWith("name:") && v.isNotBlank()) names[tg.removePrefix("name:")] = v
            val m = ROUTE_NAME.matchEntire(tg) ?: return@forEach
            if (v.isNotBlank() && v != ".") routes += m.groupValues[1] to v
        }
        val n = o.pointsLength
        return Obj(o.id, tag, value, name, ref, IntArray(n) { o.getPoint31XTile(it) }, IntArray(n) { o.getPoint31YTile(it) }, extra, routes, names)
    }

    private val acceptLines = BinaryMapIndexReader.SearchFilter { types: TIntArrayList, index ->
        (0 until types.size()).any { i -> index.decodeType(types[i])?.let { it.tag in LINE_TAGS } == true }
    }

    private fun load(left: Int, top: Int, right: Int, bottom: Int, cancelled: () -> Boolean): List<Obj> {
        val out = ArrayList<Obj>()
        val seen = HashSet<Long>()
        val req = BinaryMapIndexReader.buildSearchRequest(left, right, top, bottom, ZOOM, acceptLines, object : ResultMatcher<BinaryMapDataObject> {
            override fun publish(o: BinaryMapDataObject): Boolean {
                decode(o)?.let { if (seen.add(it.id)) out += it }
                return false
            }
            override fun isCancelled() = cancelled()
        })
        for (r in readers) { if (cancelled()) break; runCatching { r.searchMapIndex(req) } }
        return out
    }

    /**
     * Линия у точки ([x31], [y31]) в пределах [radius31] — собранная целиком (не больше
     * [maxTiles] клеток поиска около 5 км).
     */
    @Synchronized
    fun pick(x31: Int, y31: Int, radius31: Double, maxTiles: Int = 500, hint: Map<String, String> = emptyMap(), hintName: String? = null,
             cancelled: () -> Boolean = { false }): PickedLine? {
        val r = radius31.toInt().coerceAtLeast(1)
        val near = load(x31 - r, y31 - r, x31 + r, y31 + r, cancelled)
        val inReach = near.map { it to distTo(it, x31.toDouble(), y31.toDouble()) }.filter { it.second <= radius31 }
        // щёлкнули по подписи (waterway=river…) — сначала линии того же вида
        fun named(o: Obj) = hintName != null && (o.name == hintName || o.names.containsValue(hintName) ||
            o.routes.any { it.second == hintName } || net.sf.junidecode.Junidecode.unidecode(o.name ?: "").equals(hintName, ignoreCase = true))
        val hinted = inReach.filter { (o, _) -> named(o) }
            .ifEmpty { inReach.filter { (o, _) -> hint[o.tag] == o.value } }.ifEmpty { inReach.filter { (o, _) -> o.tag in hint } }
        val first = hinted.ifEmpty { inReach }
            .minWithOrNull(compareBy<Pair<Obj, Double>> { it.second }.thenBy { PRIORITY.indexOf(it.first.tag) })?.first ?: return null

        // клетки по 2^18 единиц (~5 км на экваторе), объекты в них — один раз
        val tiles = HashMap<Long, List<Obj>>()
        var complete = true
        fun tile(x: Int, y: Int): List<Obj> {
            val tx = x shr TILE_SHIFT; val ty = y shr TILE_SHIFT
            val key = (tx.toLong() shl 32) or (ty.toLong() and 0xffffffffL)
            tiles[key]?.let { return it }
            if (tiles.size >= maxTiles) { complete = false; return emptyList() }
            val l = tx shl TILE_SHIFT; val t = ty shl TILE_SHIFT
            return load(l, t, l + (1 shl TILE_SHIFT) - 1, t + (1 shl TILE_SHIFT) - 1, cancelled).also { tiles[key] = it }
        }

        // тропа или дорога в маршруте — собираем весь маршрут (по любым видам дорог)
        val route = if (first.tag == "highway") first.routes.firstOrNull() else null
        fun same(o: Obj): Boolean = when {
            route != null -> o.routes.any { it == route }
            first.name != null -> o.name == first.name && o.tag == first.tag
            first.ref != null -> o.ref == first.ref && o.tag == first.tag
            else -> o.name == null && o.ref == null && o.tag == first.tag && o.value == first.value
        }
        fun touches(o: Obj, x: Int, y: Int): Boolean {
            for (i in o.xs.indices) if (o.xs[i] == x && o.ys[i] == y) return true
            return false
        }

        val got = LinkedHashMap<Long, Obj>()
        got[first.id] = first
        // узел и направление, которым к нему пришли (для выбора продолжения без названия)
        class Node(val x: Int, val y: Int, val dx: Double, val dy: Double)
        fun endNodes(o: Obj): List<Node> {
            val n = o.xs.size
            return listOf(Node(o.x0, o.y0, (o.x0 - o.xs[1]).toDouble(), (o.y0 - o.ys[1]).toDouble()),
                Node(o.x1, o.y1, (o.x1 - o.xs[n - 2]).toDouble(), (o.y1 - o.ys[n - 2]).toDouble()))
        }
        /** Косинус угла между приходом в узел и уходом по куску [o]. */
        fun straightness(o: Obj, nd: Node): Double {
            val i = (o.xs.indices).first { o.xs[it] == nd.x && o.ys[it] == nd.y }
            val j = if (i == 0) 1 else if (i == o.xs.size - 1) i - 1 else (if (o.xs.size > i + 1) i + 1 else i - 1)
            val ox = (o.xs[j] - nd.x).toDouble(); val oy = (o.ys[j] - nd.y).toDouble()
            val l = hypot(ox, oy) * hypot(nd.dx, nd.dy)
            return if (l == 0.0) -1.0 else (ox * nd.dx + oy * nd.dy) / l
        }
        val unnamed = route == null && first.name == null && first.ref == null
        val queue = ArrayDeque<Node>()
        queue += endNodes(first)
        val visited = HashSet<Pair<Int, Int>>()
        while (queue.isNotEmpty() && !cancelled()) {
            val nd = queue.removeFirst()
            if (!visited.add(nd.x to nd.y)) continue
            val next = tile(nd.x, nd.y).filter { it.id !in got && touches(it, nd.x, nd.y) && same(it) }
            // без названия — самое прямое продолжение того же вида (не круче 60°)
            val take = if (unnamed) listOfNotNull(next.map { it to straightness(it, nd) }.filter { it.second > 0.5 }.maxByOrNull { it.second }?.first) else next
            for (o in take) {
                got[o.id] = o
                queue += endNodes(o)
            }
            if (unnamed && got.size > 400) { complete = false; break }
            if (got.size > 20000) { complete = false; break }
        }
        val objs = got.values.toList()
        val info = HashMap<String, String>()
        for (k in INFO_TAGS) objs.mapNotNull { it.extra[k] }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.let { info[k] = it.key }
        val length = objs.sumOf { o -> (1 until o.xs.size).sumOf { i ->
            MapUtils.measuredDist31(o.xs[i - 1], o.ys[i - 1], o.xs[i], o.ys[i])
        } }
        val names = HashMap<String, String>()
        objs.filter { route == null && it.name == first.name }.forEach { o -> o.names.forEach { (k, v) -> names.putIfAbsent(k, v) } }
        return PickedLine(first.tag, first.value, first.name, first.ref, route?.second, route?.first, names, chains(objs), length, info, complete)
    }

    /** Сшить куски в цепочки по общим концам (жадно). */
    private fun chains(objs: List<Obj>): List<Pair<IntArray, IntArray>> {
        val left = objs.toMutableList()
        val out = ArrayList<Pair<IntArray, IntArray>>()
        while (left.isNotEmpty()) {
            val o = left.removeAt(0)
            val xs = ArrayList<Int>(o.xs.toList()); val ys = ArrayList<Int>(o.ys.toList())
            var grown = true
            while (grown) {
                grown = false
                val it = left.iterator()
                while (it.hasNext()) {
                    val c = it.next()
                    val ex = xs.last(); val ey = ys.last(); val sx = xs.first(); val sy = ys.first()
                    when {
                        c.x0 == ex && c.y0 == ey -> { for (i in 1 until c.xs.size) { xs += c.xs[i]; ys += c.ys[i] } }
                        c.x1 == ex && c.y1 == ey -> { for (i in c.xs.size - 2 downTo 0) { xs += c.xs[i]; ys += c.ys[i] } }
                        c.x1 == sx && c.y1 == sy -> { for (i in c.xs.size - 2 downTo 0) { xs.add(0, c.xs[i]); ys.add(0, c.ys[i]) } }
                        c.x0 == sx && c.y0 == sy -> { for (i in 1 until c.xs.size) { xs.add(0, c.xs[i]); ys.add(0, c.ys[i]) } }
                        else -> continue
                    }
                    it.remove(); grown = true
                }
            }
            out += xs.toIntArray() to ys.toIntArray()
        }
        return out
    }

    private fun distTo(o: Obj, x: Double, y: Double): Double {
        var best = Double.MAX_VALUE
        for (i in 1 until o.xs.size) {
            val ax = o.xs[i - 1].toDouble(); val ay = o.ys[i - 1].toDouble()
            val bx = o.xs[i].toDouble(); val by = o.ys[i].toDouble()
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (((x - ax) * dx + (y - ay) * dy) / len2).coerceIn(0.0, 1.0)
            best = minOf(best, hypot(ax + t * dx - x, ay + t * dy - y))
        }
        return best
    }

    override fun close() = synchronized(this) { readers.forEach { runCatching { it.close() } }; readers = emptyList() }

    companion object {
        private const val ZOOM = 15
        private const val TILE_SHIFT = 18
        val LINE_TAGS = setOf("waterway", "highway", "railway", "aerialway", "piste:type")
        /** Площадные и служебные значения — не линии. */
        private val SKIP_VALUES = setOf("riverbank", "dock", "boatyard", "dam", "weir", "lock_gate", "waterfall", "rapids",
            "platform", "station", "stop", "crossing", "traffic_signals", "turning_circle", "bus_stop", "milestone", "level_crossing")
        /** При равном расстоянии — сначала вода и тропы. */
        private val PRIORITY = listOf("waterway", "highway", "railway", "aerialway", "piste:type")
        /** Название маршрута на куске: route_hiking_1_name, route_bicycle_2_name… */
        private val ROUTE_NAME = Regex("route_([a-z]+)_\\d+_name")
        val INFO_TAGS = listOf("surface", "tracktype", "smoothness", "sac_scale", "trail_visibility", "mtb:scale", "width", "intermittent", "maxspeed", "lanes")
    }
}
