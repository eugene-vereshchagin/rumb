package osmand.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.i18n.LocalStrings
import osmand.app.places.MarkerIcons
import osmand.app.places.PlacesController
import osmand.app.places.PlacesData
import osmand.app.places.Translit
import osmand.model.Group
import osmand.model.Roots

/** Имя папки без родительских: «Импорт/Чужие треки/ladoga» → «ladoga». */
val Group.leaf: String get() = name.substringAfterLast('/')

/** Папки над этой: «Импорт › Чужие треки»; у папки в корне — пусто. */
val Group.parents: String get() = name.substringBeforeLast('/', "").replace("/", " › ")

/**
 * Папки быстрыми кнопками: недавно выбранные, затем самые наполненные из корня. Вложенные и
 * «Импорт» сами сюда не лезут — они в окне со всеми папками. Текущей [current] здесь нет.
 */
internal fun quickFolders(live: List<Group>, counts: Map<String?, Int>, recent: List<String>, current: String?, max: Int = 4): List<Group> {
    val byId = live.associateBy { it.id }
    val imports = Roots(live).importGroups
    val top = live.filter { '/' !in it.name && !imports.has(it.name) }.sortedByDescending { counts[it.id] ?: 0 }
    return (recent.mapNotNull { byId[it] } + top).distinctBy { it.id }.filter { it.id != current }.take(max)
}

/** Строка дерева папок; [group] — null у промежуточной папки, которой нет самой по себе. */
internal data class FolderRow(val path: String, val group: Group?, val depth: Int, val hasChildren: Boolean)

/** Видимые строки дерева: вложенные — только под раскрытыми [open]; «Импорт» — последним. */
internal fun folderTree(live: List<Group>, open: Set<String>): List<FolderRow> {
    val byPath = live.associateBy { it.name }
    val paths = live.flatMap { it.name.split('/').runningReduce { a, b -> "$a/$b" } }.distinct()
    val parents = paths.mapNotNull { p -> p.substringBeforeLast('/', "").ifEmpty { null } }.toSet()
    val imports = Roots(live).importGroups
    return paths.sortedWith(compareBy<String> { imports.has(it) }.thenBy { it.lowercase().replace('/', '\u0001') })
        .filter { p -> p.split('/').runningReduce { a, b -> "$a/$b" }.dropLast(1).all { it in open } }
        .map { FolderRow(it, byPath[it], it.count { c -> c == '/' }, it in parents) }
}

