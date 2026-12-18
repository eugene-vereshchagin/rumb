package osmand.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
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
import osmand.model.Point
import osmand.model.PointStatus
import osmand.model.Track
import osmand.model.TrackKind
import osmand.model.TrackStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Что выбрано в «Моих местах» (и щелчком по карте). */
class PlacesSelection {
    var tab by mutableStateOf(0)
    var query by mutableStateOf("")
    var status by mutableStateOf<PointStatus?>(null)
    var pointId by mutableStateOf<String?>(null)
    var trackId by mutableStateOf<String?>(null)
    val openGroups = mutableStateListOf<String>()
    val openFolders = mutableStateListOf<String>()
}

fun Strings.statusName(s: PointStatus?): String = when (s) {
    null -> this("app_status_none")
    PointStatus.PLANNED -> this("app_status_planned")
    PointStatus.SEEN -> this("app_status_seen")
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
) {
    val data by places.data.collectAsState()
    val error by places.error.collectAsState()
    val point = sel.pointId?.let { id -> data.points.firstOrNull { it.id == id } }
    val track = sel.trackId?.let { id -> data.tracks.firstOrNull { it.id == id } }
    when {
        point != null -> PointCard(point, data, places, map, onBack = { sel.pointId = null })
        track != null -> TrackCard(track, data, places, map, settings, onSettings, onBack = { sel.trackId = null })
        else -> Column(Modifier.fillMaxSize()) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
            PrimaryTabRow(selectedTabIndex = sel.tab) {
                Tab(sel.tab == 0, onClick = { sel.tab = 0 }, text = { Text(tr("app_tab_points", data.points.size)) })
                Tab(sel.tab == 1, onClick = { sel.tab = 1 }, text = { Text(tr("app_tab_tracks", data.tracks.size)) })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = sel.query, onValueChange = { sel.query = it }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (sel.query.isNotEmpty()) IconButton(onClick = { sel.query = "" }) { Icon(Icons.Filled.Close, null) } },
                    placeholder = { Text(tr("app_search_places"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.weight(1f),
                )
                Hint(tr("app_import_osmand")) {
                    IconButton(onClick = onImport) { Icon(Icons.Filled.FileDownload, tr("app_import_osmand")) }
                }
            }
            if (data.points.isEmpty() && data.tracks.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("app_places_empty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onImport) { Text(tr("app_import_osmand")) }
                }
            } else if (sel.tab == 0) {
                PointsList(data, settings, sel, onSettings, map)
            } else {
                TracksList(data, settings, sel, onSettings)
            }
        }
    }
}

