package osmand.app.places

import osmand.model.log.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import osmand.app.AppPaths
import osmand.bridge.MapPointMarker
import osmand.bridge.MapTrackLine
import osmand.bridge.MercatorMath
import osmand.model.withStatus
import osmand.model.shape
import osmand.model.Group
import osmand.model.Ignored
import osmand.model.Point
import osmand.model.PointStatus
import osmand.model.Track
import osmand.model.importer.ImportProgress
import osmand.model.importer.ImportReport
import osmand.model.importer.OsmAndImporter
import osmand.model.groupRoot
import osmand.model.store.DataStore
import osmand.model.targetTracks
import osmand.model.trackRoot
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.hypot

/** Снимок данных для интерфейса (без помеченных удалёнными и без папки «Игнор» — она отдельно). */
data class PlacesData(
    val points: List<Point> = emptyList(),
    val groups: List<Group> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val revision: Int = 0,
    /** Папка «Игнор»: её точки, папки и треки — показать, только если человек её открыл. */
    val ignored: PlacesData? = null,
    /** Все папки вместе с «Игнором» — чтобы выбрать, куда переложить. */
    val allGroups: List<Group> = groups,
    /** Свои папки треков из хранилища, в том числе пустые. */
    val trackFolders: List<String> = emptyList(),
    val folderRecords: List<osmand.model.TrackFolder> = emptyList(),
) {
    /** Особые папки — по отметкам в данных. */
    val roots: osmand.model.Roots by lazy { osmand.model.Roots(allGroups, folderRecords) }
    val groupById: Map<String, Group> by lazy { allGroups.associateBy { it.id } }
    fun group(p: Point) = p.groupId?.let { groupById[it] }
}

/** «Был тут»: ход проверки треков, предложения и последнее применение (для отмены). */
data class VisitsState(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    /** Проверка уже была (иначе — приглашение её запустить). */
    val checked: Boolean = false,
    val suggestions: List<osmand.model.visits.Suggestion> = emptyList(),
    /** Последнее применение: прежние версии точек и сколько предложений. */
    val undo: VisitsUndo? = null,
)

class VisitsUndo(val before: List<Point>, val count: Int)

/** Стоянки на треках (от 30 минут): ход поиска и найденное. */
data class StopsState(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val checked: Boolean = false,
    val stops: List<osmand.model.visits.TrackStop> = emptyList(),
)

/** План и записанный трек, прошедший по нему: доля длины плана 0…1. */
data class PlanMatch(val planId: String, val trackId: String, val coverage: Double)

/** «План пройден?»: ход проверки и лучшие совпадения планов (от 30 %). */
data class PlansState(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val checked: Boolean = false,
    val matches: List<PlanMatch> = emptyList(),
)

/** Последнее действие «Разбора данных»: прежние точки, добавленные фото (точка, имя), прежние решения. */
class CleanupUndo(
    val label: String,
    val before: List<Point> = emptyList(),
    val addedPhotos: List<Pair<String, String>> = emptyList(),
    val distinct: osmand.model.cleanup.CleanupDecisions? = null,
    /** Группа, созданная этим действием: при отмене помечается удалённой. */
    val newGroup: Group? = null,
    /** Точка, созданная этим действием: при отмене помечается удалённой. */
    val newPoint: Point? = null,
    /** Прежние треки. */
    val beforeTracks: List<Track> = emptyList(),
)

/** Общий репозиторий с друзьями: свой id (папка), имя для показа, адрес. */
data class SharedRepo(val id: String, val name: String, val url: String) {
    companion object {
        fun dir(id: String) = File(AppPaths.dataDir, "shared/$id")
        fun encode(l: List<SharedRepo>) = l.joinToString(";") { "${it.id}|${it.name.replace('|', ' ').replace(';', ' ')}|${it.url}" }
        fun decode(s: String?) = s.orEmpty().split(';').mapNotNull { e ->
            val v = e.split('|'); if (v.size < 3 || v[0].isBlank()) null else SharedRepo(v[0], v[1], v[2])
        }
    }
}

/**
 * id записей общих репозиториев в общем списке: «s~<репозиторий>~<id>» — чтобы не путались со
 * своими (копия своей точки в общем репозитории имеет тот же id).
 */
object SharedIds {
    fun wrap(repo: String, id: String) = "s~$repo~$id"
    /** Общий репозиторий, из которого запись или папка; null — своя. */
    fun repo(id: String?): String? = id?.let { unwrap(it)?.first }
    fun unwrap(id: String): Pair<String, String>? {
        if (!id.startsWith("s~")) return null
        val rest = id.substring(2)
        val i = rest.indexOf('~').takeIf { it >= 0 } ?: return null
        return rest.substring(0, i) to rest.substring(i + 1)
    }
}

/** Ход импорта для интерфейса. */
/** Синхронизация: состояние, идёт ли, итог последней попытки, время последней удачной. */
data class SyncState(
    val running: Boolean = false,
    val status: osmand.model.store.SyncStatus? = null,
    val result: osmand.model.store.SyncResult? = null,
    val time: java.time.LocalTime? = null,
) {
    /** Ждём человека: чью версию оставить. */
    val needsDecision: Boolean get() = result is osmand.model.store.SyncResult.Conflict
}

data class ImportState(val done: Int, val total: Int, val current: String, val report: ImportReport? = null, val error: String? = null)

/**
 * «Мои места»: хранилище (git), импорт, правка, вывод на карту. Всё обращение к хранилищу —
 * в одном фоновом потоке; интерфейс видит [data].
 */
