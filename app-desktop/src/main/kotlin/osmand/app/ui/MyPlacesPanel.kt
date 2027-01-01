package osmand.app.ui

import osmand.model.tags.TagFilter
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.OpenWith

import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import osmand.app.withTracksShown
import osmand.app.withFoldersShown
import osmand.app.GeoBounds
import kotlin.coroutines.resume
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.EmojiSymbols
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.LengthUnits
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.i18n.tr
import osmand.app.places.MarkerIcons
import osmand.app.places.PlacesController
import osmand.app.places.PlacesData
import osmand.app.places.Translit
import osmand.model.shape
import osmand.model.Point
import osmand.model.newId
import osmand.model.PointStatus
import osmand.model.withStatus
import osmand.model.Track
import osmand.model.TrackKind
import osmand.model.TrackStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Фильтр треков по виду и статусу. */
enum class TrackFilter { RECORDED, PLAN, PLAN_DONE, NEEDS_SCOUTING }

/** Порядок в списках — и внутри папок, и сплошным списком. */
enum class PlaceSort(val key: String) { NAME("app_sort_name"), DATE("app_sort_by_date"), LENGTH("app_sort_length"), DURATION("app_sort_duration"), NEAR("app_sort_near") }

internal fun sortPoints(l: List<Point>, by: PlaceSort, from: Pair<Double, Double>): List<Point> = when (by) {
    PlaceSort.DATE -> l.sortedByDescending { it.time ?: "" }
    PlaceSort.NEAR -> l.sortedBy { osmand.model.gpx.GpxReader.distanceMeters(from.first, from.second, it.lat, it.lon) }
    else -> l.sortedBy { it.name.lowercase() }
}

internal fun sortTracks(l: List<Track>, by: PlaceSort): List<Track> = when (by) {
    PlaceSort.DATE -> l.sortedByDescending { it.stats.start ?: it.stats.end ?: "" }
    PlaceSort.LENGTH -> l.sortedByDescending { it.stats.lengthMeters }
    PlaceSort.DURATION -> l.sortedByDescending { tr ->
        runCatching { java.time.Duration.between(Instant.parse(tr.stats.start), Instant.parse(tr.stats.end)).seconds }.getOrDefault(-1L)
    }
    else -> l.sortedBy { it.name.lowercase() }
}

/** Что выбрано в «Моих местах» (и щелчком по карте). Фильтры общие для обеих вкладок, кроме статуса. */
class PlacesSelection {
    /** Отмеченные в списке точки — для действий над всеми сразу. */
    var checked by mutableStateOf<Set<String>>(emptySet())
    /** Отмеченные треки. */
    var checkedTracks by mutableStateOf<Set<String>>(emptySet())
    /** Точка или трек, показанные на карте щелчком по строке списка (без карточки). */
    var focus by mutableStateOf<String?>(null)
    /** Что отменит кнопка под списком. */
    var undo by mutableStateOf<ListUndo?>(null)
    /** Прокрутка списков — чтобы вернуться из карточки на то же место. */
    internal val pointsScroll = androidx.compose.foundation.lazy.LazyListState()
    internal val tracksScroll = androidx.compose.foundation.lazy.LazyListState()
    /** Недавно выбранные группы (сначала последняя) — первыми кнопками в карточке точки. */
    var recentGroups by mutableStateOf<List<String>>(emptyList())
    /** Новое место выбранной точки, перетащенной мышью (ещё не сохранено), или null. */
    var moved by mutableStateOf<Pair<Double, Double>?>(null)
    /** Точки, которые сейчас в списке (с фильтрами) — для выгрузки. */
    var found: List<Point> = emptyList()
    var exportOpen by mutableStateOf(false)
    var tab by mutableStateOf(0)
    /** Открыта папка «Игнор»: в списках — только она. */
    var ignored by mutableStateOf(false)
    var query by mutableStateOf("")
    var status by mutableStateOf<PointStatus?>(null)
    var trackFilter by mutableStateOf<TrackFilter?>(null)
    /** Выбранные метки фильтра и как их сочетать: все сразу ([tagsAll]) или хотя бы одна. */
    var tags by mutableStateOf<Set<String>>(emptySet())
    var tagsAll by mutableStateOf(true)
    /** Период: [PERIOD_ALL], «30d», «365d» или «y2023». */
    var period by mutableStateOf(PERIOD_ALL)
    var inArea by mutableStateOf(false)
    /** Окно папки: новая (в какой — путь, «» — в корне) или правка. */
    var newFolderIn by mutableStateOf<String?>(null)
    var editGroup by mutableStateOf<osmand.model.Group?>(null)
    /** Сплошным списком вместо папок. */
    var flat by mutableStateOf(false)
    var pointSort by mutableStateOf(PlaceSort.NAME)
    var trackSort by mutableStateOf(PlaceSort.DATE)
    /** Откуда мерить «ближние» — центр карты в момент выбора. */
    var sortFrom by mutableStateOf(0.0 to 0.0)
    /** Строки фильтров раскрыты. */
    var filtersOpen by mutableStateOf(false)
    internal var ask by mutableStateOf<ListAsk?>(null)
    /** Треки, которые сейчас в списке, — для выгрузки. */
    var foundTracks: List<Track> = emptyList()
    /** Точки — ветками меток (точка с несколькими метками — в каждой), а не папками. */
    var byTags by mutableStateOf(false)
    val openTags = mutableStateListOf<String>()
    var pointId by mutableStateOf<String?>(null)
    var trackId by mutableStateOf<String?>(null)
    /** Новая точка, ещё не сохранённая (из меню карты). */
    var draft by mutableStateOf<Point?>(null)
    /** Группа последней новой точки — следующая попадёт туда же. */
    var lastGroupId by mutableStateOf<String?>(null)
    val openGroups = mutableStateListOf<String>()
    val openFolders = mutableStateListOf<String>()

    /** Статус новой точки (из настроек). */
    var newStatus: osmand.model.PointStatus = osmand.model.PointStatus.PLANNED

    fun newPoint(lat: Double, lon: Double, name: String = "") {
        pointId = null; trackId = null
        draft = Point(id = newId(), lat = lat, lon = lon, name = name, groupId = lastGroupId, time = Instant.now().toString(),
            status = newStatus)
    }

    /** Открыть «Игнор» [data]; его корневая папка раскрыта сразу. */
    fun openIgnored(data: PlacesData) {
        checked = emptySet(); checkedTracks = emptySet(); undo = null; ignored = true
        for (path in data.roots.ignoredGroups.main.split('/').runningReduce { a, b -> "$a/$b" }) {
            val key = data.groups.firstOrNull { it.name == path }?.id ?: "/$path"
            if (key !in openGroups) openGroups.add(key)
        }
    }

    /** Закрыть открытую карточку (true — была открыта). */
    fun closeCard(): Boolean {
        if (draft == null && pointId == null && trackId == null) return false
        draft = null; pointId = null; trackId = null
        return true
    }

    /** Из папки «Игнор» — в обычный список. */
    fun leaveIgnored() { ignored = false; checked = emptySet(); checkedTracks = emptySet(); undo = null }

    /** Что-то сужает список (кроме сортировки). */
    fun filtering(): Boolean = query.isNotBlank() || tags.isNotEmpty() || period != PERIOD_ALL || inArea ||
        (if (tab == 0) status != null else trackFilter != null)

    fun resetFilters() {
        query = ""; status = null; trackFilter = null; tags = emptySet(); period = PERIOD_ALL; inArea = false
    }

    companion object {
        const val PERIOD_ALL = "all"
    }
}

/** Подходит ли время ISO-8601 под период. Без времени — только «за всё время». */
fun periodMatches(period: String, iso: String?, now: Instant = Instant.now()): Boolean {
    if (period == PlacesSelection.PERIOD_ALL) return true
    val t = iso?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return false
    return when {
        period.endsWith("d") -> period.dropLast(1).toLongOrNull()?.let { t.isAfter(now.minus(java.time.Duration.ofDays(it))) } ?: true
        period.startsWith("y") -> t.atZone(ZoneId.systemDefault()).year == period.drop(1).toIntOrNull()
        else -> true
    }
}

private fun yearOf(iso: String?): Int? = iso?.let { runCatching { Instant.parse(it).atZone(ZoneId.systemDefault()).year }.getOrNull() }

private fun TrackFilter.matches(tr: Track) = when (this) {
    TrackFilter.RECORDED -> tr.kind == TrackKind.RECORDED
    TrackFilter.PLAN -> tr.kind == TrackKind.PLAN
    TrackFilter.PLAN_DONE -> tr.kind == TrackKind.PLAN && tr.status == TrackStatus.PLAN_DONE
    TrackFilter.NEEDS_SCOUTING -> tr.status == TrackStatus.NEEDS_SCOUTING
}

private fun Strings.trackFilterName(f: TrackFilter?) = when (f) {
    null -> this("shared_string_all")
    TrackFilter.RECORDED -> this("app_kind_recorded")
    TrackFilter.PLAN -> this("app_kind_plan")
    TrackFilter.PLAN_DONE -> this("app_track_plan_done")
    TrackFilter.NEEDS_SCOUTING -> this("app_status_scouting")
}

fun Strings.statusName(s: PointStatus?): String = when (s) {
    null -> this("app_status_none")
    PointStatus.PLANNED -> this("app_status_planned")
    PointStatus.VERIFIED -> this("app_status_verified")
    PointStatus.NEEDS_SCOUTING -> this("app_status_scouting")
    PointStatus.ARCHIVED -> this("app_status_archived")
}

