package osmand.model.store

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.Json
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.PersonIdent
import osmand.model.Group
import osmand.model.Point
import osmand.model.Track
import osmand.model.TrackFolder
import osmand.model.visits.VisitDecisions
import osmand.model.cleanup.CleanupDecisions
import java.io.Closeable
import java.io.File
import java.time.Instant

/** Коммит хранилища: для истории изменений. */
data class StoreCommit(val id: String, val time: Instant, val message: String)

/**
 * Хранилище точек и треков — git-репозиторий (раскладка из плана):
 * ```
 * points/<id>.json   groups/<id>.json   tracks/<id>.gpx + tracks/<id>.json
 * folders/<id>.json  — папки треков (бывают и пустые)
 * state/visits.json  — решения по предложениям «был тут»
 * state/cleanup.json — решения «Разбора данных» (пары «это разные»)
 * ```
 * Каждое изменение — коммит ([change]). Удаление — пометка `deleted`, файлы не стираются.
 * Всё держится в памяти (сотни точек и треков — мелочь), содержимое GPX читается с диска.
 */
class DataStore private constructor(val dir: File, private val git: Git) : Closeable {
    private val points = LinkedHashMap<String, Point>()
    private val groups = LinkedHashMap<String, Group>()
    private val tracks = LinkedHashMap<String, Track>()
    private val folders = LinkedHashMap<String, TrackFolder>()

    /** Все точки, включая помеченные удалёнными. */
    val allPoints: Collection<Point> get() = points.values
    val allGroups: Collection<Group> get() = groups.values
    val allTracks: Collection<Track> get() = tracks.values
    val allTrackFolders: Collection<TrackFolder> get() = folders.values

    /** Отклонённые предложения «был тут». */
    var visitDecisions = VisitDecisions()
        private set

    /** Решения «Разбора данных»: пары точек «это разные». */
    var cleanupDecisions = CleanupDecisions()
        private set

    fun point(id: String) = points[id]
    fun group(id: String) = groups[id]
    fun track(id: String) = tracks[id]

    /** Файл содержимого трека. */
    fun trackFile(id: String) = File(dir, "tracks/$id.gpx")

    /** Файл фото [name] точки [pointId]. */
    fun photoFile(pointId: String, name: String) = File(dir, "photos/$pointId/$name")

