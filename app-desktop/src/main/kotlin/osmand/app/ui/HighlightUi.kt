package osmand.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import osmand.app.AppSettings
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.places.MarkerIcons
import osmand.app.places.PlacesController
import osmand.app.search.HighlightArea
import osmand.app.search.HighlightHit
import osmand.app.search.HighlightService
import osmand.app.search.HighlightType
import osmand.app.search.HighlightTypes
import osmand.app.search.SearchService
import osmand.app.search.highlightLayout
import osmand.app.search.nearOwn
import osmand.bridge.MapPointMarker
import osmand.bridge.maps.Region
import osmand.model.Point
import osmand.model.gpx.GpxReader
import osmand.model.newId
import java.io.File
import java.time.Instant
import kotlin.math.log2
import kotlin.math.pow

/** «Подсветить места»: что выбрано и что показывать. Живёт до закрытия программы; недавние типы — в настройках. */
class HighlightState {
    /** Выбранные типы и их цвета. */
    var types by mutableStateOf<List<Pair<HighlightType, Int>>>(emptyList())
    /** Страна поиска; null — то, что на экране. */
    var country by mutableStateOf<Region?>(null)
    /** Первый выбор — сразу по стране; дальше — как решил человек. */
    private var areaChosen = false
    /** Прочие значки карты на время подсветки спрятать. */
    var dimOthers by mutableStateOf(true)
    var namedOnly by mutableStateOf(false)
    var name by mutableStateOf("")
    var checked by mutableStateOf<Set<Long>>(emptySet())
    var focus by mutableStateOf<HighlightHit?>(null)
    /** Место с открытой карточкой (фото и описание из Викиданных и Викимапии). */
    var card by mutableStateOf<HighlightHit?>(null)
    /** Повторить запрос к Викиданным. */
    var again by mutableStateOf(0)
    /** Последние добавленные в свои точки — для отмены. */
    var added by mutableStateOf<List<Point>>(emptyList())

    val active get() = types.isNotEmpty()
    fun color(type: String) = types.firstOrNull { it.first.id == type }?.second ?: HighlightTypes.COLORS[0]
    fun has(t: HighlightType) = types.any { it.first.id == t.id }

    fun toggle(t: HighlightType, here: Region?, onRecent: (String) -> Unit) {
        if (has(t)) { types = types.filter { it.first.id != t.id }; if (focus?.type == t.id) focus = null; if (card?.type == t.id) card = null; if (!active) clear(); return }
        if (types.size >= HighlightTypes.MAX) return
        if (!active && !areaChosen) country = here
        types = types + (t to HighlightTypes.COLORS.first { c -> types.none { it.second == c } })
        checked = emptySet()
        onRecent(t.id)
    }

    fun chooseArea(r: Region?) { areaChosen = r == null; country = r; checked = emptySet(); focus = null; card = null }
    fun clear() { types = emptyList(); checked = emptySet(); focus = null; card = null; name = ""; namedOnly = false; added = emptyList() }

    fun visible(all: List<HighlightHit>): List<HighlightHit> {
        val q = name.trim().lowercase()
        return all.filter { (!namedOnly || it.hit.name.isNotBlank()) && (q.isEmpty() || q in it.hit.name.lowercase()) }
    }
}

/** Недавние типы: новый — первым. */
fun AppSettings.withRecentHighlight(id: String) =
    copy(highlightRecent = (listOf(id) + highlightRecent.split(',').filter { it.isNotBlank() && it != id }).take(6).joinToString(","))

private fun HighlightType.title(t: Strings, lang: String) = titleKey?.let { t(it) } ?: SearchService.poiName(lang, id)

private fun country(r: Region): HighlightArea? =
    HighlightArea.of(r.polygons.ifEmpty { r.descendants().flatMap { it.polygons.asSequence() }.toList() })

