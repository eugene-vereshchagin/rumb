package osmand.model.store

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.MergeCommand
import org.eclipse.jgit.api.MergeResult
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.merge.ContentMergeStrategy
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.revwalk.filter.RevFilter
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.File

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
    /**
     * [auth] — сервер не пустил: нужен (другой) вход. [held] — входящее удаляет больше, чем
     * позволяет [DeleteGuard]: слияние отменено, ничего не отправлено, решает человек.
     */
    data class Failed(val message: String, val auth: Boolean = false, val held: Deletes? = null) : SyncResult()
    /** [Failed] как исключение (для Result). */
    class FailedException(val failed: Failed) : Exception(failed.message)
}

/** Сколько живых точек и треков входящее помечает удалёнными (или убирает). */
data class Deletes(val points: Int, val tracks: Int)

/** Предел удалений во входящем: больше — не принимать без человека (README, «Автосинхронизация»). */
data class DeleteGuard(val maxPoints: Int = 20, val maxTracks: Int = 0) {
    fun exceeded(d: Deletes) = d.points > maxPoints || d.tracks > maxTracks
}

/** Чья версия побеждает при конфликте. */
enum class Prefer { MINE, THEIRS }

/**
 * Вход на git-сервер по HTTPS: логин и пароль или токен (GitHub: токен — пароль, логин любой).
 */
data class GitAuth(val user: String, val secret: String) {
    fun provider(): CredentialsProvider = UsernamePasswordCredentialsProvider(user.ifBlank { "x-access-token" }, secret)
}

/**
 * Синхронизация хранилища с git-сервером — git внутри приложения (JGit), без системного git и
 * SSH: так же работает на Windows, macOS и Android. Адрес — HTTPS (или папка — для проверки),
 * вход — [auth]. Ветка `main`, сервер — `origin`. Порядок: получить → слить → отправить.
 *
 * [gate] — для выхода из приложения посреди обмена: слияние (меняет файлы) идёт только с ним в
 * руках. Кто закрывает приложение, забирает его насовсем: слияние либо уже закончено, либо не
 * начнётся, и процесс можно оборвать — получение и отправка обрыв переживают.
 */
class StoreSync(private val dir: File, private val auth: GitAuth? = null, private val gate: java.util.concurrent.Semaphore? = null) {
    private val branch = "main"
    private val remoteRef = "refs/remotes/origin/$branch"

    private fun <T> git(block: (Git) -> T): T = Git.open(dir).use(block)

    fun remote(): String? = git { it.repository.config.getString("remote", "origin", "url")?.ifBlank { null } }

    /** Задать адрес сервера; пусто — отключить синхронизацию. */
    fun setRemote(url: String?) = git { g ->
        val u = url?.trim().orEmpty()
        val has = g.repository.config.getString("remote", "origin", "url") != null
        when {
            u.isEmpty() && has -> g.remoteRemove().setRemoteName("origin").call()
            u.isEmpty() -> {}
            has -> g.remoteSetUrl().setRemoteName("origin").setRemoteUri(URIish(u)).call()
            else -> g.remoteAdd().setName("origin").setUri(URIish(u)).call()
        }
        Unit
    }

    private fun count(g: Git, from: ObjectId?, notIn: ObjectId?): Int {
        if (from == null) return 0
        RevWalk(g.repository).use { w ->
            w.revFilter = RevFilter.ALL
            w.markStart(w.parseCommit(from))
            if (notIn != null) w.markUninteresting(w.parseCommit(notIn))
            return w.count()
        }
    }

    /** Состояние без обращения к серверу (по последнему получению). */
    fun status(): SyncStatus = git { g ->
        val r = g.repository.config.getString("remote", "origin", "url") ?: return@git SyncStatus(null)
        val head = g.repository.resolve(Constants.HEAD)
        val rem = g.repository.resolve(remoteRef)
        if (rem == null) SyncStatus(r, ahead = count(g, head, null), remoteEmpty = true)
        else SyncStatus(r, count(g, head, rem), count(g, rem, head))
    }

    private fun ident(g: Git): PersonIdent {
        val c = g.repository.config
        return PersonIdent(c.getString("user", null, "name") ?: "Rumb", c.getString("user", null, "email") ?: "rumb@localhost")
    }

