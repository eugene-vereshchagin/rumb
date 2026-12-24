package osmand.app.search

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import osmand.bridge.MercatorMath
import osmand.bridge.OnlineTileProvider
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

/** Место Викимапии: название и контур (x31/y31). */
class WmPlace(val id: Long, val name: String, val xs: IntArray, val ys: IntArray) {
    val area: Double = abs(xs.indices.sumOf { i -> val j = (i + 1) % xs.size; xs[i].toDouble() * ys[j] - xs[j].toDouble() * ys[i] }) / 2

    fun contains(x: Int, y: Int): Boolean {
        var inside = false
        var j = xs.size - 1
        for (i in xs.indices) {
            if ((ys[i] > y) != (ys[j] > y) && x < (xs[j] - xs[i]).toDouble() * (y - ys[i]).toDouble() / (ys[j] - ys[i]).toDouble() + xs[i]) inside = !inside
            j = i
        }
        return inside
    }
}

/** Описание места. */
data class WmInfo(val title: String, val description: String, val photoUrl: String?)

/**
 * Викимапия по официальному API (ключ — свой у каждого, бесплатный): названия и контуры видимой
 * области, описание по щелчку. Ответы хранятся в [cacheDir]; адреса с ключом в журнал не пишем.
 */
class Wikimapia(private val cacheDir: File, private val fetch: (String) -> ByteArray? = OnlineTileProvider::fetch, private val pauseMs: Long = 3200) {
    enum class Check { OK, BAD_KEY, NO_ANSWER }
    data class Cell(val z: Int, val x: Int, val y: Int)

