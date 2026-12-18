package osmand.app.places

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import osmand.app.AppPaths
import osmand.bridge.MapPointMarker
import osmand.bridge.MapTrackLine
import osmand.bridge.MercatorMath
import osmand.model.Group
import osmand.model.Point
import osmand.model.PointStatus
import osmand.model.Track
import osmand.model.importer.ImportProgress
import osmand.model.importer.ImportReport
import osmand.model.importer.OsmAndImporter
import osmand.model.store.DataStore
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.hypot

/** Снимок данных для интерфейса (без помеченных удалёнными). */
data class PlacesData(
    val points: List<Point> = emptyList(),
    val groups: List<Group> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val revision: Int = 0,
) {
    val groupById: Map<String, Group> by lazy { groups.associateBy { it.id } }
    fun group(p: Point) = p.groupId?.let { groupById[it] }
}

/** Ход импорта для интерфейса. */
data class ImportState(val done: Int, val total: Int, val current: String, val report: ImportReport? = null, val error: String? = null)

/**
 * «Мои места»: хранилище (git), импорт, правка, вывод на карту. Всё обращение к хранилищу —
 * в одном фоновом потоке; интерфейс видит [data].
 */
class PlacesController(storeDir: File) {
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "places").apply { isDaemon = true } }
    private val ioDispatcher = io.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private var store: DataStore? = null
    private val geometry = TrackGeometry(File(AppPaths.cacheDir, "track-geometry"))

    private val _data = MutableStateFlow(PlacesData())
    val data: StateFlow<PlacesData> = _data

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val _import = MutableStateFlow<ImportState?>(null)
    val import: StateFlow<ImportState?> = _import

    init {
        scope.launch {
            runCatching { store = DataStore.open(storeDir); publish() }
                .onFailure { _error.value = "Хранилище ${storeDir.path}: ${it.message}" }
        }
    }

    val storePath: String = storeDir.absolutePath

    private fun publish() {
        val s = store ?: return
        _data.value = PlacesData(
            points = s.allPoints.filter { !it.deleted },
            groups = s.allGroups.filter { !it.deleted }.sortedBy { it.name.lowercase() },
            tracks = s.allTracks.filter { !it.deleted },
            revision = _data.value.revision + 1,
        )
    }

    fun importFrom(dir: File) {
        if (_import.value?.let { it.report == null && it.error == null } == true) return
        _import.value = ImportState(0, 0, "")
        scope.launch {
            val s = store ?: run { _import.value = ImportState(0, 0, "", error = _error.value ?: "Хранилище не открыто"); return@launch }
            runCatching {
                OsmAndImporter(s).import(dir, ImportProgress { d, t, c -> _import.value = ImportState(d, t, c) })
            }.onSuccess { r ->
                _import.value = ImportState(r.favoritesFiles + r.tracksSeen, r.favoritesFiles + r.tracksSeen, "", report = r)
                publish()
            }.onFailure { _import.value = ImportState(0, 0, "", error = it.message ?: it.toString()) }
        }
    }

    fun dismissImport() { _import.value = null }

    fun savePoint(p: Point, message: String) = scope.launch {
        store?.change(message) { put(p) }; publish()
    }

    fun saveTrack(t: Track, message: String) = scope.launch {
        store?.change(message) { put(t) }; publish()
    }

    fun saveGroup(g: Group, message: String) = scope.launch {
        store?.change(message) { put(g) }; publish()
    }

    // ---------- карта

    /** Точки на карте в порядке номеров маркеров (номер = индекс). */
    @Volatile
    var shownPoints: List<Point> = emptyList()
        private set

    /** Маркеры видимых точек: группа не скрыта, точка не в архиве. */
    fun markers(d: PlacesData, hiddenGroups: Set<String>, sizePx: Int): List<MapPointMarker> {
        val list = d.points.filter { p ->
            p.status != PointStatus.ARCHIVED && (p.groupId == null || p.groupId !in hiddenGroups)
        }
        shownPoints = list
        return list.mapIndexed { i, p ->
            val g = d.group(p)
            val color = MarkerIcons.parseColor(p.color) ?: MarkerIcons.parseColor(g?.color) ?: MarkerIcons.DEFAULT_COLOR
            MapPointMarker(i, p.lat, p.lon, MarkerIcons.marker(p.icon ?: g?.icon, color, p.background ?: g?.background, sizePx))
        }
    }

    /** Линии видимых треков (геометрия читается и упрощается в фоне, с кэшем). */
    suspend fun lines(d: PlacesData, visible: Set<String>, widthPx: Float): List<MapTrackLine> = withContext(Dispatchers.IO) {
        val s = store ?: return@withContext emptyList()
        var id = 0
        d.tracks.filter { it.id in visible }.flatMap { t ->
            val shape = runCatching { geometry.load(s.trackFile(t.id), t.sha256) }.getOrNull() ?: return@flatMap emptyList()
            val color = if (t.kind == osmand.model.TrackKind.PLAN) PLAN_COLOR else TRACK_COLOR
            shape.segments.map { (xs, ys) -> MapTrackLine(id++, xs, ys, color, widthPx) }
        }
    }

    /** Ближайшая показанная точка к месту щелчка в пределах [radiusPx]; [upp] — единиц сетки на пиксель. */
    fun pick(lat: Double, lon: Double, upp: Double, radiusPx: Double): Point? {
        val x = MercatorMath.x31(lon).toDouble()
        val y = MercatorMath.y31(lat).toDouble()
        var best: Point? = null
        var bestD = radiusPx
        for (p in shownPoints) {
            val d = hypot(MercatorMath.x31(p.lon) - x, MercatorMath.y31(p.lat) - y) / upp
            if (d < bestD) { bestD = d; best = p }
        }
        return best
    }

    companion object {
        const val TRACK_COLOR = 0xFFE5397A.toInt()
        const val PLAN_COLOR = 0xFF3D7BE5.toInt()
    }
}