    /**
     * Получить, слить и (если [send]) отправить. [prefer] — как решать конфликт; null —
     * не решать, а вернуть [SyncResult.Conflict]. Служебные файлы (README, .gitignore) при
     * конфликте всегда берутся свои.
     */
    fun sync(send: Boolean = true, prefer: Prefer? = null, guard: DeleteGuard? = null): SyncResult {
        val t0 = System.nanoTime()
        val r = runCatching { syncImpl(send, prefer, guard) }
            .getOrElse { osmand.model.log.Log.e("sync", "сбой синхронизации", it); throw it }
        val ms = (System.nanoTime() - t0) / 1_000_000
        when (r) {
            is SyncResult.Ok -> osmand.model.log.Log.i("sync", "готово за $ms мс: получено ${r.received}, отправлено ${r.sent}${if (!send) " (без отправки)" else ""}")
            is SyncResult.Conflict -> osmand.model.log.Log.w("sync", "конфликт за $ms мс: файлов ${r.files.size}, решение ${prefer ?: "нужно"}")
            is SyncResult.Failed -> osmand.model.log.Log.w("sync", "не удалось за $ms мс: ${r.message}${if (r.auth) " [вход]" else ""}${r.held?.let { " [удаления задержаны]" } ?: ""}")
        }
        return r
    }

    private fun syncImpl(send: Boolean, prefer: Prefer?, guard: DeleteGuard?): SyncResult = git { g ->
        val remote = g.repository.config.getString("remote", "origin", "url") ?: return@git SyncResult.Failed("сервер не задан")
        if (remote.startsWith("git@") || remote.startsWith("ssh://")) return@git SyncResult.Failed("адрес SSH не поддерживается: нужен https://")
        if (g.status().call().uncommittedChanges.any { !it.endsWith(".tmp") }) return@git SyncResult.Failed("в хранилище несохранённые изменения")
        try {
            g.fetch().setRemote("origin").setRefSpecs(RefSpec("+refs/heads/*:refs/remotes/origin/*"))
                .setCredentialsProvider(auth?.provider()).setTimeout(60).call()
        } catch (e: Exception) { return@git SyncResult.Failed("не удалось получить: " + message(e), isAuth(e)) }
        if (gate != null && !gate.tryAcquire()) return@git SyncResult.Failed("прервано: приложение закрывается")
        val received = try {
            when (val m = mergeIncoming(g, prefer, guard)) { is Incoming.Stop -> return@git m.result; is Incoming.Merged -> m.received }
        } finally { gate?.release() }
        var sent = 0
        if (send) {
            val head = g.repository.resolve(Constants.HEAD)
            sent = count(g, head, g.repository.resolve(remoteRef))
            if (sent > 0) {
                try {
                    val res = g.push().setRemote("origin").setRefSpecs(RefSpec("refs/heads/$branch:refs/heads/$branch"))
                        .setCredentialsProvider(auth?.provider()).setTimeout(60).call()
                    val bad = res.flatMap { it.remoteUpdates }.firstOrNull {
                        it.status != RemoteRefUpdate.Status.OK && it.status != RemoteRefUpdate.Status.UP_TO_DATE
                    }
                    if (bad != null) return@git SyncResult.Failed("не удалось отправить: ${bad.status} ${bad.message.orEmpty()}".trim())
                    // отметка «что на сервере» — как после fetch
                    g.repository.updateRef(remoteRef).apply { setNewObjectId(head); forceUpdate() }
                } catch (e: Exception) { return@git SyncResult.Failed("не удалось отправить: " + message(e), isAuth(e)) }
            }
        }
        SyncResult.Ok(received, sent)
    }

    private sealed class Incoming {
        data class Merged(val received: Int) : Incoming()
        data class Stop(val result: SyncResult) : Incoming()
    }

