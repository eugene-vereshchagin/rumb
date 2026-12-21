package osmand.model.store

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

/**
 * Проверки GitHub перед подключением репозитория данных — без java.net.http (его нет на Android):
 * токен настоящий и с правом `repo`, репозиторий есть, **приватный** и в него можно писать.
 * Те же правила, что у десктопа (`osmand.app.sync.GitHub`).
 */
object GitHubCheck {
    /** Страница создания токена с нужными правами (repo). */
    const val NEW_TOKEN_URL = "https://github.com/settings/tokens/new?scopes=repo&description=Rumb"

    /** Что не так с вставленным токеном, ещё до обращения к GitHub: null — похоже на токен. */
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

    /** Владелец и имя из https://github.com/<owner>/<name>(.git). */
    fun ownerRepo(url: String): Pair<String, String>? {
        val m = Regex("""^https://github\.com/([A-Za-z0-9-]+)/([A-Za-z0-9._-]+?)(\.git)?/?$""").find(url.trim()) ?: return null
        return m.groupValues[1] to m.groupValues[2]
    }

    /** Логин владельца токена; ошибка — понятным текстом. */
    fun login(token: String, api: String = "https://api.github.com"): String {
        tokenProblem(token)?.let { error(it) }
        val (code, body, scopes) = get("$api/user", token.trim())
        if (code == 401) error("GitHub не принял токен: он неверный, отозван или истёк")
        if (code != 200) error("GitHub: ответ $code")
        if (scopes != null && scopes.split(',').map { it.trim() }.none { it == "repo" })
            error("у токена нет права repo: создайте новый (кнопка «Создать токен»)")
        return body?.get("login")?.jsonPrimitive?.content ?: error("GitHub: непонятный ответ")
    }

    /**
     * Годится ли [url] для своих данных: есть, приватный, можно писать. Адрес для git. В публичный
     * не пускаем: в точках и треках — история перемещений.
     */
    fun checkDataRepo(token: String, url: String, api: String = "https://api.github.com"): String {
        val (o, n) = ownerRepo(url) ?: error("это не адрес репозитория GitHub: нужен https://github.com/<владелец>/<имя>")
        val (code, body, _) = get("$api/repos/$o/$n", token.trim())
        if (code == 404) error("репозиторий $o/$n не найден: проверьте адрес, или у токена нет к нему доступа")
        if (code == 401) error("GitHub не принял токен: он неверный, отозван или истёк")
        if (code != 200 || body == null) error("GitHub: ответ $code")
        if (body["private"]?.jsonPrimitive?.content != "true") error("репозиторий $o/$n публичный: точки и треки увидят все. Сделайте его приватным на GitHub")
        if (body["permissions"]?.jsonObject?.get("push")?.jsonPrimitive?.content != "true") error("в репозиторий $o/$n нельзя писать с этим токеном")
        return body["clone_url"]?.jsonPrimitive?.content ?: "https://github.com/$o/$n.git"
    }

    private data class Answer(val code: Int, val body: JsonObject?, val scopes: String?)

    private fun get(url: String, token: String): Answer {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("User-Agent", "Rumb")
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }
            val body = text?.let { runCatching { DataStore.json.parseToJsonElement(it).jsonObject }.getOrNull() }
            return Answer(code, body, c.getHeaderField("X-OAuth-Scopes"))
        } finally {
            c.disconnect()
        }
    }
}
