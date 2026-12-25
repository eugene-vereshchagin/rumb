package osmand.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.CatalogState
import osmand.app.DownloadState
import osmand.app.InstalledMap
import osmand.app.MapsManager
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.tr
import osmand.bridge.maps.CatalogMap
import osmand.bridge.maps.MapKind
import osmand.bridge.maps.Region

/** Название вида файлов. */
fun kindKey(k: MapKind) = when (k) {
    MapKind.MAP -> "app_kind_maps"
    MapKind.ROADS -> "app_kind_roads"
    MapKind.WIKI -> "app_kind_wiki"
    MapKind.CONTOURS -> "app_kind_contours"
    MapKind.HEIGHTMAP -> "app_kind_heightmaps"
}

/** Название одного файла региона. */
fun fileKey(k: MapKind) = when (k) { MapKind.MAP -> "app_kind_map"; MapKind.ROADS -> "app_kind_road_map"; else -> kindKey(k) }

/** Название части света / верхнего узла дерева на языке интерфейса. */
@Composable
private fun regionName(r: Region): String = if (r.downloadName != null) r.name else {
    val key = if (r.id == "australia-oceania-all") "australia-oceania" else r.id
    LocalStrings.current.or("app_continent_$key", r.name)
}

/** Сколько запросить подтверждения: больше этого — спросить. */
private const val CONFIRM_BYTES = 5L shl 30

/**
 * «Скачать»: дерево регионов OsmAnd (мир → страна → область), поиск по всем названиям,
 * «Скачать всё» для региона и для выделенной на карте области.
 */
