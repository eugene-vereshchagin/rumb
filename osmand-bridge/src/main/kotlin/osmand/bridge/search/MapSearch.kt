package osmand.bridge.search

import net.osmand.ResultMatcher
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.Amenity
import net.osmand.data.City
import net.osmand.data.LatLon
import net.osmand.data.Street
import net.osmand.osm.AbstractPoiType
import net.osmand.osm.MapPoiTypes
import net.osmand.search.SearchUICore
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicInteger

/** Что нашлось. [kind] — для значка и подписи; [type] — тип места словами (кафе, улица…). */
data class Found(
    val name: String,
    val kind: FoundKind,
    val type: String?,
    val where: String?,
    val lat: Double,
    val lon: Double,
    val zoom: Int,
    /** Найдена категория мест («Кафе»): выбор подставляет её в строку поиска. */
    val completion: String? = null,
)

enum class FoundKind { CITY, VILLAGE, STREET, HOUSE, POSTCODE, POI, POI_TYPE, LOCATION, REGION, OTHER }

/**
 * Поиск по картам `.obf`, как в OsmAnd: адреса, места (POI), категории мест, координаты
 * и ссылки. Ядро — `SearchUICore` из OsmAnd-java; ищет в своём потоке, новый запрос
 * отменяет предыдущий.
 *
 * [phrases] — переводы типов мест (ключи `poi_*` из phrases.xml OsmAnd) для языка поиска,
 * [enPhrases] — английские, на случай пропуска.
 */