/** Поиск и рисование: крупные цветные значки с названиями поверх карты. */
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
fun HighlightOnMap(st: HighlightState, svc: HighlightService, map: MapController, files: List<File>, s: AppSettings) {
    val t = LocalStrings.current
    val lang = s.labels.locale.ifEmpty { t.tag }
    val types = st.types.map { it.first }
    LaunchedEffect(types, st.country, files, lang, s.labels.transliterate, s.highlightWikidata, s.highlightWikimapia, s.wikimapiaKey, s.onlineOffline, st.again) {
        if (types.isEmpty()) { svc.clear(); return@LaunchedEffect }
        val c = st.country?.let(::country)
        val wm = s.wikimapiaKey.takeIf { s.highlightWikimapia }
        fun near() = map.camera.value.let { it.lat to it.lon }
        if (c != null) { svc.query(types, c, files, lang, s.labels.transliterate, withWikidata = s.highlightWikidata, offline = s.onlineOffline, wikimapiaKey = wm, near = near()); return@LaunchedEffect }
        map.camera.debounce(400).collect {
            map.visibleArea { b -> if (b != null) svc.query(types, HighlightArea(b.minLat, b.minLon, b.maxLat, b.maxLon), files, lang, s.labels.transliterate, 5000, s.highlightWikidata, s.onlineOffline, wm, near()) }
        }
    }
    val res by svc.state.collectAsState()
    val px = LocalDensity.current.density
    LaunchedEffect(res.hits, st.types, st.namedOnly, st.name, px) {
        val list = st.visible(res.hits)
        svc.shown = list
        // точки — отдельным слоем под крупными значками
        fun show(marks: List<Pair<MapPointMarker, Boolean>>) {
            val (big, small) = marks.partition { it.second }
            map.setLayer("highlight-dots", emptyList(), small.map { it.first }, osmand.bridge.LayerOrder.HIGHLIGHT + 5000)
            map.setLayer("highlight", emptyList(), big.map { it.first }, osmand.bridge.LayerOrder.HIGHLIGHT)
        }
        if (list.isEmpty()) { show(emptyList()); return@LaunchedEffect }
        // раскладка своя у каждого полушага масштаба; при сдвиге карты не меняется
        var last: List<Pair<MapPointMarker, Boolean>>? = null
        map.metersPerPixel.map { Math.round(log2(it.coerceAtLeast(1e-3)) * 2) / 2.0 }.distinctUntilChanged().debounce(150).collect { q ->
            val dots = withContext(Dispatchers.Default) {
                val upp = 2.0.pow(q) / (40075016.68 * Math.cos(Math.toRadians(map.camera.value.lat)).coerceAtLeast(0.05) / 2147483648.0)
                val icon = 32 * px; val text = 13 * px
                highlightLayout(list, upp, icon, text).mapIndexed { i, m ->
                    val h = m.at.hit
                    MapPointMarker(2_000_000 + i, h.lat, h.lon,
                        if (m.big) MarkerIcons.marker(MarkerIcons.poiIcon(h.icon, h.category?.let { "${it}_${h.subtype}" }, h.subtype), st.color(m.at.type), if (m.at.outer) "square" else "circle", icon.toInt(), MarkerIcons.Look.BOLD)
                        else MarkerIcons.pin((13 * px).toInt(), st.color(m.at.type)),
                        h.name.takeIf { m.caption }, text, captionBold = true) to m.big
                }
            }
            if (dots != last) { last = dots; show(dots) }
        }
    }
    LaunchedEffect(st.focus, px) {
        map.setLayer("highlight-focus", emptyList(), listOfNotNull(st.focus?.hit?.let {
            MapPointMarker(1_999_999, it.lat, it.lon, MarkerIcons.ring((52 * px).toInt(), 0xFFFFC400.toInt()))
        }), osmand.bridge.LayerOrder.HIGHLIGHT - 5000)
    }
}