class PlacesController(storeDir: File, autoSync: Boolean = false,
                       /** Через сколько после последней правки отправлять; как часто проверять сервер. */
                       private val syncDelayMs: Long = 20_000, private val syncEveryMs: Long = 600_000,
                       val accounts: osmand.app.sync.GitAccounts = osmand.app.sync.GitAccounts()) {
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "places").apply { isDaemon = true } }
    private val ioDispatcher = io.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private var store: DataStore? = null
    private val geometry = TrackGeometry(File(AppPaths.cacheDir, "track-geometry"))

    private val _data = MutableStateFlow(PlacesData())
    val data: StateFlow<PlacesData> = _data

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    private val _import = MutableStateFlow<ImportState?>(null)
    val import: StateFlow<ImportState?> = _import

    private val _visits = MutableStateFlow(VisitsState())
    val visits: StateFlow<VisitsState> = _visits

    init {
        scope.launch {
            runCatching { store = DataStore.open(storeDir); publish() }
                .onSuccess { runCatching { Log.i("store", "сводка:\n" + store!!.stats().trimEnd()) }; exchangeAuto(onlyIfAhead = false) }
                .onFailure { fail("Хранилище ${storeDir.path}: ${it.message}") }
        }
        // файлы хранилища поменял кто-то другой (правка руками, скрипт, git) — перечитать.
        // В том же потоке, что и вся работа с хранилищем: своих записей не спутать с чужими.
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(2000)
                val s = store ?: continue
                if (runCatching { s.changedOnDisk() }.getOrDefault(false)) {
                    runCatching { s.reload(); publish() }
                        .onSuccess { Log.i("store", "изменено снаружи — перечитано") }
                        .onFailure { fail("Хранилище: не перечитано: ${it.message}") }
                }
            }
        }
    }

    /** Обмениваться самому (настройка); сервера нет — ничего не происходит. */
    @Volatile var autoSync: Boolean = autoSync
        set(v) { val on = v && !field; field = v; if (on) scope.launch { exchangeAuto(onlyIfAhead = false) } }
    private var pendingSync: kotlinx.coroutines.Job? = null
    /** Забран при выходе — слияние больше не начнётся (см. [StoreSync]). */
    private val syncGate = java.util.concurrent.Semaphore(1)

    init {
        // правки с других устройств и то, что не ушло без сети
        scope.launch { while (true) { kotlinx.coroutines.delay(syncEveryMs); exchangeAuto(onlyIfAhead = false) } }
    }

    val storePath: String = storeDir.absolutePath

    /** Ошибки — в журнал (stderr → rumb.log): по нему разбирать, что случилось у автора. */
    private fun logSync(what: String, r: osmand.model.store.SyncResult) {
        Log.i("sync", "запуск: $what → ${r::class.simpleName}")
    }
    private fun fail(msg: String) { _error.value = msg; Log.e("places", msg) }

    /** Сводка хранилища для отчёта об ошибке (без имён и координат). */
    fun storeStats(): String = store?.let { s -> runCatching { s.stats() }.getOrElse { "ошибка сводки: ${it.message}" } } ?: "хранилище не открыто"

    private fun publish() {
        val s = store ?: return
        osmand.model.Roots.upgrade(s)
        val sp = ArrayList<Point>(); val sg = ArrayList<Group>(); val st = ArrayList<Track>()
        for ((repo, ss) in shared) {
            val name = sharedNames[repo] ?: repo
            sg += Group(SharedIds.wrap(repo, ""), name, from = name)
            ss.allGroups.filter { !it.deleted }.forEach { g -> sg += g.copy(id = SharedIds.wrap(repo, g.id), name = "$name/${g.name}", from = name, role = null) }
            ss.allPoints.filter { !it.deleted }.forEach { p -> sp += p.copy(id = SharedIds.wrap(repo, p.id), groupId = SharedIds.wrap(repo, p.groupId ?: "")) }
            ss.allTracks.filter { !it.deleted }.forEach { t -> st += t.copy(id = SharedIds.wrap(repo, t.id), folder = if (t.folder.isEmpty()) name else "$name/${t.folder}") }
        }
        val roots = osmand.model.Roots.of(s)
        val records = osmand.model.Roots.records(s)
        val groups = (s.allGroups.filter { !it.deleted } + sg).sortedBy { it.name.lowercase() }
        val (offG, onG) = groups.partition { SharedIds.unwrap(it.id) == null && roots.ignoredGroups.has(it.name) }
        val (offP, onP) = s.allPoints.filter { !it.deleted }.partition { roots.ignored(it) }
        val (offT, onT) = s.allTracks.filter { !it.deleted }.partition { roots.ignored(it) }
        val (offF, onF) = osmand.model.TrackFolders.all(s).partition { roots.ignoredTracks.has(it) }
        val rev = _data.value.revision + 1
        _data.value = PlacesData(
            points = onP + sp, groups = onG, tracks = onT + st, revision = rev, allGroups = groups, trackFolders = onF, folderRecords = records,
            ignored = if (offP.isEmpty() && offT.isEmpty() && offG.all { it.role == osmand.model.FolderRole.IGNORED } && offF.all { it in roots.ignoredTracks.paths }) null
                else PlacesData(offP, offG, offT, rev, allGroups = groups, trackFolders = offF, folderRecords = records),
        )
        statusChanged()
        // статус точки поменяли руками — предложения пересчитать
        if (_visits.value.checked && !_visits.value.running) _visits.value = _visits.value.copy(suggestions = suggestions(s))
    }

    /** [into] — подпапка «Импорт», куда лягут группы и треки; [kind] — вид треков (null — по самому треку). */
    fun importFrom(dir: File, into: String, kind: osmand.model.TrackKind? = null) {
        if (_import.value?.let { it.report == null && it.error == null } == true) return
        _import.value = ImportState(0, 0, "")
        scope.launch {
            val s = store ?: run { _import.value = ImportState(0, 0, "", error = _error.value ?: "Хранилище не открыто"); return@launch }
            runCatching {
                OsmAndImporter(s).import(dir, ImportProgress { d, t, c -> _import.value = ImportState(d, t, c) }, into = into, kind = kind)
            }.onSuccess { r ->
                _import.value = ImportState(r.favoritesFiles + r.tracksSeen, r.favoritesFiles + r.tracksSeen, "", report = r)
                publish()
            }.onFailure { _import.value = ImportState(0, 0, "", error = it.message ?: it.toString()) }
        }
    }

    /** Данные друга (GPX, OziExplorer; файл или папка) — в отдельные группы (см. [osmand.model.share.FriendImport]). */
    fun importFriend(file: File, friend: String, into: String) {
        if (_import.value?.let { it.report == null && it.error == null } == true) return
        _import.value = ImportState(0, 1, file.name)
        scope.launch {
            val s = store ?: run { _import.value = ImportState(0, 0, "", error = _error.value ?: "Хранилище не открыто"); return@launch }
            runCatching { osmand.model.share.FriendImport(s).import(file, friend, { d, t, c -> _import.value = ImportState(d, t, c) }, into) }
                .onSuccess { r ->
                    _import.value = ImportState(1, 1, "", report = ImportReport(pointsAdded = r.points, pointsSkipped = r.skipped,
                        groupsAdded = r.groups, tracksAdded = r.tracks, tracksSkipped = r.tracksSkipped,
                        errors = r.unsupported.map { "не прочитан: $it" }))
                    publish()
                }.onFailure { _import.value = ImportState(0, 0, "", error = it.message ?: it.toString()) }
        }
    }

    fun dismissImport() { _import.value = null }

    // ---------- общие репозитории с друзьями

    /** Открытые общие репозитории: id → хранилище; имена для показа. */
    private val shared = LinkedHashMap<String, DataStore>()
    private val sharedNames = HashMap<String, String>()

    private val _sharedRepos = MutableStateFlow<List<SharedRepo>>(emptyList())
    /** Подключённые общие репозитории (для «выложить»). */
    val sharedRepos: StateFlow<List<SharedRepo>> = _sharedRepos

    private val _sharedSync = MutableStateFlow<Map<String, SyncState>>(emptyMap())
    val sharedSync: StateFlow<Map<String, SyncState>> = _sharedSync

    /** Открыть общие репозитории из настроек (новые — создать пустыми и связать с адресом). */
    fun setSharedRepos(list: List<SharedRepo>) = scope.launch {
        _sharedRepos.value = list
        val want = list.associateBy { it.id }
        shared.keys.filter { it !in want }.forEach { shared.remove(it)?.close(); sharedNames.remove(it) }
        for (r in list) {
            sharedNames[r.id] = r.name
            if (r.id in shared) continue
            runCatching {
                val ds = DataStore.open(SharedRepo.dir(r.id))
                val sy = osmand.model.store.StoreSync(ds.dir)
                if (sy.remote() != r.url && r.url.isNotBlank()) sy.setRemote(r.url)
                shared[r.id] = ds
            }.onFailure { fail("Общий репозиторий «${r.name}»: ${it.message}") }
        }
        refreshShared()
        publish()
    }

    private fun refreshShared() {
        _sharedSync.value = shared.mapValues { (id, ds) ->
            val sy = osmand.model.store.StoreSync(ds.dir, accounts.forUrl(runCatching { osmand.model.store.StoreSync(ds.dir).remote() }.getOrNull()))
            (_sharedSync.value[id] ?: SyncState()).copy(status = runCatching { sy.status() }.getOrNull())
        }
    }

    /** Синхронизировать общий репозиторий [id]. */
    fun syncShared(id: String, prefer: osmand.model.store.Prefer? = null) = scope.launch {
        val ds = shared[id] ?: return@launch
        _sharedSync.value = _sharedSync.value + (id to (_sharedSync.value[id] ?: SyncState()).copy(running = true))
        val url = runCatching { osmand.model.store.StoreSync(ds.dir).remote() }.getOrNull()
        val sy = osmand.model.store.StoreSync(ds.dir, accounts.forUrl(url))
        val r = runCatching { sy.sync(true, prefer) }.getOrElse { osmand.model.store.SyncResult.Failed(it.message ?: it.toString()) }
        logSync("общий «${sharedNames[id] ?: id}»", r)
        if (r is osmand.model.store.SyncResult.Ok && r.received > 0) { ds.reload(); publish() }
        _sharedSync.value = _sharedSync.value + (id to SyncState(false, runCatching { sy.status() }.getOrNull(), r,
            if (r is osmand.model.store.SyncResult.Ok) java.time.LocalTime.now().withNano(0) else null))
    }

    /**
     * Выложить в общий репозиторий [repo] копии своих точек [pointIds] и треков [trackIds]
     * (с их группами). Свои остаются у себя; в общем — копия с тем же id.
     */
    fun publishShared(repo: String, pointIds: Collection<String>, trackIds: Collection<String>) = scope.launch {
        val s = store ?: return@launch
        val ds = shared[repo] ?: return@launch
        val pts = pointIds.mapNotNull { s.point(it) }.filter { !it.deleted }
        val trs = trackIds.mapNotNull { s.track(it) }.filter { !it.deleted }
        if (pts.isEmpty() && trs.isEmpty()) return@launch
        ds.change("Выложено: точек ${pts.size}, треков ${trs.size}") {
            pts.mapNotNull { it.groupId }.distinct().mapNotNull { s.group(it) }.forEach { put(it.copy(pinned = false, hidden = false)) }
            pts.forEach { pt ->
                pt.photos.forEach { n -> s.photoFile(pt.id, n).takeIf { it.isFile }?.let { putPhoto(pt.id, n, it.readBytes()) } }
                put(pt)
            }
            trs.forEach { put(it, s.trackFile(it.id)) }
        }
        publish()
        refreshShared()
    }

    // ---------- синхронизация с сервером (git)

    private val _sync = MutableStateFlow(SyncState())
    val sync: StateFlow<SyncState> = _sync

    private fun syncer() = store?.let { s ->
        val url = runCatching { osmand.model.store.StoreSync(s.dir).remote() }.getOrNull()
        osmand.model.store.StoreSync(s.dir, accounts.forUrl(url), syncGate)
    }

    /** После правки: сколько не отправлено — сразу, сам обмен — когда правки на время стихнут. */
    private fun statusChanged() {
        val st = runCatching { syncer()?.status() }.getOrNull() ?: return
        _sync.value = _sync.value.copy(status = st)
        pendingSync?.cancel()
        if (autoSync && st.remote != null && st.ahead > 0)
            pendingSync = scope.launch { kotlinx.coroutines.delay(syncDelayMs); exchangeAuto(onlyIfAhead = true) }
    }

    /** Обмен без человека: включён, сервер задан и нет решения, которого ждём (конфликт). */
    private fun exchangeAuto(onlyIfAhead: Boolean) {
        if (!autoSync || _sync.value.running || _sync.value.needsDecision) return
        val st = runCatching { syncer()?.status() }.getOrNull() ?: return
        if (st.remote == null || (onlyIfAhead && st.ahead == 0)) return
        exchange()
    }

    /**
     * Приложение закрывается: отправить неотправленное, но ждать не дольше [timeoutMs] (не вышло —
     * уйдёт при следующем запуске). После этого процесс можно завершать: слияние не оборвётся.
     */
    fun syncOnExit(timeoutMs: Long = 20_000) {
        val job = scope.launch { exchangeAuto(onlyIfAhead = true) }
        val done = kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { job.join(); true } }
        if (done == null) Log.w("sync", "при выходе не успели за $timeoutMs мс")
        syncGate.tryAcquire(30, java.util.concurrent.TimeUnit.SECONDS)
    }

    fun refreshSync() = scope.launch {
        val sy = syncer() ?: return@launch
        _sync.value = _sync.value.copy(status = runCatching { sy.status() }.getOrNull())
    }

    /**
     * Подключить сервер [input]: разобрать адрес, проверить, что репозиторий есть и пускает
     * (GitHub — ещё и что он приватный и в него можно писать), и только тогда запомнить.
     * [login] — вход к своему серверу (запоминается, если подошёл). null — подключено, иначе ошибка
     * (`auth` — серверу нужен вход).
     */
    suspend fun connectRemote(input: String, github: osmand.app.sync.GitHub, login: osmand.model.store.GitAuth? = null): osmand.model.store.SyncResult.Failed? =
        withContext(ioDispatcher) {
            val sy = syncer() ?: return@withContext osmand.model.store.SyncResult.Failed("хранилище не открыто")
            val url = checkRepo(input, github, login).getOrElse { return@withContext (it as? osmand.model.store.SyncResult.FailedException)?.failed ?: osmand.model.store.SyncResult.Failed(it.message ?: "?") }
            sy.setRemote(url)
            _sync.value = _sync.value.copy(status = runCatching { sy.status() }.getOrNull(), result = null)
            null
        }

    /**
     * Проверить репозиторий [input] перед подключением: адрес разобран, репозиторий есть и
     * пускает; на GitHub — приватный и в него можно писать. Адрес для git или ошибка
     * ([osmand.model.store.SyncResult.FailedException], `auth` — нужен вход).
     */
    suspend fun checkRepo(input: String, github: osmand.app.sync.GitHub, login: osmand.model.store.GitAuth? = null): Result<String> = withContext(ioDispatcher) {
        fun fail(m: String, auth: Boolean = false) = Result.failure<String>(osmand.model.store.SyncResult.FailedException(osmand.model.store.SyncResult.Failed(m, auth)))
        val url0 = osmand.model.store.StoreSync.normalizeRemote(input).getOrElse { return@withContext fail(it.message ?: "адрес") }
        val host = osmand.app.sync.GitAccounts.hostOf(url0)
        var url = url0
        val auth = if (host == "github.com") {
            val gh = accounts.get("github.com") ?: return@withContext fail("сначала войдите в GitHub (вход — в «Синхронизации»)", auth = true)
            url = runCatching { github.checkDataRepo(gh.secret, url0) }.getOrElse { return@withContext fail(it.message ?: "GitHub") }
            gh
        } else login ?: host?.let { accounts.get(it) }
        osmand.model.store.StoreSync.checkRemote(url, auth)?.let { return@withContext fail(it.message, it.auth) }
        if (login != null && host != null) accounts.put(host, login)
        Result.success(url)
    }

    /** Забыть результат прошлой синхронизации (после нового входа его ошибка уже не про то). */
    fun clearSyncResult() { _sync.value = _sync.value.copy(result = null) }

    /** Отключить синхронизацию (данные остаются и здесь, и на сервере). */
    fun disconnectRemote() = scope.launch {
        val sy = syncer() ?: return@launch
        runCatching { sy.setRemote(null) }
        _sync.value = _sync.value.copy(status = runCatching { sy.status() }.getOrNull(), result = null)
    }

    /** Получить и отправить; [prefer] — решение конфликта (null — спросить). */
    fun syncNow(prefer: osmand.model.store.Prefer? = null, send: Boolean = true) {
        if (_sync.value.running) return
        _sync.value = _sync.value.copy(running = true)
        scope.launch { exchange(prefer, send) }
    }

    private fun exchange(prefer: osmand.model.store.Prefer? = null, send: Boolean = true) {
        val s = store; val sy = syncer()
        if (s == null || sy == null) { _sync.value = _sync.value.copy(running = false); return }
        _sync.value = _sync.value.copy(running = true)
        val r = runCatching { sy.sync(send, prefer) }.getOrElse { osmand.model.store.SyncResult.Failed(it.message ?: it.toString()) }
        logSync("свои данные", r)
        if (r is osmand.model.store.SyncResult.Ok && r.received > 0) { s.reload(); publish() }
        _sync.value = SyncState(running = false, status = runCatching { sy.status() }.getOrNull(), result = r,
            time = if (r is osmand.model.store.SyncResult.Ok) java.time.LocalTime.now().withNano(0) else _sync.value.time)
    }

    /** Файлы высот — для профиля треков без высот. */
    var elevation: osmand.app.ElevationService? = null
    private val profiles = object : LinkedHashMap<String, osmand.model.gpx.TrackProfile>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, osmand.model.gpx.TrackProfile>?) = size > 8
    }

    /** Профиль трека (высоты, уклон, скорость); нет своих высот — из файлов высот. С кэшем. */
    suspend fun profile(id: String): osmand.model.gpx.TrackProfile? {
        val t = _data.value.tracks.firstOrNull { it.id == id }
        val key = "$id|${t?.sha256}"
        synchronized(profiles) { profiles[key] }?.let { return it }
        val f = fileOf(id)?.takeIf { it.isFile } ?: return null
        var p = withContext(Dispatchers.IO) { runCatching { f.inputStream().buffered().use { osmand.model.gpx.TrackProfile.read(it) } }.getOrNull() } ?: return null
        if (p.size == 0) return null
        if (p.ele.any { it.isNaN() }) elevation?.let { el ->
            val h = el.heights((0 until p.size).map { p.lat[it] to p.lon[it] })
            p = p.withEle(DoubleArray(p.size) { h[it]?.toDouble() ?: Double.NaN })
        }
        synchronized(profiles) { profiles[key] = p }
        return p
    }

    /** Точки трека как в файле (без высот из файлов высот) — для правки. */
    suspend fun rawProfile(id: String): osmand.model.gpx.TrackProfile? = withContext(Dispatchers.IO) {
        fileOf(id)?.takeIf { it.isFile }?.let { f -> runCatching { f.inputStream().buffered().use { osmand.model.gpx.TrackProfile.read(it) } }.getOrNull() }
    }

    /**
     * Новые треки из правки трека [base] (часть, разрез, склейка): в ту же папку и того же вида,
     * исходный не трогаем. Одним изменением хранилища. Возвращает id новых треков.
     */
    suspend fun saveEditedTracks(base: Track, parts: List<Pair<String, osmand.model.gpx.TrackProfile>>, message: String): List<String> = withContext(ioDispatcher) {
        val s = store ?: return@withContext emptyList()
        val dir = java.io.File(osmand.app.AppPaths.cacheDir, "edit").apply { mkdirs() }
        val made = parts.map { (name, prof) ->
            val f = java.io.File(dir, osmand.model.newId() + ".gpx")
            osmand.model.gpx.TrackEdit.write(name, prof, f)
            val stats = f.inputStream().buffered().use { osmand.model.gpx.GpxReader.readTrackStats(it) }
            val folder = if (SharedIds.unwrap(base.id) != null) "" else base.folder
            Track(id = osmand.model.newId(), name = name, folder = folder, kind = base.kind, tags = base.tags,
                sha256 = OsmAndImporter.sha256(f), sizeBytes = f.length(), stats = stats) to f
        }
        s.change(message) { for ((t, f) in made) put(t, f) }
        made.forEach { it.second.delete() }
        publish()
        made.map { it.first.id }
    }

    /** Файл содержимого трека (своего или из общего репозитория). */
    fun trackFile(id: String): File? = fileOf(id)?.takeIf { it.isFile }

    private fun fileOf(id: String): File? = SharedIds.unwrap(id)?.let { (repo, orig) -> shared[repo]?.trackFile(orig) } ?: store?.trackFile(id)

    /** Точка из общего репозитория правится там же (для всех участников), своя — у себя. */
    fun savePoint(p: Point, message: String) = scope.launch {
        val u = SharedIds.unwrap(p.id)
        if (u != null) {
            val gid = p.groupId?.let { SharedIds.unwrap(it)?.second }?.ifEmpty { null }
            shared[u.first]?.change(message) { put(p.copy(id = u.second, groupId = gid)) }
        } else {
            // своя точка в группу общего репозитория — переезжает туда
            val g = p.groupId?.let { SharedIds.unwrap(it) }
            if (g != null) {
                shared[g.first]?.change(message) {
                    p.photos.forEach { n -> store?.photoFile(p.id, n)?.takeIf { it.isFile }?.let { putPhoto(p.id, n, it.readBytes()) } }
                    put(p.copy(groupId = g.second.ifEmpty { null }))
                }
                store?.point(p.id)?.let { old -> store?.change("Точка «${p.name}»: перенесена в общий репозиторий") { put(old.copy(deleted = true)) } }
            } else store?.change(message) { put(p) }
        }
        publish()
    }

    /** Несколько точек одним коммитом (свои); общие и переезжающие в общий репозиторий — по одной. */
    fun savePoints(list: List<Point>, message: String) = scope.launch {
        val (own, other) = list.partition { SharedIds.unwrap(it.id) == null && it.groupId?.let { g -> SharedIds.unwrap(g) } == null }
        if (own.isNotEmpty()) store?.change(message) { own.forEach { put(it) } }
        other.forEach { savePoint(it, message).join() }
        publish()
    }

    // ---------- фото точек

    /** Хранилище точки и её id в нём (своя или из общего репозитория). */
    private fun storeOf(pointId: String): Pair<osmand.model.store.DataStore, String>? =
        SharedIds.unwrap(pointId)?.let { (repo, orig) -> shared[repo]?.let { it to orig } } ?: store?.let { it to pointId }

    /** Файл фото точки (для показа). */
    fun photoFile(pointId: String, name: String): File? = storeOf(pointId)?.let { (ds, id) -> ds.photoFile(id, name).takeIf { it.isFile } }

    /**
     * Добавить фото к точке: уменьшить, повернуть по EXIF, без EXIF — и в хранилище одним коммитом.
     * Возвращает ошибку (не картинка, уже два фото) или null.
     */
    suspend fun addPhoto(pointId: String, file: File): String? = withContext(ioDispatcher) {
        val (ds, id) = storeOf(pointId) ?: return@withContext "no store"
        val pt = ds.point(id) ?: return@withContext "no point"
        if (pt.photos.size >= osmand.model.store.Photos.MAX_PER_POINT) return@withContext "limit"
        val jpeg = osmand.model.store.Photos.prepare(file) ?: return@withContext "not an image"
        val ex = runCatching { osmand.model.store.Photos.exif(file.readBytes()) }.getOrDefault(osmand.model.store.Photos.Exif())
        val info = osmand.model.PhotoInfo(ex.lat, ex.lon, ex.ele, ex.time, ex.camera).takeIf { it != osmand.model.PhotoInfo() }
        val name = osmand.model.newId() + ".jpg"
        ds.change("Точка «${pt.name}»: фото добавлено") {
            putPhoto(id, name, jpeg)
            put(pt.copy(photos = pt.photos + name, photoInfo = if (info == null) pt.photoInfo else pt.photoInfo + (name to info)))
        }
        publish()
        null
    }

    /**
     * Брошенные на карточку файлы — к точке: только снимки, пока есть место (до двух). Ошибка
     * («limit» — не все поместились, «not an image» — ни одного снимка) или null.
     */
    suspend fun addPhotos(pointId: String, files: List<File>): String? {
        val imgs = files.filter { it.isFile && it.extension.lowercase() in osmand.app.ui.PhotoDropState.IMAGE_EXT }
        if (imgs.isEmpty()) return "not an image"
        for ((i, f) in imgs.withIndex()) {
            val err = addPhoto(pointId, f) ?: continue
            return if (err == "limit" || i > 0) "limit" else err
        }
        return null
    }

    /**
     * Новая своя точка [p] сразу с фото [files] (до двух) — одним коммитом; место, время и камера
     * снимков — в `photoInfo`. Ошибка — текстом, иначе null.
     */
    suspend fun createPointWithPhotos(p: Point, files: List<File>): String? = withContext(ioDispatcher) {
        val s = store ?: return@withContext "no store"
        val shots = files.take(osmand.model.store.Photos.MAX_PER_POINT).mapNotNull { f ->
            val jpeg = osmand.model.store.Photos.prepare(f) ?: return@mapNotNull null
            val ex = runCatching { osmand.model.store.Photos.exif(f.readBytes()) }.getOrDefault(osmand.model.store.Photos.Exif())
            Triple(osmand.model.newId() + ".jpg", jpeg, osmand.model.PhotoInfo(ex.lat, ex.lon, ex.ele, ex.time, ex.camera).takeIf { it != osmand.model.PhotoInfo() })
        }
        if (shots.isEmpty()) return@withContext "not an image"
        val point = p.copy(photos = shots.map { it.first }, photoInfo = shots.mapNotNull { (n, _, i) -> i?.let { n to it } }.toMap())
        s.change("Точка «${point.name}» из фото") {
            shots.forEach { (n, jpeg, _) -> putPhoto(point.id, n, jpeg) }
            put(point)
        }
        publish()
        null
    }

    fun removePhoto(pointId: String, name: String) = scope.launch {
        val (ds, id) = storeOf(pointId) ?: return@launch
        val pt = ds.point(id) ?: return@launch
        ds.change("Точка «${pt.name}»: фото убрано") { removePhoto(id, name); put(pt.copy(photos = pt.photos - name, photoInfo = pt.photoInfo - name)) }
        publish()
    }

    fun saveTrack(t: Track, message: String) = scope.launch {
        val u = SharedIds.unwrap(t.id)
        if (u != null) {
            val ss = shared[u.first] ?: return@launch
            val name = sharedNames[u.first] ?: u.first
            ss.change(message) { put(t.copy(id = u.second, folder = t.folder.removePrefix(name).trimStart('/'))) }
        } else store?.change(message) { put(t) }
        publish()
    }

    /**
     * Несколько треков одним коммитом (свои); из общих репозиториев — по одному. Папка, из которой
     * унесли последний трек, остаётся: если записи о ней нет (от старой программы), она заводится.
     */
    fun saveTracks(list: List<Track>, message: String) = scope.launch {
        val (own, other) = list.partition { SharedIds.unwrap(it.id) == null }
        store?.takeIf { own.isNotEmpty() }?.let { s ->
            val recorded = s.allTrackFolders.filter { !it.deleted }.map { it.name }
            val folders = own.filter { t -> s.track(t.id)?.folder != t.folder }.flatMap { t -> listOfNotNull(s.track(t.id)?.folder, t.folder) }
                .distinct().filter { it.isNotEmpty() && it !in recorded }
            s.change(message) { own.forEach { put(it) }; folders.forEach { put(osmand.model.TrackFolders.record(it)) } }
        }
        other.forEach { saveTrack(it, message).join() }
        publish()
    }

    /** План маршрута из GPX [gpx]: новый трек-план или новое содержимое существующего [id]. */
    fun savePlanTrack(id: String, name: String, gpx: java.io.File) = scope.launch {
        val s = store ?: return@launch
        val stats = gpx.inputStream().buffered().use { osmand.model.gpx.GpxReader.readTrackStats(it) }
        val sha = osmand.model.importer.OsmAndImporter.sha256(gpx)
        val old = s.track(id)
        s.change(if (old == null) "План маршрута: $name" else "План маршрута изменён: $name") {
            val t = old ?: Track(id = id, name = name, folder = trackRoot(s, osmand.model.FolderRole.PLANS).name, kind = osmand.model.TrackKind.PLAN, sha256 = sha)
            put(t.copy(name = name, sha256 = sha, sizeBytes = gpx.length(), stats = stats, deleted = false), gpx)
        }
        gpx.delete()
        publish()
    }

    /**
     * Записанный трек из GPX [gpx] — в хранилище (папка с отметкой записей, вид «пройденный»), затем
     * «Был тут?» по нему одному. Возвращает id трека.
     */
    suspend fun saveRecordedTrack(gpx: File, name: String): String? = withContext(ioDispatcher) {
        val s = store ?: return@withContext null
        val stats = gpx.inputStream().buffered().use { osmand.model.gpx.GpxReader.readTrackStats(it) }
        val new = Track(id = osmand.model.newId(), name = name, kind = osmand.model.TrackKind.RECORDED,
            sha256 = OsmAndImporter.sha256(gpx), sizeBytes = gpx.length(), stats = stats)
        lateinit var t: Track
        s.change("Записан трек: $name") { t = new.copy(folder = trackRoot(s, osmand.model.FolderRole.RECORDINGS).name); put(t, gpx) }
        gpx.delete()
        publish()
        checkTrack(s, t)
        t.id
    }

    /** «Был тут?» по одному треку: визиты добавляются к уже посчитанным. */
    private suspend fun checkTrack(s: DataStore, tr: Track) {
        val roots = osmand.model.Roots.of(s)
        val groups = s.allGroups.associateBy { it.id }
        val points = s.allPoints.filter { !it.deleted && it.groupId?.let { g -> groups[g]?.from } == null && !roots.ignored(it) }
        val v = withContext(Dispatchers.Default) {
            runCatching {
                val tl = s.trackFile(tr.id).inputStream().buffered().use { osmand.model.gpx.GpxReader.readTimeline(it) }
                osmand.model.visits.VisitFinder.find(points, tl) {
                    osmand.model.visits.VisitRules.radius(it.icon ?: it.groupId?.let { g -> groups[g]?.icon }, visitConfig)
                }
            }.getOrDefault(emptyMap())
        }
        if (v.isNotEmpty()) visitStats = visitStats + (tr.id to v)
        // проверка всех треков ещё не запускалась — предложения только по этому
        _visits.value = _visits.value.copy(checked = true, suggestions = suggestions(s))
    }

    /** Несколько своих групп одним коммитом (переименование папки вместе с вложенными). */
    fun saveGroups(list: List<Group>, message: String) = scope.launch {
        val own = list.filter { SharedIds.unwrap(it.id) == null }
        if (own.isNotEmpty()) store?.change(message) { own.forEach { put(it) } }
        publish()
    }

    /** Папку точек [path] (со вложенными) — в «Игнор» ([on]) или обратно на прежнее место. */
    fun ignoreFolder(path: String, on: Boolean) = scope.launch {
        val s = store ?: return@launch
        val root = osmand.model.Roots.of(s).ignoredGroups
        val (g, p) = Ignored.moveGroups(s, path, if (on) root.put(path) else root.back(path))
        if (g.isNotEmpty()) s.change(ignoreMessage("Папка", path, on, root)) {
            if (on) groupRoot(s, osmand.model.FolderRole.IGNORED)
            g.forEach { put(it) }; p.forEach { put(it) }
        }
        publish()
    }

    /** То же с папкой треков. */
    fun ignoreTrackFolder(path: String, on: Boolean) = scope.launch {
        val s = store ?: return@launch
        val root = osmand.model.Roots.of(s).ignoredTracks
        moveTrackFolder(s, path, if (on) root.put(path) else root.back(path), ignoreMessage("Папка треков", path, on, root), ignore = on)
        publish()
    }

    private fun moveTrackFolder(s: DataStore, from: String, to: String, message: String, ignore: Boolean = false) {
        val tracks = Ignored.moveTracks(s, from, to)
        val folders = osmand.model.TrackFolders.move(s, from, to)
        if (tracks.isNotEmpty() || folders.isNotEmpty()) s.change(message) {
            if (ignore) trackRoot(s, osmand.model.FolderRole.IGNORED)
            tracks.forEach { put(it) }; folders.forEach { put(it) }
        }
    }

    /** Новая папка треков (пустая); уже есть — ничего. */
    fun newTrackFolder(path: String) = scope.launch {
        val p = osmand.model.TrackFolders.clean(path)
        if (p.isNotEmpty() && p !in store?.let { osmand.model.TrackFolders.all(it) }.orEmpty()) store?.change("Папка треков «$p»: новая") { put(osmand.model.TrackFolders.record(p)) }
        publish()
    }

    /** Переименовать или перенести папку треков со всем, что в ней. */
    fun renameTrackFolder(from: String, path: String) = scope.launch {
        val s = store ?: return@launch
        val to = osmand.model.TrackFolders.clean(path)
        if (to.isNotEmpty() && to != from) moveTrackFolder(s, from, to, "Папка треков «$from» → «$to»")
        publish()
    }

    /** Новые планы или новые записи ([role]) класть в папку треков [path]. */
    fun targetTrackFolder(path: String, role: String) = scope.launch {
        val s = store ?: return@launch
        val what = if (role == osmand.model.FolderRole.PLANS) "Новые планы" else "Новые записи"
        if (osmand.model.Roots.of(s).canTarget(path, role)) s.change("$what — в папку «$path»") { targetTracks(s, path, role) }
        publish()
    }

    /** Удалить пустую папку треков; с треками внутри — нельзя. */
    fun deleteTrackFolder(path: String) = scope.launch {
        val s = store ?: return@launch
        if (osmand.model.TrackFolders.removable(s, path)) osmand.model.Roots.records(s).filter { it.name == path }
            .takeIf { it.isNotEmpty() }?.let { l -> s.change("Папка треков «$path»: удалена") { l.forEach { put(it.copy(deleted = true)) } } }
        publish()
    }

    private fun ignoreMessage(what: String, path: String, on: Boolean, root: osmand.model.FolderRoot) =
        if (on) "$what «$path» — в «${root.main}»" else "$what «${root.back(path)}» — обратно из «${root.main}»"

    fun saveGroup(g: Group, message: String) = scope.launch {
        val u = SharedIds.unwrap(g.id)
        if (u != null) {
            if (u.second.isNotEmpty()) shared[u.first]?.change(message) {
                put(g.copy(id = u.second, name = g.name.substringAfter('/'), from = null, role = shared[u.first]?.group(u.second)?.role))
            }
        } else store?.change(message) { put(g) }
        publish()
    }

    // ---------- «был тут»

    /** Правила «был тут» из настроек. */
    @Volatile var visitConfig = osmand.model.visits.VisitConfig()

    /** Визиты по трекам (трек → точка → как прошёл); от статуса не зависят. */
    @Volatile private var visitStats: Map<String, Map<String, osmand.model.visits.VisitStats>> = emptyMap()

    /** Проверить все пройденные треки на проход мимо точек (фоном, с ходом). */
    fun checkVisits() {
        if (_visits.value.running) return
        scope.launch {
            val s = store ?: return@launch
            val roots = osmand.model.Roots.of(s)
            val groups = s.allGroups.associateBy { it.id }
            // точки друзей — не мои планы: «Был тут?» их не трогает
            val points = s.allPoints.filter { !it.deleted && it.groupId?.let { g -> groups[g]?.from } == null && !roots.ignored(it) }
            val tracks = s.allTracks.filter { !it.deleted && !roots.ignored(it) && it.kind == osmand.model.TrackKind.RECORDED }
            val files = tracks.associate { it.id to s.trackFile(it.id) }
            _visits.value = _visits.value.copy(running = true, done = 0, total = tracks.size)
            val result = withContext(Dispatchers.Default) {
                val out = HashMap<String, Map<String, osmand.model.visits.VisitStats>>()
                tracks.forEachIndexed { i, tr ->
                    runCatching {
                        val tl = files.getValue(tr.id).inputStream().buffered().use { osmand.model.gpx.GpxReader.readTimeline(it) }
                        val v = osmand.model.visits.VisitFinder.find(points, tl) {
                            osmand.model.visits.VisitRules.radius(it.icon ?: it.groupId?.let { g -> groups[g]?.icon }, visitConfig)
                        }
                        if (v.isNotEmpty()) out[tr.id] = v
                    }
                    if (i % 5 == 0) _visits.value = _visits.value.copy(done = i + 1)
                }
                out
            }
            visitStats = result
            _visits.value = _visits.value.copy(running = false, done = tracks.size, checked = true, suggestions = suggestions(s))
        }
    }

    /** Предложения из посчитанных визитов при текущих статусах, без отклонённых и уже записанных в журнал. */
    private fun suggestions(s: DataStore): List<osmand.model.visits.Suggestion> {
        val roots = osmand.model.Roots.of(s)
        val rejected = s.visitDecisions.rejected
        val groups = s.allGroups.associateBy { it.id }
        return visitStats.flatMap { (trackId, byPoint) ->
            if (s.track(trackId)?.takeUnless { it.deleted || roots.ignored(it) } == null) return@flatMap emptyList()
            byPoint.mapNotNull { (pid, v) ->
                val p = s.point(pid)?.takeIf { !it.deleted && it.groupId?.let { g -> groups[g]?.from } == null && !roots.ignored(it) } ?: return@mapNotNull null
                if (osmand.model.visits.Suggestion.key(pid, trackId) in rejected) return@mapNotNull null
                if (p.log.any { it.trackId == trackId }) return@mapNotNull null
                osmand.model.visits.VisitRules.suggest(p, trackId, v, visitConfig)
            }
        }
    }

    /**
     * Применить предложения: статус (не ниже уже стоящего) и запись в журнал точки — одним
     * коммитом. [logText] — текст записи на языке интерфейса.
     */
    fun applyVisits(
        list: List<osmand.model.visits.Suggestion>, message: String, logText: (osmand.model.visits.Suggestion) -> String,
        /** Какой статус ставить (null — только журнал); по умолчанию — предложенный. */
        choose: (osmand.model.visits.Suggestion) -> PointStatus? = { it.to },
    ) = scope.launch {
        val s = store ?: return@launch
        if (list.isEmpty()) return@launch
        val before = LinkedHashMap<String, Point>()
        s.change(message) {
            // по времени визита: журнал по порядку, статус только растёт
            for (sg in list.sortedBy { it.stats.nearTime ?: Long.MAX_VALUE }) {
                val p = s.point(sg.pointId) ?: continue
                before.putIfAbsent(p.id, p)
                val cur = osmand.model.visits.VisitRules.statusOf(p)
                val to = choose(sg)?.takeIf { rank(it) > rank(cur) }
                val time = java.time.Instant.ofEpochMilli(sg.stats.nearTime ?: System.currentTimeMillis()).toString()
                put((if (to != null) p.withStatus(to) else p).copy(
                    log = p.log + osmand.model.LogEntry(time, logText(sg), sg.trackId),
                ))
            }
        }
        publish()
        _visits.value = _visits.value.copy(suggestions = suggestions(s), undo = VisitsUndo(before.values.toList(), list.size))
    }

    /** Отменить последнее применение: вернуть точки как были (новым коммитом). */
    fun undoVisits(message: String) = scope.launch {
        val s = store ?: return@launch
        val u = _visits.value.undo ?: return@launch
        s.change(message) { u.before.forEach { put(it) } }
        publish()
        _visits.value = _visits.value.copy(suggestions = suggestions(s), undo = null)
    }

    /** Отклонить: больше не предлагать по тем же трекам. */
    fun rejectVisits(list: List<osmand.model.visits.Suggestion>, message: String) = scope.launch {
        val s = store ?: return@launch
        if (list.isEmpty()) return@launch
        s.change(message) { put(s.visitDecisions.copy(rejected = s.visitDecisions.rejected + list.map { it.key })) }
        _visits.value = _visits.value.copy(suggestions = suggestions(s))
    }

    // ---------- «Разбор данных»: дубли

    private val _cleanupUndo = MutableStateFlow<CleanupUndo?>(null)
    /** Последнее действие чистки — для «Отменить». */
    val cleanupUndo: StateFlow<CleanupUndo?> = _cleanupUndo

    /** Пары «это разные» (свои точки). */
    fun distinctPairs(): Set<String> = store?.cleanupDecisions?.distinct.orEmpty()

    /**
     * Слить [dropId] в [keepId] одним коммитом: поля по [osmand.model.cleanup.Duplicates.merge], фото
     * второй — в первую (пока есть место), вторая помечается удалённой. Только свои точки.
     */
    /** [groupId] и [addTags] — итог разбора: группа и метки точки, что остаётся. */
    fun mergePoints(keepId: String, dropId: String, groupId: String? = null, addTags: List<String> = emptyList()) = scope.launch {
        val s = store ?: return@launch
        val keep = s.point(keepId) ?: return@launch
        val drop = s.point(dropId) ?: return@launch
        val now = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()
        var merged = osmand.model.cleanup.Duplicates.merge(keep, drop, drop.groupId?.let { s.group(it)?.name }, now)
            .let { withResult(it, groupId, addTags) }
        val added = ArrayList<String>()
        val label = "Чистка: «${drop.name}» слита в «${keep.name}»"
        s.change(label) {
            for (n in drop.photos) {
                if (merged.photos.size >= osmand.model.store.Photos.MAX_PER_POINT) break
                val f = s.photoFile(dropId, n).takeIf { it.isFile } ?: continue
                val name = if (n in merged.photos) osmand.model.newId() + ".jpg" else n
                putPhoto(keepId, name, f.readBytes()); added += name
                merged = merged.copy(photos = merged.photos + name,
                    photoInfo = drop.photoInfo[n]?.let { merged.photoInfo + (name to it) } ?: merged.photoInfo)
            }
            put(merged)
            put(drop.copy(deleted = true))
        }
        publish()
        _cleanupUndo.value = CleanupUndo(label, before = listOf(keep, drop), addedPhotos = added.map { keepId to it })
    }

    /** Пара — разные места: больше не предлагать. */
    fun markDistinct(aId: String, bId: String, names: String) = scope.launch {
        val s = store ?: return@launch
        val old = s.cleanupDecisions
        val label = "Чистка: разные — $names"
        s.change(label) { put(old.copy(distinct = old.distinct + osmand.model.cleanup.CleanupDecisions.pairKey(aId, bId))) }
        publish()
        _cleanupUndo.value = CleanupUndo(label, distinct = old)
    }

    /** Пометить точку удалённой (без слияния). */
    /** Удалить точку [id]; [keepId] — вторая из пары дублей: ей итог разбора ([groupId], [addTags]). */
    fun deletePointUndoable(id: String, keepId: String? = null, groupId: String? = null, addTags: List<String> = emptyList()) = scope.launch {
        val s = store ?: return@launch
        val p = s.point(id) ?: return@launch
        val keep = keepId?.let { s.point(it) }
        val kept = keep?.let { withResult(it, groupId, addTags) }?.takeIf { it != keep }
        val label = "Чистка: удалена «${p.name}»"
        s.change(label) { put(p.copy(deleted = true)); kept?.let { put(it) } }
        publish()
        _cleanupUndo.value = CleanupUndo(label, before = listOfNotNull(p, keep.takeIf { kept != null }))
    }

    private fun withResult(p: Point, groupId: String?, addTags: List<String>): Point {
        val seen = p.tags.mapTo(HashSet()) { it.lowercase() }
        return p.copy(groupId = groupId ?: p.groupId, tags = p.tags + addTags.filter { it.isNotBlank() && seen.add(it.lowercase()) })
    }

    /** Запомненные группы папок импорта: «Яндекс › Еда» → id группы. */
    fun importGroups(): Map<String, String> = store?.cleanupDecisions?.importGroups.orEmpty()

    /**
     * Перенести свои точки [ids] в группу [groupId] одним коммитом; [newGroup] — сначала создать её.
     * [source] — папка импорта: запомнить, что она разбирается в эту группу.
     */
    fun moveToGroup(ids: List<String>, groupId: String, source: String?, label: String, newGroup: Group? = null) = scope.launch {
        val s = store ?: return@launch
        val before = ids.mapNotNull { s.point(it) }.filter { it.groupId != groupId }
        if (before.isEmpty() && newGroup == null) return@launch
        val old = s.cleanupDecisions
        s.change(label) {
            newGroup?.let { put(it) }
            before.forEach { put(it.copy(groupId = groupId)) }
            if (source != null && old.importGroups[source] != groupId) put(old.copy(importGroups = old.importGroups + (source to groupId)))
        }
        publish()
        _cleanupUndo.value = CleanupUndo(label, before = before, distinct = old, newGroup = newGroup)
    }

    private val _stops = MutableStateFlow(StopsState())
    /** Долгие стоянки на записанных треках. */
    val stops: StateFlow<StopsState> = _stops

    /** Найти стоянки от 30 минут на всех записанных треках (фоном, с ходом). */
    fun findStops() {
        if (_stops.value.running) return
        scope.launch {
            val s = store ?: return@launch
            val roots = osmand.model.Roots.of(s)
            val tracks = s.allTracks.filter { !it.deleted && !roots.ignored(it) && it.kind == osmand.model.TrackKind.RECORDED }
            val files = tracks.associate { it.id to s.trackFile(it.id) }
            _stops.value = _stops.value.copy(running = true, done = 0, total = tracks.size)
            val found = withContext(Dispatchers.Default) {
                val out = ArrayList<osmand.model.visits.TrackStop>()
                tracks.forEachIndexed { i, tr ->
                    runCatching {
                        val tl = files.getValue(tr.id).inputStream().buffered().use { osmand.model.gpx.GpxReader.readTimeline(it) }
                        out += osmand.model.visits.StopFinder.find(tr.id, tl)
                    }
                    if (i % 5 == 0) _stops.value = _stops.value.copy(done = i + 1)
                }
                out
            }
            _stops.value = StopsState(running = false, done = tracks.size, total = tracks.size, checked = true, stops = found)
        }
    }

    /** Стоянки «не предлагать». */
    fun ignoredStops(): Set<String> = store?.cleanupDecisions?.ignoredStops.orEmpty()

    /** Не предлагать стоянки [keys]. */
    fun ignoreStops(keys: Collection<String>, label: String) = scope.launch {
        val s = store ?: return@launch
        val old = s.cleanupDecisions
        s.change(label) { put(old.copy(ignoredStops = old.ignoredStops + keys)) }
        publish()
        _cleanupUndo.value = CleanupUndo(label, distinct = old)
    }

    /** Создать точку на месте стоянки одним коммитом (отмена — пометкой «удалена»). */
    fun createPoint(p: Point, label: String) = scope.launch {
        val s = store ?: return@launch
        s.change(label) { put(p) }
        publish()
        _cleanupUndo.value = CleanupUndo(label, newPoint = p)
    }

    /** Сохранить треки одним коммитом с отменой (переименование, слияние, «план пройден»). */
    fun saveTracksUndoable(list: List<Track>, label: String, distinct: Pair<String, String>? = null) = scope.launch {
        val s = store ?: return@launch
        val before = list.mapNotNull { s.track(it.id) }
        val old = s.cleanupDecisions
        s.change(label) {
            list.forEach { put(it) }
            distinct?.let { (a, b) -> put(old.copy(distinct = old.distinct + osmand.model.cleanup.CleanupDecisions.pairKey(a, b))) }
        }
        publish()
        _cleanupUndo.value = CleanupUndo(label, beforeTracks = before, distinct = old)
    }

    private val _plans = MutableStateFlow(PlansState())
    /** Пройденные планы. */
    val plans: StateFlow<PlansState> = _plans

    /** Для каждого плана — записанный трек, прошедший по нему больше всего (от 30 %); фоном. */
    fun checkPlans() {
        if (_plans.value.running) return
        scope.launch {
            val s = store ?: return@launch
            val roots = osmand.model.Roots.of(s)
            val live = s.allTracks.filter { !it.deleted && !roots.ignored(it) }
            val plans = live.filter { it.kind == osmand.model.TrackKind.PLAN }
            val recs = live.filter { it.kind == osmand.model.TrackKind.RECORDED }
            _plans.value = _plans.value.copy(running = true, done = 0, total = plans.size)
            val found = withContext(Dispatchers.Default) {
                val out = ArrayList<PlanMatch>()
                plans.forEachIndexed { i, plan ->
                    runCatching {
                        val pt = s.trackFile(plan.id).inputStream().buffered().use { osmand.model.gpx.GpxReader.readTimeline(it, routeFallback = true) }
                        var best: PlanMatch? = null
                        for (r in recs) {
                            if (!osmand.model.visits.TrackMatch.bboxOverlap(plan, r)) continue
                            val rt = runCatching { s.trackFile(r.id).inputStream().buffered().use { osmand.model.gpx.GpxReader.readTimeline(it) } }.getOrNull() ?: continue
                            val c = osmand.model.visits.TrackMatch.coverage(pt, rt)
                            if (c >= 0.3 && c > (best?.coverage ?: 0.0)) best = PlanMatch(plan.id, r.id, c)
                        }
                        best?.let { out += it }
                    }
                    _plans.value = _plans.value.copy(done = i + 1)
                }
                out
            }
            _plans.value = PlansState(running = false, done = plans.size, total = plans.size, checked = true, matches = found)
        }
    }

    /** Сохранить свои точки одним коммитом с отменой. */
    fun savePointsUndoable(list: List<Point>, label: String) = scope.launch {
        val s = store ?: return@launch
        val before = list.mapNotNull { s.point(it.id) }
        s.change(label) { list.forEach { put(it) } }
        publish()
        _cleanupUndo.value = CleanupUndo(label, before = before)
    }

    /** Префиксы имён «не метка». */
    fun notTags(): Set<String> = store?.cleanupDecisions?.notTags.orEmpty()

    /** Префикс [prefix] — не метка: больше не предлагать. */
    fun markNotTag(prefix: String) = scope.launch {
        val s = store ?: return@launch
        val old = s.cleanupDecisions
        val label = "Чистка: «$prefix» — не метка"
        s.change(label) { put(old.copy(notTags = old.notTags + prefix)) }
        publish()
        _cleanupUndo.value = CleanupUndo(label, distinct = old)
    }

    /** Отменить последнее действие чистки — новым коммитом. */
    fun undoCleanup() = scope.launch {
        val s = store ?: return@launch
        val u = _cleanupUndo.value ?: return@launch
        s.change("Чистка: отмена — ${u.label.removePrefix("Чистка: ")}") {
            u.addedPhotos.forEach { (pid, n) -> removePhoto(pid, n) }
            u.before.forEach { put(it) }
            u.distinct?.let { put(it) }
            u.newGroup?.let { put(it.copy(deleted = true)) }
            u.newPoint?.let { put(it.copy(deleted = true)) }
            u.beforeTracks.forEach { put(it) }
        }
        publish()
        _cleanupUndo.value = null
    }

    private fun rank(st: PointStatus) = when (st) {
        PointStatus.PLANNED -> 0
        PointStatus.VERIFIED -> 2
        else -> -1
    }

    // ---------- карта

    /** Точки на карте в порядке номеров маркеров (номер = индекс). */
    @Volatile
    var shownPoints: List<Point> = emptyList()
        private set

    /** Маркеры видимых точек: группа не скрыта, статус показан; архивные — серые и полупрозрачные. */
    fun markers(d: PlacesData, hiddenGroups: Set<String>, sizePx: Int,
                statuses: Set<PointStatus> = PointStatus.entries.toSet() - PointStatus.ARCHIVED,
                look: MarkerIcons.Look = MarkerIcons.Look.NORMAL, pin: Boolean = false, namePx: Float = 0f): List<MapPointMarker> {
        val visible = d.points.filter { p ->
            osmand.model.visits.VisitRules.statusOf(p) in statuses && (p.groupId == null || p.groupId !in hiddenGroups)
        }
        // своя точка, выложенная в общий репозиторий, — там копия на том же месте с тем же именем: рисуем одну
        val own = visible.filter { SharedIds.unwrap(it.id) == null }.map { Triple(Math.round(it.lat * 1e5), Math.round(it.lon * 1e5), it.name) }.toHashSet()
        val list = visible.filter { p -> SharedIds.unwrap(p.id) == null || Triple(Math.round(p.lat * 1e5), Math.round(p.lon * 1e5), p.name) !in own }
        shownPoints = list
        return list.mapIndexed { i, p -> MapPointMarker(i, p.lat, p.lon, markerIcon(d, p, sizePx, look, pin), p.name.takeIf { namePx > 0 && it.isNotBlank() }, namePx) }
    }

    /** Значок точки на карте — один для всех слоёв: разные картинки на одном месте выглядят как две точки. */
    fun markerIcon(d: PlacesData, p: Point, sizePx: Int, look: MarkerIcons.Look, pin: Boolean): osmand.bridge.MarkerIcon {
        val g = d.group(p)
        val color = MarkerIcons.parseColor(p.color) ?: MarkerIcons.parseColor(g?.color) ?: MarkerIcons.DEFAULT_COLOR
        return MarkerIcons.marker(p.icon ?: g?.icon, color, p.shape, sizePx, look, pin, archived = p.status == PointStatus.ARCHIVED)
    }

    /** Линии видимых треков (геометрия читается и упрощается в фоне, с кэшем). */
    suspend fun lines(d: PlacesData, visible: Set<String>, widthPx: Float): List<MapTrackLine> = withContext(Dispatchers.IO) {
        val s = store ?: return@withContext emptyList()
        var id = 0
        val owners = ArrayList<Pair<String, MapTrackLine>>()
        val out = d.tracks.filter { it.id in visible }.flatMap { t ->
            val shape = runCatching { geometry.load(fileOf(t.id) ?: s.trackFile(t.id), t.sha256) }.getOrNull() ?: return@flatMap emptyList()
            val color = trackColor(t)
            shape.segments.map { (xs, ys) -> MapTrackLine(id++, xs, ys, color, widthPx * trackWidth(t)).also { owners += t.id to it } }
        }
        shownLines = owners
        out
    }

    /**
     * Где есть мои данные: точки и вершины треков (всех, не только показанных), по одной на
     * клетку ≈5 км — для «скачать карты вокруг моих точек и треков».
     */
    suspend fun coverage(): List<Pair<Double, Double>> = withContext(ioDispatcher) {
        val s = store ?: return@withContext emptyList()
        val roots = osmand.model.Roots.of(s)
        val cells = HashMap<Long, Pair<Double, Double>>()
        fun add(x: Int, y: Int) { cells.putIfAbsent((x.toLong() shr 18 shl 20) or (y.toLong() shr 18), MercatorMath.lat(y) to MercatorMath.lon(x)) }
        val groups = s.allGroups.associateBy { it.id }
        s.allPoints.filter { !it.deleted && !roots.ignored(it) }.forEach { add(MercatorMath.x31(it.lon), MercatorMath.y31(it.lat)) }
        s.allTracks.filter { !it.deleted && !roots.ignored(it) }.forEach { t ->
            val shape = runCatching { geometry.load(fileOf(t.id) ?: s.trackFile(t.id), t.sha256) }.getOrNull() ?: return@forEach
            for ((xs, ys) in shape.segments) for (i in xs.indices) add(xs[i], ys[i])
        }
        cells.values.toList()
    }

    /** Показанные линии треков и чьи они: для щелчка по треку. */
    @Volatile private var shownLines: List<Pair<String, MapTrackLine>> = emptyList()

    /** Линии трека [id] (если он показан) — для подсветки выбранного. */
    fun shownTrackLines(id: String): List<MapTrackLine> = shownLines.filter { it.first == id }.map { it.second }

    /** Ближайший показанный трек к месту щелчка в пределах [radiusPx]; [upp] — единиц сетки на пиксель. */
    fun pickTrack(lat: Double, lon: Double, upp: Double, radiusPx: Double): String? {
        val x = MercatorMath.x31(lon).toDouble()
        val y = MercatorMath.y31(lat).toDouble()
        val r = radiusPx * upp
        var best: String? = null
        var bestD = r
        for ((id, l) in shownLines) {
            val xs = l.x31; val ys = l.y31
            for (i in 0 until xs.size - 1) {
                val ax = xs[i].toDouble(); val ay = ys[i].toDouble()
                val bx = xs[i + 1].toDouble(); val by = ys[i + 1].toDouble()
                // быстрый отсев по рамке отрезка
                if (x < minOf(ax, bx) - r || x > maxOf(ax, bx) + r || y < minOf(ay, by) - r || y > maxOf(ay, by) + r) continue
                val dx = bx - ax; val dy = by - ay
                val len2 = dx * dx + dy * dy
                val k = if (len2 == 0.0) 0.0 else (((x - ax) * dx + (y - ay) * dy) / len2).coerceIn(0.0, 1.0)
                val d = hypot(ax + k * dx - x, ay + k * dy - y)
                if (d < bestD) { bestD = d; best = id }
            }
        }
        return best
    }

    /** Ближайшая показанная точка к месту щелчка в пределах [radiusPx]; [upp] — единиц сетки на пиксель. */
    /** Своя точка ровно на этом месте (позиция значка, который вернуло ядро). */
    fun pointAt(lat: Double, lon: Double): Point? =
        shownPoints.firstOrNull { kotlin.math.abs(it.lat - lat) < 1e-6 && kotlin.math.abs(it.lon - lon) < 1e-6 }

    fun pick(lat: Double, lon: Double, upp: Double, radiusPx: Double): Point? {
        val x = MercatorMath.x31(lon).toDouble()
        val y = MercatorMath.y31(lat).toDouble()
        var best: Point? = null
        var bestD = radiusPx
        for (p in shownPoints) {
            val d = hypot(MercatorMath.x31(p.lon) - x, MercatorMath.y31(p.lat) - y) / upp
            if (d < bestD) { bestD = d; best = p }
        }
        return best
    }

    companion object {
        const val TRACK_COLOR = 0xFFE5397A.toInt()
        const val PLAN_COLOR = 0xFF3D7BE5.toInt()

        /** Во сколько раз линия трека толще обычной. */
        fun trackWidth(t: Track): Float = when (t.width) { "thin" -> 0.6f; "bold" -> 1.8f; else -> 1f }

        /** Цвет линии трека: свой или обычный для вида. */
        fun trackColor(t: Track): Int = MarkerIcons.parseColor(t.color) ?: if (t.kind == osmand.model.TrackKind.PLAN) PLAN_COLOR else TRACK_COLOR
    }
}
