package osmand.model

import osmand.model.store.DataStore
import java.util.UUID

/**
 * Папки треков. У трека папка — путь ([Track.folder]); запись [TrackFolder] держит саму папку,
 * чтобы она была и пустой. Папки — данные: их состав задаёт только хранилище, не программа.
 * Папка есть, если есть живая запись или в ней лежит трек (его могла положить программа старше).
 */
object TrackFolders {
    fun clean(path: String): String = path.split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." && it != ".." }.joinToString("/")

    /** Один путь — один id: созданная на двух устройствах папка — тот же файл, без конфликта. */
    fun record(path: String, deleted: Boolean = false) =
        TrackFolder(UUID.nameUUIDFromBytes("track-folder:$path".toByteArray()).toString(), path, deleted)

    /** Все папки: записанные и те, где лежат треки; корня (пустого пути) нет. */
    fun all(store: DataStore): Set<String> =
        store.allTrackFolders.filter { !it.deleted }.mapTo(sortedSetOf()) { it.name } +
            store.allTracks.filter { !it.deleted && it.folder.isNotEmpty() }.map { it.folder }

    fun hasTracks(store: DataStore, path: String): Boolean =
        store.allTracks.any { !it.deleted && inside(it.folder, path) }

    /**
     * Можно ли убрать папку: в ней нет треков, а у особой ([FolderRole]) — и вложенных папок: без
     * отметки их содержимое перестало бы быть «Игнором».
     */
    fun removable(store: DataStore, path: String): Boolean {
        val special = store.allTrackFolders.any { !it.deleted && it.name == path && it.role != null && !FolderRole.onlyTarget(it.role) }
        return if (special) !hasTracks(store, path) && all(store).none { it != path && inside(it, path) }
        else store.allTracks.none { !it.deleted && it.folder == path }
    }

    fun inside(path: String, folder: String) = path == folder || path.startsWith("$folder/")

    /** Записи папок для переноса [from] (со вложенными) в [to]; сами треки — [Ignored.moveTracks]. */
    fun move(store: DataStore, from: String, to: String): List<TrackFolder> {
        val live = Roots.records(store).associateBy { it.name }
        val old = (all(store) + live.keys).filter { inside(it, from) }
        // отметка особой папки переезжает вместе с ней; у папки, что уже стоит на новом месте, остаётся своя
        val roles = old.associate { clean(to + it.removePrefix(from)) to live[it]?.role }.filterKeys { it.isNotEmpty() }
        val new = roles.keys
        val recorded = store.allTrackFolders.filter { !it.deleted && it.name in old && it.name !in new }
        return recorded.map { it.copy(deleted = true, role = null) } + new.map { record(it).copy(role = live[it]?.takeIf { l -> l.name !in old }?.role ?: roles[it]) }
    }
}