    /** Правка внутри одного коммита. */
    inner class Change internal constructor() {
        internal val touched = LinkedHashSet<String>()
        internal val removed = LinkedHashSet<String>()

        /** Фото точки (готовый JPEG); точку с новым списком фото записать отдельно ([put]). */
        fun putPhoto(pointId: String, name: String, jpeg: ByteArray) {
            val f = photoFile(pointId, name)
            f.parentFile.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeBytes(jpeg)
            touched += "photos/$pointId/$name"
            replace(tmp, f)
        }

        /** Убрать файл фото (в истории git он остаётся). */
        fun removePhoto(pointId: String, name: String) {
            val f = photoFile(pointId, name)
            if (f.isFile && f.delete()) removed += "photos/$pointId/$name"
        }

        /**
         * Папка настроек устройства `settings/<device>/` целиком: [files] — путь внутри → содержимое;
         * файлы, которых в [files] нет, убираются (в истории git остаются).
         */
        fun putSettings(device: String, files: Map<String, ByteArray>) {
            require(device.isNotBlank() && '/' !in device && '\\' !in device && device != "." && device != "..") { "имя устройства: $device" }
            val root = File(dir, "settings/$device")
            for ((rel, bytes) in files) {
                require(rel.split('/').none { it == ".." || it.isEmpty() }) { "путь в настройках: $rel" }
                val f = File(root, rel)
                if (f.isFile && f.readBytes().contentEquals(bytes)) continue
                f.parentFile.mkdirs()
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeBytes(bytes)
                touched += "settings/$device/$rel"
                replace(tmp, f)
            }
            if (root.isDirectory) root.walkBottomUp().forEach { f ->
                val rel = f.relativeTo(root).path.replace(File.separatorChar, '/')
                if (f.isFile && rel !in files && f.delete()) removed += "settings/$device/$rel"
                else if (f.isDirectory && f != root && f.list().isNullOrEmpty()) f.delete()
            }
        }

        fun put(p: Point) { points[p.id] = p; write("points/${p.id}.json", Point.serializer(), p) }
        fun put(d: VisitDecisions) { visitDecisions = d; write(VISITS, VisitDecisions.serializer(), d) }
        fun put(d: CleanupDecisions) { cleanupDecisions = d; write(CLEANUP, CleanupDecisions.serializer(), d) }
        fun put(g: Group) { groups[g.id] = g; write("groups/${g.id}.json", Group.serializer(), g) }

        fun put(f: TrackFolder) { folders[f.id] = f; write("folders/${f.id}.json", TrackFolder.serializer(), f) }

        /** Сведения о треке; [gpx] — новое содержимое (при импорте и правке плана). */
        fun put(t: Track, gpx: File? = null) {
            if (gpx != null) {
                val target = trackFile(t.id)
                target.parentFile.mkdirs()
                val tmp = File(target.parentFile, target.name + ".tmp")
                gpx.copyTo(tmp, overwrite = true)
                touched += "tracks/${t.id}.gpx"
                replace(tmp, target)
            }
            require(trackFile(t.id).isFile) { "Нет содержимого трека ${t.id}" }
            tracks[t.id] = t
            write("tracks/${t.id}.json", Track.serializer(), t)
        }

        /**
         * Записать запись; поля, которых этот клиент не знает (их записала программа новее),
         * переносятся из прежней версии файла ([KeepUnknown]).
         */
        private fun <T> write(path: String, serializer: KSerializer<T>, value: T) {
            var tree = json.encodeToJsonElement(serializer, value)
            val f = File(dir, path)
            if (f.isFile) {
                val old = runCatching { json.parseToJsonElement(f.readText()) }.getOrNull()
                if (old != null) tree = KeepUnknown.merge(serializer.descriptor, old, tree)
            }
            write(path, json.encodeToString(JsonElement.serializer(), tree))
        }

        private fun write(path: String, text: String) {
            val f = File(dir, path)
            f.parentFile.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(text + "\n")
            touched += path
            replace(tmp, f)
        }
    }

    /**
     * Применить правку и закоммитить её с сообщением [message]. Если ничего не изменилось —
     * коммита нет, возвращается null.
     */
    @Synchronized
    fun change(message: String, block: Change.() -> Unit): StoreCommit? = StoreWrite.run(git) { repaired ->
        if (repaired) reload()
        val c = Change()
        val done = runCatching { c.block() }
        // отказ до первой записи хранилище не испортил; после — исключение оставит отметку, и файлы сохранит починка
        if (done.isFailure && c.touched.isEmpty() && c.removed.isEmpty()) done
        else { done.getOrThrow(); Result.success(commit(message, c)) }
    }.getOrThrow() as StoreCommit?

    private fun commit(message: String, c: Change): StoreCommit? {
        if (c.touched.isEmpty() && c.removed.isEmpty()) return null
        if (c.touched.isNotEmpty()) {
            val add = git.add()
            c.touched.forEach { add.addFilepattern(it) }
            add.call()
        }
        if (c.removed.isNotEmpty()) {
            val rm = git.rm()
            c.removed.forEach { rm.addFilepattern(it) }
            rm.call()
        }
        diskStamp = stamp()
        if (git.status().call().isClean) return null
        val commit = git.commit().setMessage(message).setAuthor(author()).setCommitter(author()).call()
        // имена в «…» — личное: в журнал не идут
        osmand.model.log.Log.i("store", "правка: ${message.lineSequence().first().replace(Regex("«[^»]*»"), "«…»").take(120)} " +
            "(файлов ${c.touched.size + c.removed.size}, ${commit.name.take(8)})")
        return StoreCommit(commit.name, Instant.ofEpochSecond(commit.commitTime.toLong()), commit.fullMessage)
    }

    /**
     * Обновить в индексе git сведения о файлах (размер, время, inode) без изменения содержимого —
     * после того как папку хранилища скопировали с другой машины. Иначе каждая проверка
     * перечитывает все файлы.
     */
    @Synchronized
    fun refreshIndex() { StoreWrite.run(git) { git.add().addFilepattern(".").call() } }

