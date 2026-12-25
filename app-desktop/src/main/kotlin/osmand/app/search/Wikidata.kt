package osmand.app.search

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import osmand.bridge.OnlineTileProvider
import osmand.bridge.search.PoiFinder
import osmand.bridge.search.PoiHit
import osmand.model.gpx.GpxReader
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.cos

/** Место из внешнего источника, которое сводится с местами OSM. */
interface OuterPlace {
    val lat: Double
    val lon: Double
    val name: String
    /** Номер для списка подсветки, если в OSM такого места нет (отрицательный). */
    val hitId: Long
    /** Точка точно относится к этому месту. */
    fun covers(lat: Double, lon: Double): Boolean = false
}

/** Место из Викиданных: [q] — номер (Q42202), фото на Викискладе, статья Википедии. */
data class WdPlace(val q: Long, override val lat: Double, override val lon: Double, override val name: String, val description: String,
                   val image: String?, val article: String?) : OuterPlace {
    override val hitId get() = -q
    val pageUrl get() = "https://www.wikidata.org/wiki/Q$q"
    /** Страница фото: автор и лицензия. */
    val imagePage get() = image?.let { "https://commons.wikimedia.org/wiki/File:" + enc(it) }

    companion object { internal fun enc(s: String): String = java.net.URLEncoder.encode(s.replace(' ', '_'), "UTF-8") }
}

/**
 * Викиданные: места выбранного типа в прямоугольнике — с фото и статьями. Ответы и фото хранятся в [cacheDir],
 * поэтому однажды найденное видно и без интернета. Соответствие типов OSM и Викиданных берём из них же (свойство P1282).
 */
class Wikidata(private val cacheDir: File, private val fetch: (String, Long) -> ByteArray? = OnlineTileProvider::fetch) {
    /** Не ответили недавно — не спрашивать снова при каждом сдвиге карты. */
    private val failed = ConcurrentHashMap<String, Long>()

    /** Места типа [t]; null — получить не удалось и сохранённого нет. */
    fun places(t: HighlightType, a: HighlightArea, lang: String, offline: Boolean): List<WdPlace>? {
        // до целых градусов: сдвиг карты не порождает новых запросов
        val box = listOf(Math.floor(a.minLon), Math.floor(a.minLat), Math.ceil(a.maxLon), Math.ceil(a.maxLat)).map { it.toInt() }
        val tags = t.keys.mapNotNull { PoiFinder.typeInfo(it)?.let { i -> "${i.tag}=${i.value}" } }
        val classes = CLASSES[t.id].orEmpty()
        if (tags.isEmpty() && classes.isEmpty()) return emptyList()
        val l = lang.substringBefore('-').filter { it.isLetter() }.ifEmpty { "en" }
        val key = "$l/${t.id.filter { it.isLetterOrDigit() || it == '_' }}_${box.joinToString("_")}"
        val f = File(cacheDir, "$key.json")
        val old = if (f.isFile) runCatching { parse(f.readBytes()) }.getOrNull() else null
        if (offline || old != null && System.currentTimeMillis() - f.lastModified() < FRESH_MS) return old
        if (System.currentTimeMillis() - (failed[key] ?: 0) < RETRY_MS) return old
        val kinds = kinds(t, tags)?.let { (classes + it).distinct() }
        if (kinds?.isEmpty() == true) return emptyList() // такого понятия в Викиданных нет
        val b = kinds?.let { ask(query(it, box, l)) }
        val got = b?.let { runCatching { parse(it) }.getOrNull() }
        if (got == null) { failed[key] = System.currentTimeMillis(); return old }
        runCatching { f.parentFile.mkdirs(); f.writeBytes(b) }
        return got
    }

    private fun ask(q: String) = fetch(API + java.net.URLEncoder.encode(q, "UTF-8"), 60)

