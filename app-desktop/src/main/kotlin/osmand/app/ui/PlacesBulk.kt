package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import osmand.app.withTracksShown
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.i18n.tr
import osmand.app.places.MarkerIcons
import osmand.app.places.PlacesController
import osmand.app.places.PlacesData
import osmand.app.places.SharedIds
import osmand.model.Group
import osmand.model.Point
import osmand.model.PointStatus
import osmand.model.Track
import osmand.model.TrackKind
import osmand.model.TrackStatus
import osmand.model.withStatus
import java.io.File

/** Сообщение под списком: что сделано и, если можно, отмена. */
class ListUndo(val text: String, val undo: (() -> Unit)? = null)

/** Открытое окно действия [what] над [ids] — отмеченными, одной строкой или всей папкой. */
internal class ListAsk(val what: String, val ids: Set<String>)

/** Треки — в файлы GPX: один — куда скажут, несколько — в папку, по файлу на трек (чужие файлы не затираются). */
internal suspend fun exportTracks(places: PlacesController, list: List<Track>, t: Strings): ListUndo? {
    val one = list.singleOrNull()
    if (one != null) {
        val path = SystemDialogs.saveFile(t("app_export_tracks"), safeFileName(one.name) + ".gpx", "*.gpx") ?: return null
        val out = File(path).let { if (it.extension.isEmpty()) File("$path.gpx") else it }
        return ListUndo(runCatching { places.trackFile(one.id)!!.copyTo(out, overwrite = true); t("app_export_tracks_done", 1, out.path) }.getOrElse { t("app_error", it.message) })
    }
    val dir = File(SystemDialogs.folder(t("app_export_tracks")) ?: return null)
    return ListUndo(runCatching { t("app_export_tracks_done", withContext(Dispatchers.IO) { copyTracks(list.map { it.name to places.trackFile(it.id) }, dir) }, dir.path) }
        .getOrElse { t("app_error", it.message) })
}

/** Файлы [list] (имя трека и его GPX) — в [dir]; занятое имя — «имя (2).gpx». Возвращает, сколько записано. */
internal fun copyTracks(list: List<Pair<String, File?>>, dir: File): Int = list.count { (name, src) ->
    if (src == null) return@count false
    val base = safeFileName(name)
    val to = generateSequence(1) { it + 1 }.map { File(dir, if (it == 1) "$base.gpx" else "$base ($it).gpx") }.first { !it.exists() }
    src.copyTo(to); true
}

/**
 * Изменить точки [old] разом. Отмена возвращает только то, что менялось ([back]: нынешняя точка и
 * прежняя), — правки, сделанные после, не теряются.
 */
internal fun PlacesSelection.changePoints(places: PlacesController, old: List<Point>, what: String, label: String,
                                          back: (Point, Point) -> Point, change: (Point) -> Point) {
    if (old.isEmpty()) return
    val new = old.map(change)
    places.savePoints(new, if (old.size == 1) "Точка «${old[0].name}»: $what" else "Точки (${old.size}): $what")
    // переезд в общий репозиторий назад не отменить: там это уже другая точка
    undo = if (new.any { p -> SharedIds.repo(p.id) != SharedIds.repo(p.groupId) }) null else ListUndo(label) {
        val now = places.data.value.let { d -> (d.points + d.ignored?.points.orEmpty()).associateBy { it.id } }
        places.savePoints(old.map { o -> now[o.id]?.let { back(it, o) } ?: o }, "Отмена — точки (${old.size}): $what")
    }
}

/** То же с треками. */
internal fun PlacesSelection.changeTracks(places: PlacesController, old: List<Track>, what: String, label: String,
                                          back: (Track, Track) -> Track, change: (Track) -> Track) {
    if (old.isEmpty()) return
    places.saveTracks(old.map(change), if (old.size == 1) "Трек «${old[0].name}»: $what" else "Треки (${old.size}): $what")
    undo = ListUndo(label) {
        val now = places.data.value.let { d -> (d.tracks + d.ignored?.tracks.orEmpty()).associateBy { it.id } }
        places.saveTracks(old.map { o -> now[o.id]?.let { back(it, o) } ?: o }, "Отмена — треки (${old.size}): $what")
    }
}

/** Точки — в папку [gid] (null — без папки). Чужую точку можно класть только в папки её же репозитория. */
internal fun PlacesSelection.movePoints(places: PlacesController, data: PlacesData, pts: List<Point>, gid: String?, t: Strings) {
    val name = data.groupById[gid]?.name ?: t("app_no_group")
    val can = pts.filter { it.groupId != gid && (SharedIds.repo(it.id) == null || SharedIds.repo(it.id) == SharedIds.repo(gid)) }
    changePoints(places, can, "в папку «$name»", t("app_moved_to", can.size, name), { now, o -> now.copy(groupId = o.groupId) }) { it.copy(groupId = gid) }
}

