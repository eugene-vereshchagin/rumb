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

/** Место Викимапии для подсветки: середина и рамка контура. */
data class WmSpot(val id: Long, override val lat: Double, override val lon: Double, override val name: String,
                  val south: Double, val west: Double, val north: Double, val east: Double) : OuterPlace {
    override val hitId get() = -(ID_BASE + id)
    /** Точка внутри контура небольшого места: это оно и есть. */
    override fun covers(lat: Double, lon: Double) = lat in south..north && lon in west..east && north - south < 0.02 && east - west < 0.03

    companion object { private const val ID_BASE = 1_000_000_000_000L }
}

/** Описание места. */
data class WmInfo(val title: String, val description: String, val photoUrl: String?)

/**
 * Викимапия по официальному API (ключ — свой у каждого, бесплатный): названия и контуры видимой
 * области, описание по щелчку. Ответы хранятся в [cacheDir]; адреса с ключом в журнал не пишем.
 */
class Wikimapia(private val cacheDir: File, private val fetch: (String) -> ByteArray? = OnlineTileProvider::fetch, private val pauseMs: Long = 300) {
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
    /** Когда спрашивали: у ключа не больше 100 запросов за 5 минут. */
    private val asked = ArrayDeque<Long>()
    private var closedUntil = 0L
    @Volatile private var spotsFailed = 0L

    private val _badKey = MutableStateFlow(false)
    /** Сервер не принял ключ. */
    val badKey: StateFlow<Boolean> = _badKey

    private val _waiting = MutableStateFlow(false)
    /** Подсветка ждёт: лимит запросов ключа исчерпан. */
    val waiting: StateFlow<Boolean> = _waiting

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

    /** Из кэша, иначе с сервера. */
    private fun load(f: File, url: String, offline: Boolean, cancelled: () -> Boolean): JsonObject? {
        val old = if (f.isFile) runCatching { json(f.readBytes()) }.getOrNull() else null
        if (offline || old != null && fresh(f)) return old
        val (b, o) = ask(url, SHARE, cancelled = cancelled) ?: return old
        runCatching { f.parentFile.mkdirs(); f.writeBytes(b) }
        return o
    }

    private fun fresh(f: File) = System.currentTimeMillis() - f.lastModified() < FRESH_MS

    /** Дождаться своей очереди: за 5 минут — не больше [share] запросов; false — уже не нужно. */
    private fun turn(share: Int, cancelled: () -> Boolean): Boolean {
        while (!cancelled()) {
            val wait = synchronized(asked) {
                val now = System.currentTimeMillis()
                while (asked.isNotEmpty() && now - asked.first() > WINDOW_MS) asked.removeFirst()
                val w = maxOf(closedUntil - now, (asked.lastOrNull() ?: 0) + pauseMs - now, if (asked.size >= share) asked[asked.size - share] + WINDOW_MS - now else 0)
                if (w <= 0) { asked.addLast(now); if (share == SPOTS_SHARE) _waiting.value = false; return true }
                w
            }
            if (share == SPOTS_SHARE && wait > 3000) _waiting.value = true
            Thread.sleep(wait.coerceAtMost(300))
        }
        return false
    }

    /** Ответ сервера; просит подождать — ждём и спрашиваем ещё раз. null — не ответил, не принял ключ или уже не нужно. */
    private fun ask(url: String, share: Int, tries: Int = 3, cancelled: () -> Boolean): Pair<ByteArray, JsonObject>? {
        repeat(tries) {
            if (!turn(share, cancelled)) return null
            val b = fetch(url) ?: return null
            val o = json(b) ?: return null
            if (isBadKey(o)) { _badKey.value = true; return null }
            val wait = waitSeconds(o)
            if (wait == null) {
                if ("debug" in o) return null
                _badKey.value = false
                return b to o
            }
            if (pauseMs > 0) synchronized(asked) { closedUntil = System.currentTimeMillis() + wait.coerceAtMost(60) * 1000 }
        }
        return null
    }

    /** Что удалось собрать: [done] из [total] участков; [failed] — сервер не ответил. */
    class Spots(val list: List<WmSpot>, val done: Int, val total: Int, val failed: Boolean = false)

