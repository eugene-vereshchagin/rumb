package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import osmand.app.i18n.LocalStrings
import osmand.app.places.PlacesData
import osmand.model.Point
import osmand.model.share.Share
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File

fun copyToClipboard(text: String) = runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }

/** Выгрузка точек в файл: GPX (OsmAnd, большинство навигаторов) или KML. */
suspend fun exportPoints(points: List<Point>, data: PlacesData, file: File, kml: Boolean) = withContext(Dispatchers.IO) {
    val groups = data.groups.associateBy { it.id }
    if (kml) Share.writeKml(points, groups, file, file.nameWithoutExtension) else Share.writeFavorites(points, groups, file, file.nameWithoutExtension)
}

/** Кнопка «Поделиться» для места: ссылки в буфер, координаты, файл GPX. */
@Composable
fun ShareButton(lat: Double, lon: Double, name: String?, coords: String, point: Point? = null, data: PlacesData? = null) {
    val t = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Box {
        Hint(t("shared_string_share")) { IconButton(onClick = { open = true }) { Icon(Icons.Filled.Share, t("shared_string_share")) } }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(t("app_copy_coords") + ": " + coords) }, leadingIcon = { Icon(Icons.Filled.ContentCopy, null) },
                onClick = { open = false; copyToClipboard(coords) })
            for ((kind, url) in Share.links(lat, lon, name)) DropdownMenuItem(
                text = { Text(t("app_link_$kind")) }, leadingIcon = { Icon(Icons.Filled.Link, null) },
                onClick = { open = false; copyToClipboard(url) })
            if (point != null && data != null) DropdownMenuItem(text = { Text(t("app_save_gpx")) }, leadingIcon = { Icon(Icons.Filled.Save, null) },
                onClick = {
                    open = false
                    scope.launch {
                        SystemDialogs.saveFile(t("app_save_gpx"), safeFileName(point.name) + ".gpx", "*.gpx")?.let { exportPoints(listOf(point), data, File(it), false) }
                    }
                })
        }
    }
}

/** Диалог выгрузки точек: найденные или все, GPX или KML. */
@Composable
fun ExportDialog(found: List<Point>, data: PlacesData, onClose: () -> Unit) {
    TrackPopup()
    val t = LocalStrings.current
    val all = data.points
    var onlyFound by remember { mutableStateOf(found.size < all.size && found.isNotEmpty()) }
    var kml by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val list = if (onlyFound) found else all
    AlertDialog(
        onDismissRequest = onClose, modifier = Modifier.width(560.dp),
        title = { Text(t("app_export_points")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("app_export_hint"), style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (found.size < all.size && found.isNotEmpty()) FilterChip(onlyFound, { onlyFound = true }, label = { Text(t("app_export_found", found.size)) })
                    FilterChip(!onlyFound, { onlyFound = false }, label = { Text(t("app_export_all", all.size)) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(!kml, { kml = false }, label = { Text("GPX (OsmAnd)") })
                    FilterChip(kml, { kml = true }, label = { Text("KML") })
                }
                result?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            }
        },
        confirmButton = {
            Button(enabled = list.isNotEmpty(), onClick = {
                scope.launch {
                    val ext = if (kml) "kml" else "gpx"
                    val path = SystemDialogs.saveFile(t("app_export_points"), "rumb-points.$ext", "*.$ext") ?: return@launch
                    val f = File(path).let { if (it.extension.isEmpty()) File("$path.$ext") else it }
                    result = runCatching { exportPoints(list, data, f, kml); t("app_export_done", list.size, f.path) }.getOrElse { t("app_error", it.message) }
                }
            }) { Text(t("app_export_save")) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(t("shared_string_close")) } },
    )
}