@Composable
fun MyPlacesPanel(
    places: PlacesController,
    map: MapController,
    settings: AppSettings,
    sel: PlacesSelection,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
    onImport: () -> Unit,
    onEditPlan: (Track) -> Unit = {},
    onSnap: (List<Pair<Double, Double>>, String) -> Unit = { _, _ -> },
    pointActions: PointCardActions? = null,
    elevation: osmand.app.ElevationService? = null,
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val strings = LocalStrings.current
    val all by places.data.collectAsState()
    // «Игнор» опустел (всё вернули) — обычные списки
    val inIgnored = sel.ignored && all.ignored != null
    LaunchedEffect(sel.ignored, all.ignored == null) { if (all.ignored == null) sel.ignored = false }
    val data = all.ignored?.takeIf { inIgnored } ?: all
    val error by places.error.collectAsState()
    val point = sel.pointId?.let { id -> data.points.firstOrNull { it.id == id } }
    val track = sel.trackId?.let { id -> data.tracks.firstOrNull { it.id == id } }
    val draft = sel.draft
    when {
        draft != null -> PointCard(draft, data, places, map, settings.coordFormat, sel, isNew = true, onBack = { sel.draft = null }, onSaved = { saved ->
            sel.lastGroupId = saved.groupId
            sel.draft = null
            sel.pointId = saved.id
        })
        point != null -> PointCard(point, data, places, map, settings.coordFormat, sel, actions = pointActions, onBack = { sel.focus = point.id; sel.pointId = null })
        track != null -> TrackCard(track, data, places, map, settings, onSettings, onBack = { sel.focus = track.id; sel.trackId = null }, onEditPlan = onEditPlan, onSnap = onSnap, elevation = elevation,
            onOpenPoint = { p -> sel.trackId = null; sel.pointId = p.id; map.showPoint(p.lat, p.lon) })
        else -> Column(Modifier.fillMaxSize()) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
            if (inIgnored) IgnoredBar(sel, data)
            PrimaryTabRow(selectedTabIndex = sel.tab) {
                Tab(sel.tab == 0, onClick = { sel.tab = 0; sel.focus = null; sel.undo = null }, text = { Text(tr("app_tab_points", data.points.size)) })
                Tab(sel.tab == 1, onClick = { sel.tab = 1; sel.focus = null; sel.undo = null }, text = { Text(tr("app_tab_tracks", data.tracks.size)) })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = sel.query, onValueChange = { sel.query = it }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (sel.query.isNotEmpty()) IconButton(onClick = { sel.query = "" }) { Icon(Icons.Filled.Close, null) } },
                    placeholder = { Text(tr("app_search_places"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.weight(1f),
                )
                Hint(tr("shared_string_import")) {
                    IconButton(onClick = onImport) { Icon(Icons.Filled.FileDownload, tr("shared_string_import")) }
                }
                // выгрузка — того, что на этой вкладке
                if (sel.tab == 0) Hint(tr("app_export_points")) {
                    IconButton(onClick = { sel.exportOpen = true }, enabled = data.points.isNotEmpty()) { Icon(Icons.Filled.FileUpload, tr("app_export_points")) }
                } else Hint(tr("app_export_tracks")) {
                    IconButton(onClick = { scope.launch { exportTracks(places, sel.foundTracks, strings)?.let { sel.undo = it } } }, enabled = data.tracks.isNotEmpty()) {
                        Icon(Icons.Filled.FileUpload, tr("app_export_tracks")) }
                }
                if (sel.exportOpen) ExportDialog(sel.found.ifEmpty { data.points }, data, onClose = { sel.exportOpen = false })
            }
            val area = rememberVisibleArea(map, sel.inArea)
            if (data.points.isNotEmpty() || data.tracks.isNotEmpty()) {
                ViewRow(sel, map)
                if (sel.filtersOpen) FiltersRow(data, sel)
            }
            if (!inIgnored && all.ignored == null && data.points.isEmpty() && data.tracks.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("app_places_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onImport) { Text(tr("shared_string_import")) }
                }
            } else if (sel.tab == 0) {
                PointsList(data, settings, sel, onSettings, map, area, places, pointActions)
            } else {
                TracksList(data, settings, sel, onSettings, map, area, places)
            }
        }
    }
}

/** Видимая часть карты, пока включён фильтр «в видимой области»; обновляется после остановки карты. */
@Composable
private fun rememberVisibleArea(map: MapController, enabled: Boolean): GeoBounds? {
    var area by remember { mutableStateOf<GeoBounds?>(null) }
    if (enabled) {
        val camera by map.camera.collectAsState()
        LaunchedEffect(camera) {
            delay(250)
            area = suspendCancellableCoroutine { c -> map.visibleArea { c.resume(it) } }
        }
    }
    return if (enabled) area else null
}

/** Как показывать список: папками, метками или подряд, порядок, фильтры, новая папка. */
@Composable
private fun ViewRow(sel: PlacesSelection, map: MapController) {
    val t = LocalStrings.current
    val points = sel.tab == 0
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        @Composable fun view(on: Boolean, key: String, pick: () -> Unit) = FilterChip(on, onClick = pick, label = { Text(t(key), maxLines = 1) })
        val tags = points && sel.byTags
        view(!sel.flat && !tags, "app_view_folders") { sel.flat = false; if (points) sel.byTags = false }
        if (points) view(!sel.flat && tags, "app_view_tags") { sel.flat = false; sel.byTags = true }
        view(sel.flat, "app_view_flat") { sel.flat = true }
        val sorts = if (points) listOf(PlaceSort.NAME, PlaceSort.DATE, PlaceSort.NEAR) else listOf(PlaceSort.NAME, PlaceSort.DATE, PlaceSort.LENGTH, PlaceSort.DURATION)
        val now = if (points) sel.pointSort else sel.trackSort
        MenuChip(t(now.key), false, sorts.map { Choice(it, t(it.key)) }, now, Icons.AutoMirrored.Filled.Sort) {
            if (it == PlaceSort.NEAR) map.camera.value.let { c -> sel.sortFrom = c.lat to c.lon }
            if (points) sel.pointSort = it else sel.trackSort = it
        }
        FilterChip(sel.filtersOpen || sel.filtering(), onClick = { sel.filtersOpen = !sel.filtersOpen }, label = { Text(t("app_filters"), maxLines = 1) },
            leadingIcon = { Icon(Icons.Filled.FilterList, null, Modifier.size(18.dp)) })
        if (!sel.flat && !tags) FolderAction(t("app_folder_new"), Icons.Filled.CreateNewFolder) { sel.newFolderIn = "" }
    }
}

/** Фильтры одной прокручиваемой строкой: статус (вид трека), метка, период, видимая область, сортировка. */
@Composable
private fun FiltersRow(data: PlacesData, sel: PlacesSelection) {
    val t = LocalStrings.current
    val points = sel.tab == 0
    // статус (вид трека) — кнопками сразу: щелчок выбирает, повторный — снимает
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (points) PointStatus.entries.forEach { st ->
            FilterChip(sel.status == st, onClick = { sel.status = if (sel.status == st) null else st }, label = { Text(t.statusName(st), maxLines = 1) })
        } else TrackFilter.entries.forEach { f ->
            FilterChip(sel.trackFilter == f, onClick = { sel.trackFilter = if (sel.trackFilter == f) null else f }, label = { Text(t.trackFilterName(f), maxLines = 1) })
        }
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val tags = remember(data.revision, points) {
            (if (points) data.points.flatMap { it.tags } else data.tracks.flatMap { it.tags })
                .groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() })
                .map { it.key to it.value }
        }
        if (tags.isNotEmpty() || sel.tags.isNotEmpty()) TagFilterChip(sel, tags)
        val years = (if (points) data.points.map { yearOf(it.time) } else data.tracks.map { yearOf(it.stats.start ?: it.stats.end) })
            .filterNotNull().distinct().sortedDescending()
        val periods = listOf(
            Choice(PlacesSelection.PERIOD_ALL, t("app_period_all")),
            Choice("30d", t("app_period_month")),
            Choice("365d", t("app_period_year")),
        ) + years.map { Choice("y$it", "$it") }
        FilterChip(sel.period == "30d", onClick = { sel.period = if (sel.period == "30d") PlacesSelection.PERIOD_ALL else "30d" },
            label = { Text(t("app_period_month"), maxLines = 1) })
        FilterChip(sel.period == "365d", onClick = { sel.period = if (sel.period == "365d") PlacesSelection.PERIOD_ALL else "365d" },
            label = { Text(t("app_period_year"), maxLines = 1) })
        if (years.isNotEmpty()) MenuChip(periods.firstOrNull { it.value == sel.period && it.value.startsWith("y") }?.label ?: t("app_year"),
            sel.period.startsWith("y"), listOf(Choice(PlacesSelection.PERIOD_ALL, t("app_period_all"))) + periods.filter { it.value.startsWith("y") },
            sel.period) { sel.period = it }
        FilterChip(sel.inArea, onClick = { sel.inArea = !sel.inArea }, label = { Text(t("app_in_view"), maxLines = 1) },
            leadingIcon = { Icon(Icons.Filled.CropFree, null, Modifier.size(18.dp)) })
    }
}

