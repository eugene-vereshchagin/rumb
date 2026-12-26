package osmand.model.store

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.ObjectInserter
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.TreeWalk
import osmand.model.log.Log
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Хранилище сейчас нельзя менять; [message] — понятный текст. */
class StoreBusyException(message: String) : IOException(message)

/**
 * Запись в хранилище — по одной, и обрыв посреди неё не портит данные.
 *
 * На время записи держится системный замок `.git/rumb.lock` (программу убили — система его сняла) и лежит
 * отметка `.git/rumb.writing`: что пишется ([Mark]). Замок взят, а отметка уже лежит — значит, писавший
 * оборвался: его замки git брошены, и перед новой записью хранилище чинится ([repair]).
 *
 * Отметки нет, а замки git есть (обрыв прежней версии Rumb или git, запущенный руками) — ничего не доказано:
 * чиним, только если они лежат нетронутыми [FOREIGN_MS].
 */
internal object StoreWrite {
    const val LOCK = "rumb.lock"
    const val MARK = "rumb.writing"
    /** Сообщение коммита слияния: по нему видно, что незаконченное слияние — наше. */
    const val MERGE_MESSAGE = "Слияние с сервером"
    private const val FOREIGN_MS = 10 * 60_000L
    /** Замки получения (`refs/remotes`) и настроек git держит миг, и снять их безвредно: получить можно ещё раз. */
    private const val FETCH_MS = 10_000L
    private const val REMOTE = "refs/remotes/origin/main"
    private const val WAIT_MS = 60_000L
    private const val GIT_WAIT_MS = 3_000L
    private val RECORDS = listOf("points", "groups", "tracks", "folders", "state", "photos", "settings").map { "$it/" }

    /**
     * Что оборвалось: правка (в файлах — своё, сохранить), слияние с [other] (в файлах — чужое, отменить) или
     * неизвестно что от прежней версии (своё — всё, кроме совпадающего с [other]).
     * [alive] — запись кончилась исключением, а не гибелью процесса: замки git тогда не наши.
     */
    private data class Mark(val kind: Kind, val other: ObjectId? = null, val alive: Boolean = false) {
        fun text() = "$kind ${other?.name ?: "-"} ${if (alive) "alive" else "-"}"
        companion object {
            fun parse(s: String): Mark {
                val w = s.trim().split(' ')
                return Mark(Kind.entries.firstOrNull { it.name == w[0] } ?: Kind.UNKNOWN,
                    w.getOrNull(1)?.takeIf { ObjectId.isId(it) }?.let(ObjectId::fromString), w.getOrNull(2) == "alive")
            }
        }
    }
    private enum class Kind { CHANGE, MERGE, UNKNOWN }

    /** Замки POSIX — на процесс: файл замка в процессе открыт не больше одного раза. */
    private val inProcess = ConcurrentHashMap<String, ReentrantLock>()

    /**
     * Выполнить запись [block]; его аргумент — чинилось ли хранилище перед этим (тогда файлы могли поменяться).
     * [merge] — это слияние с таким коммитом. Исключение из [block] — запись не закончена: починит следующая.
     */
    fun <T> run(git: Git, merge: ObjectId? = null, block: (repaired: Boolean) -> T): T =
        locked(git, WAIT_MS) { proven -> writing(git, proven, Mark(if (merge != null) Kind.MERGE else Kind.CHANGE, merge), block) }

    /** Починить, если прошлая запись оборвалась и никто не пишет. */
    fun repairIfNeeded(git: Git) {
        val d = git.repository.directory
        if (!File(d, MARK).exists() && !File(d, Constants.MERGE_HEAD).exists() && gitLocks(d).isEmpty() && !headLost(git)) return
        try { locked(git, 0) { proven -> prepare(git, proven) } } catch (e: StoreBusyException) { Log.i("store", "починка отложена: ${e.message}") }
    }

    private fun <T> writing(git: Git, proven: Boolean, what: Mark, block: (Boolean) -> T): T {
        val d = git.repository.directory
        val repaired = prepare(git, proven)
        // замок живого git: дождаться или отказать, пока ничего не записано
        val until = System.nanoTime() + GIT_WAIT_MS * 1_000_000
        while (writeLocks(d).isNotEmpty()) {
            if (System.nanoTime() >= until) throw StoreBusyException("хранилище занято: git ещё пишет (${writeLocks(d).firstOrNull()?.name})")
            Thread.sleep(50)
        }
        // коммит при чужом незаконченном слиянии стал бы слиянием со своим содержимым и откатил бы полученное
        if (File(d, Constants.MERGE_HEAD).exists()) throw StoreBusyException("в хранилище незаконченное слияние git")
        val mark = File(d, MARK)
        // осталась прежняя (обрыв не доказан: система замков не умеет) — не трогаем, починят позже
        val mine = !mark.exists()
        if (mine) put(mark, what)
        val r = try { block(repaired) } catch (e: Throwable) {
            if (mine) runCatching { put(mark, what.copy(alive = true)) }
            throw e
        }
        if (mine) mark.delete()
        return r
    }

