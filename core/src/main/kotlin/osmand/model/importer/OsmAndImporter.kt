package osmand.model.importer

import osmand.model.Group
import osmand.model.Point
import osmand.model.PointSource
import osmand.model.PointStatus
import osmand.model.cleanup.ImportSort
import osmand.model.gpx.GpxPointsGroup
import osmand.model.withStatus
import osmand.model.Track
import osmand.model.TrackKind
import osmand.model.gpx.GpxReader
import osmand.model.gpx.GpxWaypoint
import osmand.model.FolderRole
import osmand.model.Roots
import osmand.model.groupRoot
import osmand.model.trackRoot
import osmand.model.newId
import osmand.model.store.DataStore
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/** Итог импорта. */
data class ImportReport(
    val pointsAdded: Int = 0,
    val pointsSkipped: Int = 0,
    val groupsAdded: Int = 0,
    val tracksAdded: Int = 0,
    val tracksSkipped: Int = 0,
    val favoritesFiles: Int = 0,
    val errors: List<String> = emptyList(),
) {
    val pointsSeen get() = pointsAdded + pointsSkipped
    val tracksSeen get() = tracksAdded + tracksSkipped
}

/** Ход импорта: сделано из всего, что сейчас. */
fun interface ImportProgress {
    fun update(done: Int, total: Int, current: String)
}

/**
 * Импорт данных OsmAnd из папки: бэкап телефона или папка данных OsmAnd (внутри `favorites/`
 * и `tracks/`), либо просто папка с GPX. Повторный импорт дубликатов не создаёт: точки
 * узнаются по координатам, имени и времени, треки — по содержимому (SHA-256).
 * Весь импорт — один коммит хранилища.
 */
