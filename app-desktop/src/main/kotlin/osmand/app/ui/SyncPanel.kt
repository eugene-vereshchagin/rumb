package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.app.places.PlacesController
import osmand.app.sync.DeviceCode
import osmand.app.sync.GitAccounts
import osmand.app.sync.GitHub
import osmand.model.store.GitAuth
import osmand.model.store.Prefer
import osmand.model.store.SyncResult

/** Открыть адрес в браузере системы. */
fun openInBrowser(url: String) {
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
        .onFailure { runCatching { ProcessBuilder("xdg-open", url).start() } }
}

/**
 * Синхронизация хранилища с git-сервером по HTTPS — git внутри приложения, без SSH и
 * системного git: адрес, вход (по коду GitHub, токеном или логином и паролем), создание
 * приватного репозитория, состояние, «синхронизировать», выбор при конфликте.
 */
@Composable
fun SyncPanel(places: PlacesController, s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val st by places.sync.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { places.refreshSync() }
    val remote = st.status?.remote
    var url by remember(remote) { mutableStateOf(remote.orEmpty()) }
    val host = GitAccounts.hostOf(url.ifBlank { "https://github.com" }) ?: "github.com"
    var accRev by remember { mutableStateOf(0) }
    val auth = remember(host, accRev) { places.accounts.get(host) }
    val clientId = s.githubClientId.ifBlank { GitHub.CLIENT_ID }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf<DeviceCode?>(null) }
    var cancel by remember { mutableStateOf(false) }

    fun saveAuth(a: GitAuth?) { places.accounts.put(host, a); accRev++; places.refreshSync() }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text(t("app_sync_hint2"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

        // 1. Вход (для адреса-папки не нужен)
        val needLogin = url.isBlank() || url.trim().startsWith("http")
        if (needLogin) SectionTitle(t("app_sync_login_title", host))
        if (needLogin) Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (auth != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("app_sync_logged", auth.user.ifBlank { "—" }), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { saveAuth(null) }) { Text(t("app_sync_logout")) }
                }
            } else {
                val dc = code
                if (host == "github.com" && clientId.isNotBlank()) {
                    if (dc == null) FilledTonalButton(enabled = !busy, onClick = {
                        busy = true; error = null; cancel = false
                        scope.launch {
                            runCatching {
                                val gh = GitHub(clientId)
                                val c = withContext(Dispatchers.IO) { gh.requestCode() }
                                code = c
                                copyToClipboard(c.userCode)
                                openInBrowser(c.verificationUri)
                                val token = withContext(Dispatchers.IO) { gh.awaitToken(c) { cancel } }
                                val login = withContext(Dispatchers.IO) { gh.login(token) }
                                saveAuth(GitAuth(login, token))
                            }.onFailure { error = it.message }
                            code = null; busy = false
                        }
                    }) { Text(t("app_sync_github_login")) }
                    else {
                        Text(t("app_sync_code_hint", dc.verificationUri), style = MaterialTheme.typography.bodyMedium)
                        SelectionContainer { Text(dc.userCode, style = MaterialTheme.typography.headlineMedium) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { copyToClipboard(dc.userCode) }) { Text(t("app_sync_copy_code")) }
                            TextButton(onClick = { cancel = true }) { Text(t("shared_string_cancel")) }
                        }
                    }
                }
                // токен (или логин и пароль к своему серверу)
                var user by remember { mutableStateOf("") }
                var secret by remember { mutableStateOf("") }
                Text(when {
                    host != "github.com" -> t("app_sync_password_hint")
                    clientId.isNotBlank() -> t("app_sync_token_hint")
                    else -> t("app_sync_token_only_hint")
                },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (host == "github.com") TextButton(onClick = { openInBrowser(GitHub.NEW_TOKEN_URL) }) { Text(t("app_sync_new_token")) }
                OutlinedTextField(user, { user = it }, singleLine = true, label = { Text(t("app_sync_user")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(secret, { secret = it }, singleLine = true, label = { Text(t("app_sync_secret")) },
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Button(enabled = secret.isNotBlank() && !busy, onClick = {
                    val sec = secret.trim(); val u = user.trim()
                    if (host != "github.com" || u.isNotEmpty()) { saveAuth(GitAuth(u, sec)); secret = "" }
                    else {
                        busy = true; error = null
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { GitHub(clientId).login(sec) } }
                                .onSuccess { saveAuth(GitAuth(it, sec)); secret = "" }
                                .onFailure { error = it.message }
                            busy = false
                        }
                    }
                }) { Text(t("app_sync_login")) }
            }
        }
        error?.let { Text(t("app_error", it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp)) }

        // 2. Где хранить
        SectionDivider()
        SectionTitle(t("app_sync_where"))
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(url, { url = it }, singleLine = true, label = { Text(t("app_sync_remote")) },
                    placeholder = { Text("https://github.com/…/rumb-data.git") }, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { places.setRemote(url) }, enabled = url.trim() != remote.orEmpty()) { Text(t("shared_string_save")) }
            }
            if (remote == null && auth != null && host == "github.com") OutlinedButton(enabled = !busy, onClick = {
                busy = true; error = null
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { GitHub(clientId).createPrivateRepo(auth.secret, "rumb-data") } }
                        .onSuccess { url = it; places.setRemote(it) }
                        .onFailure { error = it.message }
                    busy = false
                }
            }) { Text(t("app_sync_create_repo")) }
            Text(t("app_sync_store", places.storePath), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // 3. Состояние и синхронизация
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
            if (st.running || busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        SwitchRow(t("app_sync_on_start"), checked = s.syncOnStart) { v -> onChange { it.copy(syncOnStart = v) } }
    }
}
