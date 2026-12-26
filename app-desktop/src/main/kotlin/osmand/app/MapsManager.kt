package osmand.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import osmand.bridge.maps.CatalogMap
import osmand.bridge.maps.MapCatalog
import osmand.bridge.maps.MapDownloader
import osmand.bridge.maps.MapFolders
import osmand.bridge.maps.MapKind
import osmand.bridge.maps.Region
import osmand.bridge.maps.Regions
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Установленный файл карты: .obf или высоты (.tif) в папке [folder] папки карт. */
data class InstalledMap(val file: File, val title: String, val continent: String, val sizeBytes: Long, val modified: Long,
                        val kind: MapKind = MapKind.MAP,
                        /** Папка карты: её и выключают (см. [MapFolders]). */
                        val folder: String = "",
                        /** Не из каталога OsmAnd: своя карта, включается на странице «Что на карте». */
                        val own: Boolean = false) {
    /** Для сверки с [CatalogMap.targetPath]: папку могли переименовать, поэтому — по имени файла. */
    val path: String get() = "${MapFolders.nameFor(file.name)}/${file.name}"
}

/** Насколько подробно качать регион: готовые наборы видов файлов. */
enum class DetailLevel(val key: String, val kinds: Set<MapKind>) {
    ROADS("app_detail_roads", setOf(MapKind.ROADS)),
    MAP("app_detail_map", setOf(MapKind.MAP)),
    WIKI("app_detail_wiki", setOf(MapKind.MAP, MapKind.WIKI)),
    MOUNTAINS("app_detail_mountains", setOf(MapKind.MAP, MapKind.CONTOURS, MapKind.HEIGHTMAP)),
    ALL("app_detail_all", setOf(MapKind.MAP, MapKind.WIKI, MapKind.CONTOURS, MapKind.HEIGHTMAP));

    companion object {
        fun of(kinds: Set<MapKind>) = entries.firstOrNull { it.kinds == kinds }
    }
}

sealed interface CatalogState {
    data object Idle : CatalogState
    data object Loading : CatalogState
    data class Loaded(val maps: List<CatalogMap>) : CatalogState
    data class Failed(val message: String) : CatalogState
}

/** Состояние скачивания одной карты; [queued] — ждёт очереди. */
data class DownloadState(val progress: Float, val error: String? = null, val queued: Boolean = false)

/**
 * Управление картами: список установленных, каталог OsmAnd, скачивание и удаление.
 * После изменений в папке просит [onMapsChanged] перечитать карты в ядре.
 */