class MapSearch(
    lang: String,
    private val transliterate: Boolean,
    phrases: Map<String, String>,
    enPhrases: Map<String, String>,
) : Closeable {
    private val poiTypes: MapPoiTypes = MapPoiTypes(null).apply {
        // без файла (null) MapPoiTypes читает poi_types.xml из своего пакета (osmand-resources.jar)
        setPoiTranslator(Translator(phrases, enPhrases))
        // читатель карт берёт типы мест у MapPoiTypes.getDefault(): пусть это будет наш,
        // с переводами (setDefault заодно читает poi_types.xml)
        MapPoiTypes.setDefault(this)
    }
    private val core = SearchUICore(poiTypes, lang, transliterate) { false }.apply {
        init()
        totalLimit = 300
    }
    private var readers: List<BinaryMapIndexReader> = emptyList()
    private val generation = AtomicInteger()

    /** Подключить карты. Файлы, которые не открылись, пропускаются; возвращает подключённые. */
    @Synchronized
    fun setMaps(files: List<File>): List<File> {
        readers.forEach { runCatching { it.close() } }
        readers = files.mapNotNull { f -> runCatching { BinaryMapIndexReader(RandomAccessFile(f, "r"), f) }.getOrNull() }
        core.updateSettings(net.osmand.search.core.SearchSettings(core.searchSettings).apply { setOfflineIndexes(readers) })
        return readers.map { it.file }
    }

    /**
     * Искать [text] около [lat]/[lon]. [onResult] вызывается в потоке поиска один раз —
     * с готовым списком (лучшие сверху); отменённый новым запросом поиск не отвечает.
     */
    fun search(text: String, lat: Double, lon: Double, onResult: (List<Found>) -> Unit) {
        val my = generation.incrementAndGet()
        val settings = core.searchSettings
            .setOriginalLocation(LatLon(lat, lon))
            .setRadiusLevel(1)
        core.updateSettings(settings)
        core.search(text, false, object : ResultMatcher<SearchResult> {
            override fun publish(r: SearchResult): Boolean {
                if (r.objectType == ObjectType.SEARCH_FINISHED && generation.get() == my) {
                    val list = core.currentSearchResult.currentSearchResults.mapNotNull { convert(it) }
                    onResult(list.distinctBy { Triple(it.name, it.type, (it.lat * 1e4).toLong() to (it.lon * 1e4).toLong()) })
                }
                return true
            }

            override fun isCancelled() = generation.get() != my
        })
    }

    /** Отменить текущий поиск (результата не будет). */
    fun cancel() {
        generation.incrementAndGet()
    }

    private fun convert(r: SearchResult): Found? {
        val kind = when (r.objectType) {
            ObjectType.CITY -> FoundKind.CITY
            ObjectType.VILLAGE -> FoundKind.VILLAGE
            ObjectType.STREET, ObjectType.STREET_INTERSECTION -> FoundKind.STREET
            ObjectType.HOUSE -> FoundKind.HOUSE
            ObjectType.POSTCODE -> FoundKind.POSTCODE
            ObjectType.POI -> FoundKind.POI
            ObjectType.POI_TYPE -> FoundKind.POI_TYPE
            ObjectType.LOCATION, ObjectType.PARTIAL_LOCATION -> FoundKind.LOCATION
            ObjectType.REGION -> FoundKind.REGION
            else -> return null
        }
        val name = r.localeName?.takeIf { it.isNotBlank() } ?: return null
        if (kind == FoundKind.POI_TYPE) {
            return Found(name, kind, null, null, 0.0, 0.0, 0, completion = name + " ")
        }
        val loc = r.location ?: return null
        val obj = r.`object`
        val type = when (obj) {
            is Amenity -> obj.getSubTypeStr()?.let { st -> poiTypes.getPoiTypeByKey(st)?.translation ?: st.replace('_', ' ') }
                ?: obj.type?.translation
            is City -> obj.type?.name?.lowercase()?.let { t -> poiTypes.getPoiTypeByKey(t)?.translation ?: t.replace('_', ' ') }
            is Street -> null
            else -> null
        }
        val where = listOfNotNull(
            r.addressName?.takeIf { it.isNotBlank() && it != name },
            r.localeRelatedObjectName?.takeIf { it.isNotBlank() && it != name && it != r.addressName },
        ).joinToString(", ") { latinOrCyrillic(it) }.ifBlank { null }
        return Found(name, kind, type, where, loc.latitude, loc.longitude, r.preferredZoom)
    }

    /**
     * Адрес места в картах — как в тегах OSM (в Грузии — по-грузински). Если подписи карты
     * «транслитом», то и здесь: всё, что не латиница и не кириллица, — латиницей.
     */
    private fun latinOrCyrillic(s: String): String {
        if (!transliterate) return s
        val foreign = s.any { c ->
            c.isLetter() && Character.UnicodeScript.of(c.code).let { it != Character.UnicodeScript.LATIN && it != Character.UnicodeScript.CYRILLIC }
        }
        return if (foreign) net.sf.junidecode.Junidecode.unidecode(s) else s
    }

    override fun close() {
        cancel()
        synchronized(this) { readers.forEach { runCatching { it.close() } }; readers = emptyList() }
    }

    private class Translator(val phrases: Map<String, String>, val en: Map<String, String>) : MapPoiTypes.PoiTranslator {
        private fun first(m: Map<String, String>, key: String) = m["poi_$key"]?.substringBefore(';')
        private fun syn(m: Map<String, String>, key: String) = m["poi_$key"]?.let { v -> if (';' in v) v.substringAfter(';') else "" }

        override fun getTranslation(type: AbstractPoiType): String? {
            type.baseLangType?.let { return getTranslation(it) + " (" + type.lang.lowercase() + ")" }
            return getTranslation(type.formattedKeyName)
        }
        override fun getTranslation(keyName: String): String? = first(phrases, keyName) ?: first(en, keyName)
        override fun getSynonyms(type: AbstractPoiType): String? = type.baseLangType?.let { getSynonyms(it) } ?: getSynonyms(type.formattedKeyName)
        override fun getSynonyms(keyName: String): String? = syn(phrases, keyName)
        override fun getAllLanguagesTranslationSuffix() = "all languages"
        override fun getEnTranslation(type: AbstractPoiType): String? {
            type.baseLangType?.let { return getEnTranslation(it) + " (" + type.lang.lowercase() + ")" }
            return getEnTranslation(type.formattedKeyName)
        }
        override fun getEnTranslation(keyName: String): String? =
            first(en, keyName) ?: keyName.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}