/** Свои треки — в папку [folder] («» — в корень). */
internal fun PlacesSelection.moveTracks(places: PlacesController, list: List<Track>, folder: String, t: Strings) {
    val name = folder.ifEmpty { t("app_root_folder") }
    val can = list.filter { it.folder != folder && SharedIds.repo(it.id) == null }
    changeTracks(places, can, "в папку «$name»", t("app_moved_to", can.size, name), { now, o -> now.copy(folder = o.folder) }) { it.copy(folder = folder) }
}

@Composable
internal fun UndoBar(sel: PlacesSelection) {
    val u = sel.undo ?: return
    Surface(color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(u.text, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            u.undo?.let { undo -> TextButton(onClick = { sel.undo = null; undo() }) { Text(tr("shared_string_undo"), color = MaterialTheme.colorScheme.inversePrimary) } }
            IconButton(onClick = { sel.undo = null }) { Icon(Icons.Filled.Close, tr("shared_string_close")) }
        }
    }
}

@Composable
private fun BulkFrame(count: Int, found: Int, onAll: () -> Unit, onNone: () -> Unit, content: @Composable () -> Unit) {
    HorizontalDivider()
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("app_checked_n", count), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (found > count) TextButton(onClick = onAll) { Text(tr("app_check_all_found", found)) }
                TextButton(onClick = onNone) { Text(tr("app_uncheck")) }
            }
            content()
        }
    }
}

@Composable
private fun TagDialog(onDismiss: () -> Unit, onAdd: (List<String>) -> Unit) {
    var text by remember { mutableStateOf("") }
    TrackPopup()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(tr("app_add_tag")) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, label = { Text(tr("app_tags")) }) },
        confirmButton = { TextButton(enabled = tagsOf(text).isNotEmpty(), onClick = { onAdd(tagsOf(text)) }) { Text(tr("shared_string_add")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("shared_string_cancel")) } })
}

@Composable
private fun DeleteDialog(title: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    TrackPopup()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        confirmButton = { TextButton(onClick = onDelete) { Text(tr("shared_string_delete"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("shared_string_cancel")) } })
}

/** Цвет для всех отмеченных; [current] — общий, если он один. */
@Composable
private fun ColorDialog(current: String?, base: String?, hint: String, data: PlacesData, onDismiss: () -> Unit, onSelect: (String?) -> Unit) {
    TrackPopup()
    AlertDialog(onDismissRequest = onDismiss, text = { ColorRow(tr("shared_string_color"), current, base, data, hint, onSelect) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("shared_string_cancel")) } })
}

internal val TRACK_WIDTHS = listOf("thin" to "app_width_thin", null to "app_width_normal", "bold" to "app_width_bold")

/** Цвет и толщина треков [list]; меняется только то, что выбрали: разные цвета сами не станут одним. */
@Composable
private fun TrackLookDialog(list: List<Track>, data: PlacesData, onDismiss: () -> Unit, onApply: ((Track) -> Track) -> Unit) {
    val t = LocalStrings.current
    val sameColor = list.map { it.color }.distinct().size == 1
    val sameWidth = list.map { it.width }.distinct().size == 1
    var color by remember { mutableStateOf(if (sameColor) list[0].color else MIXED) }
    var width by remember { mutableStateOf(if (sameWidth) list[0].width else MIXED) }
    var colorSet by remember { mutableStateOf(false) }
    var widthSet by remember { mutableStateOf(false) }
    TrackPopup()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t("app_track_look")) }, text = {
        Column {
            ColorRow(t("shared_string_color"), color, MarkerIcons.formatColor(PlacesController.trackColor(list[0].copy(color = null))), data, "app_color_default") { color = it; colorSet = true }
            ChoiceRow(t("app_track_width"), TRACK_WIDTHS.map { (v, k) -> Choice(v, t(k)) }, width) { width = it; widthSet = true }
        }
    }, confirmButton = { TextButton(enabled = colorSet || widthSet, onClick = {
        onApply { tr -> tr.copy(color = if (colorSet) color else tr.color, width = if (widthSet) width else tr.width) }
    }) { Text(t("shared_string_apply")) } }, dismissButton = { TextButton(onClick = onDismiss) { Text(t("shared_string_cancel")) } })
}