/** Фильтр-кнопка с выпадающим списком значений. */
@Composable
private fun <T> MenuChip(label: String, active: Boolean, choices: List<Choice<T>>, selected: T,
                         icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(active, onClick = { open = true }, label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp)) },
            leadingIcon = icon?.let { { Icon(it, null, Modifier.size(18.dp)) } },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp)) })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 420.dp)) {
            TrackPopup()
            choices.forEach { c ->
                DropdownMenuItem(
                    text = { Text(c.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = {
                        if (c.value == selected) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary)
                        else Spacer(Modifier.width(24.dp))
                    },
                    onClick = { open = false; onSelect(c.value) },
                )
            }
        }
    }
}

/**
 * Архивные точки, которых в списках нет: в своей папке не включено «Показывать архивные точки».
 * С фильтром «В архиве» видны все; чужие папки (общие репозитории) и точки без папки — без изменений.
 */
internal fun archivedAway(points: List<Point>, data: PlacesData, status: PointStatus?): Set<String> {
    if (status == PointStatus.ARCHIVED) return emptySet()
    val quiet = data.groups.filter { !it.showArchived && osmand.app.places.SharedIds.unwrap(it.id) == null }.mapTo(HashSet()) { it.id }
    return points.filter { it.status == PointStatus.ARCHIVED && it.groupId in quiet }.mapTo(HashSet()) { it.id }
}

/** «Найдено N» и сброс фильтров — когда список сужен; [archived] — нашлось ещё в архиве. */
@Composable
private fun FoundLine(sel: PlacesSelection, found: Int, archived: Int = 0) {
    if (!sel.filtering()) return
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("app_found", found), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f))
        if (archived > 0) TextButton(onClick = { sel.status = PointStatus.ARCHIVED }) { Text(tr("app_archived_n", archived)) }
        TextButton(onClick = { sel.resetFilters() }) { Text(tr("app_reset_filters")) }
    }
}

@Composable
private fun PointsList(
    data: PlacesData, settings: AppSettings, sel: PlacesSelection,
    onSettings: ((AppSettings) -> AppSettings) -> Unit, map: MapController, area: GeoBounds?, places: PlacesController,
    pointActions: PointCardActions?,
) {
    val t = LocalStrings.current
    fun sorted(l: List<Point>) = sortPoints(l, sel.pointSort, sel.sortFrom)
    val q = sel.query.trim()
    val qk = Translit.key(q)
    val matched = data.points.filter { p ->
        (sel.status == null || p.status == sel.status) &&
            TagFilter.matches(p.tags, sel.tags, sel.tagsAll) &&
            periodMatches(sel.period, p.time) &&
            (!sel.inArea || area?.contains(p.lat, p.lon) == true) &&
            (q.isEmpty() || Translit.matches(p.name, q, qk) || p.description?.let { Translit.matches(it, q, qk) } == true ||
                p.address?.let { Translit.matches(it, q, qk) } == true || p.tags.any { Translit.matches(it, q, qk) })
    }
    val away = archivedAway(matched, data, sel.status)
    val filtered = if (away.isEmpty()) matched else matched.filter { it.id !in away }
    FoundLine(sel, filtered.size, away.size)
    // выгрузка без фильтров — всё, вместе с архивом
    sel.found = if (sel.filtering()) filtered else matched
    // ушедшая в архив точка пропала из списка — и отметка с неё, чтобы не задеть невидимую
    LaunchedEffect(away) { if (sel.checked.any { it in away }) sel.checked = sel.checked - away }
    val iconPx = with(LocalDensity.current) { 22.dp.roundToPx() }
    val narrowed = sel.filtering()
    val edit = { p: Point -> sel.pointId = p.id; map.showPoint(p.lat, p.lon) }
    val drag = rememberListDrag()
    val row: @Composable (Point, Int, Boolean, Boolean, Boolean) -> Unit = { p, depth, flat, withDate, withGroup ->
        // «Игнора» на карте нет — там щелчок сразу открывает карточку
        PointRow(p, data, iconPx, t, sel, withDate, withGroup, depth, flat,
            onShow = { if (sel.ignored) edit(p) else { sel.focus = p.id; map.showPoint(p.lat, p.lon) } }, menu = { listOfNotNull(
                if (sel.ignored) null else RowAction(t("shared_string_show_on_map"), Icons.Filled.MyLocation) { sel.focus = p.id; map.showPoint(p.lat, p.lon) },
                RowAction(t("shared_string_edit"), Icons.Filled.Edit) { edit(p) },
                pointActions?.let { a -> RowAction(t("app_route_to_here"), Icons.Filled.Directions) { a.onRoute(p) } },
                RowAction(t("app_to_group"), Icons.Filled.Folder) { sel.ask = ListAsk("folder", setOf(p.id)) },
                RowAction(t("shared_string_color"), Icons.Filled.Palette) { sel.ask = ListAsk("color", setOf(p.id)) },
                RowAction(t("shared_string_icon"), Icons.Filled.EmojiSymbols) { sel.ask = ListAsk("icon", setOf(p.id)) },
                RowAction(t("shared_string_delete"), Icons.Filled.Delete, danger = true) { sel.ask = ListAsk("delete", setOf(p.id)) },
            ) }) { edit(p) }
    }
    // удалённые и убранные в «Игнор» — и из отмеченных
    LaunchedEffect(data.revision) { val live = data.points.mapTo(HashSet()) { it.id }; if (sel.checked.any { it !in live }) sel.checked = sel.checked.filterTo(HashSet()) { it in live } }
    Column(Modifier.fillMaxSize()) {
    sel.newFolderIn?.let { parent -> GroupDialog(null, parent, data, places, onDismiss = { sel.newFolderIn = null }) { g -> sel.openGroups.add(g.id) } }
    sel.editGroup?.let { g -> GroupDialog(g, null, data, places, onDismiss = { sel.editGroup = null }) }
    val byId = data.points.associateBy { it.id }
    // папка строки списка: заголовок — сама папка, точка — её папка
    fun folderAt(key: Any, ids: Set<String>): DropFolder? {
        val k = key.toString()
        val gid = when {
            k == "ignored" -> data.allGroups.firstOrNull { !it.deleted && it.name == data.roots.ignoredGroups.main }?.id ?: return null
            k == "g-none" -> null
            k.startsWith("g-") || k.startsWith("a-") -> k.drop(2)
            else -> (byId[k] ?: return null).groupId
        }
        if (gid != null && (gid !in data.groupById || osmand.app.places.SharedIds.repo(gid) != null)) return null
        if (ids.all { byId[it]?.groupId == gid }) return null
        return DropFolder(gid, data.groupById[gid]?.name ?: t("app_no_group"))
    }
    if (!settings.showPoints && !sel.ignored) LayerOffRow(t("app_own_points_off")) { onSettings { it.copy(showPoints = true) } }
    DragList(drag, sel.pointsScroll, Modifier.weight(1f),
        // отмеченная строка тащит всех отмеченных, прочая — себя; чужие точки не тащатся
        pick = { key -> if (sel.flat || sel.byTags || key !in byId) emptySet() else
            (if (key in sel.checked) sel.checked else setOf(key.toString())).filterTo(HashSet()) { it in byId && osmand.app.places.SharedIds.repo(it) == null } },
        folderAt = ::folderAt, onHold = { f -> f.id?.let { if (it !in sel.openGroups) sel.openGroups.add(it) } },
        onDrop = { ids, f -> sel.movePoints(places, data, ids.mapNotNull { byId[it] }, f.id, t) }) {
    LazyColumn(Modifier.fillMaxSize(), state = sel.pointsScroll) {
        if (sel.flat) {
            items(sorted(filtered), key = { it.id }) { p -> row(p, 0, true, true, false) }
        } else if (sel.byTags) {
            // ветки меток: точка с несколькими метками — в каждой; без меток — в конце
            val byTag = filtered.flatMap { p -> p.tags.map { it to p } }.groupBy({ it.first }, { it.second })
            for (tag in byTag.keys.sortedBy { it.lowercase() }) {
                val pts = sorted(byTag.getValue(tag))
                val isOpen = tag in sel.openTags || narrowed
                item(key = "t-$tag") {
                    FolderHeader(tag, "${pts.size}", isOpen, onToggle = { if (tag in sel.openTags) sel.openTags.remove(tag) else sel.openTags.add(tag) },
                        ids = pts.map { it.id }, checked = sel.checked, onChecked = { sel.checked = it }) { Icon(Icons.AutoMirrored.Filled.Label, null, Modifier.size(16.dp)) }
                }
                if (isOpen) items(pts, key = { "t-$tag-${it.id}" }) { p -> row(p, 0, false, false, true) }
            }
            val untagged = sorted(filtered.filter { it.tags.isEmpty() })
            if (untagged.isNotEmpty()) {
                val isOpen = "" in sel.openTags || narrowed
                item(key = "t-none") {
                    FolderHeader(t("app_no_tags"), "${untagged.size}", isOpen, onToggle = { if ("" in sel.openTags) sel.openTags.remove("") else sel.openTags.add("") },
                        ids = untagged.map { it.id }, checked = sel.checked, onChecked = { sel.checked = it }) { Icon(Icons.AutoMirrored.Filled.Label, null, Modifier.size(16.dp)) }
                }
                if (isOpen) items(untagged, key = { "t--${it.id}" }) { p -> row(p, 0, false, false, true) }
            }
        } else {
            // папки деревом: вложенность — «/» в имени группы; промежуточной папки может не быть группой
            val byGroup = filtered.groupBy { it.groupId }
            val archivedIn = matched.filter { it.status == PointStatus.ARCHIVED }.groupingBy { it.groupId }.eachCount()
            val live = data.groups.filter { !it.deleted }
            val byPath = live.associateBy { it.name }
            val paths = live.flatMap { g -> g.name.split('/').runningReduce { a, b -> "$a/$b" } }.distinct()
            fun under(path: String) = live.filter { it.name == path || it.name.startsWith("$path/") }
            fun keyOf(path: String) = byPath[path]?.id ?: "/$path"
            fun openPath(path: String) = narrowed || keyOf(path) in sel.openGroups
            for (path in paths.sortedWith(compareBy<String> { it.lowercase().replace('/', '\u0001') })) {
                val inside = under(path)
                val ids = inside.flatMap { byGroup[it.id].orEmpty() }.map { it.id }
                if (narrowed && ids.isEmpty()) continue
                // видна, если открыты все родительские
                val ancestors = path.split('/').runningReduce { a, b -> "$a/$b" }.dropLast(1)
                if (!ancestors.all { openPath(it) }) continue
                val g = byPath[path]
                val depth = path.count { it == '/' }
                val key = keyOf(path)
                val isOpen = openPath(path)
                item(key = "g-$key") {
                    val groups = inside.map { it.id }.toSet()
                    val eye = Eye.of(groups.count { it !in settings.hiddenGroups }, groups.size)
                    FolderHeader(
                        title = path.substringAfterLast('/'), count = "${ids.size}", open = isOpen, depth = depth, drop = g != null && drag.over(g.id),
                        onToggle = { if (key in sel.openGroups) sel.openGroups.remove(key) else sel.openGroups.add(key) },
                        ids = ids, checked = sel.checked, onChecked = { sel.checked = it },
                        // глазок папки — и для всех вложенных
                        eye = eye.takeIf { !sel.ignored }, onEye = { onSettings { s -> if (eye == Eye.ALL) s.copy(hiddenGroups = s.hiddenGroups + groups) else s.withFoldersShown(groups) } },
                        onEdit = if (g != null && g.from == null) ({ sel.editGroup = g }) else null,
                        menu = { listOfNotNull(
                            if (g != null && g.from == null) RowAction(t("app_folder_edit"), Icons.Filled.Edit) { sel.editGroup = g } else null,
                            if (g == null || g.from == null) RowAction(t("app_folder_new_inside"), Icons.Filled.CreateNewFolder) { sel.newFolderIn = path } else null,
                            if (path !in data.roots.ignoredGroups.paths && data.groups.none { osmand.app.places.SharedIds.unwrap(it.id) != null && (it.name == path || it.name.startsWith("$path/")) })
                                ignoreAction(t, sel.ignored) { sel.checked = emptySet(); places.ignoreFolder(path, on = !sel.ignored) } else null,
                        ) },
                    ) { MarkerIcons.parseColor(g?.color)?.let { Box(Modifier.size(12.dp).background(Color(it), CircleShape)) } ?: Icon(Icons.Filled.Folder, null, Modifier.size(16.dp)) }
                }
                if (isOpen && g != null) items(sorted(byGroup[g.id].orEmpty()), key = { it.id }) { p ->
                    row(p, depth, false, false, false)
                }
                val inArchive = g?.let { archivedIn[it.id] } ?: 0
                if (isOpen && g != null && inArchive > 0 && sel.status == null && osmand.app.places.SharedIds.unwrap(g.id) == null) item(key = "a-$key") {
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp + 16.dp * depth, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(t("app_archived_n", inArchive), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            places.saveGroup(g.copy(showArchived = !g.showArchived), "Папка «${g.name}»: архивные ${if (g.showArchived) "скрыты" else "показаны"}")
                        }) { Text(t(if (g.showArchived) "app_archived_hide" else "app_archived_show")) }
                    }
                }
            }
            val loose = byGroup[null].orEmpty()
            if (loose.isNotEmpty()) {
                item(key = "g-none") { FolderHeader(t("app_no_group"), "${loose.size}", true, {}, loose.map { it.id }, sel.checked, { sel.checked = it }, drop = drag.over(null)) {
                    Icon(Icons.Filled.Folder, null, Modifier.size(16.dp)) } }
                items(sorted(loose), key = { it.id }) { p -> row(p, 0, false, false, false) }
            }
        }
        if (filtered.isEmpty()) item { Text(t("app_nothing_found"), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (!narrowed) data.ignored?.let { off -> item(key = "ignored") { IgnoredRow(data.roots.ignoredGroups.main, off.points.size,
            drag.active && drag.target?.title == data.roots.ignoredGroups.main) { sel.openIgnored(off) } } }
    }
    }
    UndoBar(sel)
    PointsDialogs(data, sel, places)
    if (sel.checked.isNotEmpty()) PointsBulkBar(data, sel, filtered, places)
    }
}

