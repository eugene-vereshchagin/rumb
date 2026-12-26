package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import osmand.app.i18n.LocalStrings
import osmand.app.places.PlacesController
import osmand.model.TrackKind
import osmand.model.cleanup.ImportSort
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Импорт данных OsmAnd: папка бэкапа телефона или папка данных OsmAnd (с `favorites/` и
 * `tracks/`). Выбор папки — системным диалогом KDE или GNOME, если он есть.
 */
@Composable
fun ImportDialog(places: PlacesController, onClose: () -> Unit) {
    TrackPopup()
    val t = LocalStrings.current
    val state by places.import.collectAsState()
    var path by remember { mutableStateOf("") }
    var friendMode by remember { mutableStateOf(false) }
    var friendFile by remember { mutableStateOf("") }
    var friend by remember { mutableStateOf("") }
    // подпапка «Импорт»: подставляется по источнику, пока её не правили руками
    var into by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf<TrackKind?>(null) }
    var intoEdited by remember { mutableStateOf(false) }
    fun suggest(f: String) { if (!intoEdited && f.isNotBlank()) into = ImportSort.suggestSub(File(f.trim())) }
    val scope = rememberCoroutineScope()
    val running = state != null && state?.report == null && state?.error == null
    val dir = File(path.trim())
    val looksOk = dir.isDirectory && (File(dir, "favorites").isDirectory || File(dir, "tracks").isDirectory)

    AlertDialog(
        onDismissRequest = { if (!running) { places.dismissImport(); onClose() } },
        modifier = Modifier.width(620.dp),
        title = { Text(t(if (friendMode) "app_import_friend" else "app_import_osmand")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val s = state
                when {
                    s?.report != null -> {
                        val r = s.report
                        Text(t("app_import_done"), style = MaterialTheme.typography.titleSmall)
                        Text(t("app_import_points", r.pointsAdded, r.pointsSkipped, r.groupsAdded))
                        Text(t("app_import_tracks", r.tracksAdded, r.tracksSkipped))
                        if (r.errors.isNotEmpty()) {
                            Text(t("app_import_errors", r.errors.size), color = MaterialTheme.colorScheme.error)
                            r.errors.take(8).forEach { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                        Text(t("app_import_store", places.storePath), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    s?.error != null -> Text(t("app_error", s.error), color = MaterialTheme.colorScheme.error)
                    running -> {
                        Text(t("app_import_running"))
                        LinearProgressIndicator({ if (s!!.total > 0) s.done / s.total.toFloat() else 0f }, Modifier.fillMaxWidth())
                        Text(s!!.current, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    else -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            androidx.compose.material3.FilterChip(!friendMode, { friendMode = false }, label = { Text(t("app_import_mode_osmand")) })
                            androidx.compose.material3.FilterChip(friendMode, { friendMode = true }, label = { Text(t("app_import_friend")) })
                        }
                    }
                }
                if (s == null && friendMode) {
                    Text(t("app_import_friend_hint"), style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(friendFile, { friendFile = it; suggest(it) }, singleLine = true, label = { Text(t("app_path")) }, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = {
                            scope.launch { SystemDialogs.openFile(t("app_import_friend"), "*.gpx *.kml *.kmz *.plt *.wpt *.gdb *.fit *.tcx *.GPX *.KML *.KMZ *.PLT *.WPT *.GDB *.FIT *.TCX")?.let { friendFile = it; suggest(it); if (friend.isBlank()) friend = File(it).nameWithoutExtension } }
                        }, modifier = Modifier.padding(top = 8.dp)) { Text(t("app_browse")) }
                        OutlinedButton(onClick = {
                            scope.launch { SystemDialogs.folder(t("app_import_friend"))?.let { friendFile = it; suggest(it); if (friend.isBlank()) friend = File(it).name } }
                        }, modifier = Modifier.padding(top = 8.dp)) { Text(t("app_import_friend_folder")) }
                    }
                    OutlinedTextField(friend, { friend = it }, singleLine = true, label = { Text(t("app_import_friend_name")) }, modifier = Modifier.fillMaxWidth())
                    IntoField(places.data.value.roots.importGroups.main, into) { into = it; intoEdited = true }
                } else if (s == null) {
                    run {
                        Text(t("app_import_hint"), style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(path, { path = it; suggest(it) }, singleLine = true, label = { Text(t("app_path")) },
                                modifier = Modifier.weight(1f),
                                supportingText = {
                                    if (path.isNotBlank()) Text(if (looksOk) t("app_import_folder_ok") else t("app_import_folder_bad"),
                                        color = if (looksOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                                })
                            OutlinedButton(onClick = {
                                scope.launch { SystemDialogs.folder(t("app_import_osmand"))?.let { path = it; suggest(it) } }
                            }, modifier = Modifier.padding(top = 8.dp)) { Text(t("app_browse")) }
                        }
                        IntoField(places.data.value.roots.importGroups.main, into) { into = it; intoEdited = true }
                        ChoiceRow(t("app_import_kind"), listOf(Choice<TrackKind?>(null, t("app_import_kind_auto"), t("app_import_kind_auto_descr"))) +
                            TrackKind.entries.map { Choice<TrackKind?>(it, t.kindName(it)) }, kind) { kind = it }
                        Text(t("app_import_note"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            val s = state
            if (s?.report != null || s?.error != null) {
                Button(onClick = { places.dismissImport(); onClose() }) { Text(t("shared_string_close")) }
            } else if (!running && friendMode) {
                Button(onClick = { places.importFriend(File(friendFile.trim()), friend, into) }, enabled = File(friendFile.trim()).exists()) { Text(t("shared_string_import")) }
            } else if (!running) {
                Button(onClick = { places.importFrom(dir, into, kind) }, enabled = dir.isDirectory) { Text(t("shared_string_import")) }
            }
        },
        dismissButton = {
            if (state == null) TextButton(onClick = onClose) { Text(t("shared_string_cancel")) }
        },
    )
}

/** Подпапка «Импорт»: под полем — полный путь, куда ляжет импорт. */
@Composable
private fun IntoField(root: String, into: String, onChange: (String) -> Unit) {
    val t = LocalStrings.current
    OutlinedTextField(into, onChange, singleLine = true, label = { Text(t("app_import_into")) }, modifier = Modifier.fillMaxWidth(),
        supportingText = { Text(t("app_import_into_hint", ImportSort.folder(root, into))) })
}
