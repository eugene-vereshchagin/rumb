package osmand.model.store

import java.io.File
import java.util.concurrent.TimeUnit

/** Состояние синхронизации хранилища с сервером. */
data class SyncStatus(
    val remote: String?,
    /** Своих коммитов, которых нет на сервере. */
    val ahead: Int = 0,
    /** Коммитов сервера, которых нет здесь (на момент последнего получения). */
    val behind: Int = 0,
    /** На сервере ещё нет ветки (пустой репозиторий). */
    val remoteEmpty: Boolean = false,
)

sealed class SyncResult {
    data class Ok(val received: Int, val sent: Int) : SyncResult()
    /** Одни и те же файлы поменяли и здесь, и на сервере: ничего не тронуто, нужен выбор. */
    data class Conflict(val files: List<String>) : SyncResult()
    data class Failed(val message: String) : SyncResult()
}

/** Чья версия побеждает при конфликте. */
enum class Prefer { MINE, THEIRS }

/**
 * Синхронизация хранилища с git-сервером (например, приватный репозиторий на GitHub) — через
 * системный `git`: ключи SSH и пароли — как у пользователя в git, приложение их не хранит.
 * Ветка `main`, сервер — `origin`. Порядок: получить → слить → отправить.
 */
class StoreSync(private val dir: File, private val git: String = "git") {
    private val branch = "main"

    private class Out(val code: Int, val out: String, val err: String)

    /** Нет имени и почты в настройках git — для коммита слияния подставим свои. */
    private val identity: List<String> by lazy {
        val p = ProcessBuilder(git, "config", "user.email").directory(dir).start()
        val has = p.inputStream.bufferedReader().readText().isNotBlank().also { p.waitFor() }
        if (has) emptyList() else listOf("-c", "user.name=Rumb", "-c", "user.email=rumb@localhost")
    }

    private fun run(vararg args: String, timeoutSec: Long = 120): Out {
        val pb = ProcessBuilder(listOf(git) + identity + args).directory(dir)
        // никогда не спрашивать пароль в терминале — его нет; ssh — без вопросов
        pb.environment()["GIT_TERMINAL_PROMPT"] = "0"
        pb.environment().putIfAbsent("GIT_SSH_COMMAND", "ssh -o BatchMode=yes -o ConnectTimeout=15")
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        val err = p.errorStream.bufferedReader().readText()
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) { p.destroyForcibly(); return Out(-1, out, "timeout") }
        return Out(p.exitValue(), out.trim(), err.trim())
    }

    fun remote(): String? = run("remote", "get-url", "origin").takeIf { it.code == 0 }?.out?.ifBlank { null }

    /** Задать адрес сервера; пусто — отключить синхронизацию. */
    fun setRemote(url: String?) {
        val u = url?.trim().orEmpty()
        val has = remote() != null
        when {
            u.isEmpty() && has -> run("remote", "remove", "origin")
            u.isEmpty() -> {}
            has -> run("remote", "set-url", "origin", u)
            else -> run("remote", "add", "origin", u)
        }
    }

    private fun remoteHasBranch() = run("rev-parse", "--verify", "-q", "refs/remotes/origin/$branch").code == 0

    /** Состояние без обращения к серверу (по последнему получению). */
    fun status(): SyncStatus {
        val r = remote() ?: return SyncStatus(null)
        if (!remoteHasBranch()) return SyncStatus(r, ahead = run("rev-list", "--count", branch).out.toIntOrNull() ?: 0, remoteEmpty = true)
        val c = run("rev-list", "--left-right", "--count", "$branch...origin/$branch").out.split(Regex("\\s+"))
        return SyncStatus(r, c.getOrNull(0)?.toIntOrNull() ?: 0, c.getOrNull(1)?.toIntOrNull() ?: 0)
    }

    private fun fail(what: String, o: Out) = SyncResult.Failed("$what: " + (o.err.ifBlank { o.out }).lines().filter { it.isNotBlank() }.takeLast(3).joinToString(" "))

    /**
     * Получить, слить и (если [send]) отправить. [prefer] — как решать конфликт; null —
     * не решать, а вернуть [SyncResult.Conflict]. Служебные файлы (README, .gitignore) при
     * конфликте всегда берутся свои.
     */
    fun sync(send: Boolean = true, prefer: Prefer? = null): SyncResult {
        remote() ?: return SyncResult.Failed("сервер не задан")
        if (run("status", "--porcelain").out.lines().any { it.isNotBlank() && !it.endsWith(".tmp") }) {
            return SyncResult.Failed("в хранилище несохранённые изменения")
        }
        val f = run("fetch", "origin", timeoutSec = 300)
        if (f.code != 0) return fail("не удалось получить", f)
        var received = 0
        if (remoteHasBranch()) {
            received = run("rev-list", "--count", "$branch..origin/$branch").out.toIntOrNull() ?: 0
            if (received > 0) {
                val args = mutableListOf("merge", "--no-edit", "--allow-unrelated-histories", "-m", "Слияние с сервером")
                when (prefer) { Prefer.MINE -> args += listOf("-X", "ours"); Prefer.THEIRS -> args += listOf("-X", "theirs"); null -> {} }
                args += "origin/$branch"
                val m = run(*args.toTypedArray())
                if (m.code != 0) {
                    val files = run("diff", "--name-only", "--diff-filter=U").out.lines().filter { it.isNotBlank() }
                    val service = setOf("README.md", ".gitignore", ".gitattributes")
                    if (files.isNotEmpty() && files.all { it in service }) {
                        files.forEach { run("checkout", "--ours", "--", it); run("add", "--", it) }
                        val c = run("commit", "--no-edit")
                        if (c.code != 0) { run("merge", "--abort"); return fail("слияние", c) }
                    } else {
                        run("merge", "--abort")
                        return if (files.isNotEmpty()) SyncResult.Conflict(files) else fail("слияние", m)
                    }
                }
            }
        }
        var sent = 0
        if (send) {
            sent = if (remoteHasBranch()) run("rev-list", "--count", "origin/$branch..$branch").out.toIntOrNull() ?: 0
                   else run("rev-list", "--count", branch).out.toIntOrNull() ?: 0
            if (sent > 0) {
                val p = run("push", "-u", "origin", branch, timeoutSec = 300)
                if (p.code != 0) return fail("не удалось отправить", p)
            }
        }
        return SyncResult.Ok(received, sent)
    }
}