@Composable
private fun PointRow(p: Point, data: PlacesData, iconPx: Int, t: Strings, sel: PlacesSelection, withDate: Boolean, withGroup: Boolean,
                     depth: Int, flat: Boolean, onShow: () -> Unit, menu: () -> List<RowAction>, onEdit: () -> Unit) {
    val g = data.group(p)
    val color = MarkerIcons.parseColor(p.color) ?: MarkerIcons.parseColor(g?.color) ?: MarkerIcons.DEFAULT_COLOR
    val sub = listOfNotNull(
        if (withDate) date(t, p.time) else null,
        if (withDate || withGroup) g?.name else null,
        p.status?.let { t.statusName(it) },
        p.tags.takeIf { it.isNotEmpty() }?.joinToString(", "),
        p.address?.takeIf { it.isNotBlank() && it != "No address determined" },
    ).joinToString(" · ")
    PlaceRow(p.name.ifBlank { "—" }, sub, p.id in sel.checked, onCheck = { sel.checked = toggleAll(listOf(p.id), sel.checked) },
        focused = sel.focus == p.id, onShow = onShow, onEdit = onEdit, depth = depth, flat = flat, menu = menu) {
        Image(MarkerIcons.bitmap(p.icon ?: g?.icon, color, p.shape, iconPx), null)
    }
}