@Composable
private fun FolderDot(g: Group?) {
    if (g == null) Icon(Icons.Filled.Folder, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    else Box(Modifier.size(12.dp).background(Color(MarkerIcons.parseColor(g.color) ?: MarkerIcons.DEFAULT_COLOR), CircleShape))
}

/**
 * Папка точки: одна строка с нынешней (щелчок — окно со всеми) и несколько быстрых кнопок
 * с короткими именами.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupPicker(data: PlacesData, groupId: String?, sel: PlacesSelection, places: PlacesController? = null, onPick: (String?) -> Unit) {
    val t = LocalStrings.current
    val counts = remember(data.points) { data.points.groupingBy { it.groupId }.eachCount() }
    val live = data.allGroups.filter { !it.deleted }
    val current = live.firstOrNull { it.id == groupId }
    var all by remember { mutableStateOf(false) }
    var create by remember { mutableStateOf(false) }
    fun pick(id: String?) { onPick(id); if (id != null) sel.recentGroups = (listOf(id) + sel.recentGroups).distinct().take(5) }
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)) {
        Text(t("shared_string_group"), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(4.dp))
        Surface(onClick = { all = true }, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.secondaryContainer) {
            Row(Modifier.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                FolderDot(current)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(current?.leaf ?: t("app_no_group"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    current?.parents?.takeIf { it.isNotEmpty() }?.let {
                        Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Icon(Icons.Filled.ArrowDropDown, t("app_all_folders"))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (g in quickFolders(live, counts, sel.recentGroups, groupId)) AssistChip(onClick = { pick(g.id) },
                label = { Text(g.leaf, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp)) },
                leadingIcon = { FolderDot(g) }, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant))
        }
    }
    // новая папка — рядом с текущей (не внутри «Импорт»: туда своё не кладут); сразу выбрана
    if (create && places != null) {
        val cur = current?.takeIf { it.from == null && !data.roots.importGroups.has(it.name) }
        GroupDialog(null, cur?.name?.substringBeforeLast('/', "").orEmpty(), data, places, onDismiss = { create = false }) { g -> create = false; pick(g.id) }
    }
    if (all) FolderDialog(t("shared_string_group"), live, counts, groupId, onDismiss = { all = false },
        onNew = if (places != null) ({ all = false; create = true }) else null) { all = false; pick(it) }
}

/** Все папки деревом (вложенные свёрнуты) и с поиском; щелчок по папке выбирает её. */
@Composable
fun FolderDialog(
    title: String, live: List<Group>, counts: Map<String?, Int>, selected: String?,
    onDismiss: () -> Unit, onNew: (() -> Unit)? = null,
    /** Цветные кружки папок (у папок треков цвета нет) и название строки «без папки». */
    dots: Boolean = true, none: String? = null, onSelect: (String?) -> Unit,
) {
    val t = LocalStrings.current
    TrackPopup()
    var query by remember { mutableStateOf("") }
    // раскрыто только то, что ведёт к выбранной
    var open by remember {
        mutableStateOf(live.firstOrNull { it.id == selected }?.name?.split('/')?.runningReduce { a, b -> "$a/$b" }?.dropLast(1)?.toSet().orEmpty())
    }
    val q = query.trim()
    val rows = remember(live, open, q) {
        if (q.isEmpty()) folderTree(live, open)
        else { val qk = Translit.key(q); live.filter { Translit.matches(it.name, q, qk) }.sortedBy { it.leaf.lowercase() }.map { FolderRow(it.name, it, 0, false) } }
    }
    fun toggle(path: String) { open = if (path in open) open - path else open + path }
    AlertDialog(
        onDismissRequest = onDismiss, modifier = Modifier.width(460.dp), title = { Text(title) },
        text = {
            Column {
                val focus = remember { FocusRequester() }
                OutlinedTextField(query, { query = it }, singleLine = true, leadingIcon = { Icon(Icons.Filled.Search, null) },
                    placeholder = { Text(t("shared_string_search")) }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).focusRequester(focus))
                LaunchedEffect(Unit) { focus.requestFocus() }
                // постоянная высота: окно не прыгает при поиске и раскрытии
                LazyColumn(Modifier.height(400.dp)) {
                    if (q.isEmpty()) item(key = "none") {
                        FolderLine(none ?: t("app_no_group"), null, null, counts[null] ?: 0, 0, selected == null, null, dot = false) { onSelect(null) }
                    }
                    items(rows, key = { it.path }) { r ->
                        FolderLine(r.path.substringAfterLast('/'), if (q.isEmpty()) null else r.group?.parents?.ifEmpty { null }, r.group.takeIf { dots },
                            counts[r.group?.id].takeIf { r.group != null }, r.depth, r.group != null && r.group.id == selected,
                            if (r.hasChildren) (r.path in open) else null, onToggle = { toggle(r.path) }) {
                            if (r.group != null) onSelect(r.group.id) else toggle(r.path)
                        }
                    }
                    if (rows.isEmpty()) item { Text(t("app_nothing_found"), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("shared_string_cancel")) } },
        dismissButton = onNew?.let { { TextButton(onClick = it) {
            Icon(Icons.Filled.CreateNewFolder, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_folder_new"))
        } } },
    )
}

@Composable
private fun FolderLine(
    name: String, under: String?, g: Group?, count: Int?, depth: Int, selected: Boolean, open: Boolean?,
    dot: Boolean = true, onToggle: () -> Unit = {}, onClick: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().then(if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp)) else Modifier)
        .clickable(onClick = onClick).padding(start = 8.dp + 18.dp * depth, end = 4.dp).height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot) FolderDot(g) else Spacer(Modifier.width(12.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            under?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (selected) Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        count?.let { Text("$it", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (open != null) IconButton(onClick = onToggle, modifier = Modifier.size(32.dp)) {
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
        } else Spacer(Modifier.width(32.dp))
    }
}