    private fun worker(name: String) = Executors.newSingleThreadExecutor { Thread(it, name).apply { isDaemon = true } }
    private val areas = worker("wikimapia-areas")
    private val infos = worker("wikimapia-info")
    private val cells = object : LinkedHashMap<Pair<String, Cell>, List<WmPlace>>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Pair<String, Cell>, List<WmPlace>>?) = size > 80
    }
    @Volatile private var wanted: List<Cell> = emptyList()
    private val gen = java.util.concurrent.atomic.AtomicInteger()
    private var lastAsk = 0L

    private val _badKey = MutableStateFlow(false)
    /** Сервер не принял ключ. */
    val badKey: StateFlow<Boolean> = _badKey

    fun clear() { gen.incrementAndGet(); wanted = emptyList(); _badKey.value = false }

    /** Загрузить названия для видимой области; ближе [MIN_ZOOM] — иначе мест слишком много. */
    fun query(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, zoom: Float, key: String, lang: String, offline: Boolean) {
        val my = gen.incrementAndGet()
        val list = if (zoom < MIN_ZOOM) emptyList() else cellsOf(minLat, minLon, maxLat, maxLon, zoom)
        wanted = list
        areas.execute {
            for (c in list) {
                if (gen.get() != my) return@execute
                if (synchronized(cells) { (lang to c) in cells }) continue
                val url = "${api(key)}&function=box&bbox=${c.bbox()}&count=100&language=$lang"
                val o = load(File(cacheDir, "$lang/${c.z}/${c.x}_${c.y}.json"), url, offline) { gen.get() != my } ?: continue
                synchronized(cells) { cells[lang to c] = parsePlaces(o) }
            }
        }
    }

    /** Самое маленькое место под точкой. */
    fun at(lat: Double, lon: Double, lang: String): WmPlace? {
        val x = MercatorMath.x31(lon); val y = MercatorMath.y31(lat)
        val l = synchronized(cells) { wanted.mapNotNull { cells[lang to it] } }
        return l.asSequence().flatten().filter { it.contains(x, y) }.minByOrNull { it.area }
    }

    /** Описание места; null — не получилось. */
    fun info(id: Long, key: String, lang: String, offline: Boolean, onDone: (WmInfo?) -> Unit) = infos.execute {
        onDone(load(File(cacheDir, "$lang/place/$id.json"), "${api(key)}&function=place.getbyid&id=$id&data_blocks=main,photos&language=$lang", offline) { false }?.let(::parseInfo))
    }

    fun check(key: String): Check {
        val o = fetch("${api(key)}&function=place.getbyid&id=55&data_blocks=main")?.let(::json) ?: return Check.NO_ANSWER
        return if (isBadKey(o)) Check.BAD_KEY else Check.OK
    }

    /** Из кэша, иначе с сервера: не чаще раза в [pauseMs] и с ожиданием, которое он просит. */
    private fun load(f: File, url: String, offline: Boolean, cancelled: () -> Boolean): JsonObject? {
        val old = if (f.isFile) runCatching { json(f.readBytes()) }.getOrNull() else null
        if (offline || old != null && System.currentTimeMillis() - f.lastModified() < FRESH_MS) return old
        repeat(3) {
            synchronized(this) {
                (lastAsk + pauseMs - System.currentTimeMillis()).let { if (it > 0) Thread.sleep(it) }
                if (cancelled()) return old
                lastAsk = System.currentTimeMillis()
            }
            val b = fetch(url) ?: return old
            val o = json(b) ?: return old
            if (isBadKey(o)) { _badKey.value = true; return old }
            val wait = waitSeconds(o)
            if (wait == null) {
                if ("debug" in o) return old
                _badKey.value = false
                runCatching { f.parentFile.mkdirs(); f.writeBytes(b) }
                return o
            }
            Thread.sleep(wait.coerceAtMost(30) * (if (pauseMs == 0L) 0 else 1000L))
        }
        return old
    }

    companion object {
        const val MIN_ZOOM = 12f
        private const val FRESH_MS = 30L * 24 * 3600 * 1000

        private fun api(key: String) = "https://api.wikimapia.org/?key=${java.net.URLEncoder.encode(key, "UTF-8")}&format=json"

        /** Клетки по 1024 точки экрана: видимая область — несколько запросов. */
        internal fun cellsOf(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, zoom: Float): List<Cell> {
            val z = (zoom.toInt() - 2).coerceIn(1, 16)
            val s = 31 - z
            val x = (MercatorMath.x31(minLon) ushr s)..(MercatorMath.x31(maxLon) ushr s)
            val y = (MercatorMath.y31(maxLat) ushr s)..(MercatorMath.y31(minLat) ushr s)
            val cx = (x.first + x.last) / 2.0; val cy = (y.first + y.last) / 2.0
            // от середины экрана; при наклоне видно далеко — дальние клетки не нужны
            return y.asSequence().flatMap { j -> x.asSequence().map { Cell(z, it, j) } }.take(400).sortedBy { abs(it.x - cx) + abs(it.y - cy) }.take(9).toList()
        }

        private fun Cell.bbox(): String {
            fun lon(i: Int) = i.toDouble() / (1 shl z) * 360 - 180
            fun lat(j: Int) = Math.toDegrees(kotlin.math.atan(kotlin.math.sinh(Math.PI * (1 - 2.0 * j / (1 shl z)))))
            return listOf(lon(x), lat(y + 1), lon(x + 1), lat(y)).joinToString(",") { "%.6f".format(java.util.Locale.ROOT, it) }
        }

        private fun json(b: ByteArray): JsonObject? = runCatching { Json.parseToJsonElement(String(b, Charsets.UTF_8)) as? JsonObject }.getOrNull()
        private fun JsonElement?.text() = (this as? JsonPrimitive)?.contentOrNull
        private fun JsonElement?.num() = (this as? JsonPrimitive)?.doubleOrNull
        private fun message(o: JsonObject) = (o["debug"] as? JsonObject)?.get("message").text()

        internal fun isBadKey(o: JsonObject) = (o["debug"] as? JsonObject)?.get("code").text() == "1000" || message(o)?.contains("invalid key", true) == true
        /** «You have reached the limit… wait for 9 seconds» → 9. */
        internal fun waitSeconds(o: JsonObject): Long? = message(o)?.takeIf { "limit" in it }?.let { (Regex("(\\d+) sec").find(it)?.groupValues?.get(1)?.toLongOrNull() ?: 10) + 1 }

        internal fun parsePlaces(o: JsonObject): List<WmPlace> = (o["folder"] as? JsonArray).orEmpty().mapNotNull { e ->
            val p = e as? JsonObject ?: return@mapNotNull null
            val id = p["id"].text()?.toLongOrNull() ?: return@mapNotNull null
            val name = p["name"].text()?.let(::plain)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val pts = (p["polygon"] as? JsonArray).orEmpty().mapNotNull { q ->
                (q as? JsonObject)?.let { (it["x"].num() ?: return@let null) to (it["y"].num() ?: return@let null) }
            }
            if (pts.size < 3) null else WmPlace(id, name, IntArray(pts.size) { MercatorMath.x31(pts[it].first) }, IntArray(pts.size) { MercatorMath.y31(pts[it].second) })
        }

        internal fun parseInfo(o: JsonObject): WmInfo? {
            val photo = (o["photos"] as? JsonArray)?.firstOrNull() as? JsonObject
            val url = (photo?.get("960_url") ?: photo?.get("big_url")).text()?.replaceFirst("http://", "https://")?.takeIf { it.startsWith("https://photos.wikimapia.org/") }
            return WmInfo(plain(o["title"].text() ?: return null), plain(o["description"].text().orEmpty()), url)
        }

        /** Без разметки: теги, [b]…[/b] и сущности. */
        internal fun plain(s: String) = osmand.app.ui.unescape(s.replace(Regex("(?i)<br\\s*/?>"), "\n").replace(Regex("<[^>]+>|\\[/?[a-zA-Z]+(=[^\\]]*)?]"), ""))
            .replace("\r", "").replace(Regex("\n{3,}"), "\n\n").trim()

        fun pageUrl(id: Long, lang: String) = "https://wikimapia.org/$id/$lang/"
    }
}
