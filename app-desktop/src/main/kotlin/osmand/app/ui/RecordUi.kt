package osmand.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.app.record.RecordState

private val REC_RED = Color(0xFFD32F2F)
const val RECORDING_COLOR = 0xFFE53935.toInt()

/** «1:05:12» — время записи. */
fun formatClock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * Кнопка записи на карте: не пишем — красная точка; пишем — плашка «● 12:34 · 5,2 км»
 * (на паузе — серая). Щелчок открывает [RecordPopup].
 */
@Composable
fun RecordButton(st: RecordState, s: AppSettings, open: Boolean, onClick: () -> Unit) {
    val t = LocalStrings.current
    Surface(shape = CircleShape, shadowElevation = 3.dp,
        color = if (open) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest) {
        if (!st.active) Hint(t("record_plugin_name")) {
            IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) { Icon(Icons.Filled.FiberManualRecord, t("record_plugin_name"), tint = REC_RED) }
        } else Row(Modifier.height(48.dp).clickable(onClick = onClick).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            // мигает, пока пишем
            var blink by remember { mutableStateOf(true) }
            LaunchedEffect(st.paused) { while (!st.paused) { delay(700); blink = !blink }; blink = true }
            Box(Modifier.size(12.dp).background(if (st.paused) Color.Gray else if (blink) REC_RED else REC_RED.copy(alpha = 0.3f), CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(formatClock(st.durationMs) + " · " + formatLength(t, st.distance, s.units), style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Управление записью и её настройки. */
@Composable
fun RecordPopup(
    st: RecordState, s: AppSettings, locationOn: Boolean,
    onStart: () -> Unit, onPause: () -> Unit, onResume: () -> Unit,
    onStop: (save: Boolean, name: String) -> Unit, onChange: ((AppSettings) -> AppSettings) -> Unit,
    onLocationSettings: () -> Unit,
) {
    val t = LocalStrings.current
    var name by remember(st.active) { mutableStateOf("") }
    var confirmDiscard by remember { mutableStateOf(false) }
    Surface(Modifier.width(380.dp), shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(t("record_plugin_name"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 20.dp))
            if (!locationOn) {
                Text(t("app_rec_no_location"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 20.dp))
                TextButton(onClick = onLocationSettings, modifier = Modifier.padding(horizontal = 8.dp)) { Text(t("app_rec_open_location")) }
            }
            if (st.active) {
                if (st.recovered) Text(t("app_rec_recovered"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
                Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text(formatClock(st.durationMs), style = MaterialTheme.typography.headlineSmall)
                    Text(formatLength(t, st.distance, s.units), style = MaterialTheme.typography.headlineSmall)
                }
                Text(t("app_rec_stats", st.points, st.climb.toInt()), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (st.paused) FilledTonalButton(onClick = onResume, enabled = locationOn) {
                        Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text(t("shared_string_resume"))
                    } else FilledTonalButton(onClick = onPause) {
                        Icon(Icons.Filled.Pause, null); Spacer(Modifier.width(6.dp)); Text(t("shared_string_pause"))
                    }
                }
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(t("shared_string_name")) },
                    placeholder = { Text(t("app_rec_name_auto")) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { onStop(true, name) }, enabled = st.points >= 2) {
                        Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(6.dp)); Text(t("track_recording_save_and_stop"))
                    }
                }
                if (!confirmDiscard) TextButton(onClick = { confirmDiscard = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(t("track_recording_stop_without_saving"), color = MaterialTheme.colorScheme.error)
                } else Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("app_rec_discard_confirm"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp).weight(1f))
                    TextButton(onClick = { confirmDiscard = false; onStop(false, "") }) { Text(t("shared_string_delete"), color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { confirmDiscard = false }) { Text(t("shared_string_cancel")) }
                }
            } else {
                Text(t("app_rec_descr"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp))
                FilledTonalButton(onClick = onStart, enabled = locationOn, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Icon(Icons.Filled.FiberManualRecord, null, tint = REC_RED); Spacer(Modifier.width(6.dp)); Text(t("start_recording"))
                }
            }
            SectionDivider()
            ExpandableGroup(t("shared_string_settings")) { RecordSettings(s, onChange) }
        }
    }
}

/** Фильтры записи (как «Запись поездки» в OsmAnd) и автозапуск. */
@Composable
fun RecordSettings(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val r = s.record
    ChoiceRow(t("save_global_track_interval"), listOf(1, 2, 3, 5, 10, 15, 30, 60).map { Choice(it, t("app_seconds", it)) }, r.minIntervalSec) { v ->
        onChange { it.copy(record = it.record.copy(minIntervalSec = v)) }
    }
    ChoiceRow(t("monitoring_min_distance"), listOf(0.0, 2.0, 5.0, 10.0, 20.0, 50.0).map {
        Choice(it, if (it == 0.0) t("shared_string_off") else formatLength(t, it, s.units))
    }, r.minDistance) { v -> onChange { it.copy(record = it.record.copy(minDistance = v)) } }
    ChoiceRow(t("monitoring_min_accuracy"), listOf(0.0, 10.0, 20.0, 50.0, 100.0, 200.0).map {
        Choice(it, if (it == 0.0) t("shared_string_off") else formatLength(t, it, s.units))
    }, r.maxAccuracy) { v -> onChange { it.copy(record = it.record.copy(maxAccuracy = v)) } }
    ChoiceRow(t("auto_split_recording_title"), listOf(2, 6, 15, 30, 60).map { Choice(it, t("app_minutes", it.toLong())) }, r.gapMinutes) { v ->
        onChange { it.copy(record = it.record.copy(gapMinutes = v)) }
    }
    SwitchRow(t("app_rec_autostart"), t("app_rec_autostart_descr"), s.recordAutoStart) { v -> onChange { it.copy(recordAutoStart = v) } }
}

/** Плашка «Трек сохранён» с переходом к нему и к «Был тут?». */
@Composable
fun RecordSavedBar(name: String, suggestions: Int, onShow: () -> Unit, onVisits: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val t = LocalStrings.current
    LaunchedEffect(name) { delay(20_000); onClose() }
    Surface(modifier, shape = RoundedCornerShape(16.dp), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Row(Modifier.padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t("app_rec_saved", name), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onShow) { Text(t("shared_string_show")) }
            if (suggestions > 0) TextButton(onClick = onVisits) { Text(t("app_rec_visits", suggestions)) }
            TextButton(onClick = onClose) { Text(t("shared_string_close")) }
        }
    }
}
