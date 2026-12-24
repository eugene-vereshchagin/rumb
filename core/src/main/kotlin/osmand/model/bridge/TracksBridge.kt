package osmand.model.bridge

import osmand.model.gpx.GpxWaypoint
import kotlin.math.abs
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import osmand.model.FolderRole
import osmand.model.Group
import osmand.model.LogEntry
import osmand.model.Roots
import osmand.model.Track
import osmand.model.TrackFolders
import osmand.model.TrackKind
import osmand.model.gpx.GpxReader
import osmand.model.importer.OsmAndImporter
import osmand.model.groupRoot
import osmand.model.newId
import osmand.model.store.DataStore
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.Instant

/**
 * Мост «треки хранилища ↔ папка треков OsmAnd» (`tracks/`): трёхсторонняя сверка — хранилище,
 * папка и база прошлой сверки ([Entry] на трек: где лежит файл и каким его оставили).
 *
 * - Файл трека — `<папка>/<имя>.gpx`, как в хранилище; занято чужим — «<имя> (2).gpx».
 * - Хранилище побеждает: новое содержимое, имя или папка в хранилище — файл пишется заново
 *   или переносится, удалённый в хранилище трек удаляется и из OsmAnd.
 * - Из OsmAnd в хранилище: переименование и перенос (файл узнаётся по содержимому), удаление
 *   (пометка `deleted`), новый файл (трек записан или подложен — новый трек, его `<wpt>` —
 *   точками в «Импорт», как при импорте), правка содержимого — только у планов; у пройденного
 *   трека правку OsmAnd не берём (OsmAnd дописывает в GPX своё оформление).
 * - Точки трека (`source.trackId`) — обычное избранное, поэтому в файл для OsmAnd `<wpt>` такого
 *   трека не пишутся (иначе на карте двойные).
 * - Больше [MAX_DELETES] удалений из OsmAnd за раз — ничего не делать (пропала папка, сменили
 *   хранилище OsmAnd): решает человек.
 *
 * - Папки ([TrackFolders]) — тоже в обе стороны, и пустые ([syncFolders]).
 * - Цвет и толщина линии — в обе стороны ([syncLooks]); у OsmAnd они не в файле, а в его базе треков.
 *
 * Файлы переносятся и удаляются через [Files] — на Android через OsmAnd (его база треков и
 * показанные треки); записанный файл OsmAnd перечитывает сам (по времени изменения).
 */
