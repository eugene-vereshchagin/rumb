package osmand.bridge.maps

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory

/** Вид файла каталога: обычная карта (.obf), высоты (GeoTIFF «Карты рельефа 3D») или изолинии (.srtm.obf, в метрах). */
enum class MapKind { MAP, ROADS, WIKI, CONTOURS, HEIGHTMAP }

/** Карта из каталога OsmAnd (download.osmand.net). */
data class CatalogMap(
    /** Имя архива, например Georgia_asia_2.obf.zip. */
    val fileName: String,
    /** Человекочитаемое название, например «Georgia». */
    val title: String,
    /** Часть света по-русски, например «Азия». */
    val continent: String,
    val sizeBytes: Long,
    val unpackedBytes: Long,
    /** Дата карты, как в каталоге: 01.12.2026. */
    val date: String,
    val timestamp: Long,
    val kind: MapKind = MapKind.MAP,
) {
    /** Имя файла после распаковки: Georgia_asia_2.obf (высоты не упакованы: Heightmap_Georgia_asia.tif). */
    val obfName: String get() = fileName.removeSuffix(".zip")
    /** Путь готового файла в папке карт: высоты лежат в `geotiff/`, как у OsmAnd. */
    val targetPath: String get() = if (kind == MapKind.HEIGHTMAP) "$GEOTIFF_DIR/$obfName" else obfName
    val zipped: Boolean get() = fileName.endsWith(".zip")
    /** Регион по-OsmAnd'овски (download name): russia_voronezh_asia. */
    val regionKey: String get() = MapCatalog.regionKey(fileName)
    val downloadUrl: String get() = "https://download.osmand.net/download?" +
        (when (kind) {
            MapKind.HEIGHTMAP -> "heightmap=yes"
            MapKind.CONTOURS -> "srtmcountry=yes"
            MapKind.WIKI -> "wiki=yes"
            MapKind.ROADS -> "road=yes"
            MapKind.MAP -> "standard=yes"
        }) + "&file=$fileName"

    companion object {
        const val GEOTIFF_DIR = "geotiff"
    }
}

/**
 * Каталог карт OsmAnd: список регионов с размерами и датами.
 * Тот же источник, что у Android-версии (get_indexes). Кэшируется в [cacheFile] на сутки.
 */