/** У отмеченных разные значения: ни одно не выбрано. */
private const val MIXED = "mixed"

/** Действия над отмеченными точками. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PointsBulkBar(data: PlacesData, sel: PlacesSelection, found: List<Point>, places: PlacesController) {
    val t = LocalStrings.current
    val pts = data.points.filter { it.id in sel.checked }
    if (pts.isEmpty()) return
    val ids = pts.map { it.id }.toSet()
    val done = t("app_changed_n", pts.size)
    BulkFrame(pts.size, found.size, onAll = { sel.checked = found.map { it.id }.toSet() }, onNone = { sel.checked = emptySet() }) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (listOf<PointStatus?>(null) + PointStatus.entries).forEach { st ->
                FilterChip(selected = pts.all { it.status == st }, label = { Text(t.statusName(st), maxLines = 1) }, onClick = {
                    sel.changePoints(places, pts, "статус «${t.statusName(st)}»", done,
                        { now, o -> now.copy(status = o.status, background = o.background) }) { it.withStatus(st) }
                })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { sel.ask = ListAsk("folder", ids) }) { Text(t("app_to_group")) }
            OutlinedButton(onClick = { sel.ask = ListAsk("color", ids) }) { Text(t("shared_string_color")) }
            OutlinedButton(onClick = { sel.ask = ListAsk("icon", ids) }) { Text(t("shared_string_icon")) }
            OutlinedButton(onClick = { sel.ask = ListAsk("tag", ids) }) { Text(t("app_add_tag")) }
            TextButton(onClick = { sel.ask = ListAsk("delete", ids) }) { Text(t("shared_string_delete"), color = MaterialTheme.colorScheme.error) }
        }
    }
}

/** Окна действий над точками ([PlacesSelection.ask]). */
@Composable
internal fun PointsDialogs(data: PlacesData, sel: PlacesSelection, places: PlacesController) {
    val ask = sel.ask ?: return
    val t = LocalStrings.current
    val pts = data.points.filter { it.id in ask.ids }
    if (pts.isEmpty()) return
    val done = t("app_changed_n", pts.size)
    val close = { sel.ask = null }
    when (ask.what) {
        // «» — ничего не выбрано (null значило бы «без папки»)
        "folder" -> FolderDialog(t("app_to_group"), data.allGroups.filter { !it.deleted }, data.points.groupingBy { it.groupId }.eachCount(), "",
            onDismiss = close) { gid -> close(); sel.movePoints(places, data, pts, gid, t) }
        "color" -> ColorDialog(pts.map { it.color }.distinct().singleOrNull(), pts.map { data.group(it)?.color }.distinct().singleOrNull(),
            "app_color_of_group", data, close) { c ->
            close(); sel.changePoints(places, pts, "цвет", done, { now, o -> now.copy(color = o.color) }) { it.copy(color = c) }
        }
        "icon" -> IconPickerDialog(pts.map { it.icon }.distinct().singleOrNull(),
            MarkerIcons.parseColor(pts[0].color) ?: MarkerIcons.parseColor(data.group(pts[0])?.color) ?: MarkerIcons.DEFAULT_COLOR, "circle", data, onDismiss = close) { i ->
            close(); sel.changePoints(places, pts, "значок", done, { now, o -> now.copy(icon = o.icon) }) { it.copy(icon = i) }
        }
        "tag" -> TagDialog(close) { add ->
            close(); sel.changePoints(places, pts, "метки ${add.joinToString(", ")}", done, { now, o -> now.copy(tags = o.tags) }) { it.copy(tags = (it.tags + add).distinct()) }
        }
        "delete" -> DeleteDialog(t("app_delete_points_title", pts.size), close) {
            close(); sel.checked -= ask.ids
            sel.changePoints(places, pts, "удалены", t("app_deleted_n", pts.size), { _, o -> o }) { it.copy(deleted = true) }
        }
    }
}

internal fun osmand.app.i18n.Strings.kindName(k: TrackKind) = this(when (k) { TrackKind.RECORDED -> "app_kind_recorded"; TrackKind.PLAN -> "app_kind_plan" })

/** Другой вид; «план пройден» бывает только у плана. */
internal fun Track.withKind(k: TrackKind) = copy(kind = k, status = status.takeIf { k == TrackKind.PLAN || it != TrackStatus.PLAN_DONE })

