package osmand.app.search

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import osmand.bridge.search.Found
import osmand.bridge.search.MapSearch
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

/** Состояние поиска по карте для интерфейса. */
data class SearchResults(val query: String = "", val items: List<Found> = emptyList(), val busy: Boolean = false,
                         /** Поиск сломался (подробности — в журнале), а не «ничего нет». */
                         val failed: Boolean = false)

/**
 * Поиск по картам `.obf` (OsmAnd-java). Ядро поиска создаётся при первом запросе и
 * пересоздаётся при смене языка или набора карт; вся подготовка — в своём потоке.
 */
class SearchService {
    /** Недавно выбранное — показывается при пустом запросе. */
    val history by lazy { SearchHistory(java.io.File(osmand.app.AppPaths.dataDir, "search-history.tsv")) }
    private val prep = Executors.newSingleThreadExecutor { Thread(it, "search-prep").apply { isDaemon = true } }
    private var search: MapSearch? = null
    private var key: Triple<String, Boolean, String>? = null
    private var mapsKey: List<Pair<String, Long>>? = null
    /** Слой мест выбранных типов на любом масштабе. */
    val poi = PoiService()
    val wikimapia = Wikimapia(java.io.File(osmand.app.AppPaths.tilesDir, "wikimapia-api"))
    /** Подсветка мест выбранных типов. */
    val highlight = HighlightService(wikimapia = wikimapia)
    /** Флажки с высотой над вершинами. */
    val peaks = PeakService()
    val borders = BorderService()
    /** Щелчок по линии карты (река, тропа). */
    val lines = LineService()
    /** Слой «Википедия». */
    val wiki = WikiService()
    private val _results = MutableStateFlow(SearchResults())
    val results: StateFlow<SearchResults> = _results

    /**
     * Искать [text] около [lat]/[lon] в картах [maps]: названия — на языке [lang] (как подписи
     * карты), категории мест — на языке интерфейса [uiLang]. Пустой запрос очищает результаты.
     */
    fun query(text: String, lat: Double, lon: Double, maps: List<File>, lang: String, transliterate: Boolean, uiLang: String = lang) {
        search?.cancel()
        if (text.isBlank()) {
            _results.value = SearchResults()
            return
        }
        _results.value = _results.value.copy(query = text, busy = true, failed = false)
        prep.execute {
            try {
                val s = ensure(lang, transliterate, uiLang, maps)
                s.search(text, lat, lon) { list ->
                    if (_results.value.query == text) _results.value = SearchResults(text, list, busy = false)
                }
            } catch (e: Throwable) {
                osmand.model.log.Log.e("search", "поиск не удался", e)
                if (_results.value.query == text) _results.value = SearchResults(text, failed = true)
            }
        }
    }

    private fun ensure(lang: String, transliterate: Boolean, uiLang: String, maps: List<File>): MapSearch {
        val k = Triple(lang, transliterate, uiLang)
        var s = search
        if (s == null || key != k) {
            s?.close()
            osmand.bridge.maps.Regions.ensureShared(osmand.app.AppPaths.cacheDir, uiLang)
            s = MapSearch(lang, transliterate, phrases(uiLang), phrases("en"))
            search = s; key = k; mapsKey = null
        }
        val mk = maps.map { it.absolutePath to it.lastModified() }
        if (mk != mapsKey) {
            s.setMaps(maps)
            mapsKey = mk
        }
        return s
    }

    companion object {
        private val phraseCache = HashMap<String, Map<String, String>>()

        /** Названия типов мест OsmAnd для языка ([lang] вида «ru», «pt-BR»; нет — по основному тегу). */
        @Synchronized
        fun phrases(lang: String): Map<String, String> = phraseCache.getOrPut(lang) {
            listOf(lang, lang.substringBefore('-')).firstNotNullOfOrNull { read(it) } ?: emptyMap()
        }

        private fun read(tag: String): Map<String, String>? {
            val stream = SearchService::class.java.getResourceAsStream("/i18n/phrases/$tag.txt.gz") ?: return null
            return GZIPInputStream(stream).bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.mapNotNull { l -> l.indexOf('\t').takeIf { it > 0 }?.let { l.substring(0, it) to l.substring(it + 1) } }.toMap()
            }
        }

        /** Название типа места по ключу OsmAnd («cafe» → «Кафе»). */
        fun poiName(lang: String, key: String): String =
            (phrases(lang)["poi_$key"] ?: phrases("en")["poi_$key"])?.substringBefore(';')
                ?: key.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}
