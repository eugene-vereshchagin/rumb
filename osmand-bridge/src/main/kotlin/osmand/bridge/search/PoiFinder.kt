package osmand.bridge.search

import net.osmand.ResultMatcher
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.Amenity
import net.osmand.osm.MapPoiTypes
import net.osmand.osm.PoiCategory
import net.osmand.util.MapUtils
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/** Место из карты: тип OsmAnd ([subtype], например `cave_entrance`) и его значок ([icon] — имя `mx_<icon>.svg`). */
data class PoiHit(val id: Long, val lat: Double, val lon: Double, val name: String, val subtype: String, val category: String?,
                  val icon: String?, val typeName: String?, val tags: Map<String, String> = emptyMap(),
                  /** Ключ типа OsmAnd (по нему выбирался набор). */
                  val key: String = subtype)

/**
 * Места выбранных типов в прямоугольнике — прямо из POI-индекса `.obf`, на любом масштабе
 * (стиль карты показывает их только с определённого масштаба).
 */
class PoiFinder : Closeable {
    private val poiTypes: MapPoiTypes = MapPoiTypes.getDefault()
    private var readers: List<BinaryMapIndexReader> = emptyList()

    /** Подключить карты (берутся только те, где есть POI). */
    @Synchronized
    fun setMaps(files: List<File>) {
        readers.forEach { runCatching { it.close() } }
        readers = files.mapNotNull { f -> runCatching { BinaryMapIndexReader(RandomAccessFile(f, "r"), f) }.getOrNull() }
            .filter { r -> r.poiIndexes.isNotEmpty().also { if (!it) runCatching { r.close() } } }
    }

    /**
     * Места типов [subtypes] (null — все) в прямоугольнике; не больше [limit] (дальше — обрыв, [Result.complete] = false).
     * [cancelled] — прервать (карту сдвинули). [zoom] < 16 — прореживать: одно место на клетку масштаба zoom+3.
     */
    @Synchronized
    fun find(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, subtypes: Set<String>?, limit: Int,
             cancelled: () -> Boolean = { false }, lang: String = "", translit: Boolean = false, zoom: Int = 16,
             /** Название, которое можно прочесть: на языке [lang], местное знакомыми буквами, иначе латиницей. */
             readable: Boolean = false): Result {
        if (subtypes?.isEmpty() == true) return Result(emptyList(), true)
        val out = ArrayList<PoiHit>()
        val seen = HashSet<Long>()
        var complete = true
        val filter = object : BinaryMapIndexReader.SearchPoiTypeFilter {
            override fun accept(type: PoiCategory?, subcategory: String?) = subtypes == null || subcategory != null && subcategory in subtypes
            override fun isEmpty() = false
        }
        val matcher = object : ResultMatcher<Amenity> {
            override fun publish(a: Amenity): Boolean {
                if (out.size >= limit) { complete = false; return false }
                val st = a.subType ?: return false
                // subtype остаётся ключом OsmAnd (по нему набор), имя для значка — из тега OSM
                // статьи Википедии — отдельный слой
                if (if (subtypes == null) a.type?.isWiki == true else st !in subtypes) return false
                val id = a.id ?: (a.location.latitude * 1e7).toLong() * 31 + (a.location.longitude * 1e7).toLong()
                if (!seen.add(id)) return false
                val pt = poiTypes.getPoiTypeByKey(st)
                val tags = HashMap<String, String>()
                runCatching { a.getAdditionalInfoKeys().forEach { k -> a.getAdditionalInfo(k)?.let { v -> tags[k] = v } } }
                // category — тег OSM («amenity»), чтобы и значок (mx_amenity_drinking_water), и описание были по нему
                out += PoiHit(id, a.location.latitude, a.location.longitude,
                    (if (lang.isEmpty()) a.name else a.getName(lang, translit || readable && !readable(a.name.orEmpty(), lang))).orEmpty().let { if (readable) it.replace("`", "") else it }.ifEmpty { a.name.orEmpty() }, pt?.osmValue ?: st,
                    pt?.osmTag ?: a.type?.keyName, pt?.iconKeyName, pt?.translation, tags, st)
                return true
            }
            override fun isCancelled() = cancelled() || out.size >= limit
        }
        val req = BinaryMapIndexReader.buildSearchPoiRequest(
            MapUtils.get31TileNumberX(minLon), MapUtils.get31TileNumberX(maxLon),
            MapUtils.get31TileNumberY(maxLat), MapUtils.get31TileNumberY(minLat), zoom.coerceIn(0, 16), filter, matcher)
        for (r in readers) {
            if (cancelled() || out.size >= limit) break
            runCatching { r.searchPoi(req) }
        }
        if (out.size >= limit) complete = false
        return Result(out, complete)
    }

    companion object {
        // своим списком: в собранной программе Java без языковых данных, самоназваний языков не знает
        private val SCRIPTS: Map<String, Set<Character.UnicodeScript>> = HashMap<String, Set<Character.UnicodeScript>>().apply {
            fun put(langs: String, vararg s: Character.UnicodeScript) = langs.split(' ').forEach { put(it, s.toSet()) }
            put("ru uk be bg sr mk kk ky mn tg tt", Character.UnicodeScript.CYRILLIC)
            put("ka", Character.UnicodeScript.GEORGIAN); put("hy", Character.UnicodeScript.ARMENIAN); put("el", Character.UnicodeScript.GREEK)
            put("he iw", Character.UnicodeScript.HEBREW); put("ar fa ur ckb", Character.UnicodeScript.ARABIC)
            put("zh", Character.UnicodeScript.HAN, Character.UnicodeScript.BOPOMOFO); put("ko", Character.UnicodeScript.HANGUL, Character.UnicodeScript.HAN)
            put("ja", Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA)
            put("hi mr ne", Character.UnicodeScript.DEVANAGARI); put("th", Character.UnicodeScript.THAI); put("bn", Character.UnicodeScript.BENGALI)
        }

        /** Все буквы [name] — латиница или письмо языка [lang]. */
        fun readable(name: String, lang: String): Boolean {
            val own = SCRIPTS[lang.substringBefore('-')].orEmpty()
            return name.codePoints().allMatch { c -> !Character.isLetter(c) || Character.UnicodeScript.of(c).let { it == Character.UnicodeScript.LATIN || it == Character.UnicodeScript.COMMON || it in own } }
        }

        /** Название латиницей. */
        fun latin(name: String): String = net.osmand.util.TransliterationHelper.transliterate(name).replace("`", "")

        data class TypeInfo(val tag: String, val value: String, val icon: String?)
        /** Тег OSM и значок типа по ключу OsmAnd. */
        fun typeInfo(key: String): TypeInfo? = MapPoiTypes.getDefault().getPoiTypeByKey(key)?.let { TypeInfo(it.osmTag ?: return@let null, it.osmValue ?: return@let null, it.iconKeyName) }

        /** Ключи всех типов мест OsmAnd. */
        fun allTypes(): List<String> = MapPoiTypes.getDefault().getCategories(false).flatMap { c -> c.poiTypes }
            .filter { !it.isAdditional && !it.isReference }.map { it.keyName }.distinct()
    }

    data class Result(val hits: List<PoiHit>, val complete: Boolean)

    override fun close() = synchronized(this) { readers.forEach { runCatching { it.close() } }; readers = emptyList() }
}
