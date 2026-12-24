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

    fun inside(path: String, folder: String) = path == folder || path.startsWith("$folder/")

    /** Записи папок для переноса [from] (со вложенными) в [to]; сами треки — [Ignored.moveTracks]. */
    fun move(store: DataStore, from: String, to: String): List<TrackFolder> {
        val old = all(store).filter { inside(it, from) }
        val new = old.map { clean(to + it.removePrefix(from)) }.filter { it.isNotEmpty() }.toSet()
        val recorded = store.allTrackFolders.filter { !it.deleted && it.name in old && it.name !in new }
        return recorded.map { it.copy(deleted = true) } + new.map { record(it) }
    }
}
