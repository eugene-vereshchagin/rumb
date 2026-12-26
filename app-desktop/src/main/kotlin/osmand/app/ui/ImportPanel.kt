package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import osmand.app.i18n.LocalStrings
import osmand.app.places.PlacesController
import osmand.model.TrackKind
import osmand.model.cleanup.ImportSort
import java.io.File

/** Поля страницы импорта. */
class ImportForm {
    /** Файл или папка друга, а не папка OsmAnd. */
    var friendMode by mutableStateOf(false)
    var path by mutableStateOf("")
    var friendFile by mutableStateOf("")
    var friend by mutableStateOf("")
    /** Подпапка «Импорт»: подставляется по источнику, пока её не правили руками. */
    var into by mutableStateOf("")
    var intoEdited by mutableStateOf(false)
    var kind by mutableStateOf<TrackKind?>(null)

    fun suggest(f: String) { if (!intoEdited && f.isNotBlank()) into = ImportSort.suggestSub(File(f.trim())) }
    fun clear() { path = ""; friendFile = ""; friend = ""; into = ""; intoEdited = false; kind = null }
}

/**
 * Страница импорта: папка бэкапа телефона или папка данных OsmAnd (с `favorites/` и `tracks/`), файлы друга.
 * Выбор папки — системным диалогом. Со страницы можно уйти: импорт идёт дальше, итог ждёт здесь.
 */
@Composable
fun ImportPanel(places: PlacesController, f: ImportForm) {
    val t = LocalStrings.current
    val state by places.import.collectAsState()
    val scope = rememberCoroutineScope()
    val s = state
    val small = MaterialTheme.typography.bodySmall
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            s?.report != null -> {
                val r = s.report
                Text(t("app_import_done"), style = MaterialTheme.typography.titleSmall)
                Text(t("app_import_points", r.pointsAdded, r.pointsSkipped, r.groupsAdded))
                Text(t("app_import_tracks", r.tracksAdded, r.tracksSkipped))
                if (r.errors.isNotEmpty()) {
                    Text(t("app_import_errors", r.errors.size), color = MaterialTheme.colorScheme.error)
                    r.errors.take(8).forEach { Text(it, style = small, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
                Text(t("app_import_store", places.storePath), style = small, color = dim)
                Button(onClick = { places.dismissImport(); f.clear() }) { Text(t("app_import_again")) }
            }
            s?.error != null -> {
                Text(t("app_error", s.error), color = MaterialTheme.colorScheme.error)
                Button(onClick = { places.dismissImport() }) { Text(t("shared_string_back")) }
            }
            s != null -> {
                Text(t("app_import_running"))
                LinearProgressIndicator({ if (s.total > 0) s.done / s.total.toFloat() else 0f }, Modifier.fillMaxWidth())
                Text(s.current, style = small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            else -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(!f.friendMode, { f.friendMode = false }, label = { Text(t("app_import_mode_osmand")) })
                    FilterChip(f.friendMode, { f.friendMode = true }, label = { Text(t("app_import_friend")) })
                }
                if (f.friendMode) {
                    fun chosen(x: String, name: String) { f.friendFile = x; f.suggest(x); if (f.friend.isBlank()) f.friend = name }
                    Text(t("app_import_friend_hint"), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(f.friendFile, { f.friendFile = it; f.suggest(it) }, singleLine = true, label = { Text(t("app_path")) }, modifier = Modifier.fillMaxWidth())
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch { SystemDialogs.openFile(t("app_import_friend"), FRIEND_FILES)?.let { chosen(it, File(it).nameWithoutExtension) } }
                        }) { Text(t("app_browse")) }
                        OutlinedButton(onClick = {
                            scope.launch { SystemDialogs.folder(t("app_import_friend"))?.let { chosen(it, File(it).name) } }
                        }) { Text(t("app_import_friend_folder")) }
                    }
                    OutlinedTextField(f.friend, { f.friend = it }, singleLine = true, label = { Text(t("app_import_friend_name")) }, modifier = Modifier.fillMaxWidth())
                    IntoField(places.data.value.roots.importGroups.main, f.into) { f.into = it; f.intoEdited = true }
                    val file = File(f.friendFile.trim())
                    Button(onClick = { places.importFriend(file, f.friend, f.into) }, enabled = file.exists()) { Text(t("shared_string_import")) }
                } else {
                    val dir = File(f.path.trim())
                    val looksOk = dir.isDirectory && (File(dir, "favorites").isDirectory || File(dir, "tracks").isDirectory)
                    Text(t("app_import_hint"), style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(f.path, { f.path = it; f.suggest(it) }, singleLine = true, label = { Text(t("app_path")) },
                        modifier = Modifier.fillMaxWidth(),
                        supportingText = if (f.path.isBlank()) null else ({
                            Text(t(if (looksOk) "app_import_folder_ok" else "app_import_folder_bad"),
                                color = if (looksOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        }))
                    OutlinedButton(onClick = {
                        scope.launch { SystemDialogs.folder(t("shared_string_import"))?.let { f.path = it; f.suggest(it) } }
                    }) { Text(t("app_browse")) }
                    IntoField(places.data.value.roots.importGroups.main, f.into) { f.into = it; f.intoEdited = true }
                    ChoiceRow(t("app_import_kind"), listOf(Choice<TrackKind?>(null, t("app_import_kind_auto"), t("app_import_kind_auto_descr"))) +
                        TrackKind.entries.map { Choice<TrackKind?>(it, t.kindName(it)) }, f.kind) { f.kind = it }
                    Text(t("app_import_note"), style = small, color = dim)
                    Button(onClick = { places.importFrom(dir, f.into, f.kind) }, enabled = dir.isDirectory) { Text(t("shared_string_import")) }
                }
            }
        }
    }
}

/** Что умеет читать импорт файлов друга — для системного диалога, маленькими и большими буквами. */
private val FRIEND_FILES = listOf("gpx", "kml", "kmz", "plt", "wpt", "gdb", "fit", "tcx").let { l -> (l + l.map { it.uppercase() }).joinToString(" ") { "*.$it" } }

/** Подпапка «Импорт»: под полем — полный путь, куда ляжет импорт. */
@Composable
private fun IntoField(root: String, into: String, onChange: (String) -> Unit) {
    val t = LocalStrings.current
    OutlinedTextField(into, onChange, singleLine = true, label = { Text(t("app_import_into")) }, modifier = Modifier.fillMaxWidth(),
        supportingText = { Text(t("app_import_into_hint", ImportSort.folder(root, into))) })
}