@Composable
private fun PointsList(
    data: PlacesData, settings: AppSettings, sel: PlacesSelection,
    onSettings: ((AppSettings) -> AppSettings) -> Unit, map: MapController,
) {
    val t = LocalStrings.current
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(sel.status == null, onClick = { sel.status = null }, label = { Text(t("shared_string_all")) })
        PointStatus.entries.forEach { s ->
            FilterChip(sel.status == s, onClick = { sel.status = if (sel.status == s) null else s }, label = { Text(t.statusName(s)) })
        }
    }
    val q = sel.query.trim()
    val qk = Translit.key(q)
    val filtered = data.points.filter { p ->
        (sel.status == null || p.status == sel.status) &&
            (q.isEmpty() || Translit.matches(p.name, q, qk) || p.description?.let { Translit.matches(it, q, qk) } == true ||
                p.address?.let { Translit.matches(it, q, qk) } == true || p.tags.any { Translit.matches(it, q, qk) })
    }
    val byGroup = filtered.groupBy { it.groupId }
    val groups = data.groups.filter { byGroup.containsKey(it.id) || (q.isEmpty() && sel.status == null) }
    val iconPx = with(LocalDensity.current) { 22.dp.roundToPx() }
    LazyColumn(Modifier.fillMaxSize()) {
        for (g in groups) {
            val pts = byGroup[g.id].orEmpty().sortedBy { it.name.lowercase() }
            val open = g.id in sel.openGroups || q.isNotEmpty() || sel.status != null
            val hidden = g.id in settings.hiddenGroups
            item(key = "g-${g.id}") {
                GroupHeader(
                    title = g.name, count = pts.size, color = MarkerIcons.parseColor(g.color), open = open, hidden = hidden,
                    onToggle = { if (g.id in sel.openGroups) sel.openGroups.remove(g.id) else sel.openGroups.add(g.id) },
                    onVisibility = {
                        onSettings { s -> s.copy(hiddenGroups = if (hidden) s.hiddenGroups - g.id else s.hiddenGroups + g.id) }
                    },
                )
            }
            if (open) items(pts, key = { it.id }) { p -> PointRow(p, data, iconPx, t) { sel.pointId = p.id; map.showPoint(p.lat, p.lon) } }
        }
        val loose = byGroup[null].orEmpty()
        if (loose.isNotEmpty()) {
            item(key = "g-none") { GroupHeader(t("app_no_group"), loose.size, null, true, false, {}, null) }
            items(loose, key = { it.id }) { p -> PointRow(p, data, iconPx, t) { sel.pointId = p.id; map.showPoint(p.lat, p.lon) } }
        }
        if (filtered.isEmpty()) item { Text(t("app_nothing_found"), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun GroupHeader(
    title: String, count: Int, color: Int?, open: Boolean, hidden: Boolean,
    onToggle: () -> Unit, onVisibility: (() -> Unit)?,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.clickable(onClick = onToggle).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (color != null) Box(Modifier.size(12.dp).background(Color(color), CircleShape)) else Icon(Icons.Filled.Folder, null, Modifier.size(16.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
                color = if (hidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            Text("$count", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onVisibility != null) {
                IconButton(onClick = onVisibility) {
                    Icon(if (hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, null,
                        tint = if (hidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
                }
            } else Spacer(Modifier.width(12.dp))
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.padding(end = 8.dp))
        }
    }
}

@Composable
private fun PointRow(p: Point, data: PlacesData, iconPx: Int, t: Strings, onClick: () -> Unit) {
    val g = data.group(p)
    val color = MarkerIcons.parseColor(p.color) ?: MarkerIcons.parseColor(g?.color) ?: MarkerIcons.DEFAULT_COLOR
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(MarkerIcons.bitmap(p.icon ?: g?.icon, color, p.background ?: g?.background, iconPx), null)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name.ifBlank { "—" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            val sub = listOfNotNull(
                p.status?.let { t.statusName(it) },
                p.tags.takeIf { it.isNotEmpty() }?.joinToString(", "),
                p.address?.takeIf { it.isNotBlank() && it != "No address determined" },
            ).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TracksList(
    data: PlacesData, settings: AppSettings, sel: PlacesSelection, onSettings: ((AppSettings) -> AppSettings) -> Unit,
) {
    val t = LocalStrings.current
    val q = sel.query.trim()
    val qk = Translit.key(q)
    val filtered = data.tracks.filter { tr ->
        q.isEmpty() || Translit.matches(tr.name, q, qk) || Translit.matches(tr.folder, q, qk) || tr.tags.any { Translit.matches(it, q, qk) }
    }
    val byFolder = filtered.groupBy { it.folder }.toSortedMap(compareBy { it.lowercase() })
    LazyColumn(Modifier.fillMaxSize()) {
        for ((folder, list) in byFolder) {
            val open = folder in sel.openFolders || q.isNotEmpty()
            val shown = list.count { it.id in settings.visibleTracks }
            item(key = "f-$folder") {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.clickable { if (folder in sel.openFolders) sel.openFolders.remove(folder) else sel.openFolders.add(folder) }
                        .padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Folder, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                        Text(folder.ifEmpty { t("app_root_folder") }, style = MaterialTheme.typography.titleSmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(if (shown > 0) "$shown / ${list.size}" else "${list.size}", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // показать или скрыть всю папку
                        IconButton(onClick = {
                            val ids = list.map { it.id }.toSet()
                            onSettings { s -> s.copy(visibleTracks = if (shown == list.size) s.visibleTracks - ids else s.visibleTracks + ids) }
                        }) {
                            Icon(if (shown > 0) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, null,
                                tint = if (shown > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.padding(end = 8.dp))
                    }
                }
            }
            if (open) items(list.sortedByDescending { it.stats.start ?: it.name }, key = { it.id }) { tr ->
                val visible = tr.id in settings.visibleTracks
                Row(Modifier.fillMaxWidth().clickable { sel.trackId = tr.id }.padding(start = 4.dp, end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(visible, onCheckedChange = { v ->
                        onSettings { s -> s.copy(visibleTracks = if (v) s.visibleTracks + tr.id else s.visibleTracks - tr.id) }
                    })
                    Column(Modifier.weight(1f)) {
                        Text(tr.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text(trackSummary(t, tr, settings.units), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (filtered.isEmpty()) item { Text(t("app_nothing_found"), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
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
    tr.status?.let { if (it == TrackStatus.PLAN_DONE) t("app_track_plan_done") else t("app_status_scouting") },
).joinToString(" · ")

/** Заголовок карточки с кнопкой «назад». */
@Composable
private fun CardHeader(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("shared_string_back")) }
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        actions()
    }
    HorizontalDivider()
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 3.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

private fun tagsOf(s: String) = s.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

@Composable
private fun PointCard(p: Point, data: PlacesData, places: PlacesController, map: MapController, onBack: () -> Unit) {
    val t = LocalStrings.current
    var name by remember(p.id, p) { mutableStateOf(p.name) }
    var desc by remember(p.id, p) { mutableStateOf(p.description.orEmpty()) }
    var tags by remember(p.id, p) { mutableStateOf(p.tags.joinToString(", ")) }
    var status by remember(p.id, p) { mutableStateOf(p.status) }
    var groupId by remember(p.id, p) { mutableStateOf(p.groupId) }
    var confirmDelete by remember { mutableStateOf(false) }
    val edited = p.copy(name = name.trim(), description = desc.trim().ifEmpty { null }, tags = tagsOf(tags), status = status,
        groupId = groupId, background = status?.osmandBackground ?: p.background)
    val changed = edited != p
    val g = data.groupById[groupId]
    val color = MarkerIcons.parseColor(p.color) ?: MarkerIcons.parseColor(g?.color) ?: MarkerIcons.DEFAULT_COLOR
    val iconPx = with(LocalDensity.current) { 40.dp.roundToPx() }

    Column(Modifier.fillMaxSize()) {
        CardHeader(p.name, onBack) {
            Hint(tr("shared_string_show_on_map")) { IconButton(onClick = { map.showPoint(p.lat, p.lon) }) { Icon(Icons.Filled.MyLocation, null) } }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(MarkerIcons.bitmap(p.icon ?: g?.icon, color, edited.background ?: g?.background, iconPx), null)
                Spacer(Modifier.width(12.dp))
                OutlinedTextField(name, { name = it }, label = { Text(t("shared_string_name")) }, singleLine = true, modifier = Modifier.weight(1f))
            }
            ChoiceRow(t("shared_string_status"), listOf(Choice<PointStatus?>(null, t.statusName(null))) +
                PointStatus.entries.map { Choice<PointStatus?>(it, t.statusName(it)) }, status) { status = it }
            ChoiceRow(t("shared_string_group"), listOf(Choice<String?>(null, t("app_no_group"))) +
                data.groups.map { Choice<String?>(it.id, it.name) }, groupId) { groupId = it }
            OutlinedTextField(tags, { tags = it }, label = { Text(t("app_tags")) }, singleLine = true,
                supportingText = { Text(t("app_tags_hint")) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            OutlinedTextField(desc, { desc = it }, label = { Text(t("shared_string_description")) }, minLines = 2,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
            Spacer(Modifier.height(8.dp))
            InfoLine(t("shared_string_location"), "%.6f, %.6f".format(Locale.ROOT, p.lat, p.lon))
            p.ele?.let { InfoLine(t("app_elevation"), "%.0f %s".format(Locale.ROOT, it, t("m"))) }
            p.address?.takeIf { it.isNotBlank() }?.let { InfoLine(t("shared_string_address"), it) }
            date(t, p.time)?.let { InfoLine(t("shared_string_time"), it) }
            if (p.log.isNotEmpty()) {
                SectionTitle(t("app_log"))
                p.log.reversed().forEach { InfoLine(date(t, it.time) ?: it.time, it.text) }
            }
            Spacer(Modifier.height(12.dp))
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { confirmDelete = true }) { Text(t("shared_string_delete"), color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { name = p.name; desc = p.description.orEmpty(); tags = p.tags.joinToString(", "); status = p.status; groupId = p.groupId },
                enabled = changed) { Text(t("shared_string_cancel")) }
            Button(onClick = { places.savePoint(edited, "Точка «${edited.name}»: правка") }, enabled = changed && name.isNotBlank()) {
                Text(t("shared_string_save"))
            }
        }
    }
    if (confirmDelete) {
        TrackPopup()
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(t("app_delete_point_title")) },
            text = { Text(t("app_delete_point_text", p.name)) },
            confirmButton = { TextButton(onClick = { places.savePoint(p.copy(deleted = true), "Точка «${p.name}»: удалена"); confirmDelete = false; onBack() }) {
                Text(t("shared_string_delete")) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(t("shared_string_cancel")) } },
        )
    }
}

@Composable
private fun TrackCard(
    tr: Track, data: PlacesData, places: PlacesController, map: MapController, settings: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit, onBack: () -> Unit,
) {
    val t = LocalStrings.current
    var name by remember(tr.id, tr) { mutableStateOf(tr.name) }
    var folder by remember(tr.id, tr) { mutableStateOf(tr.folder) }
    var tags by remember(tr.id, tr) { mutableStateOf(tr.tags.joinToString(", ")) }
    var kind by remember(tr.id, tr) { mutableStateOf(tr.kind) }
    var status by remember(tr.id, tr) { mutableStateOf(tr.status) }
    var confirmDelete by remember { mutableStateOf(false) }
    val edited = tr.copy(name = name.trim(), folder = folder.trim().trim('/'), tags = tagsOf(tags), kind = kind, status = status)
    val changed = edited != tr
    val visible = tr.id in settings.visibleTracks
    val st = tr.stats
    fun fit() {
        if (st.minLat != null && st.minLon != null && st.maxLat != null && st.maxLon != null) map.showArea(st.minLat!!, st.minLon!!, st.maxLat!!, st.maxLon!!)
    }

    Column(Modifier.fillMaxSize()) {
        CardHeader(tr.name, onBack) {
            Hint(t("app_fit_track")) {
                IconButton(onClick = {
                    if (!visible) onSettings { s -> s.copy(visibleTracks = s.visibleTracks + tr.id) }
                    fit()
                }) { Icon(Icons.Filled.ZoomOutMap, null) }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            SwitchRow(t("shared_string_show_on_map"), checked = visible) { v ->
                onSettings { s -> s.copy(visibleTracks = if (v) s.visibleTracks + tr.id else s.visibleTracks - tr.id) }
                if (v) fit()
            }
            OutlinedTextField(name, { name = it }, label = { Text(t("shared_string_name")) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
            val folders = data.tracks.map { it.folder }.distinct().sorted()
            ChoiceRow(t("app_folder"), folders.map { Choice(it, it.ifEmpty { t("app_root_folder") }) }, folder) { folder = it }
            OutlinedTextField(folder, { folder = it }, label = { Text(t("app_folder_path")) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
            ChoiceRow(t("app_track_kind"), listOf(Choice(TrackKind.RECORDED, t("app_kind_recorded")), Choice(TrackKind.PLAN, t("app_kind_plan"))), kind) { kind = it }
            ChoiceRow(t("shared_string_status"), listOf(
                Choice<TrackStatus?>(null, t("app_status_none")),
                Choice<TrackStatus?>(TrackStatus.PLAN_DONE, t("app_track_plan_done")),
                Choice<TrackStatus?>(TrackStatus.NEEDS_SCOUTING, t("app_status_scouting")),
            ), status) { status = it }
            OutlinedTextField(tags, { tags = it }, label = { Text(t("app_tags")) }, singleLine = true,
                supportingText = { Text(t("app_tags_hint")) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            Spacer(Modifier.height(8.dp))
            date(t, st.start)?.let { s -> InfoLine(t("app_track_start"), s + (date(t, st.end)?.takeIf { it != s }?.let { " — $it" } ?: "")) }
            if (st.lengthMeters > 0) InfoLine(t("app_track_length"), formatLength(t, st.lengthMeters, settings.units))
            InfoLine(t("app_track_points"), "${st.points}" + if (st.segments > 1) " · ${t("app_track_segments", st.segments)}" else "")
            if (st.waypoints > 0) InfoLine(t("shared_string_waypoints"), "${st.waypoints}")
            InfoLine(t("app_file_size"), t.formatSize(tr.sizeBytes))
            if (st.damaged) Text(t("app_track_damaged"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            if (tr.kind == TrackKind.RECORDED) Text(t("app_track_recorded_note"), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { confirmDelete = true }) { Text(t("shared_string_delete"), color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { name = tr.name; folder = tr.folder; tags = tr.tags.joinToString(", "); kind = tr.kind; status = tr.status },
                enabled = changed) { Text(t("shared_string_cancel")) }
            Button(onClick = { places.saveTrack(edited, "Трек «${edited.name}»: правка") }, enabled = changed && name.isNotBlank()) {
                Text(t("shared_string_save"))
            }
        }
    }
    if (confirmDelete) {
        TrackPopup()
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(t("app_delete_track_title")) },
            text = { Text(t("app_delete_point_text", tr.name)) },
            confirmButton = { TextButton(onClick = {
                places.saveTrack(tr.copy(deleted = true), "Трек «${tr.name}»: удалён")
                onSettings { s -> s.copy(visibleTracks = s.visibleTracks - tr.id) }
                confirmDelete = false; onBack()
            }) { Text(t("shared_string_delete")) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(t("shared_string_cancel")) } },
        )
    }
}
