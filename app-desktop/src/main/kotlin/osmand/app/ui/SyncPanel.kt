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

/** Открыть папку в файловом менеджере системы. */
fun openFolderInSystem(dir: java.io.File) {
    runCatching { java.awt.Desktop.getDesktop().open(dir) }
        .onFailure { runCatching { ProcessBuilder("xdg-open", dir.path).start() } }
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
    val clientId = s.githubClientId.ifBlank { GitHub.CLIENT_ID }
    val github = remember(clientId) { GitHub(clientId) }
    var accRev by remember { mutableStateOf(0) }
    val gh = remember(accRev) { places.accounts.get("github.com") }
    // сохранённый токен мог истечь или быть отозван: проверить при открытии (без сети — молчать)
    var ghBad by remember(gh) { mutableStateOf(false) }
    LaunchedEffect(gh) {
        if (gh != null) ghBad = withContext(Dispatchers.IO) { runCatching { github.login(gh.secret) }.exceptionOrNull() } is osmand.app.sync.BadToken
    }
    var busy by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf<DeviceCode?>(null) }
    var cancel by remember { mutableStateOf(false) }

    fun saveGitHub(a: GitAuth?) { places.accounts.put("github.com", a); accRev++; loginError = null; places.clearSyncResult(); places.refreshSync() }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text(t("app_sync_hint2"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

        // 1. Вход в GitHub: только токен, и только проверенный
        SectionTitle(t("app_sync_login_title", "github.com"))
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (gh != null && !ghBad) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("app_sync_logged", "@" + gh.user), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { saveGitHub(null) }) { Text(t("app_sync_logout")) }
                }
            } else {
                if (ghBad) Text(t("app_sync_token_expired"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                val dc = code
                if (clientId.isNotBlank()) {
                    if (dc == null) FilledTonalButton(enabled = !busy, onClick = {
                        busy = true; loginError = null; cancel = false
                        scope.launch {
                            runCatching {
                                val c = withContext(Dispatchers.IO) { github.requestCode() }
                                code = c
                                copyToClipboard(c.userCode)
                                openInBrowser(c.verificationUri)
                                val token = withContext(Dispatchers.IO) { github.awaitToken(c) { cancel } }
                                saveGitHub(GitAuth(withContext(Dispatchers.IO) { github.login(token) }, token))
                            }.onFailure { loginError = it.message }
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
                var token by remember { mutableStateOf("") }
                val problem = if (token.isBlank()) null else GitHub.tokenProblem(token)
                Text(t("app_sync_token_hint3"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { openInBrowser(GitHub.NEW_TOKEN_URL) }) { Text(t("app_sync_new_token")) }
                OutlinedTextField(token, { token = it; loginError = null }, singleLine = true, label = { Text(t("app_sync_token")) },
                    isError = problem != null, supportingText = problem?.let { { Text(it) } },
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Button(enabled = token.isNotBlank() && problem == null && !busy, onClick = {
                    val sec = token.trim()
                    busy = true; loginError = null
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { github.login(sec) } }
                            .onSuccess { saveGitHub(GitAuth(it, sec)); token = "" }
                            .onFailure { loginError = it.message }
                        busy = false
                    }
                }) { Text(t("app_sync_login")) }
            }
            loginError?.let { Text(t("app_error", it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        }

        // 2. Репозиторий: подключается только проверенный
        SectionDivider()
        SectionTitle(t("app_sync_where"))
        var editing by remember(remote) { mutableStateOf(remote == null) }
        var repoError by remember { mutableStateOf<String?>(null) }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (remote != null && !editing) {
                SelectionContainer { Text(remote, style = MaterialTheme.typography.bodyMedium) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { editing = true; repoError = null }) { Text(t("app_sync_change")) }
                    TextButton(onClick = { places.disconnectRemote() }) { Text(t("app_sync_disconnect")) }
                }
            } else {
                var url by remember { mutableStateOf(remote.orEmpty()) }
                var needLogin by remember { mutableStateOf(false) }
                var user by remember { mutableStateOf("") }
                var secret by remember { mutableStateOf("") }
                val parsed = osmand.model.store.StoreSync.normalizeRemote(url)
                val urlProblem = if (url.isBlank()) null else parsed.exceptionOrNull()?.message
                fun connect(input: String) {
                    busy = true; repoError = null
                    scope.launch {
                        val login = if (needLogin && secret.isNotBlank()) GitAuth(user.trim(), secret.trim()) else null
                        val err = places.connectRemote(input, github, login)
                        if (err == null) { editing = false; needLogin = false; secret = "" }
                        else {
                            repoError = err.message
                            needLogin = err.auth && GitAccounts.hostOf(parsed.getOrNull().orEmpty()) != "github.com"
                        }
                        busy = false
                    }
                }
                if (gh != null && !ghBad && remote == null) {
                    FilledTonalButton(enabled = !busy, onClick = {
                        busy = true; repoError = null
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { github.createPrivateRepo(gh.secret, "rumb-data") } }
                                .onSuccess { url = it; connect(it) }
                                .onFailure { repoError = it.message; busy = false }
                        }
                    }) { Text(t("app_sync_use_data_repo")) }
                    Text(t("app_sync_or_address"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedTextField(url, { url = it; repoError = null }, singleLine = true, label = { Text(t("app_sync_remote")) },
                    placeholder = { Text("https://github.com/…/rumb-data") }, isError = urlProblem != null,
                    supportingText = urlProblem?.let { { Text(it) } }, modifier = Modifier.fillMaxWidth())
                if (needLogin) {
                    Text(t("app_sync_password_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(user, { user = it }, singleLine = true, label = { Text(t("app_sync_user")) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(secret, { secret = it }, singleLine = true, label = { Text(t("app_sync_secret")) },
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = parsed.isSuccess && !busy && (!needLogin || secret.isNotBlank()), onClick = { connect(url) }) { Text(t("app_sync_connect")) }
                    if (remote != null) TextButton(onClick = { editing = false; repoError = null }) { Text(t("shared_string_cancel")) }
                }
            }
            repoError?.let { Text(t("app_error", it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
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
                is SyncResult.Failed -> {
                    Text(t("app_error", r.message), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    if (r.held != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { places.syncNow(acceptDeletes = true) }) { Text(t("app_sync_accept_deletes")) }
                        OutlinedButton(onClick = { onChange { it.copy(autoSync = false) }; places.clearSyncResult() }) { Text(t("app_sync_reject_deletes")) }
                    }
                    if (r.auth) Text(t("app_sync_relogin"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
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
        SwitchRow(t("app_sync_auto"), t("app_sync_auto_descr"), checked = s.autoSync) { v -> onChange { it.copy(autoSync = v) } }
    }
}
