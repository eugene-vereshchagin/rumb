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
    data class Failed(val message: String) : SyncResult()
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
 */
class StoreSync(private val dir: File, private val auth: GitAuth? = null) {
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

    private fun message(e: Throwable): String {
        val all = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString(" — ")
        return when {
            "not authorized" in all.lowercase() || "authentication" in all.lowercase() || "401" in all -> "сервер не пустил: проверьте вход (токен)"
            "403" in all -> "нет прав на этот репозиторий"
            "not found" in all.lowercase() || "404" in all -> "репозиторий не найден: проверьте адрес и права токена"
            "ssh" in all.lowercase() -> "адрес SSH не поддерживается: нужен https://"
            else -> all.ifBlank { e.toString() }
        }
    }

    /**
     * Получить, слить и (если [send]) отправить. [prefer] — как решать конфликт; null —
     * не решать, а вернуть [SyncResult.Conflict]. Служебные файлы (README, .gitignore) при
     * конфликте всегда берутся свои.
     */
    fun sync(send: Boolean = true, prefer: Prefer? = null): SyncResult = git { g ->
        val remote = g.repository.config.getString("remote", "origin", "url") ?: return@git SyncResult.Failed("сервер не задан")
        if (remote.startsWith("git@") || remote.startsWith("ssh://")) return@git SyncResult.Failed("адрес SSH не поддерживается: нужен https://")
        if (g.status().call().uncommittedChanges.any { !it.endsWith(".tmp") }) return@git SyncResult.Failed("в хранилище несохранённые изменения")
        try {
            g.fetch().setRemote("origin").setRefSpecs(RefSpec("+refs/heads/*:refs/remotes/origin/*"))
                .setCredentialsProvider(auth?.provider()).setTimeout(60).call()
        } catch (e: Exception) { return@git SyncResult.Failed("не удалось получить: " + message(e)) }
        var received = 0
        val rem = g.repository.resolve(remoteRef)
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
                        return@git if (files.isNotEmpty()) SyncResult.Conflict(files) else SyncResult.Failed("слияние: ${m.mergeStatus}")
                    }
                }
            }
        }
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
                } catch (e: Exception) { return@git SyncResult.Failed("не удалось отправить: " + message(e)) }
            }
        }
        SyncResult.Ok(received, sent)
    }

    companion object {
        /** Пустой голый репозиторий (для проверок и «сервера в папке»). */
        fun initBare(dir: File) { Git.init().setBare(true).setDirectory(dir).setInitialBranch("main").call().close() }
    }
}
