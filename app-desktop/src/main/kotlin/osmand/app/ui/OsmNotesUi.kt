package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.launch
import osmand.app.i18n.LocalStrings
import osmand.app.osm.OsmNote
import osmand.app.osm.OsmNotes

/** Новая заметка OSM: что не так на карте (или правка места — текст уже подставлен). */
@Composable
fun OsmNoteDialog(lat: Double, lon: Double, initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val t = LocalStrings.current
    var text by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initial, androidx.compose.ui.text.TextRange(initial.length))) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { focus.requestFocus() }
    TrackPopup()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("app_osm_note_new")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("app_osm_note_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp)
                    .then(androidx.compose.ui.Modifier.focusRequester(focus)), minLines = 5)
                Text("%.6f, %.6f".format(java.util.Locale.ROOT, lat, lon), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { onSave(text.text) }, enabled = text.text.isNotBlank()) { Text(t("app_osm_note_queue")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("shared_string_cancel")) } },
    )
}

/** Текст заметки «правка места»: название и теги места, ниже — что поменять. */
fun poiEditNoteText(title: String?, info: List<Pair<String, String>>, header: String): String = buildString {
    append(header).append('\n')
    title?.takeIf { it.isNotBlank() }?.let { append("«").append(it).append("»\n") }
    info.take(12).forEach { (k, v) -> append(k).append(": ").append(v).append('\n') }
    append("\n— ")
}

/** Панель «Заметки OSM»: очередь, отправка по кнопке (с подтверждением), ссылки на отправленные. */
@Composable
fun OsmNotesPanel(notes: OsmNotes, map: osmand.app.MapController) {
    val t = LocalStrings.current
    val list by notes.notes.collectAsState()
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val pending = list.filter { it.sentId == null }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(t("app_osm_notes_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            if (list.isEmpty()) Text(t("app_osm_notes_empty"), modifier = Modifier.padding(16.dp))
            for (n in list.sortedByDescending { it.created }) NoteRow(n, notes, map)
        }
        result?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t("app_osm_notes_pending", pending.size), modifier = Modifier.weight(1f))
            Button(onClick = { confirm = true }, enabled = pending.isNotEmpty() && !sending) { Text(t("app_osm_notes_send")) }
        }
    }
    if (confirm) {
        TrackPopup()
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(t("app_osm_notes_send_title")) },
            text = { Text(t("app_osm_notes_send_text", pending.size)) },
            confirmButton = { Button(onClick = {
                confirm = false; sending = true
                scope.launch {
                    val (n, err) = notes.sendPending()
                    sending = false
                    result = if (err == null) t("app_osm_notes_sent", n) else t("app_osm_notes_error", n, err)
                }
            }) { Text(t("app_osm_notes_send")) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(t("shared_string_cancel")) } },
        )
    }
}

@Composable
private fun NoteRow(n: OsmNote, notes: OsmNotes, map: osmand.app.MapController) {
    val t = LocalStrings.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(n.text, style = MaterialTheme.typography.bodyMedium, maxLines = 6)
        Text(java.time.Instant.ofEpochMilli(n.created).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().withNano(0).toString().replace('T', ' ') +
            " · " + (n.sentId?.let { t("app_osm_note_sent", it) } ?: t("app_osm_note_pending")),
            style = MaterialTheme.typography.bodySmall, color = if (n.sentId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Row {
            TextButton(onClick = { map.showPoint(n.lat, n.lon, minZoom = 16f) }) { Text(t("app_osm_note_show")) }
            if (n.sentId != null && n.sentId > 0) TextButton(onClick = { openInBrowser(OsmNotes.noteUrl(n.sentId)) }) { Text(t("app_osm_note_open")) }
            TextButton(onClick = { openInBrowser(OsmNotes.editUrl(n.lat, n.lon)) }) { Text(t("app_osm_edit_id")) }
            Spacer(Modifier.width(4.dp))
            if (n.sentId == null) TextButton(onClick = { notes.remove(n.id) }) { Text(t("shared_string_delete"), color = MaterialTheme.colorScheme.error) }
        }
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
}
