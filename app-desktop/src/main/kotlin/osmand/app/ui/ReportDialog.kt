package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import osmand.app.AppSettings
import osmand.app.diag.Diagnostics
import osmand.app.i18n.LocalStrings
import osmand.app.places.PlacesController
import java.io.File

/**
 * Отчёт об ошибке: человек пишет, что случилось, программа собирает архив журналов (без точек,
 * треков, фото, паролей; координаты — до градусов) и показывает, куда его отправить.
 */
@Composable
fun ReportDialog(places: PlacesController, settings: AppSettings, onClose: () -> Unit) {
    TrackPopup()
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var comment by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val files = remember { Diagnostics.files() }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, modifier = Modifier.width(620.dp),
        title = { Text(t("app_report_title")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("app_report_hint"), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(comment, { comment = it }, label = { Text(t("app_report_what")) }, minLines = 4,
                    modifier = Modifier.fillMaxWidth(), enabled = saved == null)
                Text(t("app_report_contents", files.joinToString { "${it.first} (${(it.second.length() + 1023) / 1024} КБ)" }),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(t("app_report_privacy"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                saved?.let {
                    Text(t("app_report_saved", it.path), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Text(t("app_report_issue_hint"), style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val f = saved
                if (f == null) Button(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { Diagnostics.bundle(Diagnostics.defaultOut(), comment, places.storeStats(), settings) } }
                            .onSuccess { saved = it }.onFailure { error = it.message ?: it.toString() }
                        busy = false
                    }
                }) { Text(t("app_report_make")) }
                else {
                    OutlinedButton(onClick = { openFolder(f.parentFile) }) { Text(t("app_report_open_folder")) }
                    Button(onClick = {
                        openFolder(f.parentFile)
                        browse(Diagnostics.issueUrl(comment, places.storeStats(), f))
                    }) { Text(t("app_report_issue")) }
                }
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text(t("shared_string_close")) } })
}

private fun browse(url: String) {
    osmand.model.log.Log.i("app", "отчёт: открыта страница задачи")
    runCatching { ProcessBuilder("xdg-open", url).start() }
        .recoverCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
}

private fun openFolder(dir: File) {
    runCatching { ProcessBuilder("xdg-open", dir.path).start() }
        .recoverCatching { java.awt.Desktop.getDesktop().open(dir) }
}
