package osmand.model

import osmand.model.store.DataStore

/**
 * Перенос папок целиком — в «Игнор» и обратно, при переименовании. Какая папка — «Игнор», см.
 * [Roots]; прежний путь сохраняется внутри неё: «Еда/Кафе» → «Игнор/Еда/Кафе».
 */
object Ignored {
    /**
     * Перенести папку точек [from] со всеми вложенными в [to] (правки для одного коммита). Папка с
     * новым именем уже есть — точки переходят в неё, а прежняя папка помечается удалённой.
     */
    fun moveGroups(store: DataStore, from: String, to: String): Pair<List<Group>, List<Point>> {
        // и папки, импортированные от друзей (`from`): они тоже в этом хранилище
        val live = store.allGroups.filter { !it.deleted }
        val moving = live.filter { TrackFolders.inside(it.name, from) }
        val ids = moving.mapTo(HashSet()) { it.id }
        val groups = ArrayList<Group>(); val points = ArrayList<Point>()
        for (g in moving) {
            val name = to + g.name.removePrefix(from)
            val there = live.firstOrNull { it.id !in ids && it.name == name }
            if (there == null) groups += g.copy(name = name)
            else {
                points += store.allPoints.filter { !it.deleted && it.groupId == g.id }.map { it.copy(groupId = there.id) }
                groups += g.copy(deleted = true)
                if (there.role == null && g.role != null) groups += there.copy(role = g.role)
            }
        }
        return groups to points
    }

    /** Треки папки [from] (со вложенными) — в [to]. */
    fun moveTracks(store: DataStore, from: String, to: String): List<Track> =
        store.allTracks.filter { !it.deleted && TrackFolders.inside(it.folder, from) }
            .map { it.copy(folder = to + it.folder.removePrefix(from)) }
}