class MapsManager(mapsDir: File, private val onMapsChanged: (Set<MapKind>) -> Unit) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val catalog = MapCatalog(File(AppPaths.cacheDir, "indexes.xml.gz"))
    private val downloader = MapDownloader()
    private val cancels = HashMap<String, AtomicBoolean>()
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    private val _mapsDir = MutableStateFlow(mapsDir)
    val mapsDir: StateFlow<File> = _mapsDir

    private val _installed = MutableStateFlow<List<InstalledMap>>(emptyList())
    val installed: StateFlow<List<InstalledMap>> = _installed

    private val off = MutableStateFlow<Set<String>>(emptySet())
    /** Установленные без выключенных — по ним идут поиск, маршруты и Википедия. */
    val active: StateFlow<List<InstalledMap>> = kotlinx.coroutines.flow.combine(_installed, off) { l, o -> l.filter { it.folder !in o } }
        .stateIn(scope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())

    fun setOff(names: Set<String>) { off.value = names }

    private val _catalog = MutableStateFlow<CatalogState>(CatalogState.Idle)
    val catalogState: StateFlow<CatalogState> = _catalog

    private val _downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadState>> = _downloads

    // не больше двух скачиваний сразу, остальные ждут
    private val queue = Semaphore(2)

    private val _regions = MutableStateFlow<Regions?>(null)
    /** Дерево регионов OsmAnd (названия на языке интерфейса). */
    val regions: StateFlow<Regions?> = _regions
    private var regionsLang: String? = null

    /** Что входит в «Скачать всё» (по умолчанию — всё, кроме облегчённой карты дорог). */
    val bundleKinds = MutableStateFlow(DetailLevel.ALL.kinds)

    /** Регионы, задетые выделением на карте; null — выделения нет. */
    val selection = MutableStateFlow<List<Region>?>(null)

    init {
        refreshInstalled()
    }

    fun loadRegions(lang: String) {
        if (regionsLang == lang) return
        regionsLang = lang
        scope.launch {
            _regions.value = runCatching { Regions.load(AppPaths.cacheDir, lang) }
                .onFailure { osmand.model.log.Log.e("maps", "регионы не загружены", it) }.getOrNull()
            refreshInstalled()
        }
    }

    /** Файлы каталога по региону и виду. */
    fun filesByRegion(maps: List<CatalogMap>): Map<String, Map<MapKind, CatalogMap>> =
        maps.groupBy { it.regionKey }.mapValues { (_, l) -> l.associateBy { it.kind } }

    /**
     * «Всё» для региона: его файлы выбранных видов; чего нет у самого региона (Википедия у
     * областей России — по федеральному округу) — берётся у ближайшего старшего региона.
     * Регион без своей карты (Россия, Канада) — набор всех его частей.
     */
    fun bundle(r: Region, files: Map<String, Map<MapKind, CatalogMap>>, kinds: Set<MapKind> = bundleKinds.value): List<CatalogMap> {
        val own = r.downloadName?.let { files[it] }
        if (own?.get(MapKind.MAP) == null) return r.children.flatMap { bundle(it, files, kinds) }.distinct()
        val have = _installed.value.map { it.path }.toSet()
        return kinds.sorted().mapNotNull { k ->
            // облегчённая карта не нужна, если полная уже есть
            if (k == MapKind.ROADS && own[MapKind.MAP]?.targetPath in have) return@mapNotNull own[MapKind.MAP]
            own[k] ?: if (k == MapKind.MAP || k == MapKind.ROADS) null
            else generateSequence(r.parent) { it.parent }.firstNotNullOfOrNull { a -> a.downloadName?.let { files[it]?.get(k) } }
        }
    }

    /** Выделение на карте: самые мелкие регионы со своими картами, которые оно задевает. */
    fun selectArea(latMin: Double, lonMin: Double, latMax: Double, lonMax: Double, maps: List<CatalogMap>) {
        val reg = _regions.value ?: return
        val files = filesByRegion(maps)
        val hit = reg.intersecting(latMin, lonMin, latMax, lonMax).filter { r -> r.downloadName?.let { files[it]?.get(MapKind.MAP) } != null }
        val set = hit.toSet()
        selection.value = hit.filter { r -> r.descendants().none { it in set } }.sortedBy { it.name }
    }

    /** Страна в центре карты. */
    val currentCountry = MutableStateFlow<Region?>(null)
    /** Страна, занимающая бо́льшую часть экрана (для языка подписей по стране). */
    val labelCountry = MutableStateFlow<Region?>(null)
    /** Путь регионов этой страны на экране, от мелкого к крупному (id). */
    val labelChain = MutableStateFlow<List<String>>(emptyList())

    fun updateCenter(lat: Double, lon: Double) {
        val reg = _regions.value ?: return
        currentCountry.value = reg.countryAt(lat, lon)
    }

    fun updateLabels(screen: List<ScreenSample>) {
        val reg = _regions.value ?: return
        val byRegion = HashMap<Region, Double>()
        for (p in screen) reg.at(p.lat, p.lon).firstOrNull()?.let { byRegion.merge(it, p.weight, Double::plus) }
        val byCountry = byRegion.entries.groupBy { reg.country(it.key) }
        val id = pickLabelCountry(byCountry.entries.associate { (c, l) -> c.id to l.sumOf { it.value } }, labelCountry.value?.id)
        val won = byCountry.entries.firstOrNull { it.key.id == id }
        if (id != labelCountry.value?.id) osmand.model.log.Log.i("map", "подписи: ${labelCountry.value?.id} → $id, на экране " + byCountry.entries.joinToString { (c, l) -> "${c.id} %.1f".format(java.util.Locale.ROOT, l.sumOf { it.value }) })
        labelCountry.value = won?.key
        labelChain.value = won?.value?.maxByOrNull { it.value }?.key?.let { (it.ancestors + it).reversed().map { x -> x.id } } ?: emptyList()
    }

    /**
     * Регионы, где лежат места [locs] (мои точки и треки): самый мелкий регион с картой у
     * каждого места. Уже скачанные тоже попадают в выбор — у них просто нечего качать.
     */
    fun selectPlaces(locs: List<Pair<Double, Double>>, maps: List<CatalogMap>): Int {
        val reg = _regions.value ?: return 0
        val files = filesByRegion(maps)
        val hit = LinkedHashSet<Region>()
        for ((la, lo) in locs) reg.at(la, lo).firstOrNull { r -> r.downloadName?.let { files[it]?.get(MapKind.MAP) } != null }?.let(hit::add)
        selection.value = hit.filter { r -> r.descendants().none { it in hit } }.sortedBy { it.name }
        return hit.size
    }

    /**
     * Регионы со скачанной картой для заливки: зелёные — свежие, оранжевые — вышло обновление
     * (цвета как в OsmAnd: map_region_downloaded_fill / map_region_outdated_fill).
     */
    fun downloadedRegionPolygons(): List<Pair<FloatArray, Int>> {
        val reg = _regions.value ?: return emptyList()
        val remote = (_catalog.value as? CatalogState.Loaded)?.maps?.associateBy { it.targetPath } ?: emptyMap()
        return _installed.value.filter { it.kind == MapKind.MAP || it.kind == MapKind.ROADS }.flatMap { m ->
            val r = reg.byDownloadName(MapCatalog.regionKey(m.file.name)) ?: return@flatMap emptyList()
            val outdated = remote[m.path]?.let { it.timestamp - m.modified > 24 * 3600_000L } == true
            r.polygons.map { it to if (outdated) 0x66FF8800 else 0x66339944 }
        }
    }

    /** Скачать всё из списка, чего ещё нет и что не качается. */
    fun downloadAll(list: List<CatalogMap>) {
        val have = _installed.value.map { it.path }.toSet()
        list.filter { it.targetPath !in have }.forEach(::download)
    }

    fun setMapsDir(dir: File) {
        tidyMaps(dir)
        _mapsDir.value = dir
        refreshInstalled()
    }

    fun refreshInstalled() {
        val dir = _mapsDir.value
        val reg = _regions.value
        // карта — своя, если ни один её файл не из каталога; пока дерево регионов не загружено, не отличить; карты мира в дереве нет
        fun known(f: File) = f.name.startsWith("World_") || reg?.byDownloadName(MapCatalog.regionKey(f.name)) != null
        _installed.value = MapFolders.folders(dir).flatMap { folder ->
            val files = MapFolders.obfs(folder) + MapFolders.heights(folder)
            val own = reg != null && folder != dir && files.none(::known)
            files.map { f ->
                val (fallback, continent) = MapCatalog.describe(f.name)
                // название — из дерева регионов («Воронежская область»), иначе по имени файла; у своей карты — имя папки
                val title = if (own) folder.name.replace('_', ' ') else reg?.byDownloadName(MapCatalog.regionKey(f.name))?.name ?: fallback
                InstalledMap(f, title, continent, f.length(), f.lastModified(), MapCatalog.kindOf(f.name), MapFolders.nameOf(f, dir), own)
            }
        }.sortedWith(compareBy({ it.title }, { it.folder }, { it.kind }, { it.file.name }))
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
        _downloads.update { it + (map.fileName to DownloadState(0f, queued = true)) }
        jobs[map.fileName] = scope.launch {
            try {
              queue.withPermit {
                if (cancel.get()) throw MapDownloader.Cancelled()
                _downloads.update { it + (map.fileName to DownloadState(0f)) }
                var last = 0L
                // обновление — на место старого файла, даже если папку переименовали
                val dir = _mapsDir.value
                val target = _installed.value.firstOrNull { it.path == map.targetPath }?.file ?: File(dir, map.targetPath)
                downloader.download(map, dir, cancel, target) { p ->
                    val now = System.currentTimeMillis()
                    if (now - last > 100 || p >= 1f) {
                        last = now
                        _downloads.update { it + (map.fileName to DownloadState(p)) }
                    }
                }
                _downloads.update { it - map.fileName }
                refreshInstalled()
                changed(map.kind)
              }
            } catch (_: MapDownloader.Cancelled) {
                _downloads.update { it - map.fileName }
            } catch (e: Exception) {
                _downloads.update { it + (map.fileName to DownloadState(0f, e.message ?: e.toString())) }
            } finally {
                // последний из очереди (отменён или с ошибкой) — показать накопленное
                if (jobs.values.count { it.isActive } <= 1) flushChanges()
            }
        }
    }

    // Перечитывать карты в ядре после каждого файла — карта мигает при «Скачать всё».
    // Копим и перечитываем, когда очередь опустела, а при долгой очереди — не чаще раза в 2 минуты.
    private val pendingKinds = HashSet<MapKind>()
    private var lastFlush = System.currentTimeMillis()

    @Synchronized
    private fun changed(kind: MapKind) {
        pendingKinds += kind
        val busy = jobs.values.count { it.isActive } > 1 // сам этот файл ещё считается активным
        if (busy && System.currentTimeMillis() - lastFlush < 120_000) return
        flushChanges()
    }

    @Synchronized
    private fun flushChanges() {
        if (pendingKinds.isEmpty()) return
        val k = pendingKinds.toSet()
        pendingKinds.clear()
        lastFlush = System.currentTimeMillis()
        onMapsChanged(k)
    }

    fun cancel(fileName: String) {
        cancels[fileName]?.set(true)
    }

    fun dismissError(fileName: String) = _downloads.update { it - fileName }

    /** Удаляет карту из папки (вызывать после подтверждения пользователя). */
    fun delete(map: InstalledMap) {
        map.file.delete()
        // пустую папку карты — тоже; если в ней остался стиль или что-то ещё, она останется
        map.file.parentFile.takeIf { it != _mapsDir.value }?.delete()
        refreshInstalled()
        onMapsChanged(setOf(map.kind))
    }
}

/** Разложить карты по папкам (до того, как их откроет ядро). */
fun tidyMaps(dir: File) {
    runCatching { MapFolders.tidy(dir) }.onSuccess { if (it > 0) osmand.model.log.Log.i("maps", "разложено по папкам: файлов $it") }
        .onFailure { osmand.model.log.Log.w("maps", "карты не разложены по папкам: $it") }
}
