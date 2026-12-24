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

    internal fun defaultName(role: String) = when (role) { IGNORED -> "Игнор"; IMPORT -> "Импорт"; else -> "Точки из треков" }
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
        FolderRoot(live.filter { it.second == role && outside?.has(it.first) != true }.map { it.first }.sorted(), FolderRole.defaultName(role))

    private val g = groups.filter { !it.deleted }
    private val gl = g.map { it.name to it.role }
    private val fl = folders.filter { !it.deleted }.map { it.name to it.role }

    val ignoredGroups = root(gl, FolderRole.IGNORED)
    val ignoredTracks = root(fl, FolderRole.IGNORED)
    /** Папка импорта, убранная в «Игнор», для нового импорта не годится. */
    val importGroups = root(gl, FolderRole.IMPORT, ignoredGroups)
    val importTracks = root(fl, FolderRole.IMPORT, ignoredTracks)
    private val ignoredIds = if (ignoredGroups.paths.isEmpty()) emptySet() else g.filter { ignoredGroups.has(it.name) }.mapTo(HashSet()) { it.id }

    fun ignored(p: Point): Boolean = p.groupId != null && p.groupId in ignoredIds
    fun ignored(t: Track): Boolean = ignoredTracks.has(t.folder)

    companion object {
        fun of(store: DataStore) = Roots(store.allGroups, store.allTrackFolders)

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
    store.allTrackFolders.filter { !it.deleted && it.role == role && (role == FolderRole.IGNORED || !roots.ignoredTracks.has(it.name)) }
        .minByOrNull { it.name }?.let { return it }
    return TrackFolders.record(FolderRole.defaultName(role)).copy(role = role).also { put(it) }
}
