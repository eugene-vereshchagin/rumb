package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.app.places.PlacesController
import osmand.model.store.Prefer
import osmand.model.store.SyncResult

/**
 * Синхронизация хранилища с git-сервером (например, приватный репозиторий на GitHub):
 * адрес, состояние, «синхронизировать», выбор при конфликте.
 */
@Composable
fun SyncPanel(places: PlacesController, s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val st by places.sync.collectAsState()
    LaunchedEffect(Unit) { places.refreshSync() }
    val remote = st.status?.remote
    var url by remember(remote) { mutableStateOf(remote.orEmpty()) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text(t("app_sync_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(url, { url = it }, singleLine = true, label = { Text(t("app_sync_remote")) },
                placeholder = { Text("git@github.com:…/rumb-data.git") }, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { places.setRemote(url) }, enabled = url.trim() != remote.orEmpty()) { Text(t("shared_string_save")) }
        }
        Text(t("app_sync_store", places.storePath), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        SectionDivider()
        val status = st.status
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(when {
                status?.remote == null -> t("app_sync_off")
                status.remoteEmpty -> t("app_sync_empty", status.ahead)
                status.ahead == 0 && status.behind == 0 -> t("app_sync_same")
                else -> t("app_sync_diff", status.ahead, status.behind)
            }, style = MaterialTheme.typography.bodyMedium)
            st.time?.let { Text(t("app_sync_last", it.toString()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            when (val r = st.result) {
                is SyncResult.Ok -> Text(t("app_sync_ok", r.received, r.sent), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                is SyncResult.Failed -> Text(t("app_error", r.message), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                is SyncResult.Conflict -> {
                    Text(t("app_sync_conflict", r.files.size), color = MaterialTheme.colorScheme.error)
                    r.files.take(6).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { places.syncNow(Prefer.MINE) }) { Text(t("app_sync_mine")) }
                        OutlinedButton(onClick = { places.syncNow(Prefer.THEIRS) }) { Text(t("app_sync_theirs")) }
                    }
                }
                null -> {}
            }
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { places.syncNow() }, enabled = status?.remote != null && !st.running) { Text(t("app_sync_now")) }
            OutlinedButton(onClick = { places.syncNow(send = false) }, enabled = status?.remote != null && !st.running) { Text(t("app_sync_receive")) }
            if (st.running) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        SwitchRow(t("app_sync_on_start"), checked = s.syncOnStart) { v -> onChange { it.copy(syncOnStart = v) } }
    }
}