class OsmAndImporter(
    private val store: DataStore,
    /** Папки треков, содержимое которых — планы (первый уровень внутри `tracks/`). */
    private val planFolders: Set<String> = setOf("Планирование", "Planning", "Plans"),
) {
    /**
     * [into] — подпапка импорта: группы и папки треков ложатся в «Импорт/<into>/…», чтобы было видно,
     * что и откуда прилетело; `null` — как в источнике (первичный перенос своих данных).
     */
    fun import(root: File, progress: ImportProgress = ImportProgress { _, _, _ -> }, into: String? = null): ImportReport {
        val roots = Roots.of(store)
        val base = into?.let { ImportSort.folder(roots.importGroups.main, it) }
        val trackBase = into?.let { ImportSort.folder(roots.importTracks.main, it) }
        fun under(name: String, base0: String? = base) = if (base0 == null) name else listOf(base0, name).filter { it.isNotEmpty() }.joinToString("/")
        val favDir = File(root, "favorites").takeIf { it.isDirectory }
        val trackDir = File(root, "tracks").takeIf { it.isDirectory }
        val favFiles = (favDir ?: root.takeIf { trackDir == null })
            ?.listFiles { f -> f.isFile && f.name.startsWith("favorites") && f.name.endsWith(".gpx") }
            ?.sortedBy { it.name }.orEmpty()
        val trackRoot = trackDir ?: root.takeIf { favDir == null }
        val trackFiles = trackRoot?.let { gpxFiles(it) }.orEmpty()
            .filter { favDir != null || !it.name.startsWith("favorites") }
        val total = favFiles.size + trackFiles.size
        var done = 0
        val errors = ArrayList<String>()
        var pAdded = 0; var pSkipped = 0; var gAdded = 0; var tAdded = 0; var tSkipped = 0

        val commit = store.change("Импорт из OsmAnd: ${root.name}") {
            // --- избранное
            val groupByName = store.allGroups.filter { !it.deleted }.associateBy { it.name }.toMutableMap()
            // Сколько каких точек уже есть: одинаковые точки в архиве бывают (в разных группах) —
            // импортируются все, а повторный импорт пропускает столько, сколько уже есть
            val known = store.allPoints.filter { !it.deleted }.groupingBy { pointKey(it.lat, it.lon, it.name, it.time) }
                .eachCount().toMutableMap()
            // папка импорта — тоже новая папка, если её не было
            fun importRoot(): Group = store.allGroups.size.let { n -> groupRoot(store, FolderRole.IMPORT).also { groupByName[it.name] = it; gAdded += store.allGroups.size - n } }
            fun ensureGroup(name: String, d: GpxPointsGroup?): Group {
                groupByName[name]?.let { return it }
                val g = Group(newId(), name, d?.color, d?.icon, d?.background, d?.pinned ?: false, d?.hidden ?: false)
                put(g)
                groupByName[name] = g
                gAdded++
                return g
            }
            if (base != null) {
                if (favFiles.isNotEmpty()) importRoot()
                if (trackFiles.isNotEmpty()) trackRoot(store, FolderRole.IMPORT)
            }
            for (f in favFiles) {
                progress.update(done, total, f.name)
                runCatching {
                    val fav = f.inputStream().buffered().use { GpxReader.readFavorites(it) }
                    val fileGroup = groupNameFromFile(f.name)
                    val described = fav.groups.associateBy { it.name }
                    fun groupFor(name: String): Group? = if (name.isEmpty()) null
                        else ensureGroup(name, described[if (base == null) name else name.removePrefix(base).removePrefix("/")])
                    for (w in fav.waypoints) {
                        val key = pointKey(w.lat, w.lon, w.name, w.time)
                        if (take(known, key)) { pSkipped++; continue }
                        // Группа: <type> точки (так пишет OsmAnd), иначе из имени файла
                        val groupName = w.type?.takeIf { it.isNotBlank() } ?: fileGroup
                        put(toPoint(w, groupFor(under(groupName))?.id))
                        pAdded++
                    }
                    // Пустые группы OsmAnd тоже хранит
                    fav.groups.forEach { groupFor(under(it.name)) }
                }.onFailure { errors += "${f.name}: ${it.message}" }
                done++
            }
            // --- треки
            val knownTracks = store.allTracks.filter { !it.deleted }.groupingBy { it.sha256 }.eachCount().toMutableMap()
            for (f in trackFiles) {
                val rel = f.relativeTo(trackRoot!!).path
                progress.update(done, total, rel)
                runCatching {
                    val sha = sha256(f)
                    if (take(knownTracks, sha)) { tSkipped++; return@runCatching }
                    val folder = f.parentFile.relativeTo(trackRoot).path.replace(File.separatorChar, '/')
                    val stats = f.inputStream().buffered().use { GpxReader.readTrackStats(it) }
                    val top = folder.substringBefore('/')
                    val t = Track(
                        id = newId(),
                        name = f.name.removeSuffix(".gpx"),
                        folder = under(folder, trackBase),
                        kind = if (top in planFolders) TrackKind.PLAN else TrackKind.RECORDED,
                        sha256 = sha,
                        sizeBytes = f.length(),
                        stats = stats,
                    )
                    put(t, gpx = f)
                    tAdded++
                    // Путевые точки трека — обычные точки со ссылкой на трек, в «Импорт» до разбора
                    val wpts = f.inputStream().buffered().use { GpxReader.readFavorites(it) }.waypoints
                        .filter { !take(known, pointKey(it.lat, it.lon, it.name, it.time)) }
                    if (wpts.isNotEmpty()) {
                        val root = importRoot()
                        val g = if (base == null) root else ensureGroup(base, null)
                        for (p in trackPoints(t, wpts, g.id, folder)) { put(p); pAdded++ }
                    }
                }.onFailure { errors += "$rel: ${it.message}" }
                done++
            }
            progress.update(done, total, "")
        }
        if (commit == null && (pAdded + tAdded + gAdded) > 0) errors += "Изменения не закоммичены"
        osmand.model.log.Log.i("import", "OsmAnd: файлов избранного ${favFiles.size}, треков ${trackFiles.size}; точек +$pAdded (повторов $pSkipped), групп +$gAdded, треков +$tAdded (повторов $tSkipped), ошибок ${errors.size}")
        errors.take(10).forEach { osmand.model.log.Log.w("import", it) }
        return ImportReport(pAdded, pSkipped, gAdded, tAdded, tSkipped, favFiles.size, errors)
    }

    /** Есть ли ещё не «использованная» копия с таким ключом (тогда её и засчитываем). */
    private fun take(counts: MutableMap<String, Int>, key: String): Boolean {
        val n = counts[key] ?: 0
        if (n == 0) return false
        counts[key] = n - 1
        return true
    }

    companion object {
        /** Поля, которые модель держит отдельно; прочие расширения — в `extensions` как есть. */
        private val OWN_EXTENSIONS = setOf("icon", "color", "background", "address")

        fun toPoint(w: GpxWaypoint, groupId: String?): Point {
            val bg = w.extensions["background"]
            return Point(
                id = newId(),
                lat = w.lat, lon = w.lon, name = w.name, groupId = groupId,
                ele = w.ele, description = w.desc?.takeIf { it.isNotBlank() }, time = w.time,
                icon = w.extensions["icon"], color = w.extensions["color"], background = bg,
                address = w.extensions["address"],
                extensions = w.extensions.filterKeys { it !in OWN_EXTENSIONS },
            ).withStatus(PointStatus.fromOsmandBackground(bg))
        }

        /**
         * Путевые точки трека [t] — точки со ссылкой на него (`source.trackId`) и папкой источника
         * «Трек › <папка трека>»; безымянная точка получает имя трека.
         */
        fun trackPoints(t: Track, wpts: List<GpxWaypoint>, groupId: String?, folder: String = t.folder): List<Point> {
            val from = listOf("Трек", folder).filter { it.isNotEmpty() }.joinToString(ImportSort.SEP)
            return wpts.map { w ->
                val p = toPoint(w, groupId)
                p.copy(name = p.name.ifBlank { t.name }, source = PointSource(trackId = t.id, from = from))
            }
        }

        /** «favorites-Plans_%_Сванети.gpx» → «Plans/Сванети»; «favorites.gpx» → «». */
        fun groupNameFromFile(fileName: String): String =
            fileName.removeSuffix(".gpx").removePrefix("favorites").removePrefix("-").replace("_%_", "/")

        /** Ключ точки для узнавания при повторном импорте. */
        fun pointKey(lat: Double, lon: Double, name: String, time: String?) =
            String.format(Locale.ROOT, "%.6f,%.6f|%s|%s", lat, lon, name.trim(), time.orEmpty())

        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { input ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        /** GPX в папке и вложенных, кроме служебных (Syncthing `.stversions`, `.stfolder`, скрытые). */
        fun gpxFiles(root: File): List<File> = root.walkTopDown()
            .onEnter { d -> d == root || !d.name.startsWith(".") }
            .filter { it.isFile && it.name.endsWith(".gpx", ignoreCase = true) && !it.name.startsWith(".") }
            .sortedBy { it.path }
            .toList()
    }
}
