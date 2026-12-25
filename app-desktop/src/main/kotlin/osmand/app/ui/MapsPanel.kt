package osmand.app.ui

import osmand.app.i18n.LocalStrings
import osmand.app.i18n.tr

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import osmand.bridge.maps.CatalogMap
import osmand.bridge.maps.MapFolders
import osmand.bridge.maps.MapKind

private const val BASEMAP = "World_basemap_2.obf.zip"

/** Название части света из каталога (ключ `asia`, `world`…) на языке интерфейса. */
@Composable
fun continentName(key: String) = LocalStrings.current.or("app_continent_$key", key)

@Composable
fun MapsPanel(manager: MapsManager, off: Set<String>, onOff: (String) -> Unit, onSelectArea: () -> Unit = {}, onSelectMine: () -> Unit = {}, footer: @Composable () -> Unit = {}) {
    val installed by manager.installed.collectAsState()
    val catalog by manager.catalogState.collectAsState()
    val downloads by manager.downloads.collectAsState()
    var tab by rememberSaveable { mutableStateOf(if (installed.isEmpty()) 1 else 0) }
    var toDelete by remember { mutableStateOf<InstalledMap?>(null) }

    val lang = LocalStrings.current.locale.language
    val selection by manager.selection.collectAsState()
    LaunchedEffect(Unit) {
        manager.refreshInstalled()
        manager.loadCatalog()
    }
    LaunchedEffect(lang) { manager.loadRegions(lang) }
    // после выделения на карте — сразу во вкладку «Скачать»
    LaunchedEffect(selection) { if (selection != null) tab = 1 }

    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(tr("app_tab_installed", installed.distinctBy { it.folder }.size)) })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(tr("shared_string_download")) })
        }
        val hasBasemap = installed.any { it.kind == MapKind.MAP && it.file.name + ".zip" == BASEMAP }
        val basemap = (catalog as? CatalogState.Loaded)?.maps?.firstOrNull { it.fileName == BASEMAP }
        if (!hasBasemap) {
            BasemapBanner(basemap, downloads[BASEMAP], onDownload = { basemap?.let(manager::download) })
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> InstalledList(installed, catalog, downloads, manager, off, onOff, onDelete = { toDelete = it })
                else -> RegionCatalog(catalog, installed, downloads, manager, onSelectArea, onSelectMine)
            }
        }
        footer()
    }

    toDelete?.let { m ->
        TrackPopup()
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(tr("app_delete_map_title")) },
            text = { Text(tr("app_delete_map_text", if (m.own) m.file.name else m.title + " · " + tr(fileKey(m.kind)), LocalStrings.current.formatSize(m.sizeBytes))) },
            confirmButton = {
                TextButton(onClick = { manager.delete(m); toDelete = null }) { Text(tr("shared_string_delete")) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text(tr("shared_string_cancel")) } },
        )
    }
}

@Composable
private fun BasemapBanner(basemap: CatalogMap?, download: DownloadState?, onDownload: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(12.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Public, null, Modifier.padding(end = 12.dp))
            Column(Modifier.weight(1f)) {
                Text(tr("app_basemap_needed"), style = MaterialTheme.typography.titleSmall)
                Text(
                    tr("app_basemap_needed_descr") + (basemap?.let { " · " + LocalStrings.current.formatSize(it.sizeBytes) } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (download != null && download.error == null) {
                    LinearProgressIndicator({ download.progress }, Modifier.fillMaxWidth().padding(top = 6.dp))
                }
            }
            if (download == null) {
                FilledTonalButton(onClick = onDownload, enabled = basemap != null, modifier = Modifier.padding(start = 8.dp)) {
                    Text(tr("shared_string_download"))
                }
            }
        }
    }
}

