package osmand.model

import osmand.model.store.DataStore
import java.util.UUID

/**
 * Особые папки. Какая папка особая, говорит отметка в данных (`role` у [Group] и [TrackFolder]),
 * а не имя: папку можно назвать как угодно. Имена ниже — только для новой папки, которой ещё нет.
 * Значения — строки, а не перечисление: незнакомое старая программа сохранит как есть.
 */
object FolderRole {
    /** Папка и всё внутри: нигде не показывать, не считать, на телефон не отдавать. */
    const val IGNORED = "ignored"
    /** Сюда, в подпапки, ложится импорт; отсюда его разбирают. */
    const val IMPORT = "import"
    /** Путевые точки, добавленные в OsmAnd к готовым трекам (только папка точек). */
    const val TRACK_POINTS = "trackPoints"
    /** Сюда ложится новый план маршрута (только папка треков). */
    const val PLANS = "plans"
    /** Сюда ложится новая запись трека (только папка треков). */
    const val RECORDINGS = "recordings"

    internal fun defaultName(role: String) = when (role) {
        IGNORED -> "Игнор"; IMPORT -> "Импорт"; PLANS -> "Планы"; RECORDINGS -> "Записи"; else -> "Точки из треков"
    }

    /** Отметка говорит только, куда класть новое; на то, что уже лежит в папке, она не влияет. */
    fun onlyTarget(role: String?) = role == PLANS || role == RECORDINGS

    /** Имена, по которым папки новых планов и записей узнавались до 0.8.0. */
    internal val OLD_TARGETS = mapOf(PLANS to "plans", RECORDINGS to "rec")
}

/** Папки с одной отметкой ([paths]); обычно одна. Нет ни одной — [main] даёт имя, с которым её создать. */
class FolderRoot(val paths: List<String>, private val default: String) {
    val main: String get() = paths.firstOrNull() ?: default
    fun has(path: String?): Boolean = path != null && paths.any { TrackFolders.inside(path, it) }

    /** Путь папки внутри [main]; прежний путь сохраняется целиком. */
    fun put(path: String): String = if (has(path)) path else if (path.isEmpty()) main else "$main/$path"
    /** Путь без отмеченной папки: куда вернуть. */
    fun back(path: String): String = paths.firstOrNull { TrackFolders.inside(path, it) }?.let { path.removePrefix(it).trimStart('/') } ?: path
}

/** Снимок особых папок: точек ([groups]) и треков ([folders]) — отметки у них свои. */
class Roots(groups: Collection<Group>, folders: Collection<TrackFolder> = emptyList()) {
    private fun root(live: List<Pair<String, String?>>, role: String, outside: FolderRoot? = null) =
        // отмеченных две (отметили порознь) — папка со старым именем уступает выбранной
        FolderRoot(live.filter { it.second == role && outside?.has(it.first) != true }.map { it.first }
            .sortedWith(compareBy({ it == FolderRole.OLD_TARGETS[role] }, { it })), FolderRole.defaultName(role))

    private val g = groups.filter { !it.deleted }
    private val gl = g.map { it.name to it.role }
    private val fl = folders.filter { !it.deleted }.map { it.name to it.role }

    val ignoredGroups = root(gl, FolderRole.IGNORED)
    val ignoredTracks = root(fl, FolderRole.IGNORED)
    /** Папка импорта, убранная в «Игнор», для нового импорта не годится. */
    val importGroups = root(gl, FolderRole.IMPORT, ignoredGroups)
    val importTracks = root(fl, FolderRole.IMPORT, ignoredTracks)
    /** Куда ложатся новые планы и новые записи. */
    val planTracks = root(fl, FolderRole.PLANS, ignoredTracks)
    val recordingTracks = root(fl, FolderRole.RECORDINGS, ignoredTracks)
    private val ignoredIds = if (ignoredGroups.paths.isEmpty()) emptySet() else g.filter { ignoredGroups.has(it.name) }.mapTo(HashSet()) { it.id }

    fun ignored(p: Point): Boolean = p.groupId != null && p.groupId in ignoredIds
    fun ignored(t: Track): Boolean = ignoredTracks.has(t.folder)

    /**
     * Можно ли класть новое ([FolderRole.PLANS], [FolderRole.RECORDINGS]) в папку треков [path]:
     * отметка у папки одна, поэтому занятая другой отметкой не годится; в «Игноре» новое пропало бы из виду.
     */
    fun canTarget(path: String, role: String): Boolean {
        val target = if (role == FolderRole.PLANS) planTracks else recordingTracks
        return FolderRole.onlyTarget(role) && path.isNotEmpty() && !ignoredTracks.has(path) &&
            fl.none { (name, r) -> name == path && r != null && r != role && !(FolderRole.onlyTarget(r) && path !in listOf(planTracks, recordingTracks).mapNotNull { it.paths.firstOrNull() }) } &&
            target.paths.firstOrNull() != path
    }