/** Действия над отмеченными треками. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TracksBulkBar(data: PlacesData, settings: AppSettings, sel: PlacesSelection, found: List<Track>,
                           onSettings: ((AppSettings) -> AppSettings) -> Unit, places: PlacesController) {
    val t = LocalStrings.current
    val list = data.tracks.filter { it.id in sel.checkedTracks }
    if (list.isEmpty()) return
    val ids = list.map { it.id }.toSet()
    val scope = rememberCoroutineScope()
    val done = t("app_changed_n", list.size)
    val own = list.any { SharedIds.repo(it.id) == null }
    BulkFrame(list.size, found.size, onAll = { sel.checkedTracks = found.map { it.id }.toSet() }, onNone = { sel.checkedTracks = emptySet() }) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (k in TrackKind.entries) FilterChip(selected = list.all { it.kind == k }, label = { Text(t.kindName(k), maxLines = 1) }, onClick = {
                sel.changeTracks(places, list, "вид «${t.kindName(k)}»", done, { now, o -> now.copy(kind = o.kind, status = o.status) }) { it.withKind(k) }
            })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // «план пройден» — только если отмечены одни планы
            listOfNotNull<Pair<TrackStatus?, String>>(null to t("app_status_none"),
                (TrackStatus.PLAN_DONE to t("app_track_plan_done")).takeIf { list.all { it.kind == TrackKind.PLAN } },
                TrackStatus.NEEDS_SCOUTING to t("app_status_scouting")).forEach { (st, name) ->
                FilterChip(selected = list.all { it.status == st }, label = { Text(name, maxLines = 1) }, onClick = {
                    sel.changeTracks(places, list, "статус «$name»", done, { now, o -> now.copy(status = o.status) }) { it.copy(status = st) }
                })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!sel.ignored) {
                OutlinedButton(onClick = { onSettings { s -> s.withTracksShown(ids) } },
                    enabled = !settings.showTracks || ids.any { it !in settings.visibleTracks }) { Text(t("shared_string_show_on_map")) }
                OutlinedButton(onClick = { onSettings { s -> s.copy(visibleTracks = s.visibleTracks - ids) } },
                    enabled = ids.any { it in settings.visibleTracks }) { Text(t("app_eye_hide")) }
            }
            if (own) OutlinedButton(onClick = { sel.ask = ListAsk("folder", ids) }) { Text(t("app_to_group")) }
            OutlinedButton(onClick = { sel.ask = ListAsk("look", ids) }) { Text(t("app_track_look")) }
            OutlinedButton(onClick = { sel.ask = ListAsk("tag", ids) }) { Text(t("app_add_tag")) }
            OutlinedButton(onClick = { scope.launch { exportTracks(places, list, t)?.let { sel.undo = it } } }) { Text("GPX…") }
            TextButton(onClick = { sel.ask = ListAsk("delete", ids) }) { Text(t("shared_string_delete"), color = MaterialTheme.colorScheme.error) }
        }
    }
}

/** Окна действий над треками. */
@Composable
internal fun TracksDialogs(data: PlacesData, sel: PlacesSelection, places: PlacesController) {
    val ask = sel.ask ?: return
    val t = LocalStrings.current
    val list = data.tracks.filter { it.id in ask.ids }
    if (list.isEmpty()) return
    val done = t("app_changed_n", list.size)
    val close = { sel.ask = null }
    when (ask.what) {
        "folder" -> {
            val folders = (data.trackFolders + data.folderRecords.map { it.name } + data.roots.ignoredTracks.main).distinct()
            FolderDialog(t("app_to_group"), folders.map { Group(it, it) }, data.tracks.groupingBy { tr -> tr.folder.ifEmpty { null } }.eachCount(), "",
                onDismiss = close, onNew = { sel.ask = ListAsk("new", ask.ids) }, dots = false, none = t("app_root_folder")) { f -> close(); sel.moveTracks(places, list, f.orEmpty(), t) }
        }
        "new" -> NewTrackFolderDialog("", data.roots.importTracks, onDismiss = close) { f -> close(); sel.moveTracks(places, list, f, t) }
        "look" -> TrackLookDialog(list, data, close) { change ->
            close(); sel.changeTracks(places, list, "цвет и толщина", done, { now, o -> now.copy(color = o.color, width = o.width) }, change)
        }
        "tag" -> TagDialog(close) { add ->
            close(); sel.changeTracks(places, list, "метки ${add.joinToString(", ")}", done, { now, o -> now.copy(tags = o.tags) }) { it.copy(tags = (it.tags + add).distinct()) }
        }
        "delete" -> DeleteDialog(t("app_delete_tracks_title", list.size), close) {
            close(); sel.checkedTracks -= ask.ids
            sel.changeTracks(places, list, "удалены", t("app_deleted_n", list.size), { _, o -> o }) { it.copy(deleted = true) }
        }
    }
}