/** Выбор типов: поиск по всем, недавние и частые. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HighlightPicker(st: HighlightState, svc: HighlightService, s: AppSettings, here: Region?, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    var q by remember { mutableStateOf("") }
    val found = remember(q, t.tag) { HighlightTypes.search(q, t.tag, svc.allTypes) }
    fun toggle(h: HighlightType) = st.toggle(h, here) { id -> onChange { it.withRecentHighlight(id) } }
    OutlinedTextField(q, { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        placeholder = { Text(t("app_hl_find"), maxLines = 1, overflow = TextOverflow.Ellipsis) }, leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = if (q.isEmpty()) null else ({ IconButton(onClick = { q = "" }) { Icon(Icons.Filled.Close, t("shared_string_clear")) } }))
    @Composable fun chips(list: List<HighlightType>) = FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (h in list) {
            val on = st.has(h)
            FilterChip(on, onClick = { toggle(h) }, enabled = on || st.types.size < HighlightTypes.MAX, label = { Text(h.title(t, t.tag)) },
                // кружок есть всегда: от выбора кнопки не сдвигаются
                leadingIcon = { Box(Modifier.size(12.dp).background(if (on) Color(st.color(h.id)) else MaterialTheme.colorScheme.outlineVariant, CircleShape)) })
        }
    }
    if (q.trim().length >= 2) {
        if (found.isEmpty()) Text(t("app_nothing_found"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        else chips(found)
        return
    }
    val recent = s.highlightRecent.split(',').filter { it.isNotBlank() }.map { HighlightTypes.of(it) }.filter { it.titleKey == null }
    if (recent.isNotEmpty()) {
        Text(t("app_hl_recent"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
        chips(recent)
    }
    Text(t("app_hl_frequent"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
    chips(HighlightTypes.FREQUENT)
    if (st.types.size >= HighlightTypes.MAX) Text(t("app_hl_max", HighlightTypes.MAX), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp))
}

/** Кнопка у левого края карты и её меню. */
@Composable
fun HighlightButton(st: HighlightState, svc: HighlightService, s: AppSettings, here: Region?, onChange: ((AppSettings) -> AppSettings) -> Unit, onList: () -> Unit) {
    val t = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    val res by svc.state.collectAsState()
    Box {
        Surface(shape = CircleShape, shadowElevation = 3.dp, color = if (st.active || open) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest) {
            Hint(t("app_highlight")) {
                IconButton(onClick = { open = !open }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Highlight, t("app_highlight"), tint = if (st.active) Color(st.types[0].second) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (open) androidx.compose.ui.window.Popup(alignment = Alignment.CenterStart,
            offset = androidx.compose.ui.unit.IntOffset((56 * LocalDensity.current.density).toInt(), 0),
            onDismissRequest = { open = false }, properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
            TrackPopup()
            Surface(Modifier.width(360.dp), shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                Column(Modifier.heightIn(max = 560.dp).padding(vertical = 14.dp)) {
                    Text(t("app_highlight"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 20.dp, bottom = 10.dp))
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { HighlightPicker(st, svc, s, here, onChange) }
                    // строка есть всегда: меню не прыгает под мышью
                    HorizontalDivider(Modifier.padding(top = 8.dp))
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        TextButton(enabled = st.active, onClick = { open = false; onList() }) { Text(t("app_hl_list", if (res.busy) "…" else "${res.hits.size}")) }
                        Spacer(Modifier.weight(1f))
                        TextButton(enabled = st.active, onClick = { st.clear(); open = false }) { Text(t("app_hl_clear")) }
                    }
                }
            }
        }
    }
}

/** Панель: выбранные типы, где искать, список найденного; отмеченные — в свои точки. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HighlightPanel(st: HighlightState, svc: HighlightService, api: osmand.app.search.Wikimapia, map: MapController, places: PlacesController, s: AppSettings, here: Region?,
                   onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val res by svc.state.collectAsState()
    val data by places.data.collectAsState()
    val camera by map.camera.collectAsState()
    val visible = remember(res.hits, st.namedOnly, st.name) { st.visible(res.hits) }
    // расстояние — от центра карты, когда она остановилась; порядок при щелчке по строке не прыгает
    var from by remember { mutableStateOf(camera.lat to camera.lon) }
    LaunchedEffect(res.hits) { from = map.camera.value.let { it.lat to it.lon } }
    val rows = remember(visible, from) {
        visible.map { it to GpxReader.distanceMeters(from.first, from.second, it.hit.lat, it.hit.lon) }.sortedWith(compareBy({ it.first.hit.name.isBlank() }, { it.second }))
    }
    var more by remember { mutableStateOf(!st.active) }
    var folder by remember { mutableStateOf(false) }
    fun name(h: HighlightHit) = h.hit.name.ifBlank { SearchService.poiName(t.tag, h.hit.key) }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f)) {
            item {
                Column {
                    if (st.active) FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((h, c) in st.types) InputChip(true, onClick = { st.toggle(h, here) {} }, label = { Text(h.title(t, t.tag) + " · " + res.hits.count { it.type == h.id }) },
                            leadingIcon = { Box(Modifier.size(12.dp).background(Color(c), CircleShape)) }, trailingIcon = { Icon(Icons.Filled.Close, t("shared_string_remove"), Modifier.size(16.dp)) })
                        TextButton(onClick = { more = !more }) { Text(t(if (more) "app_hl_less" else "app_hl_more")) }
                    }
                    if (more || !st.active) HighlightPicker(st, svc, s, here, onChange)
                }
            }
            if (!st.active) return@LazyColumn
            item {
                Column {
                    SectionDivider()
                    FlowRow(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (r in listOfNotNull(st.country, here).distinctBy { it.id }) FilterChip(st.country?.id == r.id, onClick = { st.chooseArea(r) }, label = { Text(r.name) })
                        FilterChip(st.country == null, onClick = { st.chooseArea(null) }, label = { Text(t("app_hl_screen")) })
                    }
                    SwitchRow(t("app_hl_dim"), checked = st.dimOthers) { st.dimOthers = it }
                    SwitchRow(t("app_hl_named"), checked = st.namedOnly) { st.namedOnly = it }
                    SwitchRow(t("app_hl_wd"), t("app_hl_wd_descr"), checked = s.highlightWikidata) { v -> onChange { it.copy(highlightWikidata = v) } }
                    if (s.highlightWikidata && res.wdFailed && !res.wdBusy) Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(t(if (s.onlineOffline) "app_hl_wd_offline" else "app_hl_wd_failed"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                        if (!s.onlineOffline) TextButton(onClick = { svc.wikidata.retry(); st.again++ }) { Text(t("app_hl_wd_again")) }
                    }
                    SwitchRow(t("app_hl_wm"), t(if (s.wikimapiaKey.isEmpty()) "app_hl_wm_need_key" else "app_hl_wm_descr"), checked = s.highlightWikimapia) { v -> onChange { it.copy(highlightWikimapia = v) } }
                    if (s.highlightWikimapia) {
                        val bad by api.badKey.collectAsState(); val waiting by api.waiting.collectAsState()
                        if (s.wikimapiaKey.isEmpty() || bad) WikimapiaKey(s, api, onChange)
                        else if (res.wmTotal > 0 && (res.wmBusy || res.wmDone < res.wmTotal)) Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            val failed = res.wmFailed && !res.wmBusy
                            Text(t(if (!failed) "app_hl_wm_part" else if (s.onlineOffline) "app_hl_wm_offline" else "app_hl_wm_failed", res.wmDone, res.wmTotal) + if (res.wmBusy && waiting) ". " + t("app_hl_wm_wait") else "", style = MaterialTheme.typography.bodySmall,
                                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            if (!res.wmBusy && !s.onlineOffline) TextButton(onClick = { api.retry(); st.again++ }) { Text(t(if (failed) "app_hl_wd_again" else "app_hl_wm_more")) }
                        }
                    }
                    if (res.busy || res.wdBusy || res.wmBusy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
                    Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(t("app_hl_found", visible.size, visible.count { it.hit.name.isNotBlank() }) + if (res.complete) "" else " " + t("app_hl_cut"),
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(enabled = visible.isNotEmpty(), onClick = {
                            map.showArea(visible.minOf { it.hit.lat }, visible.minOf { it.hit.lon }, visible.maxOf { it.hit.lat }, visible.maxOf { it.hit.lon })
                        }) { Text(t("app_hl_show_all")) }
                    }
                    OutlinedTextField(st.name, { st.name = it }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        placeholder = { Text(t("app_hl_by_name")) }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                        trailingIcon = if (st.name.isEmpty()) null else ({ IconButton(onClick = { st.name = "" }) { Icon(Icons.Filled.Close, t("shared_string_clear")) } }))
                    if (!res.busy && res.hits.isEmpty()) Text(t("app_hl_none"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp))
                }
            }
            items(rows, key = { it.first.hit.id }) { (h, dist) ->
                val own = remember(h, data.revision) { nearOwn(data.points, h.hit.lat, h.hit.lon) }
                Row(Modifier.fillMaxWidth().background(if (st.focus?.hit?.id == h.hit.id) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .clickable { st.focus = h; st.card = h.takeIf { it.wd != null || it.wm != null }; map.showPoint(h.hit.lat, h.hit.lon, 13f) }.padding(start = 6.dp, end = 16.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(h.hit.id in st.checked, onCheckedChange = { v -> st.checked = if (v) st.checked + h.hit.id else st.checked - h.hit.id })
                    Box(Modifier.size(10.dp).background(Color(st.color(h.type)), CircleShape))
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(name(h), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                            color = if (h.hit.name.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                        if (h.onlyWikidata) Text(t("app_hl_wd_only"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (h.onlyWikimapia) Text(t("app_hl_wm_only"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (own) Text(t("app_hl_own"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (h.wd?.image != null) Icon(Icons.Filled.Image, t("app_hl_photo"), Modifier.padding(end = 8.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatLength(t, dist, s.units), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        val picked = rows.map { it.first }.filter { it.hit.id in st.checked }
        if (picked.isNotEmpty() || st.added.isNotEmpty()) {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (picked.isNotEmpty()) {
                    Text(t("app_hl_checked", picked.size), modifier = Modifier.weight(1f))
                    TextButton(onClick = { st.checked = emptySet() }) { Text(t("app_hl_uncheck")) }
                    TextButton(onClick = { folder = true }) { Text(t("app_hl_save")) }
                } else {
                    Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                    Text(t("app_hl_added", st.added.size), modifier = Modifier.weight(1f).padding(start = 8.dp))
                    TextButton(onClick = {
                        places.savePoints(st.added.map { it.copy(deleted = true) }, "Подсветка: отмена добавления (${st.added.size})"); st.added = emptyList()
                    }) { Text(t("shared_string_undo")) }
                }
            }
        }
        if (folder) FolderDialog(t("app_to_group"), data.allGroups.filter { !it.deleted }, data.points.groupingBy { it.groupId }.eachCount(), "",
            onDismiss = { folder = false }) { gid ->
            folder = false
            // где своя точка уже есть — второй не заводим
            val now = Instant.now().toString()
            val list = picked.filter { !nearOwn(data.points, it.hit.lat, it.hit.lon) }.map { h ->
                Point(id = newId(), lat = h.hit.lat, lon = h.hit.lon, name = name(h), groupId = gid, time = now, status = s.newPointStatus,
                    icon = MarkerIcons.poiIcon(h.hit.icon, h.hit.category?.let { "${it}_${h.hit.subtype}" }, h.hit.subtype))
            }
            if (list.isNotEmpty()) places.savePoints(list, "Подсветка: добавлено точек — ${list.size}")
            st.added = list; st.checked = emptySet()
        }
    }
}

/** Карточка места с фото и описанием из Викиданных и Викимапии; [wmInfo] загружает описание Викимапии. */
@Composable
fun HighlightCard(h: HighlightHit, svc: HighlightService, wmInfo: (Long, (osmand.app.search.WmInfo?) -> Unit) -> Unit, lang: String, offline: Boolean,
                  onTarget: () -> Unit, onAddPoint: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val t = LocalStrings.current
    val wd = h.wd; val wm = h.wm
    if (wd == null && wm == null) return
    var photo by remember(h.hit.id) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var loading by remember(h.hit.id) { mutableStateOf(wd?.image != null) }
    var info by remember(wm?.id) { mutableStateOf<osmand.app.search.WmInfo?>(null) }
    var infoDone by remember(wm?.id) { mutableStateOf(wm == null) }
    fun decode(b: ByteArray) = runCatching { org.jetbrains.skia.Image.makeFromEncoded(b).toComposeImageBitmap() }.getOrNull()
    LaunchedEffect(h.hit.id, wd?.q) {
        val i = wd?.image ?: return@LaunchedEffect
        photo = withContext(Dispatchers.IO) { svc.wikidata.photo(i, offline)?.let(::decode) }
        loading = false
    }
    LaunchedEffect(wm?.id) { wm?.let { w -> wmInfo(w.id) { info = it; infoDone = true } } }
    // фото из Викимапии — если в Викиданных снимка нет
    LaunchedEffect(info) {
        val u = info?.photoUrl?.takeIf { wd?.image == null && !offline } ?: return@LaunchedEffect
        loading = true
        photo = withContext(Dispatchers.IO) { osmand.bridge.OnlineTileProvider.fetch(u)?.let(::decode) }
        loading = false
    }
    val type = SearchService.poiName(lang, h.hit.key)
    Surface(modifier.widthIn(max = 400.dp), shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val title = h.hit.name.ifBlank { wd?.name.orEmpty() }.ifBlank { wm?.name.orEmpty() }.ifBlank { type }
            CardTitle(title, onClose)
            Text(type + when { h.onlyWikidata -> " · " + t("app_hl_wd_only"); h.onlyWikimapia -> " · " + t("app_hl_wm_only"); else -> "" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                photo?.let { androidx.compose.foundation.Image(it, null, Modifier.heightIn(max = 260.dp)) }
                if (loading) Text(t("app_hl_photo_loading"), style = MaterialTheme.typography.bodySmall)
                for (n in listOf(wd?.name.orEmpty(), info?.title ?: wm?.name.orEmpty()).distinctBy { it.lowercase() })
                    if (n.isNotBlank() && !n.equals(title, true)) Text(n, style = MaterialTheme.typography.bodyMedium)
                if (wd != null && wd.description.isNotBlank()) Text(wd.description, style = MaterialTheme.typography.bodyMedium)
                // подробности из OSM (часы, сайт, высота) — как в обычном меню места
                for ((k, v) in poiInfo(h.hit.tags, lang)) if (k in listOf("ele", "opening_hours", "phone", "website", "description")) Text(v, style = MaterialTheme.typography.bodySmall)
                if (wm != null) {
                    val d = info?.description.orEmpty()
                    if (d.isNotBlank()) androidx.compose.foundation.text.selection.SelectionContainer { Text(d, style = MaterialTheme.typography.bodyMedium) }
                    else Text(t(if (!infoDone) "app_wikimapia_loading" else if (info == null) "app_wikimapia_failed" else "app_wikimapia_no_descr"), style = MaterialTheme.typography.bodySmall)
                    Text("Wikimapia (CC BY-SA)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            FlowRowButtons {
                wd?.article?.let { a -> TextButton(onClick = { openInBrowser(a) }) { Text(t("app_hl_article")) } }
                if (wd != null && wd.article == null) TextButton(onClick = { openInBrowser(wd.pageUrl) }) { Text(t("app_hl_wd_page")) }
                wd?.imagePage?.let { a -> TextButton(onClick = { openInBrowser(a) }) { Text(t("app_hl_photo_author")) } }
                if (wm != null) TextButton(onClick = { openInBrowser(osmand.app.search.Wikimapia.pageUrl(wm.id, lang)) }) { Text(t("app_hl_wm_page")) }
                TextButton(onClick = onTarget) { Text(t("app_target_set")) }
                TextButton(onClick = onAddPoint) { Text(t("favourites_context_menu_add")) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowButtons(content: @Composable () -> Unit) = FlowRow { content() }