    private fun put(file: File, m: Mark) {
        val tmp = File(file.parentFile, "$MARK.tmp")
        tmp.outputStream().use { it.write(m.text().toByteArray()); it.fd.sync() }
        replaceFile(tmp, file)
    }

    /** Коммиты и ссылки — сразу на диск: пропажа питания не оставит вместо них пустые файлы. */
    fun durable(git: Git) {
        val c = git.repository.config
        val keys = listOf("fsyncObjectFiles", "fsyncRefFiles").filter { c.getString("core", null, it) == null }
        if (keys.isEmpty()) return
        keys.forEach { c.setBoolean("core", null, it, true) }
        runCatching { c.save() }.onFailure { Log.w("store", "настройки git не записаны: ${it.message}") }
    }

    /** [block] получает: замок действительно взят (а не «файловая система замков не умеет»). */
    private fun <T> locked(git: Git, waitMs: Long, block: (proven: Boolean) -> T): T {
        val gitDir = git.repository.directory
        val mine = inProcess.getOrPut(gitDir.canonicalPath) { ReentrantLock() }
        mine.withLock {
            check(mine.holdCount == 1) { "запись в хранилище внутри записи" }
            RandomAccessFile(File(gitDir, LOCK), "rw").use { f ->
                val until = System.nanoTime() + waitMs * 1_000_000
                var lock: FileLock?
                while (true) {
                    lock = try { f.channel.tryLock() ?: null.also { if (System.nanoTime() >= until) throw StoreBusyException("хранилище занято другой копией программы") } }
                    catch (e: StoreBusyException) { throw e }
                    catch (e: OverlappingFileLockException) { throw StoreBusyException("хранилище занято") }
                    catch (e: IOException) { Log.w("store", "замок хранилища не работает: ${e.message}"); return block(false) }
                    if (lock != null) break
                    Thread.sleep(50)
                }
                try { return block(true) } finally { runCatching { lock?.release() } }
            }
        }
    }

    /** Замки, при которых писать нельзя (замки получения и настроек не мешают). */
    private fun writeLocks(gitDir: File) = gitLocks(gitDir).filter { !harmless(it) }

    private fun harmless(f: File) = f.name == "FETCH_HEAD.lock" || f.name == "config.lock" || "/refs/remotes/" in f.invariantSeparatorsPath

    private fun gitLocks(gitDir: File): List<File> =
        listOf("index.lock", "HEAD.lock", "config.lock", "packed-refs.lock", "MERGE_HEAD.lock", "ORIG_HEAD.lock", "FETCH_HEAD.lock", "shallow.lock")
            .map { File(gitDir, it) }.filter { it.isFile } +
            File(gitDir, "refs").walkTopDown().filter { it.isFile && it.name.endsWith(".lock") }

    private fun prepare(git: Git, proven: Boolean): Boolean {
        val repo = git.repository
        val d = repo.directory
        val now = System.currentTimeMillis()
        fun old(f: File, ms: Long = FOREIGN_MS) = now - f.lastModified() >= ms
        val markFile = File(d, MARK)
        val mark = markFile.takeIf { it.exists() && (proven || old(it)) }?.let { Mark.parse(it.readText()) }
        val locks = gitLocks(d).filter { mark != null && !mark.alive || old(it, if (harmless(it)) FETCH_MS else FOREIGN_MS) }
        val mergeHead = File(d, Constants.MERGE_HEAD)
        val oldMerge = mark == null && mergeHead.exists() && old(mergeHead) &&
            File(d, Constants.MERGE_MSG).let { it.isFile && it.readText().startsWith(MERGE_MESSAGE) }
        val lostHead = headLost(git)
        val files = mark != null || oldMerge || lostHead || locks.any { it.name == "index.lock" }
        if (!files && locks.isEmpty()) return false
        if (files) (writeLocks(d) - locks.toSet()).firstOrNull()?.let { throw StoreBusyException("хранилище занято: git ещё пишет (${it.name})") }
        var what = mark?.copy(alive = false) ?: Mark(Kind.UNKNOWN)
        if (what.kind == Kind.UNKNOWN && what.other == null) what = what.copy(other = runCatching {
            if (mergeHead.exists()) repo.readMergeHeads()?.firstOrNull() else repo.resolve(REMOTE)
        }.getOrNull())
        // оборвут починку — продолжит следующая, и так же
        if (files && what != mark) put(markFile, what)
        for (l in locks) {
            if (l.delete() || !l.exists()) Log.w("store", "убран замок git от оборванной записи: ${l.relativeTo(d)}")
            else throw StoreBusyException("замок git не удаляется: ${l.name}")
        }
        if (files) {
            val otherLost = what.other?.let { !readable(git, it, deep = false) } ?: false
            if (lostHead || otherLost) dropBrokenObjects(repo.directory)
            // «что на сервере» не читается — забыть: получение вернёт
            if (runCatching { repo.resolve(REMOTE) }.getOrNull()?.let { readable(git, it, deep = lostHead || otherLost) } != true)
                File(d, REMOTE).delete()
            repo.refDatabase.refresh()
            if (lostHead) restoreHead(git)
            repair(git, if (otherLost) what.copy(other = null) else what)
            markFile.delete()
        }
        return files
    }