@Composable
fun RegionCatalog(
    catalog: CatalogState,
    installed: List<InstalledMap>,
    downloads: Map<String, DownloadState>,
    manager: MapsManager,
    onSelectArea: () -> Unit,
    onSelectMine: () -> Unit = {},
) {
    val t = LocalStrings.current
    val regions by manager.regions.collectAsState()
    val kinds by manager.bundleKinds.collectAsState()
    val selection by manager.selection.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val path = remember { mutableStateListOf<Region>() }
    var expanded by remember { mutableStateOf<Region?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, List<CatalogMap>>?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, singleLine = true, leadingIcon = { Icon(Icons.Filled.Search, null) },
                placeholder = { Text(tr("app_search_regions")) }, modifier = Modifier.weight(1f))
            Hint(tr("app_select_area_hint")) {
                IconButton(onClick = onSelectArea) { Icon(Icons.Filled.CropFree, tr("app_select_area")) }
            }
            Hint(tr("app_select_mine_hint")) {
                IconButton(onClick = onSelectMine) { Icon(Icons.Filled.Place, tr("app_select_mine_hint")) }
            }
            Hint(tr("app_refresh_catalog")) {
                IconButton(onClick = { manager.loadCatalog(refresh = true) }) { Icon(Icons.Filled.Refresh, tr("app_refresh_catalog")) }
            }
        }
        // насколько подробно качать: готовые наборы и состав набора
        val level = osmand.app.DetailLevel.of(kinds)
        Text(tr("app_detail_title"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 8.dp))
        androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (l in osmand.app.DetailLevel.entries) Hint(tr(l.key + "_descr")) {
                FilterChip(selected = level == l, onClick = { manager.bundleKinds.value = l.kinds }, label = { Text(tr(l.key)) })
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("app_bundle_kinds"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // основа — полная карта или облегчённая (только дороги), одна из двух
            for (k in MapKind.entries) FilterChip(selected = k in kinds, onClick = {
                manager.bundleKinds.value = when (k) {
                    MapKind.MAP -> kinds - MapKind.ROADS + MapKind.MAP
                    MapKind.ROADS -> kinds - MapKind.MAP + MapKind.ROADS
                    else -> if (k in kinds) kinds - k else kinds + k
                }
            }, label = { Text(tr(kindKey(k)), style = MaterialTheme.typography.labelSmall) })
        }

        val loaded = catalog as? CatalogState.Loaded
        if (loaded == null || regions == null) {
            when (catalog) {
                is CatalogState.Failed -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("app_catalog_failed", catalog.message), color = MaterialTheme.colorScheme.error)
                    Button(onClick = { manager.loadCatalog(refresh = true) }, Modifier.padding(top = 12.dp)) { Text(tr("retry")) }
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            return@Column
        }
        val reg = regions!!
        val files = remember(loaded) { manager.filesByRegion(loaded.maps) }
        val have = installed.map { it.path }.toSet()
        fun ask(title: String, list: List<CatalogMap>) {
            val todo = list.filter { it.targetPath !in have }
            if (todo.sumOf { it.sizeBytes } > CONFIRM_BYTES) confirm = title to todo else manager.downloadAll(todo)
        }
        // есть ли у региона что-то в каталоге (своё или у частей)
        fun hasFiles(r: Region): Boolean = r.downloadName?.let { files[it] } != null || r.children.any(::hasFiles)

        // выбор вставляется над списком — показать его, а не оставить за краем
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(selection) { if (selection != null) listState.scrollToItem(0) }
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            selection?.let { sel ->
                item(key = "selection") {
                    val all = sel.flatMap { manager.bundle(it, files, kinds) }.distinct()
                    SelectionCard(sel, all, have, downloads, onDownload = { ask(t("app_selected_area"), all) },
                        onClear = { manager.selection.value = null })
                }
            }
            val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val list: List<Region> = if (words.isNotEmpty()) {
                (sequenceOf(reg.world) + reg.world.descendants())
                    .filter { r -> words.all { it in r.searchText } && hasFiles(r) }.take(200).toList()
            } else {
                val cur = path.lastOrNull() ?: reg.world
                item(key = "crumbs") {
                    if (path.isNotEmpty()) Row(Modifier.fillMaxWidth().clickable { path.removeAt(path.size - 1) }.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("shared_string_back"), Modifier.padding(8.dp))
                        Text((listOf(reg.world) + path).map { regionName(it) }.drop(1).joinToString(" › "),
                            style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                // у страны со своей картой и с частями (Алжир) — сначала «целиком»
                if (path.isNotEmpty() && cur.downloadName?.let { files[it]?.get(MapKind.MAP) } != null) listOf(cur) + cur.children.filter(::hasFiles)
                else cur.children.filter(::hasFiles)
            }
            items(list, key = { "r-" + it.id }) { r ->
                val isCurrent = words.isEmpty() && r == path.lastOrNull()
                val bundle = manager.bundle(r, files, kinds)
                val canOpen = !isCurrent && r.children.any(::hasFiles)
                val rName = regionName(r)
                RegionRow(
                    name = if (isCurrent) tr("app_region_whole", rName) else rName,
                    subtitle = if (words.isNotEmpty()) r.ancestors.map { regionName(it) }.joinToString(" › ") else null,
                    bundle = bundle, have = have, downloads = downloads, canOpen = canOpen,
                    expanded = expanded == r,
                    ownFiles = r.downloadName?.let { files[it] }?.values?.sortedBy { it.kind } ?: emptyList(),
                    onClick = {
                        if (canOpen) { if (words.isNotEmpty()) { path.clear(); path.addAll(r.ancestors.drop(0)) }; path.add(r); query = "" }
                        else expanded = if (expanded == r) null else r
                    },
                    onDownloadAll = { ask(rName, bundle) },
                    manager = manager,
                )
            }
            if (list.isEmpty() && words.isNotEmpty()) item { Text(tr("app_nothing_found"), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }

    confirm?.let { (title, list) ->
        TrackPopup()
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(tr("app_download_all_title", title)) },
            text = { Text(tr("app_download_all_text", list.size, t.formatSize(list.sumOf { it.sizeBytes }))) },
            confirmButton = { TextButton(onClick = { manager.downloadAll(list); confirm = null }) { Text(tr("shared_string_download")) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(tr("shared_string_cancel")) } })
    }
}

/** Сводка по набору: сколько уже есть, сколько качать, идёт ли скачивание. */
private class BundleStatus(bundle: List<CatalogMap>, have: Set<String>, downloads: Map<String, DownloadState>) {
    val missing = bundle.filter { it.targetPath !in have }
    val missingBytes = missing.sumOf { it.sizeBytes }
    val active = bundle.mapNotNull { downloads[it.fileName] }.filter { it.error == null }
    val progress = if (active.isEmpty()) 0f else active.sumOf { it.progress.toDouble() }.toFloat() / active.size
    val done = bundle.isNotEmpty() && missing.isEmpty()
}

@Composable
private fun RegionRow(
    name: String, subtitle: String?, bundle: List<CatalogMap>, have: Set<String>, downloads: Map<String, DownloadState>,
    canOpen: Boolean, expanded: Boolean, ownFiles: List<CatalogMap>,
    onClick: () -> Unit, onDownloadAll: () -> Unit, manager: MapsManager,
) {
    val t = LocalStrings.current
    val st = BundleStatus(bundle, have, downloads)
    Column {
        ListItem(
            modifier = Modifier.clickable(onClick = onClick),
            headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            supportingContent = {
                Column {
                    subtitle?.takeIf { it.isNotEmpty() }?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    val kinds = bundle.map { it.kind }.distinct().sorted().joinToString(", ") { t(kindKey(it)).lowercase(t.locale) }
                    Text(when {
                        st.done -> tr("app_bundle_done", kinds)
                        bundle.size != st.missing.size -> tr("app_bundle_partial", bundle.size - st.missing.size, bundle.size, t.formatSize(st.missingBytes))
                        else -> tr("app_bundle_size", t.formatSize(st.missingBytes), kinds)
                    }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (st.active.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LinearProgressIndicator({ st.progress }, Modifier.weight(1f))
                        Text(tr("app_downloading_n", st.active.size), style = MaterialTheme.typography.labelSmall)
                        IconButton(onClick = { bundle.forEach { manager.cancel(it.fileName) } }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.Close, tr("shared_string_cancel"), Modifier.size(18.dp))
                        }
                    }
                }
            },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when {
                        st.done -> Hint(tr("app_installed")) { Icon(Icons.Filled.CheckCircle, tr("app_installed"), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(12.dp)) }
                        st.missing.isNotEmpty() && st.active.size < st.missing.size -> Hint(tr("app_download_all") + " (" + t.formatSize(st.missingBytes) + ")") {
                            IconButton(onClick = onDownloadAll) { Icon(Icons.Filled.Download, tr("app_download_all")) }
                        }
                    }
                    if (canOpen) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                    else if (ownFiles.isNotEmpty()) Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
                }
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        )
        // отдельные файлы региона
        if (expanded) {
            val extra = bundle.filter { b -> ownFiles.none { it.kind == b.kind } }
            for (m in ownFiles + extra) Box(Modifier.padding(start = 24.dp)) {
                CatalogRow(m, m.targetPath in have, downloads[m.fileName], manager, title = t(fileKey(m.kind)) +
                    (if (m in extra) " · " + manager.regions.value?.byDownloadName(m.regionKey)?.name.orEmpty() else ""))
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun SelectionCard(
    regions: List<Region>, all: List<CatalogMap>, have: Set<String>, downloads: Map<String, DownloadState>,
    onDownload: () -> Unit, onClear: () -> Unit,
) {
    val t = LocalStrings.current
    val st = BundleStatus(all, have, downloads)
    Surface(Modifier.fillMaxWidth().padding(12.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CropFree, null, Modifier.padding(end = 10.dp))
                Text(tr("app_selected_regions", regions.size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.Close, tr("shared_string_clear")) }
            }
            Text(if (regions.isEmpty()) tr("app_selected_none") else regions.joinToString(", ") { it.name },
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
            if (st.active.isNotEmpty()) LinearProgressIndicator({ st.progress }, Modifier.fillMaxWidth().padding(vertical = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                    st.done -> tr("app_bundle_done", "")
                    else -> tr("app_bundle_files", st.missing.size, t.formatSize(st.missingBytes))
                }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (st.missing.isNotEmpty()) FilledTonalButton(onClick = onDownload, enabled = st.active.size < st.missing.size) {
                    Icon(Icons.Filled.Download, null, Modifier.padding(end = 6.dp).size(18.dp)); Text(tr("app_download_all"))
                }
            }
        }
    }
}
