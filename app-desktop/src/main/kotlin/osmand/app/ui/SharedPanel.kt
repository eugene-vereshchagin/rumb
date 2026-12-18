package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.app.places.PlacesController
import osmand.app.places.SharedRepo
import osmand.app.sync.GitHub
import osmand.model.store.Prefer
import osmand.model.store.SyncResult

/**
 * Общие репозитории с друзьями: каждый — отдельный git-репозиторий («папка на один выезд»).
 * Туда выкладываются только выбранные точки и треки; свои места остаются у себя.
 */
@Composable
fun SharedPanel(places: PlacesController, s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val sync by places.sharedSync.collectAsState()
    val scope = rememberCoroutineScope()
    val gh = places.accounts.get("github.com")
    val clientId = s.githubClientId.ifBlank { GitHub.CLIENT_ID }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var invites by remember { mutableStateOf<List<GitHub.Invitation>?>(null) }

    /** Добавить в список; такой адрес уже есть — ошибка, имя повторяется — с номером. */
    fun add(name: String, url: String): Boolean {
        if (s.sharedRepos.any { it.url.trim().removeSuffix(".git").equals(url.trim().removeSuffix(".git"), true) }) {
            error = t("app_shared_dup"); return false
        }
        val base = name.trim()
        val n = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base ($it)" }.first { c -> s.sharedRepos.none { it.name == c } }
        val id = "r" + System.currentTimeMillis().toString(36)
        onChange { it.copy(sharedRepos = it.sharedRepos + SharedRepo(id, n, url.trim())) }
        return true
    }
    val github = remember(clientId) { GitHub(clientId) }
    var removing by remember { mutableStateOf<SharedRepo?>(null) }

    fun gitHubCall(block: suspend (GitHub, String) -> Unit) {
        val token = gh?.secret ?: return
        busy = true; error = null
        scope.launch {
            runCatching { block(GitHub(clientId), token) }.onFailure { error = it.message }
            busy = false
        }
    }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text(t("app_shared_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

        for (r in s.sharedRepos) {
            val st = sync[r.id]
            Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(r.name, style = MaterialTheme.typography.titleSmall)
                    Text(r.url.ifBlank { t("app_shared_local") }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    st?.status?.let { status ->
                        Text(when {
                            status.remote == null -> t("app_sync_off")
                            status.remoteEmpty -> t("app_sync_empty", status.ahead)
                            status.ahead == 0 && status.behind == 0 -> t("app_sync_same")
                            else -> t("app_sync_diff", status.ahead, status.behind)
                        }, style = MaterialTheme.typography.bodySmall)
                    }
                    when (val res = st?.result) {
                        is SyncResult.Ok -> Text(t("app_sync_ok", res.received, res.sent), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        is SyncResult.Failed -> Text(t("app_error", res.message), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        is SyncResult.Conflict -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(t("app_sync_conflict", res.files.size), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { places.syncShared(r.id, Prefer.MINE) }) { Text(t("app_sync_mine")) }
                            TextButton(onClick = { places.syncShared(r.id, Prefer.THEIRS) }) { Text(t("app_sync_theirs")) }
                        }
                        null -> {}
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = { places.syncShared(r.id) }, enabled = r.url.isNotBlank() && st?.running != true) { Text(t("app_sync_now")) }
                        if (st?.running == true) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        TextButton(onClick = { removing = r }) {
                            Text(t("app_shared_remove"), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    // пригласить друга (GitHub): право записи в этот репозиторий
                    if (gh != null && GitHub("").ownerRepo(r.url) != null) {
                        var friend by remember(r.id) { mutableStateOf("") }
                        var sent by remember(r.id) { mutableStateOf<String?>(null) }
                        val f0 = friend.trim().removePrefix("@")
                        val loginOk = Regex("^[A-Za-z0-9](?:[A-Za-z0-9]|-(?=[A-Za-z0-9])){0,38}$").matches(f0)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(friend, { friend = it }, singleLine = true, label = { Text(t("app_shared_friend_login")) },
                                isError = friend.isNotBlank() && !loginOk,
                                supportingText = if (friend.isNotBlank() && !loginOk) { { Text(t("app_shared_bad_login")) } } else null,
                                modifier = Modifier.weight(1f))
                            OutlinedButton(enabled = loginOk && !busy, onClick = {
                                val f = f0
                                gitHubCall { g, token -> withContext(Dispatchers.IO) { g.invite(token, r.url, f) }; sent = f; friend = "" }
                            }) { Text(t("app_shared_invite")) }
                        }
                        sent?.let { Text(t("app_shared_invited", it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    }
                }
            }
        }

        // новый общий репозиторий или подключить чужой
        SectionDivider()
        SectionTitle(t("app_shared_add"))
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(t("app_shared_name")) },
                placeholder = { Text(t("app_shared_name_example")) }, modifier = Modifier.fillMaxWidth())
            if (gh != null) Button(enabled = name.isNotBlank() && !busy, onClick = {
                val n = name.trim()
                gitHubCall { g, token ->
                    val slug = "rumb-share-" + osmand.app.places.Translit.slug(n)
                    val u = withContext(Dispatchers.IO) { g.createPrivateRepo(token, slug) }
                    add(n, u); name = ""
                }
            }) { Text(t("app_shared_create_github")) }
            else Text(t("app_shared_login_first"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val urlProblem = if (url.isBlank()) null else osmand.model.store.StoreSync.normalizeRemote(url).exceptionOrNull()?.message
            OutlinedTextField(url, { url = it; error = null }, singleLine = true, label = { Text(t("app_shared_url")) },
                placeholder = { Text("https://github.com/friend/rumb-share-…") }, isError = urlProblem != null,
                supportingText = urlProblem?.let { { Text(it) } }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(enabled = name.isNotBlank() && url.isNotBlank() && urlProblem == null && !busy, onClick = {
                busy = true; error = null
                scope.launch {
                    places.checkRepo(url, github)
                        .onSuccess { if (add(name, it)) { name = ""; url = "" } }
                        .onFailure { error = it.message }
                    busy = false
                }
            }) { Text(t("app_shared_connect")) }
        }

        // приглашения от друзей (GitHub)
        if (gh != null) {
            SectionDivider()
            SectionTitle(t("app_shared_invitations"))
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(enabled = !busy, onClick = { gitHubCall { g, token -> invites = withContext(Dispatchers.IO) { g.invitations(token) } } }) {
                    Text(t("app_shared_check_invites"))
                }
                invites?.let { list ->
                    if (list.isEmpty()) Text(t("app_shared_no_invites"), style = MaterialTheme.typography.bodySmall)
                    for (inv in list) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("app_shared_invite_from", inv.repo, inv.from), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            gitHubCall { g, token ->
                                withContext(Dispatchers.IO) { g.accept(token, inv.id) }
                                if (s.sharedRepos.none { it.url.equals(inv.url, true) }) add(inv.repo.substringAfter('/').removePrefix("rumb-share-"), inv.url)
                                invites = invites?.minus(inv)
                            }
                        }) { Text(t("app_shared_accept")) }
                    }
                }
            }
        }
        removing?.let { r ->
            TrackPopup()
            androidx.compose.material3.AlertDialog(onDismissRequest = { removing = null }, title = { Text(t("app_shared_remove_title", r.name)) },
                text = { Text(t("app_shared_remove_text")) },
                confirmButton = { TextButton(onClick = { onChange { it.copy(sharedRepos = it.sharedRepos - r) }; removing = null }) { Text(t("app_shared_remove")) } },
                dismissButton = { TextButton(onClick = { removing = null }) { Text(t("shared_string_cancel")) } })
        }
        if (busy) CircularProgressIndicator(Modifier.padding(16.dp).size(20.dp), strokeWidth = 2.dp)
        error?.let { Text(t("app_error", it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp)) }
    }
}
