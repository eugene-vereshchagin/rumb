package osmand.app.sync

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import osmand.app.AppPaths
import osmand.model.store.GitAuth
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.time.Duration
import java.util.Properties

/**
 * Входы на git-серверы по HTTPS: сервер (хост) → логин и токен (или пароль). Файл в папке
 * настроек, читать может только владелец (600). Системное хранилище ключей — потом.
 */
class GitAccounts(private val file: File = File(AppPaths.configDir, "git-accounts.properties")) {
    private val p = Properties().apply { if (file.isFile) file.inputStream().use { load(it) } }

    @Synchronized fun get(host: String): GitAuth? {
        val secret = p.getProperty("$host.secret") ?: return null
        return GitAuth(p.getProperty("$host.user").orEmpty(), secret)
    }

    @Synchronized fun put(host: String, auth: GitAuth?) {
        if (auth == null) { p.remove("$host.user"); p.remove("$host.secret") }
        else { p["$host.user"] = auth.user; p["$host.secret"] = auth.secret }
        file.parentFile.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText("")
        runCatching { Files.setPosixFilePermissions(tmp.toPath(), setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)) }
        tmp.outputStream().use { p.store(it, "Rumb: входы на git-серверы (не показывать никому)") }
        if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
    }

    /** Вход для адреса репозитория (по хосту). */
    fun forUrl(url: String?): GitAuth? = url?.let(::hostOf)?.let(::get)

    companion object {
        fun hostOf(url: String): String? = runCatching { URI(url.trim()).host?.lowercase() }.getOrNull()
    }
}

/** GitHub не принял токен (ответ 401): неверный, отозван или истёк. */
class BadToken : Exception("GitHub не принял токен: он неверный, отозван или истёк")

/** Код для входа через GitHub: ввести [userCode] на [verificationUri]. */
data class DeviceCode(val deviceCode: String, val userCode: String, val verificationUri: String, val intervalSec: Int, val expiresInSec: Int)

/**
 * GitHub без SSH и без браузера в приложении: вход по коду (OAuth device flow — код вводят на
 * github.com/login/device с любого устройства, хоть с телефона для магнитолы) и создание
 * приватного репозитория для данных. Нужен client id OAuth-приложения (не секрет).
 */
class GitHub(private val clientId: String, private val apiBase: String = "https://api.github.com") {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()
    private val json = Json { ignoreUnknownKeys = true }