    /** Слить полученное (origin/main) в свою ветку; не вышло или решает человек — всё как было. */
    private fun mergeIncoming(g: Git, prefer: Prefer?, guard: DeleteGuard?): Incoming {
        var received = 0
        val rem = g.repository.resolve(remoteRef)
        val before = g.repository.resolve(Constants.HEAD)
        if (rem != null) {
            received = count(g, rem, g.repository.resolve(Constants.HEAD))
            if (received > 0) {
                val m = g.merge().include(rem).setCommit(true).setMessage("Слияние с сервером")
                    .setFastForward(MergeCommand.FastForwardMode.FF)
                    .apply { when (prefer) { Prefer.MINE -> setContentMergeStrategy(ContentMergeStrategy.OURS); Prefer.THEIRS -> setContentMergeStrategy(ContentMergeStrategy.THEIRS); null -> {} } }
                    .call()
                if (!m.mergeStatus.isSuccessful) {
                    val files = (m.conflicts?.keys ?: emptySet()).sorted()
                    val service = setOf("README.md", ".gitignore", ".gitattributes")
                    if (m.mergeStatus == MergeResult.MergeStatus.CONFLICTING && files.isNotEmpty() && files.all { it in service }) {
                        g.checkout().setStage(org.eclipse.jgit.api.CheckoutCommand.Stage.OURS).also { c -> files.forEach { c.addPath(it) } }.call()
                        g.add().also { a -> files.forEach { a.addFilepattern(it) } }.call()
                        g.commit().setMessage("Слияние с сервером").setAuthor(ident(g)).setCommitter(ident(g)).call()
                    } else {
                        g.reset().setMode(ResetCommand.ResetType.HARD).setRef(Constants.HEAD).call()
                        g.repository.writeMergeHeads(null); g.repository.writeMergeCommitMsg(null)
                        return Incoming.Stop(if (files.isNotEmpty()) SyncResult.Conflict(files) else SyncResult.Failed("слияние: ${m.mergeStatus}"))
                    }
                }
            }
        }
        if (guard != null && received > 0 && before != null) {
            val d = incomingDeletes(g, before, g.repository.resolve(Constants.HEAD))
            if (guard.exceeded(d)) {
                g.reset().setMode(ResetCommand.ResetType.HARD).setRef(before.name).call()
                return Incoming.Stop(SyncResult.Failed("с сервера пришло удаление: точек ${d.points}, треков ${d.tracks} — нужно решение", held = d))
            }
        }
        return Incoming.Merged(received)
    }

    /** Сколько живых точек и треков в [from] стали удалёнными (или пропали) в [to]. */
    private fun incomingDeletes(g: Git, from: ObjectId, to: ObjectId): Deletes {
        var points = 0; var tracks = 0
        val repo = g.repository
        RevWalk(repo).use { w ->
            org.eclipse.jgit.treewalk.TreeWalk(repo).use { tw ->
                tw.addTree(w.parseCommit(from).tree); tw.addTree(w.parseCommit(to).tree)
                tw.isRecursive = true
                tw.filter = org.eclipse.jgit.treewalk.filter.AndTreeFilter.create(
                    org.eclipse.jgit.treewalk.filter.TreeFilter.ANY_DIFF,
                    org.eclipse.jgit.treewalk.filter.PathFilterGroup.createFromStrings("points", "tracks"))
                fun deleted(id: ObjectId): Boolean = runCatching {
                    val o = DataStore.json.parseToJsonElement(String(repo.open(id).bytes, Charsets.UTF_8))
                    (o as kotlinx.serialization.json.JsonObject)["deleted"]?.let { (it as kotlinx.serialization.json.JsonPrimitive).content == "true" } == true
                }.getOrDefault(false)
                while (tw.next()) {
                    val path = tw.pathString
                    if (!path.endsWith(".json")) continue
                    val old = tw.getObjectId(0).takeIf { tw.getRawMode(0) != 0 } ?: continue
                    if (deleted(old)) continue
                    val gone = tw.getRawMode(1) == 0 || deleted(tw.getObjectId(1))
                    if (gone) if (path.startsWith("points/")) points++ else tracks++
                }
            }
        }
        return Deletes(points, tracks)
    }