@Composable
private fun InstalledList(
    installed: List<InstalledMap>,
    catalog: CatalogState,
    downloads: Map<String, DownloadState>,
    manager: MapsManager,
    off: Set<String>,
    onOff: (String) -> Unit,
    onDelete: (InstalledMap) -> Unit,
) {
    if (installed.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                tr("app_no_maps_hint"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val byName = (catalog as? CatalogState.Loaded)?.maps?.associateBy { it.targetPath } ?: emptyMap()
    LazyColumn(Modifier.fillMaxSize()) {
        // карта — папка: её название и глазок, под ними файлы
        for ((folder, files) in installed.groupBy { it.folder }) {
          item(key = folder) {
            ListItem(
                headlineContent = { Text(if (folder == MapFolders.LOOSE) tr("app_maps_loose") else files.first().title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) },
                supportingContent = if (files.first().own || folder == MapFolders.LOOSE) null else ({ Text(continentName(files.first().continent)) }),
                trailingContent = {
                    // высоты показывает рельеф, у него свой выключатель
                    if (files.any { it.kind != MapKind.HEIGHTMAP }) {
                        val hidden = folder in off
                        val label = tr(if (hidden) "shared_string_show_on_map" else "app_eye_hide")
                        Hint(label) { IconButton(onClick = { onOff(folder) }) { Icon(if (hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, label) } }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            )
          }
          items(files, key = { it.file.path }) { m ->
            val remote = byName[m.path]
            // Карты выходят раз в недели; запас в сутки — на часовые пояса и время из zip-архива
            val updatable = remote != null && remote.timestamp - m.modified > 24 * 3600_000L
            val dl = remote?.let { downloads[it.fileName] }
            ListItem(
                modifier = Modifier.padding(start = 16.dp),
                headlineContent = { Text(if (m.own || folder == MapFolders.LOOSE) m.file.name else tr(fileKey(m.kind)), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Column {
                        Text(LocalStrings.current.formatSize(m.sizeBytes) + " · " + LocalStrings.current.formatDate(m.modified))
                        if (updatable && dl == null) Text(tr("app_update_available", remote!!.date), color = MaterialTheme.colorScheme.primary)
                        DownloadProgress(dl, onCancel = { remote?.let { manager.cancel(it.fileName) } },
                            onDismiss = { remote?.let { manager.dismissError(it.fileName) } })
                    }
                },
                trailingContent = {
                    Row {
                        if (updatable && dl == null) {
                            Hint(tr("shared_string_update")) {
                                IconButton(onClick = { manager.download(remote!!) }) { Icon(Icons.Filled.Update, tr("shared_string_update")) }
                            }
                        }
                        Hint(tr("shared_string_delete")) {
                            IconButton(onClick = { onDelete(m) }, enabled = dl == null) { Icon(Icons.Filled.Delete, tr("shared_string_delete")) }
                        }
                    }
                },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            )
          }
        }
    }
}

@Composable
internal fun CatalogRow(m: CatalogMap, isInstalled: Boolean, dl: DownloadState?, manager: MapsManager, title: String = m.title) {
    ListItem(
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(tr("app_catalog_line", LocalStrings.current.formatSize(m.sizeBytes), m.date))
                DownloadProgress(dl, onCancel = { manager.cancel(m.fileName) }, onDismiss = { manager.dismissError(m.fileName) })
            }
        },
        trailingContent = {
            when {
                dl != null && dl.error == null -> {}
                isInstalled -> Hint(tr("app_installed")) {
                    Icon(Icons.Filled.CheckCircle, tr("app_installed"), tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(12.dp))
                }
                else -> Hint(tr("shared_string_download") + " (" + LocalStrings.current.formatSize(m.sizeBytes) + ")") {
                    IconButton(onClick = { manager.download(m) }) { Icon(Icons.Filled.Download, tr("shared_string_download")) }
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    )
}

@Composable
private fun DownloadProgress(dl: DownloadState?, onCancel: () -> Unit, onDismiss: () -> Unit) {
    if (dl == null) return
    if (dl.error != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("app_error", dl.error), color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text(tr("shared_string_hide")) }
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (dl.queued) LinearProgressIndicator(Modifier.weight(1f)) else LinearProgressIndicator({ dl.progress }, Modifier.weight(1f))
        Text(if (dl.queued) tr("app_queued") else "%d%%".format((dl.progress * 100).toInt()), style = MaterialTheme.typography.labelSmall)
        IconButton(onClick = onCancel, modifier = Modifier.size(28.dp)) { Icon(Icons.Filled.Close, tr("shared_string_cancel"), Modifier.width(18.dp)) }
    }
}