    private fun form(vararg kv: Pair<String, String>) = kv.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, Charsets.UTF_8) }

    private fun post(url: String, body: String, token: String? = null, type: String = "application/x-www-form-urlencoded"): Pair<Int, JsonObject> {
        val b = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(30)).header("Accept", "application/json")
            .header("Content-Type", type).POST(HttpRequest.BodyPublishers.ofString(body))
        token?.let { b.header("Authorization", "Bearer $it") }
        val r = http.send(b.build(), HttpResponse.BodyHandlers.ofString())
        return r.statusCode() to (runCatching { json.parseToJsonElement(r.body()).jsonObject }.getOrNull() ?: JsonObject(emptyMap()))
    }

    private fun JsonObject.s(k: String) = this[k]?.jsonPrimitive?.content

    fun requestCode(): DeviceCode {
        val (code, o) = post("https://github.com/login/device/code", form("client_id" to clientId, "scope" to "repo"))
        if (code != 200 || o.s("device_code") == null) error(o.s("error_description") ?: o.s("error") ?: "GitHub: ответ $code")
        return DeviceCode(o.s("device_code")!!, o.s("user_code")!!, o.s("verification_uri") ?: "https://github.com/login/device",
            o["interval"]?.jsonPrimitive?.intOrNull ?: 5, o["expires_in"]?.jsonPrimitive?.intOrNull ?: 900)
    }

    /** Ждать, пока код введут; токен или ошибка. [cancelled] — прервать ожидание. */
    fun awaitToken(dc: DeviceCode, cancelled: () -> Boolean): String {
        var interval = dc.intervalSec.toLong()
        val until = System.currentTimeMillis() + dc.expiresInSec * 1000L
        while (System.currentTimeMillis() < until && !cancelled()) {
            Thread.sleep(interval * 1000)
            val (_, o) = post("https://github.com/login/oauth/access_token",
                form("client_id" to clientId, "device_code" to dc.deviceCode, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"))
            o.s("access_token")?.let { return it }
            when (o.s("error")) {
                "authorization_pending" -> {}
                "slow_down" -> interval += 5
                null -> {}
                else -> error(o.s("error_description") ?: o.s("error")!!)
            }
        }
        error(if (cancelled()) "отменено" else "код устарел — попробуйте снова")
    }

    /**
     * Проверить токен на GitHub: логин владельца. Ошибка — понятным текстом: токен не подошёл,
     * нет права `repo` (у классического токена GitHub называет права в заголовке ответа).
     */
    fun login(token: String): String {
        tokenProblem(token)?.let { error(it) }
        val r = http.send(HttpRequest.newBuilder(URI("$apiBase/user")).timeout(Duration.ofSeconds(30))
            .header("Accept", "application/vnd.github+json").header("Authorization", "Bearer ${token.trim()}").GET().build(),
            HttpResponse.BodyHandlers.ofString())
        if (r.statusCode() == 401) throw BadToken()
        if (r.statusCode() != 200) error("GitHub: ответ ${r.statusCode()}")
        val scopes = r.headers().firstValue("X-OAuth-Scopes").orElse(null)
        if (scopes != null && scopes.split(',').map { it.trim() }.none { it == "repo" })
            error("у токена нет права repo: создайте новый по ссылке «Создать токен»")
        return runCatching { json.parseToJsonElement(r.body()).jsonObject.s("login") }.getOrNull() ?: error("GitHub: непонятный ответ")
    }

    /** Репозиторий на GitHub: адрес для git, приватный ли, можно ли писать. */
    data class RepoInfo(val url: String, val private: Boolean, val canPush: Boolean)

    /** Сведения о репозитории [owner]/[name]; null — нет такого (или у токена нет к нему доступа). */
    fun repo(token: String, owner: String, name: String): RepoInfo? {
        val (code, body) = api("GET", "/repos/$owner/$name", token)
        if (code == 404) return null
        if (code == 401) throw BadToken()
        if (code != 200) error("GitHub: ответ $code")
        val o = json.parseToJsonElement(body).jsonObject
        return RepoInfo(o.s("clone_url") ?: "https://github.com/$owner/$name.git", o.s("private") == "true",
            o["permissions"]?.jsonObject?.s("push") == "true")
    }

    /**
     * Годится ли репозиторий [url] для своих данных: есть, приватный, можно писать. Адрес — как
     * его отдаёт GitHub. В публичный не пускаем: в точках и треках история перемещений.
     */
    fun checkDataRepo(token: String, url: String): String {
        val (o, n) = ownerRepo(url) ?: error("это не адрес репозитория GitHub: нужен https://github.com/<владелец>/<имя>")
        val r = repo(token, o, n) ?: error("репозиторий $o/$n не найден: проверьте адрес, или у токена нет к нему доступа")
        if (!r.private) error("репозиторий $o/$n публичный: точки и треки увидят все. Сделайте его приватным на GitHub")
        if (!r.canPush) error("в репозиторий $o/$n нельзя писать с этим токеном")
        return r.url
    }

    /** Приватный репозиторий [name] владельца токена: есть — проверить, нет — создать. Адрес для git. */
    fun createPrivateRepo(token: String, name: String): String {
        val login = login(token)
        if (repo(token, login, name) != null) return checkDataRepo(token, "https://github.com/$login/$name.git")
        val (code, o) = post("$apiBase/user/repos", """{"name":${Json.encodeToString(kotlinx.serialization.json.JsonPrimitive(name))},"private":true}""",
            token, "application/json")
        if (code == 201) return o.s("clone_url")!!
        error(o.s("message") ?: "GitHub: ответ $code")
    }

    private fun api(method: String, path: String, token: String, body: String? = null): Pair<Int, String> {
        val b = HttpRequest.newBuilder(URI("$apiBase$path")).timeout(Duration.ofSeconds(30))
            .header("Accept", "application/vnd.github+json").header("Authorization", "Bearer $token")
            .method(method, if (body == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(body))
        if (body != null) b.header("Content-Type", "application/json")
        val r = http.send(b.build(), HttpResponse.BodyHandlers.ofString())
        return r.statusCode() to r.body()
    }

    /** Владелец и имя репозитория из адреса https://github.com/<owner>/<name>.git. */
    fun ownerRepo(url: String): Pair<String, String>? {
        val m = Regex("""^https://github\.com/([A-Za-z0-9-]+)/([A-Za-z0-9._-]+?)(\.git)?/?$""").find(url.trim()) ?: return null
        return m.groupValues[1] to m.groupValues[2]
    }

    /** Пригласить пользователя GitHub [user] в репозиторий [url] (с правом записи). */
    fun invite(token: String, url: String, user: String) {
        val (o, r) = ownerRepo(url) ?: error("это не адрес репозитория GitHub")
        val (code, body) = api("PUT", "/repos/$o/$r/collaborators/${user.trim()}", token, """{"permission":"push"}""")
        if (code != 201 && code != 204) error(runCatching { json.parseToJsonElement(body).jsonObject.s("message") }.getOrNull() ?: "GitHub: ответ $code")
    }

    /** Приглашение в чужой репозиторий. */
    data class Invitation(val id: Long, val repo: String, val from: String) {
        val url get() = "https://github.com/$repo.git"
    }

    fun invitations(token: String): List<Invitation> {
        val (code, body) = api("GET", "/user/repository_invitations", token)
        if (code != 200) error("GitHub: ответ $code")
        return json.parseToJsonElement(body).let { it as kotlinx.serialization.json.JsonArray }.map { e ->
            val o = e.jsonObject
            Invitation(o["id"]!!.jsonPrimitive.content.toLong(), o["repository"]!!.jsonObject.s("full_name").orEmpty(),
                o["inviter"]?.jsonObject?.s("login").orEmpty())
        }
    }

    fun accept(token: String, id: Long) {
        val (code, _) = api("PATCH", "/user/repository_invitations/$id", token)
        if (code != 204) error("GitHub: ответ $code")
    }

    companion object {
        /**
         * client id OAuth-приложения Rumb на GitHub (с включённым Device Flow). Пусто — вход по
         * коду недоступен, только по токену; задаётся автором после регистрации приложения
         * (или настройкой `sync.githubClientId`).
         */
        const val CLIENT_ID = ""
        /** Страница создания токена с нужными правами (repo). */
        const val NEW_TOKEN_URL = "https://github.com/settings/tokens/new?scopes=repo&description=Rumb"

        /**
         * Что не так с вставленным токеном, ещё до обращения к GitHub (не отправлять туда пароль
         * или что попало): null — похоже на токен.
         */
        fun tokenProblem(s: String): String? {
            val t = s.trim()
            return when {
                t.isEmpty() -> "вставьте токен"
                t.any { it.isWhitespace() } -> "в токене не бывает пробелов: скопируйте его целиком ещё раз"
                !Regex("^(ghp|gho|ghu)_[A-Za-z0-9]{30,}$|^github_pat_[A-Za-z0-9_]{50,}$").matches(t) ->
                    "это не токен GitHub: токен начинается с ghp_ или github_pat_ (пароль от GitHub не подойдёт)"
                else -> null
            }
        }
    }
}