    /** Понятия Викиданных для тегов OSM; null — не ответили. */
    private fun kinds(t: HighlightType, tags: List<String>): List<String>? {
        val f = File(cacheDir, "kinds/${t.id.filter { it.isLetterOrDigit() || it == '_' }}.txt")
        if (f.isFile && System.currentTimeMillis() - f.lastModified() < FRESH_MS) return f.readLines().filter { it.isNotBlank() }
        if (tags.isEmpty()) return emptyList()
        val b = ask("SELECT DISTINCT ?i WHERE { VALUES ?tag { ${tags.joinToString(" ") { "\"" + it.replace("\\", "").replace("\"", "") + "\"" }} } ?i wdt:P1282 ?tag. }") ?: return null
        val got = runCatching { rows(b).mapNotNull { o -> value(o, "i")?.substringAfterLast('/')?.takeIf { it.matches(Regex("Q\\d+")) } } }.getOrNull() ?: return null
        runCatching { f.parentFile.mkdirs(); f.writeText(got.joinToString("\n")) }
        return got
    }

    /** Забыть неудачи: человек сам просит ещё раз. */
    fun retry() = failed.clear()

    /** Уменьшенное фото; null — нет или не получилось. */
    fun photo(image: String, offline: Boolean): ByteArray? {
        val f = File(cacheDir, "photo/" + java.util.UUID.nameUUIDFromBytes(image.toByteArray()))
        if (f.isFile) return f.readBytes()
        if (offline) return null
        return fetch("https://commons.wikimedia.org/wiki/Special:FilePath/${WdPlace.enc(image)}?width=640", 30)?.takeIf { it.isNotEmpty() }
            ?.also { b -> runCatching { f.parentFile.mkdirs(); f.writeBytes(b) } }
    }

    companion object {
        private const val API = "https://query.wikidata.org/sparql?format=json&query="
        private const val FRESH_MS = 30L * 24 * 3600 * 1000
        private const val RETRY_MS = 60_000L
        /** Где тег OSM в Викиданных ведёт к слишком узкому понятию или его там нет. */
        private val CLASSES = mapOf(
            "caves" to listOf("Q35509"), "cave_entrance" to listOf("Q35509"),
            "hot_springs" to listOf("Q177380", "Q83471"), "hot_spring" to listOf("Q177380"), "geyser" to listOf("Q83471"),
            "castles" to listOf("Q23413", "Q57821"), "castle" to listOf("Q23413", "Q57821"),
            "passes" to listOf("Q133056"), "mountain_pass" to listOf("Q133056"), "saddle" to listOf("Q133056"),
            "peaks" to listOf("Q8502"), "peak" to listOf("Q8502"), "glacier" to listOf("Q35666"),
        )

        // сначала места в рамке, потом подробности: иначе сервер не успевает
        internal fun query(kinds: List<String>, box: List<Int>, lang: String) = """SELECT DISTINCT ?i ?c ?iLabel ?iDescription ?img ?w ?we
WITH { SELECT DISTINCT ?i ?c WHERE {
VALUES ?k { ${kinds.joinToString(" ") { "wd:$it" }} } ?t wdt:P279* ?k. hint:Prior hint:gearing "reverse".
SERVICE wikibase:box { ?i wdt:P625 ?c. bd:serviceParam wikibase:cornerSouthWest "Point(${box[0]} ${box[1]})"^^geo:wktLiteral. bd:serviceParam wikibase:cornerNorthEast "Point(${box[2]} ${box[3]})"^^geo:wktLiteral. }
?i wdt:P31 ?t. } } AS %places
WHERE { INCLUDE %places
OPTIONAL { ?i wdt:P18 ?img }
OPTIONAL { ?w schema:about ?i; schema:isPartOf <https://$lang.wikipedia.org/> }
OPTIONAL { ?we schema:about ?i; schema:isPartOf <https://en.wikipedia.org/> }
SERVICE wikibase:label { bd:serviceParam wikibase:language "$lang,en,mul,ru,uk,ka,hy,az,tr,de,fr,es,it,pl,cs,ar,fa,el,sr,bg,ro,zh,ja" }
}"""

        private fun rows(b: ByteArray): List<JsonObject> =
            (((Json.parseToJsonElement(String(b, Charsets.UTF_8)) as JsonObject)["results"] as JsonObject)["bindings"] as JsonArray).filterIsInstance<JsonObject>()
        private fun value(o: JsonObject, k: String) = ((o[k] as? JsonObject)?.get("value") as? JsonPrimitive)?.contentOrNull

        internal fun parse(b: ByteArray): List<WdPlace> {
            return rows(b).mapNotNull { o ->
                fun v(k: String) = value(o, k)
                val q = v("i")?.substringAfterLast("/Q")?.toLongOrNull() ?: return@mapNotNull null
                val c = Regex("^Point\\((\\S+) (\\S+)\\)$").find(v("c").orEmpty()) ?: return@mapNotNull null
                val name = v("iLabel").orEmpty().takeIf { it != "Q$q" }.orEmpty()
                WdPlace(q, c.groupValues[2].toDoubleOrNull() ?: return@mapNotNull null, c.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null,
                    name.replaceFirstChar { it.uppercase() }, v("iDescription").orEmpty(),
                    v("img")?.substringAfter("Special:FilePath/", "")?.takeIf { it.isNotEmpty() }?.let { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") },
                    (v("w") ?: v("we"))?.takeIf { it.startsWith("https://") })
            }.distinctBy { it.q } // у места бывает несколько фото и координат
        }

        private fun norm(s: String) = s.lowercase().replace('ё', 'е').filter { it.isLetterOrDigit() || it == ' ' }
        /** Слова, которые есть в названии у многих, — не признак того же места. */
        private val COMMON = setOf("пещера", "пещеры", "грот", "крепости", "башня", "руины", "развалины", "caves", "ruins", "tower", "водопад", "крепость", "замок", "перевал", "гора", "родник", "источник", "ледник", "озеро",
            "cave", "grotto", "waterfall", "falls", "fortress", "castle", "fort", "pass", "mount", "mountain", "peak", "spring", "glacier", "the", "of", "natural", "monument")
        private fun words(s: String) = norm(s).split(' ').filter { it.length > 2 && it !in COMMON }.toSet()

        /**
         * Свести с местами OSM: тот же номер Викиданных, или рядом (150 м), или до 1,5 км при общем слове в названии.
         * Совпавшее дополняет место OSM, остальное добавляется отдельными местами типа [type].
         */
        fun merge(osm: List<HighlightHit>, places: List<OuterPlace>, type: HighlightType, lang: String, translit: Boolean): List<HighlightHit> {
            val info = type.keys.firstNotNullOfOrNull { k -> PoiFinder.typeInfo(k)?.let { k to it } }
            val out = osm.toMutableList()
            val byQ = HashMap<Long, Int>()
            val cells = HashMap<Long, MutableList<Int>>()
            fun cell(la: Double, lo: Double) = (Math.floor(la / STEP).toLong() shl 32) xor (Math.floor(lo / STEP).toLong() and 0xFFFFFFFFL)
            osm.forEachIndexed { i, h ->
                h.hit.tags["wikidata"]?.removePrefix("Q")?.toLongOrNull()?.let { byQ.putIfAbsent(-it, i) }
                if (h.type == type.id) cells.getOrPut(cell(h.hit.lat, h.hit.lon)) { ArrayList() } += i
            }
            val taken = HashSet<Int>()
            val rest = ArrayList<OuterPlace>()
            // сначала верные совпадения по номеру, чтобы соседнее место их не заняло
            for (p in places) { val i = byQ[p.hitId]; if (i != null && taken.add(i)) out[i] = out[i].with(p) else if (i == null) rest += p }
            val pairs = rest.flatMap { p ->
                val w = words(p.name)
                (-1..1).flatMap { dy -> (-LON_CELLS..LON_CELLS).flatMap { dx -> cells[cell(p.lat + dy * STEP, p.lon + dx * STEP)].orEmpty() } }.distinct().mapNotNull { i ->
                    val h = osm[i].hit
                    if (abs(h.lat - p.lat) > 0.014 || abs(h.lon - p.lon) * cos(Math.toRadians(p.lat)) > 0.014) return@mapNotNull null
                    val d = if (p.covers(h.lat, h.lon)) 0.0 else GpxReader.distanceMeters(h.lat, h.lon, p.lat, p.lon)
                    val same = w.isNotEmpty() && words(h.name).any { it in w }
                    if (d <= 150 || d <= 1500 && same) Triple(p, i, if (same) d - 2000 else d) else null
                }
            }.sortedBy { it.third }
            val done = HashSet<Long>()
            for ((p, i, _) in pairs) if (p.hitId !in done && taken.add(i)) { out[i] = out[i].with(p); done += p.hitId }
            // место рядом с уже занятым — то же самое, второй раз не показываем
            val near = pairs.map { it.first.hitId }.toSet()
            for (p in rest) if (p.hitId !in done && p.hitId !in near) {
                val name = if (p.name.isEmpty() || !translit && PoiFinder.readable(p.name, lang)) p.name else PoiFinder.latin(p.name).replaceFirstChar { it.uppercase() }
                out += HighlightHit(PoiHit(p.hitId, p.lat, p.lon, name, info?.second?.value ?: type.id, info?.second?.tag, info?.second?.icon, null, key = info?.first ?: type.id), type.id).with(p)
            }
            return out
        }
        private fun HighlightHit.with(p: OuterPlace) = when (p) { is WdPlace -> copy(wd = p); is WmSpot -> copy(wm = p); else -> this }
        private const val STEP = 0.02
        private const val LON_CELLS = 3
    }
}