    companion object {
        fun of(store: DataStore) = Roots(store.allGroups, records(store))

        /**
         * Живые записи папок треков. Отметки новых планов или записей в хранилище ещё не было ни разу —
         * отмеченной считается папка со старым именем. В данные это не пишется: иначе устройство,
         * обновлённое позже, отменяло бы выбор, сделанный на другом.
         */
        fun records(store: DataStore): List<TrackFolder> {
            val live = store.allTrackFolders.filter { !it.deleted }
            val old = FolderRole.OLD_TARGETS.filter { (role, name) ->
                store.allTrackFolders.none { it.role == role } && live.none { it.name == name && it.role != null } &&
                    TrackFolders.all(store).any { TrackFolders.inside(it, name) }
            }.map { (role, name) -> (live.firstOrNull { it.name == name } ?: TrackFolders.record(name)).copy(role = role) }
            return if (old.isEmpty()) live else live.filter { r -> old.none { it.name == r.name } } + old
        }

        /**
         * Хранилище от программы до 0.4.1, где особые папки узнавались по имени: проставить отметки,
         * один раз. Отметка уже была (пусть папка и удалена) — ничего не делать.
         */
        fun upgrade(store: DataStore) {
            val liveG = store.allGroups.filter { !it.deleted && SHARED !in it.id }
            fun missG(role: String) = store.allGroups.none { it.role == role } &&
                liveG.any { TrackFolders.inside(it.name, FolderRole.defaultName(role)) }
            fun missT(role: String) = store.allTrackFolders.none { it.role == role } &&
                TrackFolders.all(store).any { TrackFolders.inside(it, FolderRole.defaultName(role)) }
            val roles = listOf(FolderRole.IGNORED, FolderRole.IMPORT)
            val groups = roles.filter(::missG); val tracks = roles.filter(::missT)
            val points = if (store.allGroups.any { it.role == FolderRole.TRACK_POINTS }) null
                else liveG.firstOrNull { it.name == "${FolderRole.defaultName(FolderRole.IMPORT)}/${FolderRole.defaultName(FolderRole.TRACK_POINTS)}" }
            if (groups.isEmpty() && tracks.isEmpty() && points == null) return
            store.change("Особые папки — отметками, а не по имени") {
                groups.forEach { groupRoot(store, it) }
                tracks.forEach { trackRoot(store, it) }
                points?.let { put(it.copy(role = FolderRole.TRACK_POINTS)) }
            }
        }

        private const val SHARED = "~"
    }
}

/** Папка точек с отметкой [role]; нет — отметить папку с обычным именем или создать её. */
fun DataStore.Change.groupRoot(store: DataStore, role: String): Group {
    val roots = Roots.of(store)
    val live = store.allGroups.filter { !it.deleted }
    live.filter { it.role == role && (role == FolderRole.IGNORED || !roots.ignoredGroups.has(it.name)) }.minByOrNull { it.name }?.let { return it }
    val name = FolderRole.defaultName(role).let { if (role == FolderRole.TRACK_POINTS) "${groupRoot(store, FolderRole.IMPORT).name}/$it" else it }
    // один id на всех устройствах: созданная порознь папка — тот же файл
    val id = UUID.nameUUIDFromBytes("folder-role:$role".toByteArray()).toString()
    val g = live.firstOrNull { it.name == name }?.copy(role = role)
        ?: Group(if (store.group(id) == null) id else newId(), name, role = role)
    put(g)
    return g
}

/** То же для папки треков. */
fun DataStore.Change.trackRoot(store: DataStore, role: String): TrackFolder {
    val roots = Roots.of(store)
    val live = Roots.records(store)
    if (FolderRole.onlyTarget(role)) {
        val main = (if (role == FolderRole.PLANS) roots.planTracks else roots.recordingTracks).paths.firstOrNull()
        live.firstOrNull { it.name == main && it.role == role }?.let { r -> if (r !in store.allTrackFolders) put(r); return r }
        // прежняя убрана в «Игнор»: вернувшись, она не должна спорить с новой
        live.filter { it.role == role }.forEach { put(it.copy(role = null)) }
    } else live.filter { it.role == role && (role == FolderRole.IGNORED || !roots.ignoredTracks.has(it.name)) }
        .minByOrNull { it.name }?.let { return it }
    // папку с таким именем, но с другой отметкой не трогаем: рядом встанет «Планы 2»
    val name = FolderRole.defaultName(role)
    val taken = live.filter { it.role != null && it.role != role }.mapTo(HashSet()) { it.name }
    val free = generateSequence(1) { it + 1 }.map { if (it == 1) name else "$name $it" }.first { it !in taken }
    return TrackFolders.record(free).copy(role = role).also { put(it) }
}

/** Новое с отметкой [role] класть в папку треков [path]; с прежней папки отметка снимается. */
fun DataStore.Change.targetTracks(store: DataStore, path: String, role: String) {
    if (!Roots.of(store).canTarget(path, role)) return
    store.allTrackFolders.filter { !it.deleted && it.role == role && it.name != path }.forEach { put(it.copy(role = null)) }
    put(TrackFolders.record(path).copy(role = role))
}
