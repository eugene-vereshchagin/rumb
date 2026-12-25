package osmand.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import osmand.app.AppSettings
import osmand.app.LayerKind
import osmand.app.MapController
import osmand.app.baseMap
import osmand.app.i18n.LocalStrings
import osmand.app.layerCatalog
import osmand.app.offline.OfflineDownload
import osmand.app.offline.TileArea
import osmand.app.places.PlacesController
import osmand.bridge.LayerOrder
import osmand.bridge.MapTrackLine
import java.io.File
import kotlin.math.roundToInt

enum class OfflineArea(val key: String) { SCREEN("app_offline_screen"), OUTLINE("app_offline_outline"), ROUTE("app_offline_route") }

/** «Подложка для телефона»: что выбрано и идущее скачивание (живёт и при закрытой панели). */
class OfflineState {
    var mode by mutableStateOf(OfflineArea.SCREEN)
    var sourceId by mutableStateOf<String?>(null)
    /** Вершины контура — щелчками по карте. */
    var outline by mutableStateOf<List<Pair<Double, Double>>>(emptyList())
    /** Трек; null — построенный маршрут. */
    var trackId by mutableStateOf<String?>(null)
    var widthKm by mutableStateOf(3)
    var zoom by mutableStateOf(14)

    var job by mutableStateOf<OfflineDownload?>(null)
    var progress by mutableStateOf(0)
    /** Чем кончилось: ключ строки и её параметр. */
    var result by mutableStateOf<Pair<String, String>?>(null)
    val drawing: Boolean get() = mode == OfflineArea.OUTLINE && job == null

    fun start(d: OfflineDownload, file: File) {
        job = d; progress = 0; result = null
        kotlin.concurrent.thread(name = "offline-map", isDaemon = true) {
            val r = runCatching { d.run() }
            r.exceptionOrNull()?.let { osmand.model.log.Log.w("maps", "карта на телефон: $it") }
            result = when {
                r.isFailure -> "app_offline_failed" to (r.exceptionOrNull()?.message ?: "")
                r.getOrThrow() -> "app_offline_done" to file.path
                else -> "app_offline_stopped" to ""
            }
            job = null
        }
    }
}

private const val AREA_COLOR = 0xFFFF6D00.toInt()

