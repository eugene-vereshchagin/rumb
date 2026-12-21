package osmand.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.places.MarkerIcons
import osmand.app.places.PlacesController
import osmand.app.places.PlacesData
import osmand.model.Group
import osmand.model.Point
import osmand.model.cleanup.ImportSort

/** Папка источника импорта и её точки. */
internal class ImportFolder(val source: String, val points: List<Point>)

/** Точки группы «Импорт» по папкам источника, самые полные — первыми. Без папки — «». */
internal fun importFolders(data: PlacesData): List<ImportFolder> =
    data.points.filter { !it.deleted && isImportPoint(data, it) }
        .groupBy { ImportSort.sourceOf(it) ?: importSubfolder(data, it) }
        .map { (k, v) -> ImportFolder(k, v.sortedBy { it.name.lowercase() }) }
        .sortedWith(compareByDescending<ImportFolder> { it.points.size }.thenBy { it.source })

/** Без пути источника — подпапка импорта из имени группы: «Импорт/Телефон Васи/Plans» → «Телефон Васи › Plans». */
private fun importSubfolder(data: PlacesData, p: Point): String =
    data.group(p)?.name?.removePrefix(IMPORT_GROUP_NAME)?.trim('/')?.split('/')?.filter { it.isNotBlank() }
        ?.joinToString(ImportSort.SEP).orEmpty()

internal fun isImportPoint(data: PlacesData, p: Point): Boolean {
    val g = data.group(p) ?: return false
    return g.from == null && g.name.startsWith(IMPORT_GROUP_NAME) && !p.id.startsWith("s~")
}

/** Группа импорта — новые точки, которые разбираются по своим группам. */
internal const val IMPORT_GROUP_NAME = osmand.model.cleanup.ImportSort.GROUP_NAME

/**
 * Разбор импорта: папки источника («Яндекс › Еда»), у выбранной точки — группы кнопками
 * (клавиши 1–9), разобранная уходит из списка. Выбор группы запоминается для папки, и тогда
 * всю папку можно перенести одним нажатием.
 */
