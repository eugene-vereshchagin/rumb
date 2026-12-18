package osmand.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import osmand.bridge.maps.CatalogMap
import osmand.bridge.maps.MapCatalog
import osmand.bridge.maps.MapDownloader
import osmand.bridge.maps.MapKind
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Установленная карта (.obf в папке карт) или файл высот (.tif в папке geotiff). */
data class InstalledMap(val file: File, val title: String, val continent: String, val sizeBytes: Long, val modified: Long,
                        val kind: MapKind = MapKind.MAP) {
    /** Путь в папке карт, как [CatalogMap.targetPath]. */
    val path: String get() = if (kind == MapKind.HEIGHTMAP) "${CatalogMap.GEOTIFF_DIR}/${file.name}" else file.name
}

sealed interface CatalogState {
    data object Idle : CatalogState
    data object Loading : CatalogState
    data class Loaded(val maps: List<CatalogMap>) : CatalogState
    data class Failed(val message: String) : CatalogState
}

/** Состояние скачивания одной карты. */
data class DownloadState(val progress: Float, val error: String? = null)

/**
 * Управление картами: список установленных, каталог OsmAnd, скачивание и удаление.
 * После изменений в папке просит [onMapsChanged] перечитать карты в ядре.
 */
class MapsManager(mapsDir: File, private val onMapsChanged: () -> Unit) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val catalog = MapCatalog(File(AppPaths.cacheDir, "indexes.xml.gz"))
    private val downloader = MapDownloader()
    private val cancels = HashMap<String, AtomicBoolean>()
    private val jobs = HashMap<String, Job>()

    private val _mapsDir = MutableStateFlow(mapsDir)
    val mapsDir: StateFlow<File> = _mapsDir

    private val _installed = MutableStateFlow<List<InstalledMap>>(emptyList())
    val installed: StateFlow<List<InstalledMap>> = _installed

    private val _catalog = MutableStateFlow<CatalogState>(CatalogState.Idle)
    val catalogState: StateFlow<CatalogState> = _catalog

    private val _downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadState>> = _downloads

    init {
        refreshInstalled()
    }

    /** Папка файлов высот (как `geotiff/` у OsmAnd). */
    val heightmapDir: File get() = File(_mapsDir.value, CatalogMap.GEOTIFF_DIR)

    fun setMapsDir(dir: File) {
        _mapsDir.value = dir
        refreshInstalled()
    }

    fun refreshInstalled() {
        val files = _mapsDir.value.listFiles { f -> f.isFile && f.name.endsWith(".obf") && !f.name.startsWith(".") }
            ?: emptyArray()
        val heights = heightmapDir.listFiles { f -> f.isFile && f.name.endsWith(".tif") && !f.name.startsWith(".") } ?: emptyArray()
        _installed.value = (files.map { f ->
            val (title, continent) = MapCatalog.describe(f.name + ".zip")
            InstalledMap(f, title, continent, f.length(), f.lastModified(), MapCatalog.kindOf(f.name))
        } + heights.map { f ->
            val (title, continent) = MapCatalog.describe(f.name)
            InstalledMap(f, title, continent, f.length(), f.lastModified(), MapKind.HEIGHTMAP)
        }).sortedWith(compareBy({ it.title }, { it.kind }))
    }

    fun loadCatalog(refresh: Boolean = false) {
        if (_catalog.value is CatalogState.Loading) return
        _catalog.value = CatalogState.Loading
        scope.launch {
            _catalog.value = try {
                CatalogState.Loaded(catalog.load(refresh))
            } catch (e: Exception) {
                CatalogState.Failed(e.message ?: e.toString())
            }
        }
    }

    fun download(map: CatalogMap) {
        if (jobs[map.fileName]?.isActive == true) return
        val cancel = AtomicBoolean(false)
        cancels[map.fileName] = cancel
        _downloads.update { it + (map.fileName to DownloadState(0f)) }
        jobs[map.fileName] = scope.launch {
            try {
                var last = 0L
                downloader.download(map, _mapsDir.value, cancel) { p ->
                    val now = System.currentTimeMillis()
                    if (now - last > 100 || p >= 1f) {
                        last = now
                        _downloads.update { it + (map.fileName to DownloadState(p)) }
                    }
                }
                _downloads.update { it - map.fileName }
                refreshInstalled()
                onMapsChanged()
            } catch (_: MapDownloader.Cancelled) {
                _downloads.update { it - map.fileName }
            } catch (e: Exception) {
                _downloads.update { it + (map.fileName to DownloadState(0f, e.message ?: e.toString())) }
            }
        }
    }

    fun cancel(fileName: String) {
        cancels[fileName]?.set(true)
    }

    fun dismissError(fileName: String) = _downloads.update { it - fileName }

    /** Удаляет карту из папки (вызывать после подтверждения пользователя). */
    fun delete(map: InstalledMap) {
        map.file.delete()
        refreshInstalled()
        onMapsChanged()
    }
}