@Composable
private fun TracksList(
    data: PlacesData, settings: AppSettings, sel: PlacesSelection, onSettings: ((AppSettings) -> AppSettings) -> Unit,
    map: MapController, area: GeoBounds?, places: PlacesController,
) {
    val t = LocalStrings.current
    val q = sel.query.trim()
    val qk = Translit.key(q)
    val filtered = data.tracks.filter { tr ->
        val st = tr.stats
        (sel.trackFilter?.matches(tr) ?: true) &&
            TagFilter.matches(tr.tags, sel.tags, sel.tagsAll) &&
            periodMatches(sel.period, st.start ?: st.end) &&
            (!sel.inArea || (area != null && st.minLat != null && st.minLon != null && st.maxLat != null && st.maxLon != null &&
                area.intersects(st.minLat!!, st.minLon!!, st.maxLat!!, st.maxLon!!))) &&
            (q.isEmpty() || Translit.matches(tr.name, q, qk) || Translit.matches(tr.folder, q, qk) || tr.tags.any { Translit.matches(it, q, qk) } ||
                tr.description?.let { Translit.matches(it, q, qk) } == true)
    }
    sel.foundTracks = filtered
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun export(l: List<Track>) = scope.launch { exportTracks(places, l, t)?.let { sel.undo = it } }
    FoundLine(sel, filtered.size)
    val narrowed = sel.filtering()
    var edit by remember { mutableStateOf<String?>(null) }   // «» — новая папка
    LaunchedEffect(sel.newFolderIn) { if (sel.newFolderIn != null) { edit = ""; sel.newFolderIn = null } }
    edit?.let { f ->
        TrackFolderDialog(f, data.trackFolders, onDismiss = { edit = null }) { to ->
            if (f.isEmpty()) places.newTrackFolder(to) else places.renameTrackFolder(f, to)
            edit = null
        }
    }
    LaunchedEffect(data.revision) { val live = data.tracks.mapTo(HashSet()) { it.id }; if (sel.checkedTracks.any { it !in live }) sel.checkedTracks = sel.checkedTracks.filterTo(HashSet()) { it in live } }
    val drag = rememberListDrag()
    val byId = data.tracks.associateBy { it.id }
    val row: @Composable (Track, Boolean) -> Unit = { tr, flat ->
        TrackRow(tr, settings, sel, t, flat, onVisible = {
            onSettings { s -> if (tr.id in s.visibleTracks) s.copy(visibleTracks = s.visibleTracks - tr.id) else s.withTracksShown(tr.id) }
        }, onShow = {
            // «Игнора» на карте нет — там щелчок сразу открывает карточку
            if (sel.ignored) sel.trackId = tr.id else {
                sel.focus = tr.id
                onSettings { s -> s.withTracksShown(tr.id) }
                map.showTrack(tr)
            }
        }, menu = { listOfNotNull(
            if (sel.ignored) null else RowAction(t("app_fit_track"), Icons.Filled.ZoomOutMap) {
                sel.focus = tr.id; onSettings { s -> s.withTracksShown(tr.id) }; map.showTrack(tr) },
            RowAction(t("shared_string_edit"), Icons.Filled.Edit) { sel.trackId = tr.id },
            RowAction(t("app_track_look"), Icons.Filled.Palette) { sel.ask = ListAsk("look", setOf(tr.id)) },
            if (osmand.app.places.SharedIds.repo(tr.id) == null) RowAction(t("app_to_group"), Icons.Filled.Folder) { sel.ask = ListAsk("folder", setOf(tr.id)) } else null,
            RowAction(t("app_export_gpx"), Icons.Filled.FileUpload) { export(listOf(tr)) },
            RowAction(t("shared_string_delete"), Icons.Filled.Delete, danger = true) { sel.ask = ListAsk("delete", setOf(tr.id)) },
        ) }) { sel.trackId = tr.id }
    }
    fun folderAt(key: Any, ids: Set<String>): DropFolder? {
        val k = key.toString()
        val f = when {
            k == "ignored" -> data.roots.ignoredTracks.main
            k.startsWith("f-") -> k.drop(2)
            else -> (byId[k] ?: return null).folder
        }
        // чужие папки (общие репозитории) — нет
        if (k != "ignored" && f.isNotEmpty() && f !in data.trackFolders) return null
        if (ids.all { byId[it]?.folder == f }) return null
        return DropFolder(f, f.ifEmpty { t("app_root_folder") })
    }
    Column(Modifier.fillMaxSize()) {
    if (!settings.showTracks && !sel.ignored) LayerOffRow(t("app_own_tracks_off")) { onSettings { it.copy(showTracks = true) } }
    DragList(drag, sel.tracksScroll, Modifier.weight(1f),
        pick = { key -> if (sel.flat || key !in byId) emptySet() else
            (if (key in sel.checkedTracks) sel.checkedTracks else setOf(key.toString())).filterTo(HashSet()) { it in byId && osmand.app.places.SharedIds.repo(it) == null } },
        folderAt = ::folderAt, onHold = { f -> f.id?.let { if (it !in sel.openFolders) sel.openFolders.add(it) } },
        onDrop = { ids, f -> sel.moveTracks(places, ids.mapNotNull { byId[it] }, f.id.orEmpty(), t) }) {
    LazyColumn(Modifier.fillMaxSize(), state = sel.tracksScroll) {
        if (sel.flat) {
            items(sortTracks(filtered, sel.trackSort), key = { it.id }) { tr ->
                row(tr, true)
            }
        } else {
            // папки — из данных, и пустые тоже; при отборе — только с найденным
            val byFolder = ((if (narrowed) emptyList() else data.trackFolders).associateWith { emptyList<Track>() } + filtered.groupBy { it.folder })
                .toSortedMap(compareBy<String> { it.lowercase() }.thenBy { it })
            for ((folder, list) in byFolder) {
                val open = folder in sel.openFolders || narrowed
                val shown = list.count { it.id in settings.visibleTracks }
                item(key = "f-$folder") {
                    val ids = list.map { it.id }
                    // чужие папки (общие репозитории) и корень не правятся
                    val own = folder in data.trackFolders
                    FolderHeader(
                        title = folder.ifEmpty { t("app_root_folder") }, count = if (shown > 0 && !sel.ignored) "$shown / ${list.size}" else "${list.size}", open = open,
                        onToggle = { if (folder in sel.openFolders) sel.openFolders.remove(folder) else sel.openFolders.add(folder) },
                        ids = ids, checked = sel.checkedTracks, onChecked = { sel.checkedTracks = it }, drop = drag.over(folder),
                        // показать или скрыть всю папку (то, что видно в списке)
                        eye = if (sel.ignored || list.isEmpty()) null else Eye.of(shown, list.size),
                        onEye = { onSettings { s -> if (shown == list.size) s.copy(visibleTracks = s.visibleTracks - ids.toSet()) else s.withTracksShown(ids) } },
                        onEdit = if (own) ({ edit = folder }) else null,
                        menu = { listOfNotNull(
                            if (list.isNotEmpty()) RowAction(t("app_folder_tracks_look"), Icons.Filled.Palette) { sel.ask = ListAsk("look", ids.toSet()) } else null,
                            if (list.isNotEmpty()) RowAction(t("app_export_gpx"), Icons.Filled.FileUpload) { export(list) } else null,
                            if (own) RowAction(t("shared_string_rename"), Icons.Filled.Edit) { edit = folder } else null,
                            if (own && data.roots.canTarget(folder, osmand.model.FolderRole.PLANS))
                                RowAction(t("app_folder_new_plans"), Icons.Filled.Route) { places.targetTrackFolder(folder, osmand.model.FolderRole.PLANS) } else null,
                            if (own && data.roots.canTarget(folder, osmand.model.FolderRole.RECORDINGS))
                                RowAction(t("app_folder_new_recordings"), Icons.Filled.FiberManualRecord) { places.targetTrackFolder(folder, osmand.model.FolderRole.RECORDINGS) } else null,
                            if (own && folder !in data.roots.ignoredTracks.paths) ignoreAction(t, sel.ignored) { places.ignoreTrackFolder(folder, on = !sel.ignored) } else null,
                            if (own && list.isEmpty() && (data.folderRecords.none { it.name == folder && it.role != null && !osmand.model.FolderRole.onlyTarget(it.role) } ||
                                data.trackFolders.none { it != folder && osmand.model.TrackFolders.inside(it, folder) }))
                                RowAction(t("shared_string_delete"), Icons.Filled.Delete, danger = true) { places.deleteTrackFolder(folder) } else null,
                        ) },
                    ) {
                        when (folder) {
                            data.roots.planTracks.paths.firstOrNull() -> TargetIcon(Icons.Filled.Route, t("app_folder_new_plans_here"))
                            data.roots.recordingTracks.paths.firstOrNull() -> TargetIcon(Icons.Filled.FiberManualRecord, t("app_folder_new_recordings_here"))
                            else -> Icon(Icons.Filled.Folder, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (open) items(sortTracks(list, sel.trackSort), key = { it.id }) { tr ->
                    row(tr, false)
                }
            }
        }
        if (filtered.isEmpty()) item { Text(t("app_nothing_found"), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (!narrowed) data.ignored?.let { off -> item(key = "ignored") { IgnoredRow(data.roots.ignoredTracks.main, off.tracks.size,
            drag.over(data.roots.ignoredTracks.main)) { sel.openIgnored(off) } } }
    }
    }
    UndoBar(sel)
    TracksDialogs(data, sel, places)
    if (sel.checkedTracks.isNotEmpty()) TracksBulkBar(data, settings, sel, filtered, onSettings, places)
    }
}

/** Папка треков: новая ([path] пуст) или другой путь — «/» между уровнями, вложенные переезжают вместе. */
@Composable
private fun TrackFolderDialog(path: String, taken: List<String>, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val t = LocalStrings.current
    TrackPopup()
    var text by remember { mutableStateOf(path) }
    val full = osmand.model.TrackFolders.clean(text)
    val busy = full != path && taken.any { it.equals(full, ignoreCase = true) && !it.equals(path, ignoreCase = true) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t(if (path.isEmpty()) "app_folder_new" else "shared_string_rename")) },
        text = {
            val focus = remember { FocusRequester() }
            OutlinedTextField(text, { text = it }, label = { Text(t("app_folder_path")) }, singleLine = true, isError = busy,
                supportingText = if (busy) ({ Text(t("app_folder_exists")) }) else null, modifier = Modifier.focusRequester(focus))
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = { TextButton(enabled = full.isNotEmpty() && !busy, onClick = { onDone(full) }) { Text(t("shared_string_save")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("shared_string_cancel")) } })
}

@Composable
private fun FolderAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) = Hint(label) {
    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) { Icon(icon, label, Modifier.size(18.dp)) }
}

/** Вход в папку «Игнор» — последней строкой обычного списка. */
@Composable
private fun IgnoredRow(name: String, count: Int, drop: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(if (drop) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).clickable(onClick = onClick).padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Block, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Text(name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text("$count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Заголовок открытой папки «Игнор»: что это такое; назад — «←» страницы. */
@Composable
private fun IgnoredBar(sel: PlacesSelection, data: PlacesData) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text((if (sel.tab == 1) data.roots.ignoredTracks else data.roots.ignoredGroups).main, style = MaterialTheme.typography.titleSmall)
            Text(tr("app_ignored_descr"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Папку — в «Игнор» или обратно. */
private fun ignoreAction(t: Strings, back: Boolean, run: () -> Unit) =
    RowAction(t(if (back) "app_ignore_back" else "app_ignore"), if (back) Icons.Filled.SettingsBackupRestore else Icons.Filled.Block, run = run)

@Composable
private fun TrackRow(tr: Track, settings: AppSettings, sel: PlacesSelection, t: Strings, flat: Boolean, onVisible: () -> Unit, onShow: () -> Unit,
                     menu: () -> List<RowAction>, onEdit: () -> Unit) {
    val summary = trackSummary(t, tr, settings.units)
    PlaceRow(tr.name, if (flat && tr.folder.isNotEmpty()) "${tr.folder} · $summary" else summary, tr.id in sel.checkedTracks,
        onCheck = { sel.checkedTracks = toggleAll(listOf(tr.id), sel.checkedTracks) }, focused = sel.focus == tr.id, onShow = onShow, onEdit = onEdit,
        visible = (tr.id in settings.visibleTracks).takeIf { !sel.ignored }, onVisible = onVisible, flat = flat, menu = menu) {
        // линия — цветом, каким трек на карте
        Box(Modifier.width(20.dp).height((5 * PlacesController.trackWidth(tr)).dp).background(Color(PlacesController.trackColor(tr)), CircleShape))
    }
}

/** Показать трек целиком. */
private fun MapController.showTrack(tr: Track) {
    val st = tr.stats
    if (st.minLat != null && st.minLon != null && st.maxLat != null && st.maxLon != null) showArea(st.minLat!!, st.minLon!!, st.maxLat!!, st.maxLon!!)
}

fun formatLength(t: Strings, meters: Double, units: LengthUnits): String = when (units) {
    LengthUnits.KM_M -> if (meters >= 1000) "%.1f %s".format(t.locale, meters / 1000, t("km")) else "%.0f %s".format(t.locale, meters, t("m"))
    LengthUnits.NM_M -> "%.1f %s".format(t.locale, meters / 1852, t("nm"))
    else -> "%.1f %s".format(t.locale, meters / 1609.344, t("mile"))
}

private fun date(t: Strings, iso: String?): String? = iso?.let {
    runCatching {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(t.locale).format(Instant.parse(it).atZone(ZoneId.systemDefault()))
    }.getOrNull()
}

private fun trackSummary(t: Strings, tr: Track, units: LengthUnits): String = listOfNotNull(
    if (tr.kind == TrackKind.PLAN) t("app_kind_plan") else null,
    date(t, tr.stats.start),
    tr.stats.lengthMeters.takeIf { it > 0 }?.let { formatLength(t, it, units) },
    when (tr.status) {
        TrackStatus.PLAN_DONE -> if (tr.kind == TrackKind.PLAN) t("app_track_plan_done") else null
        TrackStatus.NEEDS_SCOUTING -> t("app_status_scouting")
        null -> null
    },
).joinToString(" · ")

/** Заголовок карточки с кнопкой «назад». */
@Composable
private fun CardHeader(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    PageHeader(title, onBack, actions)
    HorizontalDivider()
}

@Composable
internal fun InfoLine(label: String, value: String, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(horizontal = 20.dp, vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
        Text(value, style = MaterialTheme.typography.bodySmall,
            color = if (onClick != null) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified)
    }
}


internal fun tagsOf(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/** Действия карточки точки, которые уводят на карту или в маршрут. */
class PointCardActions(val onRoute: (Point) -> Unit, val onTarget: (Point) -> Unit, val onMove: (Point) -> Unit)

/** Кнопка действия карточки: значок и подпись под ним, как в карточке OsmAnd. */
@Composable
private fun CardAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier,
                       color: Color = MaterialTheme.colorScheme.primary, onClick: () -> Unit) {
    Column(modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = color)
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun PointCard(
    p: Point, data: PlacesData, places: PlacesController, map: MapController, coords: osmand.app.CoordFormat, sel: PlacesSelection,
    isNew: Boolean = false, actions: PointCardActions? = null, onBack: () -> Unit, onSaved: (Point) -> Unit = {},
) {
    // перетащенная мышью — новое место, пока не сохранилось; другая точка — сбросить
    androidx.compose.runtime.LaunchedEffect(p.id) { sel.moved = null }
    androidx.compose.runtime.LaunchedEffect(p.lat, p.lon) { if (sel.moved == (p.lat to p.lon)) sel.moved = null }
    val pos = sel.moved ?: (p.lat to p.lon)
    val t = LocalStrings.current
    // поля живут, пока открыта эта точка: автосохранение обновляет p, а набранное не сбрасывается
    val opened = remember(p.id) { p }
    var name by remember(p.id) { mutableStateOf(p.name) }
    var desc by remember(p.id) { mutableStateOf(p.description.orEmpty()) }
    var tags by remember(p.id) { mutableStateOf(p.tags.joinToString(", ")) }
    var status by remember(p.id) { mutableStateOf(p.status) }
    var groupId by remember(p.id) { mutableStateOf(p.groupId) }
    var color by remember(p.id) { mutableStateOf(p.color) }
    var icon by remember(p.id) { mutableStateOf(p.icon) }
    // статус сменили не здесь (меню точки на карте) — показать его, а не вернуть прежний автосохранением
    var seenStatus by remember(p.id) { mutableStateOf(p.status) }
    if (p.status != seenStatus) { if (status == seenStatus) status = p.status; seenStatus = p.status }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickIcon by remember { mutableStateOf(false) }
    val edited = p.copy(name = name.trim(), description = desc.trim().ifEmpty { null }, tags = tagsOf(tags),
        groupId = groupId, color = color, icon = icon, lat = pos.first, lon = pos.second).withStatus(status)
    val movedM = if (sel.moved == null) 0.0 else osmand.model.gpx.GpxReader.distanceMeters(p.lat, p.lon, pos.first, pos.second)
    val g = data.groupById[groupId]
    val argb = MarkerIcons.parseColor(color) ?: MarkerIcons.parseColor(g?.color) ?: MarkerIcons.DEFAULT_COLOR
    val iconPx = with(LocalDensity.current) { 40.dp.roundToPx() }
    fun message(e: Point, saved: Point): String {
        val m = osmand.model.gpx.GpxReader.distanceMeters(saved.lat, saved.lon, e.lat, e.lon)
        return if (m > 0.01) "Точка «${e.name}»: перемещена на %.0f м".format(Locale.ROOT, m) else "Точка «${e.name}»: правка"
    }
    // правки сохраняются сами (через секунду после последней и при уходе из карточки)
    // удалена — больше не сохранять (иначе правка при закрытии карточки вернула бы точку)
    val gone = remember(p.id) { booleanArrayOf(false) }
    AutoSave(p.id, edited, p, enabled = !isNew && name.isNotBlank(), stopped = { gone[0] }) { e -> places.savePoint(e, message(e, p)) }
    /** Вернуть, как было при открытии карточки (фото и журнал — нынешние). */
    fun revert() {
        name = opened.name; desc = opened.description.orEmpty(); tags = opened.tags.joinToString(", "); status = opened.status
        groupId = opened.groupId; color = opened.color; icon = opened.icon
        sel.moved = null
        places.savePoint(opened.copy(photos = p.photos, photoInfo = p.photoInfo, log = p.log), "Точка «${opened.name}»: правки отменены")
    }
    // фото можно бросить на карточку: к этой точке (до двух); новая точка сохраняется вместе с ними
    val dropScope = androidx.compose.runtime.rememberCoroutineScope()
    var dropOver by remember { mutableStateOf(false) }
    var dropError by remember(p.id) { mutableStateOf<String?>(null) }
    val nowEdited by androidx.compose.runtime.rememberUpdatedState(edited)
    val nowNew by androidx.compose.runtime.rememberUpdatedState(isNew)
    val nowSaved by androidx.compose.runtime.rememberUpdatedState(onSaved)
    val dropTarget = remember(p.id) {
        object : androidx.compose.ui.draganddrop.DragAndDropTarget {
            override fun onEntered(event: androidx.compose.ui.draganddrop.DragAndDropEvent) { dropOver = true }
            override fun onExited(event: androidx.compose.ui.draganddrop.DragAndDropEvent) { dropOver = false }
            override fun onEnded(event: androidx.compose.ui.draganddrop.DragAndDropEvent) { dropOver = false }
            @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
            override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
                dropOver = false
                val e = event.nativeEvent as? java.awt.dnd.DropTargetDropEvent ?: return false
                val files = droppedFiles(e.transferable)
                if (files.isEmpty()) return false
                dropScope.launch {
                    dropError = null
                    val err = if (nowNew) {
                        val imgs = files.filter { it.isFile && it.extension.lowercase() in PhotoDropState.IMAGE_EXT }
                        val pt = nowEdited.let { it.copy(name = it.name.ifBlank { t("app_photo_point_name_default") }) }
                        if (imgs.isEmpty()) "not an image"
                        else places.createPointWithPhotos(pt, imgs.take(osmand.model.store.Photos.MAX_PER_POINT))
                            .also { if (it == null) { sel.moved = null; nowSaved(pt) } }
                    } else places.addPhotos(p.id, files)
                    dropError = when (err) {
                        null -> null
                        "limit" -> t("app_photo_drop_limit")
                        "not an image" -> t("app_photo_drop_not_image")
                        else -> t("app_photo_error")
                    }
                }
                return true
            }
        }
    }

    Column(Modifier.fillMaxSize()
        .dragAndDropTarget(shouldStartDragAndDrop = { true }, target = dropTarget)
        .then(if (dropOver) Modifier.border(2.dp, MaterialTheme.colorScheme.primary) else Modifier)) {
        CardHeader(if (isNew) t("favourites_context_menu_add") else p.name, onBack) {
            if (!isNew) ShareButton(p.lat, p.lon, p.name, coords.format(p.lat, p.lon), p, data)
            Hint(tr("shared_string_show_on_map")) { IconButton(onClick = { map.showPoint(p.lat, p.lon) }) { Icon(Icons.Filled.MyLocation, null) } }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Hint(t("shared_string_icon")) {
                    Image(MarkerIcons.bitmap(icon ?: g?.icon, argb, edited.shape, iconPx), t("shared_string_icon"),
                        Modifier.clip(CircleShape).clickable { pickIcon = true })
                }
                Spacer(Modifier.width(12.dp))
                val focus = remember { FocusRequester() }
                OutlinedTextField(name, { name = it }, label = { Text(t("shared_string_name")) }, singleLine = true,
                    modifier = Modifier.weight(1f).focusRequester(focus))
                if (isNew) LaunchedEffect(Unit) { focus.requestFocus() }
            }
            if (!isNew) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    if (actions != null) {
                        CardAction(t("app_route_to_here"), Icons.Filled.Directions, Modifier.weight(1f)) { actions.onRoute(edited) }
                        CardAction(t("app_target_set"), Icons.Filled.Flag, Modifier.weight(1f)) { actions.onTarget(edited) }
                        CardAction(t("app_point_move"), Icons.Filled.OpenWith, Modifier.weight(1f)) { actions.onMove(edited) }
                    }
                    CardAction(t("shared_string_delete"), Icons.Filled.Delete, Modifier.weight(1f), MaterialTheme.colorScheme.error) { confirmDelete = true }
                }
                HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            // сначала — что это за место, потом — как оно разложено и раскрашено
            OutlinedTextField(desc, { desc = it }, label = { Text(t("shared_string_description")) }, minLines = 2,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
            dropError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp)) }
            if (dropOver) Text(t("app_photo_drop_here"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            PointPhotos(p, places, isNew, coords, onShow = { la, lo -> map.showPoint(la, lo) }, onMoveHere = { la, lo -> sel.moved = la to lo; map.showPoint(la, lo) })
            ChoiceRow(t("shared_string_status"), listOf(Choice<PointStatus?>(null, t.statusName(null))) +
                PointStatus.entries.map { Choice<PointStatus?>(it, t.statusName(it)) }, status) { status = it }
            GroupPicker(data, groupId, sel, places) { groupId = it }
            OutlinedTextField(tags, { tags = it }, label = { Text(t("app_tags")) }, singleLine = true,
                placeholder = { Text(t("app_tags_hint")) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
            ColorRow(t("shared_string_color"), color, g?.color, data) { color = it }
            if (movedM > 0) Text(t("app_point_moved", formatLength(t, movedM, osmand.app.LengthUnits.KM_M)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
            InfoLine(t("shared_string_location"), coords.format(pos.first, pos.second))
            val sun = remember(pos) { osmand.app.SunPosition.day(pos.first, pos.second) }
            InfoLine(t("app_sun_today"), if (sun.rise == null && sun.set == null) t(if (sun.polarDay) "app_sun_polar_day" else "app_sun_polar_night")
                else "↑ " + (sun.rise?.let { timeOf(t, it) } ?: "—") + "   ↓ " + (sun.set?.let { timeOf(t, it) } ?: "—"))
            p.ele?.let { InfoLine(t("app_elevation"), "%.0f %s".format(Locale.ROOT, it, t("m"))) }
            p.address?.takeIf { it.isNotBlank() }?.let { InfoLine(t("shared_string_address"), it) }
            date(t, p.time)?.let { InfoLine(t("shared_string_time"), it) }
            // откуда точка: трек (открыть), место в Google/Яндексе (в браузер), папка импорта
            p.source?.let { src ->
                src.trackId?.let { id -> data.tracks.firstOrNull { it.id == id && !it.deleted } }?.let { tr ->
                    InfoLine(t("app_source_track"), "«${tr.name}»") { sel.pointId = null; sel.trackId = tr.id }
                }
                src.url?.let { u -> InfoLine(t("app_source_url"), u.substringAfter("://").substringBefore('/')) { openInBrowser(u) } }
                src.from?.let { InfoLine(t("app_source_from"), it) }
            }
            if (p.log.isNotEmpty()) {
                SectionTitle(t("app_log"))
                // запись о треке — с его названием («был рядом» из «Был тут?»)
                p.log.reversed().forEach { e ->
                    val track = e.trackId?.let { id -> data.tracks.firstOrNull { it.id == id }?.name }
                    InfoLine(date(t, e.time) ?: e.time, if (track != null) "${e.text} · «$track»" else e.text)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (!isNew) PublishRow(places, listOf(p.id), emptyList())
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.weight(1f))
            if (isNew) {
                OutlinedButton(onClick = onBack) { Text(t("shared_string_cancel")) }
                Button(onClick = { places.savePoint(edited, "Точка «${edited.name}»: новая"); sel.moved = null; onSaved(edited) },
                    enabled = name.isNotBlank()) { Text(t("shared_string_save")) }
            } else {
                Text(t(if (edited != p) "app_saving" else "app_saved_auto"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterVertically))
                OutlinedButton(onClick = { revert() }, enabled = edited != opened.copy(photos = p.photos, photoInfo = p.photoInfo, log = p.log)) {
                    Text(t("app_revert"))
                }
            }
        }
    }
    if (pickIcon) IconPickerDialog(icon ?: g?.icon, argb, edited.shape, data,
        onDismiss = { pickIcon = false }) { icon = it; pickIcon = false }
    if (confirmDelete) {
        TrackPopup()
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(t("app_delete_point_title")) },
            text = { Text(t("app_delete_point_text", p.name)) },
            confirmButton = { TextButton(onClick = { gone[0] = true; places.savePoint(p.copy(deleted = true), "Точка «${p.name}»: удалена"); confirmDelete = false; onBack() }) {
                Text(t("shared_string_delete")) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(t("shared_string_cancel")) } },
        )
    }
}

@Composable
private fun TrackCard(
    tr: Track, data: PlacesData, places: PlacesController, map: MapController, settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit, onBack: () -> Unit, onEditPlan: (Track) -> Unit = {},
    onSnap: (List<Pair<Double, Double>>, String) -> Unit = { _, _ -> },
    onOpenPoint: (Point) -> Unit = {},
    elevation: osmand.app.ElevationService? = null,
) {
    val t = LocalStrings.current
    val opened = remember(tr.id) { tr }
    var exported by remember(tr.id) { mutableStateOf<String?>(null) }
    var name by remember(tr.id) { mutableStateOf(tr.name) }
    var folder by remember(tr.id) { mutableStateOf(tr.folder) }
    var tags by remember(tr.id) { mutableStateOf(tr.tags.joinToString(", ")) }
    var kind by remember(tr.id) { mutableStateOf(tr.kind) }
    var status by remember(tr.id) { mutableStateOf(tr.status) }
    var color by remember(tr.id) { mutableStateOf(tr.color) }
    var width by remember(tr.id) { mutableStateOf(tr.width) }
    var desc by remember(tr.id) { mutableStateOf(tr.description.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val edited = tr.copy(name = name.trim(), folder = folder.trim().trim('/'), tags = tagsOf(tags), kind = kind, status = status, color = color, width = width, description = desc.trim().ifEmpty { null })
    val gone = remember(tr.id) { booleanArrayOf(false) }
    AutoSave(tr.id, edited, tr, enabled = name.isNotBlank(), stopped = { gone[0] }) { e -> places.saveTrack(e, "Трек «${e.name}»: правка") }
    val revertTo = tr.copy(name = opened.name, folder = opened.folder, tags = opened.tags, kind = opened.kind, status = opened.status, color = opened.color, width = opened.width, description = opened.description)
    val visible = tr.id in settings.visibleTracks
    val st = tr.stats
    fun fit() = map.showTrack(tr)

    Column(Modifier.fillMaxSize()) {
        CardHeader(tr.name, onBack) {
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            Hint(t("app_export_gpx")) { IconButton(onClick = { scope.launch { exported = exportTracks(places, listOf(tr), t)?.text } }) { Icon(Icons.Filled.FileUpload, t("app_export_gpx")) } }
            Hint(t("app_fit_track")) {
                IconButton(onClick = {
                    onSettings { s -> s.withTracksShown(tr.id) }
                    fit()
                }) { Icon(Icons.Filled.ZoomOutMap, null) }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            exported?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
            SwitchRow(t("shared_string_show_on_map"), checked = visible) { v ->
                onSettings { s -> if (v) s.withTracksShown(tr.id) else s.copy(visibleTracks = s.visibleTracks - tr.id) }
                if (v) fit()
            }
            if (tr.kind == TrackKind.PLAN && tr.stats.routePoints >= 2) androidx.compose.material3.FilledTonalButton(onClick = { onEditPlan(tr) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { Text(t("app_route_edit")) }
            OutlinedTextField(name, { name = it }, label = { Text(t("shared_string_name")) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
            OutlinedTextField(desc, { desc = it }, label = { Text(t("shared_string_description")) }, minLines = 2,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
            val folders = (data.tracks.map { it.folder } + data.trackFolders + data.roots.ignoredTracks.main).distinct().sorted()
            ChoiceRow(t("app_folder"), folders.map { Choice(it, it.ifEmpty { t("app_root_folder") }) }, folder) { folder = it }
            var newFolder by remember(tr.id) { mutableStateOf(false) }
            TextButton(onClick = { newFolder = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Filled.CreateNewFolder, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(t("app_folder_new"), maxLines = 1)
            }
            if (newFolder) NewTrackFolderDialog(folder.trim().trim('/'), data.roots.importTracks, onDismiss = { newFolder = false }) { folder = it; places.newTrackFolder(it); newFolder = false }
            OutlinedTextField(folder, { folder = it }, label = { Text(t("app_folder_path")) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
            ChoiceRow(t("app_track_kind"), TrackKind.entries.map { Choice(it, t.kindName(it)) }, kind) {
                kind = it
                // «план пройден» бывает только у плана
                if (it != TrackKind.PLAN && status == TrackStatus.PLAN_DONE) status = null
            }
            ChoiceRow(t("shared_string_status"), listOfNotNull(
                Choice<TrackStatus?>(null, t("app_status_none")),
                if (kind == TrackKind.PLAN) Choice<TrackStatus?>(TrackStatus.PLAN_DONE, t("app_track_plan_done")) else null,
                Choice<TrackStatus?>(TrackStatus.NEEDS_SCOUTING, t("app_status_scouting")),
            ), status) { status = it }
            ColorRow(t("shared_string_color"), color, MarkerIcons.formatColor(PlacesController.trackColor(tr.copy(color = null, kind = kind))), data, "app_color_default") { color = it }
            ChoiceRow(t("app_track_width"), TRACK_WIDTHS.map { (v, k) -> Choice(v, t(k)) }, width) { width = it }
            OutlinedTextField(tags, { tags = it }, label = { Text(t("app_tags")) }, singleLine = true,
                supportingText = { Text(t("app_tags_hint")) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            Spacer(Modifier.height(8.dp))
            date(t, st.start)?.let { s -> InfoLine(t("app_track_start"), s + (date(t, st.end)?.takeIf { it != s }?.let { " — $it" } ?: "")) }
            if (st.lengthMeters > 0) InfoLine(t("app_track_length"), formatLength(t, st.lengthMeters, settings.units))
            InfoLine(t("app_track_points"), "${st.points}" + if (st.segments > 1) " · ${t("app_track_segments", st.segments)}" else "")
            if (st.waypoints > 0) InfoLine(t("shared_string_waypoints"), "${st.waypoints}")
            // точки этого трека (source.trackId) — открываются своей карточкой
            val own = remember(data.revision, tr.id) { data.points.filter { it.source?.trackId == tr.id }.sortedBy { it.time ?: "" } }
            if (own.isNotEmpty()) {
                SectionTitle(t("app_track_own_points", own.size))
                own.forEach { p -> InfoLine(data.groupById[p.groupId]?.name ?: "", p.name.ifBlank { t("app_no_name") }) { onOpenPoint(p) } }
            }
            InfoLine(t("app_file_size"), t.formatSize(tr.sizeBytes))
            if (st.damaged) Text(t("app_track_damaged"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            TrackAnalysis(tr.id, places, map, settings, onSettings)
            TrackEditSection(tr, data.tracks, places, map, settings, onSettings, onSnap, elevation)
            if (tr.kind == TrackKind.RECORDED) Text(t("app_track_recorded_note"), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }
        PublishRow(places, emptyList(), listOf(tr.id))
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { confirmDelete = true }) { Text(t("shared_string_delete"), color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.weight(1f))
            Text(t(if (edited != tr) "app_saving" else "app_saved_auto"), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterVertically))
            OutlinedButton(onClick = {
                name = opened.name; folder = opened.folder; tags = opened.tags.joinToString(", "); kind = opened.kind; status = opened.status; color = opened.color; width = opened.width; desc = opened.description.orEmpty()
                places.saveTrack(revertTo, "Трек «${opened.name}»: правки отменены")
            }, enabled = edited != revertTo) { Text(t("app_revert")) }
        }
    }
    if (confirmDelete) {
        TrackPopup()
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(t("app_delete_track_title")) },
            text = { Text(t("app_delete_point_text", tr.name)) },
            confirmButton = { TextButton(onClick = {
                gone[0] = true
                places.saveTrack(tr.copy(deleted = true), "Трек «${tr.name}»: удалён")
                onSettings { s -> s.copy(visibleTracks = s.visibleTracks - tr.id) }
                confirmDelete = false; onBack()
            }) { Text(t("shared_string_delete")) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(t("shared_string_cancel")) } },
        )
    }
}

/**
 * «Выложить в общий репозиторий»: копия своей точки или трека — в выбранный общий репозиторий
 * (одним щелчком по его имени). У записей из общих репозиториев не показывается.
 */
@Composable
fun PublishRow(places: PlacesController, pointIds: List<String>, trackIds: List<String>) {
    val repos by places.sharedRepos.collectAsState()
    if (repos.isEmpty() || (pointIds + trackIds).any { osmand.app.places.SharedIds.unwrap(it) != null }) return
    val t = LocalStrings.current
    var done by remember(pointIds, trackIds) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(t("app_share_publish"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (r in repos) androidx.compose.material3.AssistChip(onClick = { places.publishShared(r.id, pointIds, trackIds); done = r.name },
                label = { Text(r.name) }, leadingIcon = { Icon(Icons.Filled.FileUpload, null, Modifier.size(18.dp)) })
        }
        done?.let { Text(t("app_share_published", it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    }
}

/**
 * Автосохранение: [value] отличается от сохранённого [saved] — записать через [delayMs] после
 * последней правки, а при уходе (смене [key] или закрытии) — сразу.
 */
@Composable
fun <T> AutoSave(key: Any, value: T, saved: T, enabled: Boolean, delayMs: Long = 1000, stopped: () -> Boolean = { false }, save: (T) -> Unit) {
    val latest by androidx.compose.runtime.rememberUpdatedState(value)
    val latestSaved by androidx.compose.runtime.rememberUpdatedState(saved)
    val latestSave by androidx.compose.runtime.rememberUpdatedState(save)
    val on by androidx.compose.runtime.rememberUpdatedState(enabled)
    androidx.compose.runtime.LaunchedEffect(key, value, enabled) {
        if (enabled && value != saved) { kotlinx.coroutines.delay(delayMs); if (!stopped()) save(value) }
    }
    androidx.compose.runtime.DisposableEffect(key) { onDispose { if (on && !stopped() && latest != latestSaved) latestSave(latest) } }
}

/** Новая папка трека: название — внутри [parent] (галочкой) или в корне; результат — полный путь. */
@Composable
internal fun NewTrackFolderDialog(parent: String, imports: osmand.model.FolderRoot, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val t = LocalStrings.current
    var name by remember { mutableStateOf("") }
    var inside by remember { mutableStateOf(parent.isNotEmpty() && !imports.has(parent)) }
    val full = listOf(if (inside) parent else "", name.trim().replace("/", "-")).filter { it.isNotEmpty() }.joinToString("/")
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(t("app_folder_new")) },
        text = {
            Column {
                val focus = remember { FocusRequester() }
                OutlinedTextField(name, { name = it }, label = { Text(t("shared_string_name")) }, singleLine = true,
                    supportingText = { Text(full) }, modifier = Modifier.fillMaxWidth().focusRequester(focus))
                LaunchedEffect(Unit) { focus.requestFocus() }
                if (parent.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(inside, { inside = it })
                    Text(t("app_folder_new_inside") + " «$parent»")
                }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onDone(full) }) { Text(t("shared_string_ok")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("shared_string_cancel")) } })
}

/**
 * Фильтр по меткам: можно выбрать несколько; «все сразу» — точка с каждой из меток (рыбалка И
 * Карелия), «любая» — хотя бы с одной (пещеры ИЛИ вулканы).
 */
@Composable
private fun TagFilterChip(sel: PlacesSelection, tags: List<Pair<String, Int>>) {
    val t = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    val chosen = sel.tags
    val label = if (chosen.isEmpty()) t("app_tag") else chosen.joinToString(if (sel.tagsAll) " + " else " / ")
    FilterChip(chosen.isNotEmpty(), onClick = { open = true },
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp)) },
        trailingIcon = {
            if (chosen.isNotEmpty()) Icon(Icons.Filled.Close, t("shared_string_clear"), Modifier.size(16.dp).clickable { sel.tags = emptySet() })
            else Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp))
        })
    if (!open) return
    var q by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { open = false }, modifier = Modifier.width(420.dp),
        title = { Text(t("app_tags")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(sel.tagsAll, onClick = { sel.tagsAll = true }, label = { Text(t("app_tags_all")) })
                    FilterChip(!sel.tagsAll, onClick = { sel.tagsAll = false }, label = { Text(t("app_tags_any")) })
                }
                Text(t(if (sel.tagsAll) "app_tags_all_hint" else "app_tags_any_hint"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(q, { q = it }, singleLine = true, label = { Text(t("shared_string_search")) }, modifier = Modifier.fillMaxWidth())
                val qk = Translit.key(q.trim())
                val list = tags.filter { (k, _) -> q.isBlank() || k in chosen || Translit.matches(k, q.trim(), qk) }
                    .sortedByDescending { it.first in chosen }
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(list, key = { it.first }) { (k, n) ->
                        val on = k in chosen
                        Row(Modifier.fillMaxWidth().clickable { sel.tags = if (on) chosen - k else chosen + k }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.Checkbox(on, { sel.tags = if (on) chosen - k else chosen + k })
                            Text(k, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("$n", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(t("shared_string_close")) } },
        dismissButton = { if (chosen.isNotEmpty()) TextButton(onClick = { sel.tags = emptySet() }) { Text(t("shared_string_clear")) } })
}

/** Слой выключен целиком: «глаза» в списке есть, а на карте ничего — сказать и дать включить. */
@Composable
private fun LayerOffRow(text: String, onTurnOn: () -> Unit) =
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
        TextButton(onClick = onTurnOn) { Text(tr("app_own_turn_on")) }
    }
