package osmand.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import osmand.bridge.Elevation
import java.io.File

/**
 * Высота точки над уровнем моря по скачанным файлам высот OsmAnd (папка `geotiff` в папке
 * карт). Запросы — в одном фоновом потоке, ядро должно быть уже запущено.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ElevationService(heightmapDir: File) {
    private val io = Dispatchers.IO.limitedParallelism(1)
    @Volatile private var dir = heightmapDir
    private val elevation: Elevation? by lazy {
        runCatching { Elevation(File(AppPaths.cacheDir, "geotiff")).apply { setDir(dir) } }
            .onFailure { osmand.model.log.Log.w("elevation", "высоты недоступны: $it") }.getOrNull()
    }

    /** Папка файлов высот сменилась или в ней что-то скачали/удалили. */
    suspend fun setDir(d: File) = withContext(io) {
        dir = d
        elevation?.setDir(d, force = true)
    }

    /** Высоты точек (широта, долгота); null — где нет данных. */
    suspend fun heights(points: List<Pair<Double, Double>>): List<Float?> = withContext(io) {
        runCatching { elevation?.heights(points) }.getOrNull() ?: points.map { null }
    }

    /** Высота в метрах; null — нет файла высот для этого места (или ядро не запущено). */
    suspend fun height(lat: Double, lon: Double): Float? = withContext(io) {
        runCatching { elevation?.height(lat, lon) }.getOrNull()
    }
}