    /**
     * Места типа [t] по участкам в один градус, ближние к [near] — первыми: на большой рамке сервер молча пропускает
     * мелкие места. [budget] — сколько запросов ещё можно за этот раз; остальное останется недогруженным.
     */
    fun spots(t: HighlightType, a: HighlightArea, near: Pair<Double, Double>, key: String, lang: String, offline: Boolean,
              budget: java.util.concurrent.atomic.AtomicInteger, cancelled: () -> Boolean, onPart: (Spots) -> Unit): Spots {
        val cats = categories(t, key, offline, cancelled) ?: return Spots(emptyList(), 0, 1, true)
        val l = lang.substringBefore('-').filter { it.isLetter() }.ifEmpty { "en" }
        val jobs = degrees(a, near).flatMap { c -> cats.map { c to it } }
        val out = LinkedHashMap<Long, WmSpot>()
        var done = 0; var failed = System.currentTimeMillis() - spotsFailed < RETRY_MS
        onPart(Spots(emptyList(), 0, jobs.size)) // сколько всего — видно сразу
        for ((c, cat) in jobs) {
            if (cancelled()) break
            val f = File(cacheDir, "$l/type/$cat/${c.first}_${c.second}.tsv")
            val old = if (f.isFile) runCatching { f.readLines().mapNotNull(::spotOf) }.getOrNull() else null
            var got = old
            if (!offline && !failed && (old == null || !fresh(f)) && budget.get() > 0) {
                val new = askSpots(c, cat, key, l, budget, cancelled)
                if (new != null) {
                    got = new
                    runCatching { f.parentFile.mkdirs(); f.writeText(new.joinToString("\n") { it.line() }) }
                } else if (!cancelled()) { failed = true; spotsFailed = System.currentTimeMillis() }
            }
            if (got == null) continue
            done++
            got.forEach { out.putIfAbsent(it.id, it) }
            onPart(Spots(out.values.toList(), done, jobs.size))
        }
        _waiting.value = false
        return Spots(out.values.toList(), done, jobs.size, done < jobs.size && (failed || offline))
    }

    /** Человек сам просит ещё раз. */
    fun retry() { spotsFailed = 0 }

    private fun askSpots(c: Pair<Int, Int>, cat: Int, key: String, lang: String, budget: java.util.concurrent.atomic.AtomicInteger, cancelled: () -> Boolean): List<WmSpot>? {
        val list = ArrayList<WmSpot>()
        for (page in 1..MAX_PAGES) {
            budget.decrementAndGet()
            val o = ask("${api(key)}&function=box&bbox=${c.first},${c.second},${c.first + 1},${c.second + 1}&count=100&page=$page&category=$cat&language=$lang", SPOTS_SHARE, 7, cancelled)?.second ?: return null
            val part = parseSpots(o)
            list += part
            if (part.isEmpty() || page * 100 >= (o["found"].num() ?: 0.0)) break
        }
        return list
    }

    /** Категории Викимапии для типа OSM: частые известны, прочие — по английскому названию. null — не ответили. */
    private fun categories(t: HighlightType, key: String, offline: Boolean, cancelled: () -> Boolean): List<Int>? {
        CATEGORIES[t.id]?.let { return it }
        val f = File(cacheDir, "categories/${t.id.filter { it.isLetterOrDigit() || it == '_' }}.txt")
        if (f.isFile && (offline || fresh(f))) return f.readLines().mapNotNull { it.toIntOrNull() }
        if (offline) return null
        val names = SearchService.phrases("en")["poi_${t.id}"].orEmpty().split(';').map { it.trim().lowercase() }.filter { it.length > 2 }.ifEmpty { listOf(t.id.replace('_', ' ')) }.take(3)
        val got = LinkedHashSet<Int>()
        for (n in names) {
            val o = ask("${api(key)}&function=category.getall&name=${java.net.URLEncoder.encode(n, "UTF-8")}&count=100&language=en", SPOTS_SHARE, 7, cancelled)?.second ?: return null
            got += parseCategories(o, n)
        }
        runCatching { f.parentFile.mkdirs(); f.writeText(got.joinToString("\n")) }
        return got.toList()
    }

