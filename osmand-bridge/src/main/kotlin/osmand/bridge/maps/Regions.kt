package osmand.bridge.maps

import net.osmand.PlatformUtil
import net.osmand.map.OsmandRegions
import net.osmand.map.WorldRegion
import net.osmand.util.MapUtils
import java.io.File

/** Регион из дерева OsmAnd: мир → часть света → страна → область… */
class Region(
    /** Ключ региона, например `russia_voronezh_asia`; у частей света и стран без своего файла — id OsmAnd. */
    val id: String,
    /** Имя для скачивания (как в именах файлов каталога, строчными); null — у региона нет своих файлов. */
    val downloadName: String?,
    /** Название на языке интерфейса: «Воронежская область». */
    val name: String,
    /** Все имена (русское, английское, местное…) строчными — для поиска. */
    val searchText: String,
    /** Границы: многоугольники, широта и долгота парами. */
    val polygons: List<FloatArray> = emptyList(),
) {
    var parent: Region? = null
        internal set
    val children = ArrayList<Region>()

    /** Путь от части света: «Россия › Центральный федеральный округ». */
    val ancestors: List<Region> get() = generateSequence(parent) { it.parent }.toList().reversed().drop(1)

    fun descendants(): Sequence<Region> = children.asSequence().flatMap { sequenceOf(it) + it.descendants() }
    override fun toString() = name
}

/**
 * Дерево регионов OsmAnd (`regions.ocbf` из OsmAnd-java): названия на нужном языке, вложенность
 * и границы. По нему — каталог по областям и «что попало в выделенную область».
 */
class Regions private constructor(internal val osm: OsmandRegions, val world: Region, private val byDownload: Map<String, Region>) {

    fun byDownloadName(name: String): Region? = byDownload[name.lowercase()]

    /** Регионы (с файлами), чьи границы задевает прямоугольник. */
    @Synchronized
    fun intersecting(latMin: Double, lonMin: Double, latMax: Double, lonMax: Double): List<Region> {
        val lx = MapUtils.get31TileNumberX(lonMin); val rx = MapUtils.get31TileNumberX(lonMax)
        val ty = MapUtils.get31TileNumberY(latMax); val by = MapUtils.get31TileNumberY(latMin)
        return osm.query(lx, rx, ty, by, false)
            .filter { OsmandRegions.intersect(it, lx, ty, rx, by) }
            .mapNotNull { osm.getDownloadName(it)?.let(::byDownloadName) }
            .distinct()
    }

    /** Регионы в точке — от мелкого к крупному. */
    fun at(lat: Double, lon: Double): List<Region> {
        val d = 1e-4
        return intersecting(lat - d, lon - d, lat + d, lon + d).sortedByDescending { it.ancestors.size }
    }

    /** Страна региона: верхний регион пути, не часть света (Россия — сама по себе, как в OsmAnd). */
    fun country(r: Region): Region {
        val chain = r.ancestors + r
        val top = chain.first()
        return if (top.id in MapCatalog.CONTINENTS && chain.size > 1) chain[1] else top
    }

    /** Все страны (без частей света). */
    fun countries(): List<Region> = world.children.flatMap { if (it.id in MapCatalog.CONTINENTS) it.children else listOf(it) }
        .filter { !it.id.endsWith("-all") } // «australia-oceania-all» — набор карт, не страна

    /** Страна в точке или null (море, нет границ). */
    fun countryAt(lat: Double, lon: Double): Region? = at(lat, lon).firstOrNull()?.let(::country)

    fun byId(id: String): Region? = (sequenceOf(world) + world.descendants()).firstOrNull { it.id == id }

    companion object {
        /** Названия, которых нет в regions.ocbf: язык → id → название. */
        private val NAMES = mapOf("ru" to mapOf("russia" to "Россия"))

        private var shared = false

        /**
         * Поиск и маршруты OsmAnd-java берут регионы сами, а если их не дать — пишут `regions.ocbf` в текущую
         * папку, куда писать может быть нельзя. Вызывать до первого поиска.
         */
        @Synchronized
        fun ensureShared(cacheDir: File, lang: String) {
            if (!shared) load(cacheDir, lang)
        }

        /** Читает файл регионов из OsmAnd-java (копия — в [cacheDir]); [lang] — язык названий. */
        @Synchronized
        fun load(cacheDir: File, lang: String): Regions {
            val file = File(cacheDir, "regions.ocbf")
            val res = OsmandRegions::class.java.getResource("/net/osmand/map/regions.ocbf") ?: error("нет regions.ocbf")
            val size = res.openConnection().contentLengthLong
            if (!file.isFile || file.length() != size) {
                cacheDir.mkdirs()
                val tmp = File(cacheDir, "regions.ocbf.part")
                res.openStream().use { i -> tmp.outputStream().use { i.copyTo(it) } }
                check(tmp.renameTo(file) || run { tmp.copyTo(file, true); tmp.delete() }) { "regions.ocbf" }
            }
            val osm = OsmandRegions(true)
            osm.setLocale(lang)
            osm.prepareFile(file.absolutePath)
            PlatformUtil.setOsmandRegions(osm)
            shared = true
            val byDownload = HashMap<String, Region>()
            fun conv(w: WorldRegion, parent: Region?): Region {
                val dn = w.regionDownloadNameLC
                val id = dn ?: w.regionId.lowercase()
                // у России в regions.ocbf нет русского названия
                val name = NAMES[lang]?.get(id) ?: w.localeName
                val r = Region(id, dn, name, (w.regionSearchText ?: "") + " " + name.lowercase(),
                    if (w.hasBoundaries()) w.polygons else emptyList())
                r.parent = parent
                if (dn != null) byDownload[dn] = r
                w.subregions.forEach { r.children += conv(it, r) }
                return r
            }
            val world = conv(osm.worldRegion, null)
            return Regions(osm, world, byDownload)
        }
    }
}