    /**
     * После обрыва: индекс — по HEAD, начатое слияние — отменить (обмен его повторит), свои правки из файлов —
     * закоммитить. Чужое своей правкой не выдавать: если на сервере его с тех пор поменяли, вышел бы откат.
     * Испорченное и пропавшее берётся из HEAD; всё, чего больше нигде нет, — копией в `.git/rumb-lost`.
     */
    private fun repair(git: Git, what: Mark) {
        val repo = git.repository
        if (what.kind != Kind.CHANGE) { repo.writeMergeHeads(null); repo.writeMergeCommitMsg(null) }
        if (repo.resolve(Constants.HEAD) == null) return // оборвалось создание: его повторит DataStore.open
        if (runCatching { repo.readDirCache() }.isFailure) repo.indexFile.delete()
        git.reset().setMode(ResetCommand.ResetType.MIXED).setRef(Constants.HEAD).call()

        val st = git.status().call()
        val root = repo.workTree
        val theirs = what.other?.takeIf { what.kind != Kind.CHANGE }?.let { files(git, it) }.orEmpty()
        val hash = ObjectInserter.Formatter()
        fun received(p: String) = theirs[p] != null && theirs[p] == hash.idFor(Constants.OBJ_BLOB, File(root, p).readBytes())
        val merge = what.kind == Kind.MERGE
        val undo = st.modified.filter { merge || received(it) || broken(root, it) }
        val bad = st.untracked.filter { if (merge) it in theirs else received(it) || broken(root, it) }
        // сведения о новом треке без его содержимого никому не нужны
        val drop = (bad + bad.filter { it.startsWith("tracks/") && it.endsWith(".gpx") }.map { it.removeSuffix(".gpx") + ".json" }
            .filter { it in st.untracked }).distinct()
        val lost = lostDir(git)
        val copies = (undo + drop).filter { !received(it) }
        for (p in copies) File(root, p).copyTo(File(lost, p), overwrite = true)
        for (p in drop) if (!File(root, p).delete()) throw StoreBusyException("файл не удаляется: $p")
        val back = undo + st.missing
        if (back.isNotEmpty()) git.checkout().setStartPoint(Constants.HEAD).also { c -> back.forEach { c.addPath(it) } }.call()

        val keep = if (merge) emptyList() else st.modified - undo.toSet() +
            (st.untracked - drop.toSet()).filter { p -> RECORDS.any { p.startsWith(it) } && !p.endsWith(".tmp") }
        if (keep.isNotEmpty()) {
            git.add().also { a -> keep.forEach { a.addFilepattern(it) } }.call()
            val who = ident(git)
            if (git.status().call().hasUncommittedChanges())
                git.commit().setMessage("Восстановлено после обрыва записи").setAuthor(who).setCommitter(who).call()
        }
        Log.w("store", "прошлая запись оборвалась (${what.kind}) — хранилище починено: сохранено файлов ${keep.size}, " +
            "возвращено прежних ${back.size}, убрано ${drop.size}, копий в rumb-lost ${copies.size}")
    }

    private fun lostDir(git: Git) = File(git.repository.directory, "rumb-lost/${System.currentTimeMillis()}")

    /**
     * Перед слиянием с [rem]: файлы, которых git не знает, а с сервера идут такие же, мешали бы ему вечно.
     * Одинаковый — убрать, другой — закоммитить своим (выберет человек, как в любом конфликте), испорченный — отложить.
     */
    fun clearWay(git: Git, rem: ObjectId) {
        val untracked = git.status().call().untracked
        if (untracked.isEmpty()) return
        val theirs = files(git, rem)
        val root = git.repository.workTree
        val own = ArrayList<String>()
        val lost = lostDir(git)
        for (p in untracked) {
            val id = theirs[p] ?: continue
            val f = File(root, p)
            if (id != ObjectInserter.Formatter().idFor(Constants.OBJ_BLOB, f.readBytes())) {
                if (!broken(root, p)) { own += p; continue }
                f.copyTo(File(lost, p), overwrite = true)
            }
            f.delete()
        }
        if (own.isEmpty()) return
        git.add().also { a -> own.forEach { a.addFilepattern(it) } }.call()
        val who = ident(git)
        git.commit().setMessage("Файлы, которых не было в истории").setAuthor(who).setCommitter(who).call()
    }