@Composable
internal fun ImportSortTab(places: PlacesController, map: MapController, data: PlacesData, folders: List<ImportFolder>, sel: CleanupSelection) {
    val t = LocalStrings.current
    val focus = remember { FocusRequester() }
    val remembered = remember(data.revision) { places.importGroups() }
    val groups = remember(data.revision) { data.groups.filter { !it.deleted && it.from == null && !it.name.startsWith(IMPORT_GROUP_NAME) } }
    val counts = remember(data.revision) { data.points.filter { !it.deleted }.groupingBy { it.groupId }.eachCount() }
    val folder = folders.firstOrNull { it.source == sel.impSource } ?: folders.firstOrNull()
    val point = folder?.let { f -> f.points.firstOrNull { it.id == sel.impPointId } ?: f.points.getOrNull(sel.impIndex.coerceIn(0, f.points.size - 1)) }
    val suggested = folder?.let { ImportSort.suggest(it.source, groups, remembered) }
    // кнопки групп: предложенная, недавние, самые наполненные
    val shown = remember(suggested?.id, sel.recentGroups, groups, counts) {
        (listOfNotNull(suggested?.id) + sel.recentGroups + groups.sortedByDescending { counts[it.id] ?: 0 }.map { it.id })
            .distinct().mapNotNull { id -> groups.firstOrNull { it.id == id } }.take(9)
    }
    var all by remember { mutableStateOf(false) }
    val leaf = folder?.source?.takeIf { it.isNotEmpty() }?.let { ImportSort.leaf(it) }
    val newName = leaf?.takeIf { l -> groups.none { it.name.equals(l, ignoreCase = true) } }

    LaunchedEffect(point?.id) {
        point ?: return@LaunchedEffect
        sel.impSource = folder.source
        sel.impPointId = point.id
        sel.impIndex = folder.points.indexOf(point)
        map.showPoint(point.lat, point.lon, 16f)
        runCatching { focus.requestFocus() }
    }

    fun move(p: Point, g: Group, created: Group? = null) {
        sel.impPointId = null
        sel.recentGroups = (listOf(g.id) + sel.recentGroups).distinct().take(5)
        places.moveToGroup(listOf(p.id), g.id, folder?.source?.ifEmpty { null }, "Чистка: «${p.name}» → ${g.name}", created)
    }
    fun moveAll(f: ImportFolder, g: Group, created: Group? = null) {
        sel.impPointId = null
        sel.recentGroups = (listOf(g.id) + sel.recentGroups).distinct().take(5)
        places.moveToGroup(f.points.map { it.id }, g.id, f.source.ifEmpty { null },
            "Чистка: папка «${f.source.ifEmpty { t("app_cleanup_no_folder") }}» (${f.points.size}) → ${g.name}", created)
    }
    fun newGroup(name: String) = Group(id = osmand.model.newId(), name = name, color = "#2196f3", icon = "special_star", background = "circle")
    fun step(d: Int) {
        val f = folder ?: return
        val i = f.points.indexOf(point) + d
        f.points.getOrNull(i)?.let { sel.impPointId = it.id }
    }

    Column(Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
        val p = point
        if (e.type != KeyEventType.KeyDown || p == null) return@onPreviewKeyEvent false
        val digit = when (e.key) {
            Key.One, Key.NumPad1 -> 1; Key.Two, Key.NumPad2 -> 2; Key.Three, Key.NumPad3 -> 3
            Key.Four, Key.NumPad4 -> 4; Key.Five, Key.NumPad5 -> 5; Key.Six, Key.NumPad6 -> 6
            Key.Seven, Key.NumPad7 -> 7; Key.Eight, Key.NumPad8 -> 8; Key.Nine, Key.NumPad9 -> 9
            else -> 0
        }
        when {
            digit in 1..shown.size -> { move(p, shown[digit - 1]); true }
            e.key == Key.Delete -> { sel.impPointId = null; places.deletePointUndoable(p.id); true }
            e.key == Key.DirectionDown -> { step(1); true }
            e.key == Key.DirectionUp -> { step(-1); true }
            else -> false
        }
    }) {
        Text(t("app_cleanup_import_descr"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        if (folders.isEmpty() || folder == null) {
            Text(t("app_cleanup_import_none"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(20.dp))
            return@Column
        }
        LazyColumn(Modifier.weight(1f)) {
            for (f in folders) {
                val open = f.source == folder.source
                item(key = "f:" + f.source) {
                    val sg = if (open) suggested else ImportSort.suggest(f.source, groups, remembered)
                    Row(Modifier.fillMaxWidth().background(if (open) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface)
                        .clickable { sel.impSource = f.source; sel.impPointId = null; sel.impIndex = 0 }
                        .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.source.ifEmpty { t("app_cleanup_no_folder") } + " · ${f.points.size}",
                                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (sg != null) Text("→ " + sg.name + if (remembered[f.source] == sg.id) "" else " " + t("app_cleanup_import_guess"),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (open) {
                        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (sg != null) Button(onClick = { moveAll(f, sg) }) { Text(t("app_cleanup_import_all", f.points.size, sg.name)) }
                            if (newName != null) TextButton(onClick = { val g = newGroup(newName); moveAll(f, g, g) }) {
                                Text(t("app_cleanup_import_all_new", f.points.size, newName))
                            }
                        }
                    }
                    HorizontalDivider()
                }
                if (open) items(f.points, key = { "p:" + it.id }) { p ->
                    if (p.id == point?.id) {
                        ImportPointCard(p, shown, suggested, newName, onMove = { move(p, it) },
                            onNew = { n -> val g = newGroup(n); move(p, g, g) },
                            onAll = { all = true }, allCount = groups.size,
                            onDelete = { sel.impPointId = null; places.deletePointUndoable(p.id) }, onSkip = { step(1) })
                    } else {
                        Column(Modifier.fillMaxWidth().clickable { sel.impPointId = p.id }.padding(start = 48.dp, end = 16.dp, top = 6.dp, bottom = 6.dp)) {
                            Text(p.name.ifBlank { t("app_no_name") }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            p.address?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
    if (all && point != null) ChoiceDialog(t("shared_string_group"), groups.sortedBy { it.name.lowercase() }.map { Choice(it.id, it.name) },
        "", onDismiss = { all = false }) { id -> all = false; groups.firstOrNull { it.id == id }?.let { move(point, it) } }
}

/** Выбранная точка импорта: что о ней известно и группы кнопками. */
@Composable
private fun ImportPointCard(
    p: Point, shown: List<Group>, suggested: Group?, newName: String?,
    onMove: (Group) -> Unit, onNew: (String) -> Unit, onAll: () -> Unit, allCount: Int, onDelete: () -> Unit, onSkip: () -> Unit,
) {
    val t = LocalStrings.current
    val px = (14 * LocalDensity.current.density).toInt()
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(start = 32.dp, end = 12.dp, top = 10.dp, bottom = 8.dp)) {
        Text(p.name.ifBlank { t("app_no_name") }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
        p.address?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        // описание без первой строки (это папка — она уже в заголовке)
        p.description?.lines()?.drop(1)?.joinToString("\n")?.trim()?.takeIf { it.isNotEmpty() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 6, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.padding(3.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEachIndexed { i, g ->
                val color = MarkerIcons.parseColor(g.color) ?: MarkerIcons.DEFAULT_COLOR
                FilterChip(selected = g.id == suggested?.id, onClick = { onMove(g) },
                    label = { Text("${i + 1} · ${g.name}", maxLines = 1) },
                    leadingIcon = { Image(MarkerIcons.bitmap(g.icon, color, "circle", px), null) })
            }
            if (allCount > shown.size) AssistChip(onClick = onAll, label = { Text(t("app_all_groups", allCount), maxLines = 1) })
            if (newName != null) AssistChip(onClick = { onNew(newName) }, label = { Text(t("app_cleanup_new_group", newName), maxLines = 1) })
        }
        Row {
            TextButton(onClick = onSkip) { Text("↓ " + t("app_cleanup_skip")) }
            TextButton(onClick = onDelete) { Text("Del · " + t("app_cleanup_delete")) }
        }
    }
}