    companion object {
        private fun all(e: Throwable) = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString(" — ")

        /** Сервер не пустил (нет входа или он неверный). */
        fun isAuth(e: Throwable): Boolean = all(e).lowercase().let { "not authorized" in it || "authentication" in it || "401" in it }

        /** Ошибка git понятным текстом. */
        fun message(e: Throwable): String {
            val a = all(e)
            return when {
                isAuth(e) -> "сервер не пустил: проверьте вход (токен)"
                "403" in a -> "нет прав на этот репозиторий"
                "not found" in a.lowercase() || "404" in a -> "репозиторий не найден: проверьте адрес и права токена"
                "unknownhost" in a.lowercase() || "unknown host" in a.lowercase() || "connect" in a.lowercase() -> "сервер недоступен: проверьте адрес и сеть"
                "ssh" in a.lowercase() -> "адрес SSH не поддерживается: нужен https://"
                else -> a.ifBlank { e.toString() }
            }
        }

        /**
         * Адрес сервера из того, что ввели, или ошибка понятным текстом. Принимает
         * https://…, «github.com/владелец/имя», «владелец/имя» (GitHub) и папку с git-репозиторием.
         * Не принимает SSH (нет ключей) и http:// (токен ушёл бы открытым текстом).
         */
        fun normalizeRemote(input: String): Result<String> = runCatching {
            val t = input.trim().removeSuffix("/")
            require(t.isNotEmpty()) { "введите адрес репозитория" }
            require(!t.startsWith("git@") && !t.startsWith("ssh://")) { "адрес SSH не поддерживается: нужен https://" }
            require(!t.startsWith("http://")) { "нужен https://: по http:// токен ушёл бы открытым текстом" }
            when {
                t.startsWith("/") || t.startsWith("file://") || t.startsWith("~/") -> {
                    val f = File(t.removePrefix("file://").let { if (it.startsWith("~/")) System.getProperty("user.home") + it.substring(1) else it })
                    require(f.isDirectory) { "нет такой папки: $f" }
                    require(File(f, "HEAD").isFile || File(f, ".git").isDirectory) { "в папке $f нет git-репозитория" }
                    f.absolutePath
                }
                t.startsWith("https://") -> {
                    val u = runCatching { java.net.URI(t) }.getOrNull()
                    require(u?.host != null && !u.path.isNullOrEmpty() && u.path != "/") { "неполный адрес: нужен https://сервер/путь/к/репозиторию" }
                    if (u!!.host.equals("github.com", true)) github(u.path.trim('/')) else t
                }
                t.startsWith("github.com/") -> github(t.removePrefix("github.com/"))
                Regex("^[A-Za-z0-9-]+/[A-Za-z0-9._-]+$").matches(t) -> github(t)
                else -> throw IllegalArgumentException("непонятный адрес: нужен https://… или папка с репозиторием")
            }
        }

        private fun github(path: String): String {
            val parts = path.removeSuffix(".git").split('/')
            require(parts.size == 2 && parts.all { it.isNotEmpty() }) { "на GitHub адрес вида https://github.com/<владелец>/<имя>" }
            return "https://github.com/${parts[0]}/${parts[1]}.git"
        }

        /** Достучаться до репозитория [url] (без изменений): null — можно, иначе ошибка; auth — нужен вход. */
        fun checkRemote(url: String, auth: GitAuth?): SyncResult.Failed? = try {
            Git.lsRemoteRepository().setRemote(url).setCredentialsProvider(auth?.provider()).setTimeout(30).call()
            null
        } catch (e: Exception) { SyncResult.Failed(message(e), isAuth(e)) }

        /**
         * Хранилище клоном репозитория [url] в пустую папку [dir] (ветка main). [keepRemote] —
         * оставить его как `origin` для синхронизации; иначе (разовый перенос копии) — убрать.
         */
        fun clone(url: String, dir: File, auth: GitAuth? = null, keepRemote: Boolean = true) {
            require(!dir.exists() || dir.list().isNullOrEmpty()) { "папка $dir не пуста" }
            Git.cloneRepository().setURI(url).setDirectory(dir).setBranch("main")
                .setCredentialsProvider(auth?.provider()).setTimeout(120).call().use { g ->
                    if (!keepRemote) g.remoteRemove().setRemoteName("origin").call()
                }
        }

        /** Пустой голый репозиторий (для проверок и «сервера в папке»). */
        fun initBare(dir: File) { Git.init().setBare(true).setDirectory(dir).setInitialBranch("main").call().close() }
    }
}