/** Скачать кусок онлайн-карты в файл для OsmAnd на телефоне: что, где, насколько подробно. */
@Composable
fun OfflinePanel(st: OfflineState, route: RoutePlanState, s: AppSettings, map: MapController, places: PlacesController) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val data by places.data.collectAsState()
    val maps = s.layerCatalog().filter { it.kind == LayerKind.BASE && it.offlineTiles > 0 }
    val src = maps.firstOrNull { it.id == (st.sourceId ?: s.baseMap()?.id) } ?: maps.first()
    val maxZoom = src.tiles!!.maxZoom
    val zoom = st.zoom.coerceIn(MIN_ZOOM, maxZoom)
    var area by remember { mutableStateOf<TileArea?>(null) }
    var count by remember { mutableStateOf<Int?>(null) }
    val running = st.job

    // область: экран — за картой, контур — по щелчкам, полоса — вдоль маршрута или трека
    val routeLine = if (st.trackId == null) route.line() else null
    LaunchedEffect(st.mode, st.outline, st.trackId, routeLine, st.widthKm, running == null) {
        if (running != null) return@LaunchedEffect
        when (st.mode) {
            OfflineArea.SCREEN -> map.camera.collectLatest {
                delay(400)
                map.visibleArea { b -> if (st.mode == OfflineArea.SCREEN) area = b?.let { TileArea.rect(it.minLat, it.minLon, it.maxLat, it.maxLon) } }
            }
            OfflineArea.OUTLINE -> area = TileArea.polygon(st.outline)
            OfflineArea.ROUTE -> {
                area = null
                val line = routeLine ?: st.trackId?.let { places.profile(it) }?.let { p -> p.lat.indices.map { p.lat[it] to p.lon[it] } }.orEmpty()
                delay(200)
                area = TileArea.corridor(line, st.widthKm * 1000.0)
            }
        }
    }
    LaunchedEffect(area, zoom, src.id) {
        count = null
        val a = area
        val lines = if (a == null) emptyList() else withContext(Dispatchers.Default) {
            count = a.count(1..zoom, src.offlineTiles)
            a.border(zoom).mapIndexed { i, (xs, ys) -> MapTrackLine(820000 + i, xs, ys, AREA_COLOR, 2.5f * density) }
        }
        val dots = if (st.mode != OfflineArea.OUTLINE) emptyList() else st.outline.zipWithNext()
        map.setLayer("offline-area", lines + if (a != null) emptyList() else dots.mapIndexed { i, (p, q) ->
            MapTrackLine(819000 + i, intArrayOf(osmand.bridge.MercatorMath.x31(p.second), osmand.bridge.MercatorMath.x31(q.second)),
                intArrayOf(osmand.bridge.MercatorMath.y31(p.first), osmand.bridge.MercatorMath.y31(q.first)), AREA_COLOR, 2.5f * density)
        }, emptyList(), LayerOrder.SELECTED_TRACK + 1000)
    }
    // первая вершина контура — ещё не линия: показать точками
    LaunchedEffect(st.outline, st.mode) {
        map.setLayer("offline-dots", emptyList(), if (st.mode != OfflineArea.OUTLINE) emptyList() else st.outline.mapIndexed { i, (la, lo) ->
            osmand.bridge.MapPointMarker(971000 + i, la, lo, osmand.app.places.MarkerIcons.measureDot((13 * density).toInt(), AREA_COLOR))
        }, LayerOrder.CIRCLES)
    }
    DisposableEffect(Unit) { onDispose { for (k in listOf("offline-area", "offline-dots")) map.setLayer(k, emptyList(), emptyList(), LayerOrder.CIRCLES) } }
    LaunchedEffect(running) { while (running != null) { st.progress = running.done.get(); delay(500) } }

    @Composable
    fun Note(text: String, error: Boolean = false) = Text(text, Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Note(t("app_offline_descr"))
        if (running != null) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(t("app_offline_progress", st.progress, running.total))
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator({ st.progress.toFloat() / running.total.coerceAtLeast(1) }, Modifier.fillMaxWidth())
                TextButton(onClick = { running.stopped = true }) { Text(t("app_offline_stop")) }
            }
            Note(t("app_offline_running"))
            return@Column
        }
        ChoiceRow(t("app_offline_map"), maps.map { Choice(it.id, it.title(t), it.descrKey?.let { k -> t(k) }) }, src.id) { st.sourceId = it }
        Note(t("app_offline_why"))
        ChoiceRow(t("app_offline_where"), OfflineArea.entries.map { Choice(it, t(it.key)) }, st.mode) { st.mode = it }
        when (st.mode) {
            OfflineArea.SCREEN -> Note(t("app_offline_screen_hint"))
            OfflineArea.OUTLINE -> {
                Note(t("app_offline_outline_hint"))
                Row(Modifier.padding(start = 8.dp)) {
                    TextButton(enabled = st.outline.isNotEmpty(), onClick = { st.outline = st.outline.dropLast(1) }) { Text(t("shared_string_undo")) }
                    TextButton(enabled = st.outline.isNotEmpty(), onClick = { st.outline = emptyList() }) { Text(t("shared_string_clear")) }
                }
            }
            OfflineArea.ROUTE -> {
                val tracks = remember(data) { data.tracks.sortedBy { it.name.lowercase() } }
                ChoiceRow<String?>(t("app_offline_line"), listOf(Choice<String?>(null, t("app_offline_line_route"), t("app_offline_line_route_descr"))) +
                    tracks.map { Choice<String?>(it.id, it.name, it.folder.ifEmpty { null }) }, st.trackId) { st.trackId = it }
                Text(t("app_offline_width", st.widthKm), Modifier.padding(start = 20.dp, top = 8.dp))
                Slider(st.widthKm.toFloat(), { st.widthKm = it.roundToInt() }, valueRange = 1f..20f, modifier = Modifier.padding(horizontal = 20.dp).height(32.dp))
            }
        }
        val lat = map.camera.collectAsState().value.lat
        val m = TileArea.metersPerPixel(lat, zoom)
        Text(t("app_offline_zoom", zoom, if (m >= 10) "%.0f".format(t.locale, m) else "%.1f".format(t.locale, m)), Modifier.padding(start = 20.dp, top = 12.dp))
        Slider(zoom.toFloat(), { st.zoom = it.roundToInt() }, valueRange = MIN_ZOOM.toFloat()..maxZoom.toFloat(), steps = maxZoom - MIN_ZOOM - 1,
            modifier = Modifier.padding(horizontal = 20.dp).height(32.dp))
        val n = count
        val tooMany = n != null && n > src.offlineTiles
        when {
            area == null -> Note(t("app_offline_no_area"))
            n == null -> Note("…")
            tooMany -> Note(t("app_offline_too_many", src.offlineTiles), error = true)
            else -> Note(t("app_offline_count", n, t.formatSize(n * TILE_BYTES), (n * src.offlinePauseMs / 60000).coerceAtLeast(1)))
        }
        Button(enabled = area != null && n != null && !tooMany, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp), onClick = {
            val a = area ?: return@Button
            scope.launch {
                // точку в имени OsmAnd считает разделителем
                val name = safeFileName(src.title(t)).replace('.', '_') + " z$zoom"
                val path = SystemDialogs.saveFile(t("app_offline_save"), "$name.sqlitedb", "*.sqlitedb") ?: return@launch
                val file = File(if (path.endsWith(".sqlitedb")) path else "$path.sqlitedb")
                st.start(withContext(Dispatchers.Default) { OfflineDownload(src.tiles, a, 1..zoom, file.nameWithoutExtension, file, src.offlinePauseMs) }, file)
            }
        }) { Text(t("app_offline_start")) }
        st.result?.let { (k, v) -> Note(t(k, v), error = k == "app_offline_failed") }
        Spacer(Modifier.height(24.dp))
    }
}

private const val MIN_ZOOM = 8
/** Средний вес картинки — для оценки размера файла. */
private const val TILE_BYTES = 20_000L