class MapCatalog(private val cacheFile: File) {

    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(20))
        .followRedirects(HttpClient.Redirect.NORMAL)
        // прокси из настроек (системные свойства http(s).proxyHost, см. AppProxy)
        .proxy(java.net.ProxySelector.getDefault())
        .build()

    /** Загружает каталог (из кэша, если он свежий и [refresh] не задан). */
    fun load(refresh: Boolean = false): List<CatalogMap> {
        val fresh = cacheFile.isFile && System.currentTimeMillis() - cacheFile.lastModified() < 24 * 3600_000L
        if (refresh || !fresh) {
            try {
                download()
            } catch (e: Exception) {
                if (!cacheFile.isFile) throw e // без сети — работаем со старым кэшем
            }
        }
        return cacheFile.inputStream().use { parse(GZIPInputStream(it)) }
    }

    private fun download() {
        val req = HttpRequest.newBuilder(URI(INDEX_URL)).timeout(Duration.ofSeconds(60)).GET().build()
        val tmp = File(cacheFile.parentFile, cacheFile.name + ".part")
        cacheFile.parentFile.mkdirs()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofFile(tmp.toPath()))
        check(resp.statusCode() == 200) { "HTTP ${resp.statusCode()}" }
        if (!tmp.renameTo(cacheFile)) {
            tmp.copyTo(cacheFile, overwrite = true)
            tmp.delete()
        }
    }

    companion object {
        const val INDEX_URL = "https://download.osmand.net/get_indexes?gzip=true"

        /** Части света в именах файлов OsmAnd; название для показа — перевод `app_continent_<ключ>`. */
        val CONTINENTS = listOf(
            "europe", "asia", "africa", "northamerica", "centralamerica", "southamerica", "australia-oceania", "antarctica",
        )
        const val WORLD = "world"

        /** Разбирает XML каталога: обычные карты (type="map") и высоты (type="geotiff"). */
        fun parse(input: InputStream): List<CatalogMap> {
            val result = ArrayList<CatalogMap>()
            val handler = object : DefaultHandler() {
                override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) {
                    val kind = when (a.getValue("type")) {
                        "map" -> MapKind.MAP
                        "geotiff" -> MapKind.HEIGHTMAP
                        "srtm_map" -> MapKind.CONTOURS
                        "wikimap" -> MapKind.WIKI
                        "road_map" -> MapKind.ROADS
                        else -> return
                    }
                    if (kind == MapKind.ROADS && !a.getValue("name").orEmpty().endsWith(".road.obf.zip")) return
                    if (kind == MapKind.WIKI && !a.getValue("name").orEmpty().endsWith(".wiki.obf.zip")) return
                    val name = a.getValue("name") ?: return
                    if (kind == MapKind.MAP && !name.endsWith(".obf.zip")) return
                    // изолинии — в метрах (в футах — .srtmf, их не берём)
                    if (kind == MapKind.CONTOURS && !name.endsWith(".srtm.obf.zip")) return
                    if (kind == MapKind.HEIGHTMAP && !name.endsWith(".tif")) return
                    val (title, continent) = describe(name)
                    result += CatalogMap(
                        fileName = name,
                        title = title,
                        continent = continent,
                        sizeBytes = a.getValue("containerSize")?.toLongOrNull() ?: 0,
                        unpackedBytes = a.getValue("contentSize")?.toLongOrNull() ?: 0,
                        date = a.getValue("date") ?: "",
                        timestamp = a.getValue("timestamp")?.toLongOrNull() ?: 0,
                        kind = kind,
                    )
                }
            }
            SAXParserFactory.newInstance().newSAXParser().parse(input, handler)
            return result.sortedWith(compareBy({ continentOrder(it.continent) }, { it.title }))
        }

        private fun continentOrder(c: String) = CONTINENTS.indexOf(c).let { if (it < 0) 99 else it }

        /** «Russia_moscow_asia_2.obf.zip» → («Russia moscow», «asia»); «World_basemap_2…» → («World basemap», «world»). */
        /** Вид файла по имени: «….srtm.obf» — изолинии. */
        fun kindOf(fileName: String): MapKind = when {
            fileName.endsWith(".tif") -> MapKind.HEIGHTMAP
            fileName.contains(".srtm.obf") -> MapKind.CONTOURS
            fileName.contains(".wiki.obf") -> MapKind.WIKI
            fileName.contains(".road.obf") -> MapKind.ROADS
            else -> MapKind.MAP
        }

        /** «Russia_voronezh_asia_2.wiki.obf.zip», «Heightmap_Russia_voronezh_asia.tif» → «russia_voronezh_asia». */
        fun regionKey(fileName: String): String = fileName.removeSuffix(".zip").removeSuffix(".obf")
            .removeSuffix(".srtm").removeSuffix(".wiki").removeSuffix(".road").removeSuffix(".tif")
            .removePrefix("Heightmap_").removeSuffix("_2").lowercase()

        fun describe(fileName: String): Pair<String, String> {
            val base = fileName.removeSuffix(".zip").removeSuffix(".obf").removeSuffix(".srtm").removeSuffix(".wiki").removeSuffix(".road").removeSuffix(".tif")
                .removePrefix("Heightmap_").removeSuffix("_2")
            val parts = base.split('_')
            val last = parts.last().lowercase()
            val continent = last.takeIf { it in CONTINENTS }
            val words = if (continent != null && parts.size > 1) parts.dropLast(1) else parts
            val title = words.joinToString(" ").replaceFirstChar { it.uppercase() }
            return title to (continent ?: WORLD)
        }
    }
}
