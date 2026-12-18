package osmand.bridge.search

import net.osmand.ResultMatcher
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.data.Amenity
import net.osmand.util.MapUtils
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

/** Статья Википедии на карте: название и краткое описание на выбранном языке, важность (qrank). */
data class WikiHit(val id: Long, val lat: Double, val lon: Double, val title: String, val short: String?, val rank: Long,
                   val langs: List<String>, val photo: String?)

/**
 * Статьи из скачанных `.wiki.obf` в прямоугольнике — самые важные сверху. Текст статьи — по запросу
 * ([article]) из последнего поиска.
 */
class WikiFinder : Closeable {
    private var readers: List<BinaryMapIndexReader> = emptyList()
    private val last = HashMap<Long, Amenity>()

    @Synchronized
    fun setMaps(files: List<File>) {
        readers.forEach { runCatching { it.close() } }
        readers = files.mapNotNull { f -> runCatching { BinaryMapIndexReader(RandomAccessFile(f, "r"), f) }.getOrNull() }
    }

    @Synchronized
    fun find(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, lang: String, limit: Int, cancelled: () -> Boolean = { false }): List<WikiHit> {
        val all = ArrayList<Amenity>()
        val req = BinaryMapIndexReader.buildSearchPoiRequest(MapUtils.get31TileNumberX(minLon), MapUtils.get31TileNumberX(maxLon),
            MapUtils.get31TileNumberY(maxLat), MapUtils.get31TileNumberY(minLat), 15, BinaryMapIndexReader.ACCEPT_ALL_POI_TYPE_FILTER,
            object : ResultMatcher<Amenity> {
                override fun publish(a: Amenity): Boolean { all += a; return false }
                override fun isCancelled() = cancelled() || all.size > 50_000
            })
        for (r in readers) { if (cancelled()) break; runCatching { r.searchPoi(req) } }
        val top = all.distinctBy { it.id }.sortedByDescending { rank(it) }.take(limit)
        last.clear(); top.forEach { a -> last[a.id] = a }
        return top.map { a ->
            val langs = a.getNames("content", "en").toList()
            val l = pick(langs, lang)
            WikiHit(a.id, a.location.latitude, a.location.longitude, (l?.let { a.getName(it) } ?: a.name).orEmpty(),
                l?.let { a.getAdditionalInfo("short_description:$it") }, rank(a), langs, a.getAdditionalInfo("wiki_photo"))
        }
    }

    /** HTML статьи [id] из последнего поиска на языке [lang] (нет — на другом). */
    @Synchronized
    fun article(id: Long, lang: String): Pair<String, String>? {
        val a = last[id] ?: return null
        val l = pick(a.getNames("content", "en").toList(), lang) ?: return null
        return l to (a.getDescription(l) ?: return null)
    }

    private fun rank(a: Amenity) = a.getAdditionalInfo("qrank")?.toLongOrNull() ?: 0L

    override fun close() = synchronized(this) { readers.forEach { runCatching { it.close() } }; readers = emptyList(); last.clear() }

    companion object {
        /** Язык статьи: [lang], иначе английский, иначе русский, иначе первый. */
        fun pick(langs: List<String>, lang: String): String? =
            langs.firstOrNull { it == lang } ?: langs.firstOrNull { it == "en" } ?: langs.firstOrNull { it == "ru" } ?: langs.firstOrNull()
    }
}