class TracksBridge(
    private val store: DataStore,
    /** Папка треков OsmAnd. */
    private val dir: File,
    /** База прошлой сверки (файл приложения, не хранилища). */
    private val baseFile: File,
    private val files: Files = Files.PLAIN,
    /** Папки первого уровня, которые не трогать (у OsmAnd — `travel`: статьи путеводителя). */
    private val skipFolders: Set<String> = setOf("travel"),
    /** Подпись коммита: «Телефон», «ПК». */
    private val who: String = "Телефон",
) {
    /** Перенос и удаление файла трека (на Android — средствами OsmAnd). */
    interface Files {
        fun move(from: File, to: File): Boolean
        fun remove(file: File): Boolean
        /** Оформление трека в OsmAnd; null — трека в его базе (ещё) нет. */
        fun look(file: File): Look? = null
        /** Записать оформление; false — сейчас нельзя, повторить в следующую сверку. */
        fun setLook(file: File, look: Look): Boolean = false

        companion object {
            val PLAIN = object : Files {
                override fun move(from: File, to: File): Boolean { to.parentFile?.mkdirs(); return from.renameTo(to) }
                override fun remove(file: File): Boolean = file.delete()
            }
        }
    }

    /**
     * Оформление линии. В OsmAnd: цвет `#RRGGBB` или `#AARRGGBB`, толщина `thin`, `medium`, `bold`
     * или число; null — не задано. В хранилище и в базе сверки — как в FORMAT.md.
     */
    @Serializable
    data class Look(val color: String? = null, val width: String? = null)

    /** Каким файл трека оставлен прошлой сверкой: путь от [dir] через «/», хэши, размер и время. */
    @Serializable
    data class Entry(val path: String, val storeSha: String, val fileSha: String, val size: Long, val mtime: Long)

    data class Report(
        val written: Int = 0,
        val moved: Int = 0,
        val removed: Int = 0,
        val storeNew: Int = 0,
        val storeRenamed: Int = 0,
        val storeContent: Int = 0,
        val storeDeleted: Int = 0,
        /** Столько треков пропало из OsmAnd — сверка остановлена, ничего не изменено. */
        val tooManyDeletes: Int = 0,
        val errors: List<String> = emptyList(),
        /** id новых треков из OsmAnd (записанных на этом устройстве или подложенных) — для «Был тут?». */
        val newTracks: List<String> = emptyList(),
        /** Путевых точек, добавленных в OsmAnd в готовые треки, — стали точками. */
        val trackPoints: Int = 0,
        /** Папок создано или убрано — в OsmAnd и в хранилище. */
        val folders: Int = 0,
        /** Треков, у которых цвет или толщина переданы: в OsmAnd и в хранилище. */
        val looks: Int = 0,
        val storeLooks: Int = 0,
    ) {
        val isEmpty get() = written + moved + removed + storeNew + storeRenamed + storeContent + storeDeleted + trackPoints + folders + looks + storeLooks == 0 && tooManyDeletes == 0
        override fun toString() =
            if (tooManyDeletes > 0) "остановлено: из OsmAnd пропало треков $tooManyDeletes"
            else "в OsmAnd: записано $written, перенесено $moved, удалено $removed; в хранилище: " +
                "новых $storeNew, переименовано $storeRenamed, содержимое $storeContent, удалено $storeDeleted" +
                (if (trackPoints > 0) ", точек из треков $trackPoints" else "") +
                (if (folders > 0) ", папок $folders" else "") +
                (if (looks + storeLooks > 0) ", оформление: в OsmAnd $looks, в хранилище $storeLooks" else "") +
                if (errors.isEmpty()) "" else "; ошибки: ${errors.joinToString("; ")}"
    }

    fun sync(): Report {
        val t0 = System.nanoTime()
        val r = runCatching { syncImpl() }.getOrElse { osmand.model.log.Log.e("tracks", "сверка треков с OsmAnd: сбой", it); throw it }
        val ms = (System.nanoTime() - t0) / 1_000_000
        val any = r.written + r.moved + r.removed + r.storeNew + r.storeRenamed + r.storeContent + r.storeDeleted + r.tooManyDeletes + r.errors.size
        if (any > 0) osmand.model.log.Log.i("tracks", "сверка с OsmAnd за $ms мс: в OsmAnd записано ${r.written}, перенесено ${r.moved}, убрано ${r.removed}; " +
            "в хранилище новых ${r.storeNew}, переименовано ${r.storeRenamed}, изменено ${r.storeContent}, удалено ${r.storeDeleted}" +
            (if (r.tooManyDeletes > 0) "; ОСТАНОВЛЕНО: пропало ${r.tooManyDeletes}" else "") + (if (r.errors.isNotEmpty()) "; ошибок ${r.errors.size}" else ""))
        r.errors.take(5).forEach { osmand.model.log.Log.w("tracks", it) }
        return r
    }

    private fun syncImpl(): Report {
        Roots.upgrade(store)
        val roots = Roots.of(store)
        val base = loadBase(baseFile)
        val hadDir = dir.isDirectory
        val onDisk = scan()
        val errors = ArrayList<String>()
        val newBase = HashMap<String, Entry>()
        val owner = HashMap<String, String>()          // путь → id трека, которому он отдан
        val withPoints = store.allPoints.mapNotNullTo(HashSet()) { it.source?.trackId }

        fun sha(path: String, e: Entry?): String {
            val f = File(dir, path)
            return if (e != null && e.path == path && f.length() == e.size && f.lastModified() == e.mtime) e.fileSha else sha256(f)
        }

        // --- где сейчас файлы из базы: на месте, перенесены (узнаются по содержимому) или пропали
        val cur = HashMap<String, String?>()             // id → путь сейчас (null — пропал)
        for ((id, e) in base) if (e.path in onDisk) { cur[id] = e.path; owner[e.path] = id }
        val loose by lazy { onDisk.keys.filter { it !in owner }.groupBy { File(dir, it).length() } }
        for ((id, e) in base) if (id !in cur) {
            val found = loose[e.size].orEmpty().firstOrNull { it !in owner && runCatching { sha256(File(dir, it)) == e.fileSha }.getOrDefault(false) }
            cur[id] = found
            if (found != null) owner[found] = id
        }

        // --- решения
        val writes = ArrayList<Pair<Track, String?>>()   // трек и путь, который он занимал (заменить)
        val moves = ArrayList<Triple<String, String, String>>()   // id, откуда, куда
        val removes = ArrayList<Pair<String, String>>()           // id, файл
        val renamed = ArrayList<Track>()
        val content = ArrayList<Pair<Track, String>>()
        val deleted = ArrayList<Track>()
        val wptEdits = ArrayList<Pair<Track, String>>()   // пройденный трек изменён в OsmAnd: искать новые <wpt>

        for ((id, e) in base) {
            val t = store.track(id)?.takeUnless { it.deleted || roots.ignored(it) }   // «Игнора» в OsmAnd нет
            val path = cur[id]
            if (t == null) {
                if (path != null) removes += id to path
                continue
            }
            val storeChanged = t.sha256 != e.storeSha
            if (path == null) {
                if (storeChanged) writes += t to null else deleted += t
                continue
            }
            val movedInOsmAnd = path != e.path
            val storeMoved = !fits(t, e.path)
            when {
                storeChanged -> {
                    // файл правили и в OsmAnd: новые путевые точки из него забрать до перезаписи
                    if (t.kind != TrackKind.PLAN && runCatching { sha(path, e) != e.fileSha }.getOrDefault(false)) wptEdits += t to path
                    writes += t to path
                }
                movedInOsmAnd && !storeMoved -> {
                    renamed += fromPath(t, path)
                    newBase[id] = e.copy(path = path).fresh(path, e)
                }
                storeMoved -> moves += Triple(id, path, "")
                else -> {
                    val now = runCatching { sha(path, e) }.getOrElse { errors += "$path: ${it.message}"; e.fileSha }
                    if (now != e.fileSha && t.kind == TrackKind.PLAN) content += t to path
                    else {
                        if (now != e.fileSha) wptEdits += t to path
                        newBase[id] = Entry(path, e.storeSha, now, File(dir, path).length(), File(dir, path).lastModified())
                    }
                }
            }
        }
        if (deleted.size > MAX_DELETES) return Report(tooManyDeletes = deleted.size)

        // новые треки хранилища: файл с тем же содержимым на месте — его и берём
        val known = base.keys
        for (t in store.allTracks) {
            if (t.deleted || roots.ignored(t) || t.id in known) continue
            val p = place(t, owner)
            val f = File(dir, p)
            if (p in onDisk && p !in owner && runCatching { sha256(f) == outSha(t, withPoints) }.getOrDefault(false)) {
                owner[p] = t.id
                newBase[t.id] = Entry(p, t.sha256, sha256(f), f.length(), f.lastModified())
            } else writes += t to null
        }
        // файлы, которых не знает никто, — новые треки из OsmAnd
        val fresh = onDisk.keys.filter { it !in owner }.sorted()

        // путевые точки, добавленные в OsmAnd в готовый трек: в файле есть, а среди точек трека
        // (и в его GPX в хранилище) нет — они станут точками, как у записанного трека
        val newWpts = ArrayList<Pair<Track, List<GpxWaypoint>>>()
        for ((t, path) in wptEdits) runCatching {
            val inFile = File(dir, path).inputStream().buffered().use { GpxReader.readFavorites(it) }.waypoints
            if (inFile.isEmpty()) return@runCatching
            val inStore = store.trackFile(t.id).inputStream().buffered().use { GpxReader.readFavorites(it) }.waypoints
            val known = store.allPoints.filter { it.source?.trackId == t.id }.map { Triple(it.lat, it.lon, it.name) } +
                inStore.map { Triple(it.lat, it.lon, it.name) }
            fun same(w: GpxWaypoint, k: Triple<Double, Double, String>) =
                abs(w.lat - k.first) < 1e-6 && abs(w.lon - k.second) < 1e-6 && (w.name.isBlank() || k.third.isBlank() || w.name == k.third || k.third == t.name)
            val add = inFile.filter { w -> known.none { same(w, it) } }
            if (add.isNotEmpty()) newWpts += t to add
        }.onFailure { errors += "$path: ${it.message}" }

        // --- хранилище: одним коммитом
        val now = Instant.now().toString()
        val imported = ArrayList<Track>()
        if (renamed.isNotEmpty() || content.isNotEmpty() || deleted.isNotEmpty() || fresh.isNotEmpty() || newWpts.isNotEmpty()) {
            val parts = listOfNotNull(
                fresh.size.takeIf { it > 0 }?.let { "новых треков $it" },
                newWpts.sumOf { it.second.size }.takeIf { it > 0 }?.let { "новых точек в треках $it" },
                renamed.size.takeIf { it > 0 }?.let { "переименовано $it" },
                content.size.takeIf { it > 0 }?.let { "изменено планов $it" },
                deleted.size.takeIf { it > 0 }?.let { "удалено $it" },
            )
            store.change("$who: треки — ${parts.joinToString(", ")}") {
                for (t in renamed) put(t)
                for ((t, path) in content) {
                    val f = File(dir, path)
                    val s = sha256(f)
                    put(t.copy(sha256 = s, sizeBytes = f.length(), stats = f.inputStream().buffered().use { GpxReader.readTrackStats(it) }), gpx = f)
                    newBase[t.id] = Entry(path, s, s, f.length(), f.lastModified())
                }
                for (t in deleted) put(t.copy(deleted = true, log = t.log + LogEntry(now, "удалён в OsmAnd ($who)")))
                var importGroup: Group? = null
                fun importGroup(): Group = importGroup ?: groupRoot(store, FolderRole.TRACK_POINTS).also { importGroup = it }
                for ((t, add) in newWpts) {
                    for (p in OsmAndImporter.trackPoints(t, add, importGroup().id))
                        put(p.copy(log = p.log + LogEntry(now, "путевая точка трека «${t.name}», добавлена в OsmAnd ($who)")))
                    withPoints += t.id
                    // файл — заново, без <wpt>: они теперь избранное (иначе на карте двойные)
                    if (writes.none { it.first.id == t.id }) writes += t to cur.getValue(t.id)
                }
                for (path in fresh) runCatching {
                    val f = File(dir, path)
                    val s = sha256(f)
                    val t = Track(
                        id = newId(), name = f.name.removeSuffix(".gpx").removeSuffix(".GPX"),
                        folder = path.substringBeforeLast('/', ""), kind = TrackKind.RECORDED,
                        sha256 = s, sizeBytes = f.length(),
                        stats = f.inputStream().buffered().use { GpxReader.readTrackStats(it) },
                        log = listOf(LogEntry(now, "из OsmAnd ($who)")),
                    )
                    put(t, gpx = f)
                    val wpts = f.inputStream().buffered().use { GpxReader.readFavorites(it) }.waypoints
                    if (wpts.isNotEmpty()) {
                        val g = importGroup()
                        for (p in OsmAndImporter.trackPoints(t, wpts, g.id)) put(p)
                        withPoints += t.id
                        writes += t to path            // без <wpt>: они теперь избранное
                    } else newBase[t.id] = Entry(path, s, s, f.length(), f.lastModified())
                    owner[path] = t.id
                    imported += t
                }.onFailure { errors += "$path: ${it.message}" }
            }
        }

        // --- папка OsmAnd
        var nWritten = 0; var nMoved = 0; var nRemoved = 0
        for ((id, path) in removes) if (files.remove(File(dir, path))) nRemoved++ else {
            errors += "не удалён $path"
            newBase[id] = base.getValue(id).copy(path = path)   // иначе в следующий раз он сошёл бы за новый трек
        }
        for ((id, from, _) in moves) {
            val t = store.track(id)!!
            owner.remove(from)
            val to = place(t, owner)
            val e = base.getValue(id)
            if (files.move(File(dir, from), File(dir, to))) {
                owner[to] = id; nMoved++
                newBase[id] = e.fresh(to, e.takeIf { from == e.path })
            } else { owner[from] = id; errors += "не перенесён $from → $to"; newBase[id] = e.copy(path = from) }
        }
        for ((t0, old) in writes) runCatching {
            val t = store.track(t0.id) ?: t0
            if (old != null) owner.remove(old)
            val p = if (old != null && fits(t, old)) old else place(t, owner)
            val target = File(dir, p)
            target.parentFile.mkdirs()
            val tmp = File(target.parentFile, ".rumb-${t.id}.tmp")
            val s = DigestOutputStream(tmp.outputStream().buffered(), MessageDigest.getInstance("SHA-256")).use { out ->
                store.trackFile(t.id).inputStream().buffered().use { input ->
                    if (t.id in withPoints) stripWaypoints(input, out) else input.copyTo(out)
                }
                out.messageDigest.digest().hex()
            }
            if (old != null && old != p) files.remove(File(dir, old))
            if (!tmp.renameTo(target)) { target.delete(); check(tmp.renameTo(target)) { "не записан $p" } }
            owner[p] = t.id
            newBase[t.id] = Entry(p, t.sha256, s, target.length(), target.lastModified())
            nWritten++
        }.onFailure { errors += "${t0.name}: ${it.message}" }

        saveBase(baseFile, newBase)
        val (looks, storeLooks) = runCatching { syncLooks(newBase) }.getOrElse { osmand.model.log.Log.w("tracks", "оформление: $it"); 0 to 0 }
        return Report(nWritten, nMoved, nRemoved, imported.size, renamed.size, content.size, deleted.size, 0, errors, imported.map { it.id }, newWpts.sumOf { it.second.size },
            runCatching { syncFolders(hadDir) }.getOrElse { osmand.model.log.Log.w("tracks", "папки: $it"); 0 }, looks, storeLooks)
    }

    /**
     * Цвет и толщина, каждое само по себе. Изменённое в хранилище — в OsmAnd, изменённое в OsmAnd — в хранилище,
     * в обоих — побеждает хранилище. «Не задано» в OsmAnd — не правка: так выглядит и трек, который он только что
     * прочёл, и пересозданная база треков; цвет хранилища тогда записывается заново.
     * Толщину числом хранилище не знает: она остаётся на устройстве. Возвращает: записано в OsmAnd, в хранилище.
     */
    private fun syncLooks(entries: Map<String, Entry>): Pair<Int, Int> {
        val file = File(baseFile.parentFile, baseFile.nameWithoutExtension + "-looks.json")
        val type = MapSerializer(String.serializer(), Look.serializer())
        val base = if (file.isFile) runCatching { DataStore.json.decodeFromString(type, file.readText()) }.getOrDefault(emptyMap()) else emptyMap()
        val out = HashMap<String, Look>()
        val puts = ArrayList<Track>()
        var pushed = 0
        fun pick(s: String?, now: String?, isSet: Boolean, known: Boolean, was: String?) = when {
            !isSet -> s
            if (known) s != was else s != null -> s
            !known || now != was -> now
            else -> s
        }
        for ((id, e) in entries) {
            val t = store.track(id) ?: continue
            val f = File(dir, e.path)
            val b = base[id]
            val s = Look(rgb(t.color), t.width?.takeIf { it in WIDTHS })
            val o = files.look(f)
            if (o == null) {
                if (s != Look() && files.setLook(f, s)) { pushed++; out[id] = s } else if (b != null) out[id] = b
                continue
            }
            val number = o.width?.toIntOrNull() != null
            val oColor = rgb(o.color)
            val oWidth = o.width?.takeIf { it in WIDTHS }
            val v = Look(
                pick(s.color, oColor, oColor != null, b != null, b?.color),
                if (number) s.width else pick(s.width, oWidth, !o.width.isNullOrEmpty(), b != null, b?.width),
            )
            // число на устройстве заменяется, только если толщину сменили в хранилище
            val pushWidth = if (number) (if (b != null) s.width != b.width else s.width != null) else v.width != oWidth
            if (v.color != oColor || pushWidth) {
                if (!files.setLook(f, Look(if (v.color != oColor) v.color else o.color, if (pushWidth) v.width else o.width))) { if (b != null) out[id] = b; continue }
                pushed++
            }
            if (v != s) puts += t.copy(color = if (v.color != s.color) v.color else t.color, width = if (v.width != s.width) v.width else t.width)
            out[id] = v
        }
        if (puts.isNotEmpty()) store.change("$who: цвет и толщина треков — ${puts.size}") { puts.forEach { put(it) } }
        if (out != base) file.writeText(DataStore.json.encodeToString(type, out.toSortedMap()))
        return pushed to puts.size
    }

    /** Цвет как в хранилище: `#rrggbb`, без прозрачности; null — не задан или непонятен. */
    private fun rgb(c: String?): String? {
        val h = c?.removePrefix("#")?.lowercase() ?: return null
        if (h.any { it !in "0123456789abcdef" }) return null
        return when (h.length) { 6 -> "#$h"; 8 -> if (h == "00000000") null else "#" + h.substring(2); else -> null }
    }

    /**
     * Папки, в том числе пустые; после треков. Сверка с прошлой (список папок рядом с базой):
     * новая пустая папка OsmAnd — в хранилище, удалённая в OsmAnd — удалена и там, папка
     * хранилища — создать, убранная в хранилище — убрать (только пустую). В первый раз пустые
     * папки OsmAnd — следы прежних имён, а не данные. Пропало сразу много — создать заново.
     */
    private fun syncFolders(hadDir: Boolean): Int {
        val roots = Roots.of(store)
        val file = File(baseFile.parentFile, baseFile.nameWithoutExtension + "-folders.json")
        val names = ListSerializer(String.serializer())
        val base = if (file.isFile) runCatching { DataStore.json.decodeFromString(names, file.readText()).toSet() }.getOrNull() else null
        fun path(d: File) = d.relativeTo(dir).path.replace(File.separatorChar, '/')
        fun dirs() = if (!dir.isDirectory) emptyList() else dir.walkBottomUp().onEnter { d -> d == dir || (!d.name.startsWith(".") && !(d.parentFile == dir && d.name in skipFolders)) }
            .filter { it.isDirectory && it != dir }.toList()
        fun wanted() = TrackFolders.all(store).filterNot { roots.ignoredTracks.has(it) }.mapTo(HashSet()) { TrackFolders.clean(it) }
        var n = 0
        val want = wanted()
        val now = dirs().mapTo(HashSet()) { path(it) }

        // из OsmAnd в хранилище
        val gone = if (!hadDir || base == null) emptyList() else store.allTrackFolders.filter {
            val p = TrackFolders.clean(it.name)
            !it.deleted && p in want && p in base && p !in now && TrackFolders.removable(store, it.name) && !TrackFolders.hasTracks(store, it.name)
        }.takeIf { it.size <= MAX_DELETES }.orEmpty()
        val fresh = if (base == null) emptyList() else dirs().filter { it.list().isNullOrEmpty() }.map { path(it) }
            .filter { it !in want && it !in base && !roots.ignoredTracks.has(it) }
        if (gone.isNotEmpty() || fresh.isNotEmpty()) {
            store.change("$who: папки треков — новых ${fresh.size}, удалено ${gone.size}") {
                gone.forEach { put(it.copy(deleted = true)) }
                fresh.forEach { put(TrackFolders.record(it)) }
            }
            n += gone.size + fresh.size
        }

        // из хранилища в OsmAnd
        val keep = wanted()
        for (p in keep) if (!File(dir, p).isDirectory && File(dir, p).mkdirs()) n++
        for (d in dirs()) {
            val p = path(d)
            if (p !in keep && d.list().isNullOrEmpty() && d.delete()) n++
        }
        val text = DataStore.json.encodeToString(names, (keep + dirs().map { path(it) }).sorted())
        if (!file.isFile || file.readText() != text) file.writeText(text)
        return n
    }

    /** Все GPX в папке: путь от [dir] через «/»; скрытые и [skipFolders] — мимо. */
    private fun scan(): Map<String, File> {
        if (!dir.isDirectory) return emptyMap()
        return dir.walkTopDown()
            .onEnter { d -> d == dir || (!d.name.startsWith(".") && !(d.parentFile == dir && d.name in skipFolders)) }
            .filter { it.isFile && it.name.endsWith(".gpx", ignoreCase = true) && !it.name.startsWith(".") }
            .associateBy { it.relativeTo(dir).path.replace(File.separatorChar, '/') }
    }

    /** Свободное место для трека: «<папка>/<имя>.gpx», затем «<имя> (2).gpx» … */
    private fun place(t: Track, owner: Map<String, String>): String {
        var k = 1
        while (true) {
            val p = pathFor(t, k)
            val o = owner[p]
            if (o == null || o == t.id) return p
            k++
        }
    }

    /** Путь [path] годится треку [t]: его папка и имя (может быть с « (n)»). */
    private fun fits(t: Track, path: String): Boolean {
        if (path == pathFor(t, 1)) return true
        val prefix = pathFor(t, 1).removeSuffix(".gpx") + " ("
        return path.startsWith(prefix) && path.endsWith(").gpx") && path.substring(prefix.length, path.length - 5).toIntOrNull()?.let { it >= 2 } == true
    }

    private fun pathFor(t: Track, k: Int): String {
        val name = t.name.replace('/', '_').replace('\\', '_').ifBlank { t.id }
        val file = if (k == 1) "$name.gpx" else "$name ($k).gpx"
        val folder = t.folder.split('/').filter { it.isNotBlank() && it != "." && it != ".." }.joinToString("/")
        return if (folder.isEmpty()) file else "$folder/$file"
    }

    /** Имя и папка трека по пути файла в OsmAnd (« (n)», добавленное нами, не входит в имя). */
    private fun fromPath(t: Track, path: String): Track {
        val folder = path.substringBeforeLast('/', "")
        var name = path.substringAfterLast('/').removeSuffix(".gpx").removeSuffix(".GPX")
        val copy = Regex("""^(.*) \((\d+)\)$""").find(name)
        if (copy != null && copy.groupValues[1] == t.name && folder == t.folder) name = t.name
        return t.copy(name = name, folder = folder)
    }

    /** Та же запись, но с размером и временем файла по пути [path]; хэш — прежний. */
    private fun Entry.fresh(path: String, prev: Entry?): Entry {
        val f = File(dir, path)
        return Entry(path, storeSha, prev?.fileSha ?: fileSha, f.length(), f.lastModified())
    }

    /** Хэш того, что для трека [t] записалось бы в OsmAnd. */
    private fun outSha(t: Track, withPoints: Set<String>): String {
        val md = MessageDigest.getInstance("SHA-256")
        DigestOutputStream(OutputStream.nullOutputStream(), md).use { out ->
            store.trackFile(t.id).inputStream().buffered().use { input ->
                if (t.id in withPoints) stripWaypoints(input, out) else input.copyTo(out)
            }
        }
        return md.digest().hex()
    }

    companion object {
        const val MAX_DELETES = 3
        private val WIDTHS = setOf("thin", "bold")

        private val BASE = MapSerializer(String.serializer(), Entry.serializer())

        fun loadBase(file: File): Map<String, Entry> =
            if (!file.isFile) emptyMap() else runCatching { DataStore.json.decodeFromString(BASE, file.readText()) }.getOrDefault(emptyMap())

        fun saveBase(file: File, base: Map<String, Entry>) {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(DataStore.json.encodeToString(BASE, base))
            if (!tmp.renameTo(file)) { tmp.copyTo(file, true); tmp.delete() }
        }

        fun sha256(f: File): String = OsmAndImporter.sha256(f)

        private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

        /**
         * GPX без `<wpt>…</wpt>` и `<wpt …/>`; остальное — байт в байт (кодировка не важна:
         * разметка — ASCII). Возвращает, сколько точек вырезано.
         */
        fun stripWaypoints(input: InputStream, out: OutputStream): Int {
            val open = "<wpt".toByteArray()
            val close = "</wpt>".toByteArray()
            val buf = java.io.PushbackInputStream(input, 8)
            var removed = 0
            var inWpt = false
            var inTag = false               // внутри открывающего тега <wpt …>
            var prevSlash = false
            val pending = java.io.ByteArrayOutputStream()   // начало, похожее на «<wpt» или «</wpt>»
            while (true) {
                val b = buf.read()
                if (b < 0) break
                if (!inWpt) {
                    if (b != '<'.code) { out.write(b); continue }
                    // «<wpt» и за ним пробел, «>» или «/»?
                    pending.reset(); pending.write(b)
                    var ok = true
                    for (i in 1 until open.size) {
                        val c = buf.read()
                        if (c < 0) { ok = false; break }
                        pending.write(c)
                        if (c != open[i].toInt()) { ok = false; break }
                    }
                    val next = if (ok) buf.read() else -1
                    if (ok && next >= 0 && (next == '>'.code || next == '/'.code || Character.isWhitespace(next))) {
                        inWpt = true; inTag = next != '>'.code; prevSlash = next == '/'.code
                        removed++
                    } else {
                        // не «<wpt»: всё прочитанное — как есть (последний байт может начинать новый «<»)
                        val bytes = pending.toByteArray()
                        if (ok && next >= 0) { out.write(bytes); buf.unread(next) }
                        else if (bytes.size > 1 && bytes.last() == '<'.code.toByte()) { out.write(bytes, 0, bytes.size - 1); buf.unread('<'.code) }
                        else out.write(bytes)
                    }
                    continue
                }
                if (inTag) {
                    if (b == '>'.code) { if (prevSlash) inWpt = false; inTag = false } else prevSlash = b == '/'.code
                    continue
                }
                // внутри <wpt>…: ищем «</wpt>»
                if (b == '<'.code) {
                    var i = 1
                    var c = -1
                    while (i < close.size) {
                        c = buf.read()
                        if (c != close[i].toInt()) break
                        i++
                    }
                    if (i == close.size) inWpt = false
                    else if (c == '<'.code) buf.unread(c)
                }
            }
            return removed
        }
    }
}