    companion object {
        const val MIN_ZOOM = 12f
        private const val FRESH_MS = 30L * 24 * 3600 * 1000
        private const val RETRY_MS = 60_000L
        private const val WINDOW_MS = 5 * 60_000L + 5000
        /** Подсветке — не весь лимит ключа: названия под мышью и описания должны работать и во время загрузки. */
        private const val SHARE = 95
        private const val SPOTS_SHARE = 70
        private const val MAX_PAGES = 10
        /** Столько запросов подсветка делает за один раз. */
        const val BUDGET = 60

        /** Категории Викимапии для частых типов: названия там свои. */
        private val CATEGORIES = mapOf(
            "caves" to listOf(1751), "cave_entrance" to listOf(1751), "waterfalls" to listOf(487), "waterfall" to listOf(487),
            "hot_springs" to listOf(9671, 503), "hot_spring" to listOf(9671), "geyser" to listOf(503),
            "castles" to listOf(2570, 101, 940), "castle" to listOf(2570, 101, 940),
            "passes" to listOf(45536), "mountain_pass" to listOf(45536), "saddle" to listOf(45536),
            "springs" to listOf(514), "spring" to listOf(514), "huts" to listOf(45704), "alpine_hut" to listOf(45704),
            "viewpoints" to listOf(745), "viewpoint" to listOf(745), "peaks" to listOf(2018, 567), "peak" to listOf(2018), "volcano" to listOf(567),
        )

        /** Участки в градус (запад, юг), задевающие область, — от ближних к [near]. */
        internal fun degrees(a: HighlightArea, near: Pair<Double, Double>): List<Pair<Int, Int>> {
            val used = HashSet<Pair<Int, Int>>()
            fun cell(lat: Double, lon: Double) = Math.floor(lon).toInt() to Math.floor(lat).toInt()
            for (p in a.polygons) for (i in 0 until p.size / 2) used += cell(p[2 * i].toDouble(), p[2 * i + 1].toDouble())
            val all = ArrayList<Pair<Int, Int>>()
            for (x in Math.floor(a.minLon).toInt()..Math.floor(a.maxLon).toInt()) for (y in Math.floor(a.minLat).toInt()..Math.floor(a.maxLat).toInt()) {
                if (x !in -180..179 || y !in -90..89) continue
                // граница через участок не проходит — он весь внутри или весь снаружи
                if (a.polygons.isEmpty() || x to y in used || a.contains(y + 0.5, x + 0.5)) all += x to y
            }
            val k = Math.cos(Math.toRadians(near.first))
            return all.sortedBy { (x, y) -> Math.hypot((x + 0.5 - near.second) * k, y + 0.5 - near.first) }
        }

        internal fun parseSpots(o: JsonObject): List<WmSpot> = (o["folder"] as? JsonArray).orEmpty().mapNotNull { e ->
            val p = e as? JsonObject ?: return@mapNotNull null
            val l = p["location"] as? JsonObject ?: return@mapNotNull null
            fun n(k: String) = l[k].num()
            val lat = n("lat") ?: return@mapNotNull null; val lon = n("lon") ?: return@mapNotNull null
            // «Название (ka)» — перевода нет, язык указан сервером
            val name = plain(p["name"].text().orEmpty()).replace(Regex("\\s*\\([a-z]{2,3}\\)$"), "").replace(Regex("\\s+"), " ")
            WmSpot(p["id"].text()?.toLongOrNull() ?: return@mapNotNull null, lat, lon, name, n("south") ?: lat, n("west") ?: lon, n("north") ?: lat, n("east") ?: lon)
        }

        private fun WmSpot.line() = listOf(id, lat, lon, south, west, north, east, name).joinToString("\t")
        private fun spotOf(s: String): WmSpot? = s.split('\t', limit = 8).takeIf { it.size == 8 }?.let { v ->
            val d = (1..6).map { v[it].toDoubleOrNull() ?: return null }
            WmSpot(v[0].toLongOrNull() ?: return null, d[0], d[1], v[7], d[2], d[3], d[4], d[5])
        }

        /** Только точное название: «mill» — это не «windmill repair». */
        internal fun parseCategories(o: JsonObject, name: String): List<Int> = (o["categories"] as? JsonArray).orEmpty().mapNotNull { e ->
            val c = e as? JsonObject ?: return@mapNotNull null
            if (c["name"].text().orEmpty().lowercase().split('/', ',').none { it.trim() == name || it.trim() == name + "s" }) null else c["id"].num()?.toInt()
        }.distinct()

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
        /** «You have reached the limit… wait for 9 seconds» → 10; «Key limit has been reached» — срок не назван, минута. */
        internal fun waitSeconds(o: JsonObject): Long? = message(o)?.takeIf { "limit" in it }?.let { (Regex("(\\d+) sec").find(it)?.groupValues?.get(1)?.toLongOrNull() ?: 59) + 1 }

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
