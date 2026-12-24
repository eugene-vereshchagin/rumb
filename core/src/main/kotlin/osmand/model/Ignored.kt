package osmand.model

import osmand.model.store.DataStore

/**
 * Папка «Игнор» (и всё внутри неё) — у точек и у треков одна и та же: то, что лежит про запас.
 * В списках, на карте, в счётчиках, поиске, разборах и в OsmAnd на телефоне этого нет; в хранилище
 * остаётся всё, и папку можно вернуть. Прежний путь сохраняется внутри: «Импорт/Чужое» →
 * «Игнор/Импорт/Чужое».
 */
object Ignored {
    const val FOLDER = "Игнор"

    fun folder(path: String?): Boolean = path != null && (path == FOLDER || path.startsWith("$FOLDER/"))

    /** Путь папки [path] в «Игноре» и обратно. */
    fun put(path: String): String = if (folder(path)) path else if (path.isEmpty()) FOLDER else "$FOLDER/$path"
    fun back(path: String): String = if (path == FOLDER) "" else path.removePrefix("$FOLDER/")

    fun point(p: Point, groups: Map<String, Group>): Boolean = folder(p.groupId?.let { groups[it] }?.takeIf { !it.deleted }?.name)
    fun track(t: Track): Boolean = folder(t.folder)

    /**
     * Перенести папку точек [from] со всеми вложенными в [to] (правки для одного коммита). Папка с
     * новым именем уже есть — точки переходят в неё, а прежняя папка помечается удалённой.
     */
    fun moveGroups(store: DataStore, from: String, to: String): Pair<List<Group>, List<Point>> {
        // и папки, импортированные от друзей (`from`): они тоже в этом хранилище
        val live = store.allGroups.filter { !it.deleted }
        val moving = live.filter { it.name == from || it.name.startsWith("$from/") }
        val ids = moving.mapTo(HashSet()) { it.id }
        val groups = ArrayList<Group>(); val points = ArrayList<Point>()
        for (g in moving) {
            val name = to + g.name.removePrefix(from)
            val there = live.firstOrNull { it.id !in ids && it.name == name }
            if (there == null) groups += g.copy(name = name)
            else {
                points += store.allPoints.filter { !it.deleted && it.groupId == g.id }.map { it.copy(groupId = there.id) }
                groups += g.copy(deleted = true)
            }
        }
        return groups to points
    }

    /** Треки папки [from] (со вложенными) — в [to]. */
    fun moveTracks(store: DataStore, from: String, to: String): List<Track> =
        store.allTracks.filter { !it.deleted && (it.folder == from || it.folder.startsWith("$from/")) }
            .map { it.copy(folder = to + it.folder.removePrefix(from)) }
}
