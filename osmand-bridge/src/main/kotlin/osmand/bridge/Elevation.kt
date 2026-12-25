package osmand.bridge

import net.osmand.core.jni.GeoTiffCollection
import net.osmand.core.jni.PointI
import net.osmand.core.jni.QListFloat
import net.osmand.core.jni.QListPointI
import net.osmand.core.jni.ZoomLevel
import osmand.bridge.maps.MapFolders
import java.io.File

/**
 * Высота над уровнем моря по файлам высот OsmAnd («Карты рельефа 3D», `Heightmap_*.tif`
 * в папках карт), как `MapRendererContext.calculateHeights` в OsmAnd. Ядро должно быть
 * загружено ([OsmAndCoreRuntime.init]). Вызовы — с одного потока за раз.
 */
class Elevation(cacheDir: File) {
    private val collection = GeoTiffCollection()
    private var dir: File? = null
    private var origins: List<Int> = emptyList()

    init {
        cacheDir.mkdirs()
        collection.setLocalCache(cacheDir.absolutePath)
    }

    /** Папка карт, где искать файлы высот; [force] — перечитать её (появились или удалены файлы). */
    @Synchronized
    fun setDir(d: File, force: Boolean = false) {
        if (d == dir && !force) return
        origins.forEach { collection.remove(it) }
        origins = MapFolders.folders(d).filter { MapFolders.heights(it).isNotEmpty() }.map { collection.addDirectory(it.absolutePath, false) }
        dir = d
    }

    @Synchronized
    fun hasData(): Boolean = collection.hasDataResources()

    /**
     * Высоты в метрах для точек (широта, долгота); null — где данных нет. По одной точке:
     * если у какой-то нет данных, ядро отвечает false на весь список.
     */
    @Synchronized
    fun heights(points: List<Pair<Double, Double>>): List<Float?> = points.map { (lat, lon) ->
        val q = QListPointI().apply { add(PointI(MercatorMath.x31(lon), MercatorMath.y31(lat))) }
        val out = QListFloat()
        if (collection.calculateHeights(ZoomLevel.ZoomLevel14, TILE_SIZE, q, out) && out.size() == 1L)
            out.get(0).takeIf { it.isFinite() && it > NO_DATA } else null
    }

    fun height(lat: Double, lon: Double): Float? = heights(listOf(lat to lon)).first()

    companion object {
        /** Размер тайла высот у отрисовки OsmAnd (elevationDataTileSize). */
        const val TILE_SIZE = 256L
        /** Меньше — «нет данных» (в GeoTIFF OsmAnd пустота — большое отрицательное число). */
        private const val NO_DATA = -1000f
    }
}