    /** Устройства, чьи настройки есть в хранилище (`settings/<устройство>/`). */
    fun settingsDevices(): List<String> =
        File(dir, "settings").listFiles { f -> f.isDirectory && !f.name.startsWith(".") }?.map { it.name }?.sorted().orEmpty()

    /** Файлы настроек устройства: путь внутри папки → содержимое. */
    fun settingsFiles(device: String): Map<String, ByteArray> {
        val root = File(dir, "settings/$device")
        if (!root.isDirectory) return emptyMap()
        return root.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }
            .associate { it.relativeTo(root).path.replace(File.separatorChar, '/') to it.readBytes() }
    }

    /**
     * Сводка для отчёта об ошибке — без имён и координат: сколько чего, по статусам и видам,
     * размер, число коммитов, сервер (только хост).
     */
    @Synchronized
    fun stats(): String {
        val live = points.values.filter { !it.deleted }
        val liveTracks = tracks.values.filter { !it.deleted }
        fun size(sub: String) = File(dir, sub).walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1_000_000
        val commits = runCatching { git.log().call().count() }.getOrDefault(-1)
        val host = runCatching { git.repository.config.getString("remote", "origin", "url")?.let { java.net.URI(it).host } }.getOrNull()
        val roots = osmand.model.Roots.of(this)
        return buildString {
            appendLine("точек: ${live.size} (удалённых ${points.size - live.size}), с фото ${live.count { it.photos.isNotEmpty() }}, без группы ${live.count { it.groupId == null }}")
            appendLine("  по статусам: " + live.groupingBy { it.status?.name ?: "нет" }.eachCount().entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}" })
            appendLine("  с метками: ${live.count { it.tags.isNotEmpty() }}, разных меток ${live.flatMap { it.tags }.distinct().size}")
            appendLine("групп: ${groups.values.count { !it.deleted }} (чужих ${groups.values.count { !it.deleted && it.from != null }}, импорт ${groups.values.count { !it.deleted && roots.importGroups.has(it.name) }})")
            appendLine("треков: ${liveTracks.size} (удалённых ${tracks.size - liveTracks.size}), по видам: " +
                liveTracks.groupingBy { it.kind.name }.eachCount().entries.joinToString { "${it.key} ${it.value}" } +
                ", точек в треках ${liveTracks.sumOf { it.stats.points.toLong() }}, повреждённых ${liveTracks.count { it.stats.damaged }}")
            appendLine("размер: точки ${size("points")} МБ, треки ${size("tracks")} МБ, фото ${size("photos")} МБ, история .git ${size(".git")} МБ")
            appendLine("коммитов: $commits, сервер: ${host ?: "не задан"}, устройств с настройками: ${settingsDevices().size}")
        }
    }

    /** История изменений, новые сверху. */
    fun history(limit: Int = 100): List<StoreCommit> =
        git.log().setMaxCount(limit).call().map { StoreCommit(it.name, Instant.ofEpochSecond(it.commitTime.toLong()), it.fullMessage) }

    override fun close() = git.close()

    /** Перечитать всё с диска (после получения изменений с сервера). */
    @Synchronized
    fun reload() {
        points.clear(); groups.clear(); tracks.clear(); folders.clear(); visitDecisions = VisitDecisions(); cleanupDecisions = CleanupDecisions()
        load()
    }

    /** Отпечаток файлов записей (имя, размер, время) — какими их прочитали или записали мы. */
    private var diskStamp = 0L

    private fun stamp(): Long {
        var h = 1125899906842597L
        for (sub in STAMPED) {
            val files = File(dir, sub).listFiles { f -> f.name.endsWith(".json") } ?: continue
            for (f in files.sortedBy { it.name }) {
                h = 31 * h + f.name.hashCode(); h = 31 * h + f.length(); h = 31 * h + f.lastModified()
            }
        }
        return h
    }

    /**
     * Файлы точек, групп, треков или решений поменял кто-то другой (правка руками, скрипт, git)
     * после того, как мы их прочитали или записали? Тогда — [reload]. Дёшево: только список
     * файлов и их размер и время.
     */
    @Synchronized
    fun changedOnDisk(): Boolean = stamp() != diskStamp

    private fun load() {
        fun <T> each(sub: String, parse: (String) -> T, put: (T) -> Unit) {
            File(dir, sub).listFiles { f -> f.name.endsWith(".json") }?.sortedBy { it.name }?.forEach { f ->
                runCatching { put(parse(f.readText())) }
                    .onFailure { osmand.model.log.Log.w("store", "не прочитан ${f.relativeTo(dir)}: ${it.message}") }
            }
        }
        diskStamp = stamp()
        each("groups", { json.decodeFromString(Group.serializer(), it) }) { groups[it.id] = it }
        each("points", { json.decodeFromString(Point.serializer(), it) }) { points[it.id] = it }
        each("tracks", { json.decodeFromString(Track.serializer(), it) }) { tracks[it.id] = it }
        each("folders", { json.decodeFromString(TrackFolder.serializer(), it) }) { folders[it.id] = it }
        File(dir, VISITS).takeIf { it.isFile }?.let { f ->
            runCatching { visitDecisions = json.decodeFromString(VisitDecisions.serializer(), f.readText()) }
                .onFailure { osmand.model.log.Log.w("store", "не прочитан ${f.relativeTo(dir)}: ${it.message}") }
        }
        File(dir, CLEANUP).takeIf { it.isFile }?.let { f ->
            runCatching { cleanupDecisions = json.decodeFromString(CleanupDecisions.serializer(), f.readText()) }
                .onFailure { osmand.model.log.Log.w("store", "не прочитан ${f.relativeTo(dir)}: ${it.message}") }
        }
    }

    companion object {
        private val STAMPED = listOf("points", "groups", "tracks", "folders", "state")
        private const val VISITS = "state/visits.json"
        private const val CLEANUP = "state/cleanup.json"

        @OptIn(ExperimentalSerializationApi::class)
        val json = Json {
            prettyPrint = true
            prettyPrintIndent = "  "
            encodeDefaults = false
            explicitNulls = false
            ignoreUnknownKeys = true
        }

        /** Открыть хранилище; если папки или репозитория нет — создать. */
        fun open(dir: File): DataStore {
            dir.mkdirs()
            val git = if (File(dir, ".git").isDirectory) Git.open(dir) else Git.init().setDirectory(dir).setInitialBranch("main").call()
            try { return open(dir, git) } catch (e: Throwable) { git.close(); throw e }
        }

        private fun open(dir: File, git: Git): DataStore {
            StoreWrite.repairIfNeeded(git)
            StoreWrite.durable(git)
            val store = DataStore(dir, git)
            if (git.repository.resolve("HEAD") == null) StoreWrite.run(git) {
                if (git.repository.resolve("HEAD") != null) return@run // пока ждали, создала другая копия
                File(dir, "README.md").writeText(
                    """
                    |# Точки и треки OsmAnd Desktop
                    |
                    |Хранилище приложения: каждое изменение — коммит. Руками не править.
                    |
                    |- `points/<id>.json` — точки, `groups/<id>.json` — группы точек;
                    |- `folders/<id>.json` — папки треков;
                    |- `tracks/<id>.gpx` — содержимое трека как есть, `tracks/<id>.json` — имя, папка, вид, статус.
                    |
                    |Удаление — пометка `"deleted": true`, файлы не стираются.
                    |""".trimMargin()
                )
                File(dir, ".gitignore").writeText("*.tmp\n")
                git.add().addFilepattern("README.md").addFilepattern(".gitignore").call()
                git.commit().setMessage("Новое хранилище").setAuthor(store.author()).setCommitter(store.author()).call()
            }
            val t0 = System.nanoTime()
            store.load()
            osmand.model.log.Log.i("store", "открыто: точек ${store.points.size}, групп ${store.groups.size}, треков ${store.tracks.size}, %.0f мс"
                .format((System.nanoTime() - t0) / 1e6))
            return store
        }

        private fun replace(tmp: File, target: File) = StoreWrite.replaceFile(tmp, target)
    }

    /** Автор коммитов: из настроек git пользователя, иначе — приложение. */
    private fun author(): PersonIdent {
        val cfg = git.repository.config
        val name = cfg.getString("user", null, "name") ?: "OsmAnd Desktop"
        val email = cfg.getString("user", null, "email") ?: "osmand-desktop@localhost"
        return PersonIdent(name, email)
    }
}