    private fun files(git: Git, commit: ObjectId): Map<String, ObjectId> {
        val out = HashMap<String, ObjectId>()
        TreeWalk(git.repository).use { w ->
            w.addTree(RevWalk(git.repository).use { it.parseCommit(commit).tree }); w.isRecursive = true
            while (w.next()) out[w.pathString] = w.getObjectId(0)
        }
        return out
    }

    /** Файл не дописан. Настройки не проверяем: пустой файл там бывает законно. */
    private fun broken(root: File, path: String): Boolean {
        if (RECORDS.none { path.startsWith(it) } || path.startsWith("settings/")) return false
        val f = File(root, path)
        if (blank(f)) return true
        return when (f.extension.lowercase()) {
            "json" -> runCatching { DataStore.json.parseToJsonElement(f.readText()) }.isFailure
            // конец не проверяем: повреждённые треки импорт принимает намеренно, а подмена файлов — разом
            "gpx" -> f.useLines(Charsets.ISO_8859_1) { l -> l.any { it.startsWith("<<<<<<< ") } }
            else -> false
        }
    }

    /** Пусто или место выделено, а содержимое не дошло до диска. */
    private fun blank(f: File) = f.inputStream().use { i -> // не readNBytes: его нет в Android до 13
        val b = ByteArray(64); val n = i.read(b); n <= 0 || (0 until n).all { b[it] == 0.toByte() }
    }

    /** Недописанные объекты git считает готовыми и заново не пишет. */
    private fun dropBrokenObjects(gitDir: File) =
        File(gitDir, "objects").walkTopDown().filter { it.isFile && it.parentFile.name.length == 2 && blank(it) }.toList().forEach { it.delete() }

    /** Последний коммит не читается, хотя история была: пропало питание, и ссылка или он сам не дошли до диска. */
    private fun headLost(git: Git): Boolean {
        val repo = git.repository
        val log = File(repo.directory, "logs/HEAD")
        if (!log.isFile || log.length() == 0L) return false
        return runCatching { val h = repo.resolve(Constants.HEAD); h == null || !readable(git, h, deep = false) }.getOrDefault(true)
    }

    private fun readable(git: Git, id: ObjectId, deep: Boolean): Boolean = runCatching {
        RevWalk(git.repository).use { w -> w.parseTree(w.parseCommit(id).tree) }
        !deep || git.repository.newObjectReader().use { r -> files(git, id).values.all { r.has(it) } }
    }.getOrDefault(false)

    /** Вернуть ветку на последний целый коммит из журнала git; более новое, что лежит в файлах, закоммитит [repair]. */
    private fun restoreHead(git: Git) {
        val repo = git.repository
        val ids = File(repo.directory, "logs/HEAD").readLines(Charsets.ISO_8859_1).asReversed()
            .mapNotNull { it.split(' ').getOrNull(1)?.takeIf { s -> ObjectId.isId(s) }?.let(ObjectId::fromString) }
        val good = ids.firstOrNull { it != ObjectId.zeroId() && readable(git, it, deep = true) }
            ?: throw StoreBusyException("история хранилища повреждена, целого коммита в журнале нет")
        val head = File(repo.directory, Constants.HEAD)
        val name = runCatching { head.readText().trim().removePrefix("ref: ") }.getOrNull()?.takeIf { it.startsWith("refs/heads/") }
            ?: "refs/heads/main".also { head.writeText("ref: $it\n") }
        val ref = File(repo.directory, name)
        ref.parentFile.mkdirs()
        val tmp = File(repo.directory, "rumb-ref.tmp")
        tmp.writeText(good.name + "\n")
        replaceFile(tmp, ref)
        repo.refDatabase.refresh()
        Log.w("store", "последний коммит повреждён — ветка возвращена на ${good.name.take(8)}")
    }

    /** Подменить [target] готовым [tmp] разом: на Windows File.renameTo поверх существующего файла не работает. */
    fun replaceFile(tmp: File, target: File) {
        try { Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
        catch (e: IOException) { // файл держит другая программа или система так не умеет
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    /** Автор коммитов: из настроек git пользователя, иначе — приложение. */
    fun ident(git: Git): PersonIdent {
        val c = git.repository.config
        return PersonIdent(c.getString("user", null, "name") ?: "Rumb", c.getString("user", null, "email") ?: "rumb@localhost")
    }
}
