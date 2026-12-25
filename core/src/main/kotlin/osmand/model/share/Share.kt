package osmand.model.share

import osmand.model.Group
import osmand.model.cleanup.ImportSort
import osmand.model.Point
import osmand.model.Track
import osmand.model.TrackKind
import osmand.model.gpx.GpxReader
import osmand.model.importer.GpsBabel
import osmand.model.importer.Kml
import osmand.model.importer.OsmAndImporter
import osmand.model.importer.OziExplorer
import osmand.model.FolderRole
import osmand.model.groupRoot
import osmand.model.trackRoot
import osmand.model.newId
import osmand.model.shape
import osmand.model.store.DataStore
import java.io.File
import java.net.URLEncoder
import java.util.Locale

/** Обмен с друзьями: выгрузка точек (GPX для OsmAnd, KML), ссылки на место, загрузка чужих данных. */
object Share {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun f(v: Double) = "%.7f".format(Locale.ROOT, v)

    /** Избранное в формате OsmAnd (как `favorites.gpx`): группы — `<type>`, значки — расширения osmand. */
    fun writeFavorites(points: List<Point>, groups: Map<String, Group>, out: File, title: String = "Rumb") {
        val used = points.mapNotNull { it.groupId }.distinct().mapNotNull { groups[it] }
        out.bufferedWriter().use { w ->
            w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            w.write("<gpx version=\"1.1\" creator=\"Rumb\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:osmand=\"https://osmand.net/docs/technical/osmand-file-formats/osmand-gpx\">\n")
            w.write("  <metadata><name>${esc(title)}</name></metadata>\n")
            for (p in points) {
                val g = p.groupId?.let { groups[it] }
                w.write("  <wpt lat=\"${f(p.lat)}\" lon=\"${f(p.lon)}\">\n")
                p.ele?.let { w.write("    <ele>%.1f</ele>\n".format(Locale.ROOT, it)) }
                p.time?.let { w.write("    <time>${esc(it)}</time>\n") }
                w.write("    <name>${esc(p.name)}</name>\n")
                p.description?.let { w.write("    <desc>${esc(it)}</desc>\n") }
                g?.let { w.write("    <type>${esc(it.name)}</type>\n") }
                val ext = LinkedHashMap<String, String>()
                p.address?.let { ext["address"] = it }
                (p.icon ?: g?.icon)?.let { ext["icon"] = it }
                ext["background"] = p.shape
                (p.color ?: g?.color)?.let { ext["color"] = it }
                p.extensions.forEach { (k, v) -> ext.putIfAbsent(k, v) }
                if (ext.isNotEmpty()) {
                    w.write("    <extensions>\n")
                    ext.forEach { (k, v) -> w.write("      <osmand:$k>${esc(v)}</osmand:$k>\n") }
                    w.write("    </extensions>\n")
                }
                w.write("  </wpt>\n")
            }
            if (used.isNotEmpty()) {
                w.write("  <extensions>\n    <osmand:points_groups>\n")
                for (g in used) {
                    w.write("      <group name=\"${esc(g.name)}\"")
                    g.color?.let { w.write(" color=\"${esc(it)}\"") }
                    g.icon?.let { w.write(" icon=\"${esc(it)}\"") }
                    w.write(" background=\"circle\"")
                    w.write("/>\n")
                }
                w.write("    </osmand:points_groups>\n  </extensions>\n")
            }
            w.write("</gpx>\n")
        }
    }

    /** KML (Google Earth, Organic Maps, Яндекс): папка на группу. */
    fun writeKml(points: List<Point>, groups: Map<String, Group>, out: File, title: String = "Rumb") {
        out.bufferedWriter().use { w ->
            w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<kml xmlns=\"http://www.opengis.net/kml/2.2\">\n<Document>\n")
            w.write("  <name>${esc(title)}</name>\n")
            for ((gid, list) in points.groupBy { it.groupId }) {
                val g = gid?.let { groups[it] }
                if (g != null) w.write("  <Folder><name>${esc(g.name)}</name>\n")
                for (p in list) {
                    w.write("    <Placemark><name>${esc(p.name)}</name>")
                    p.description?.let { w.write("<description>${esc(it)}</description>") }
                    w.write("<Point><coordinates>${f(p.lon)},${f(p.lat)}${p.ele?.let { "," + "%.1f".format(Locale.ROOT, it) } ?: ""}</coordinates></Point></Placemark>\n")
                }
                if (g != null) w.write("  </Folder>\n")
            }
            w.write("</Document>\n</kml>\n")
        }
    }

    /** Ссылки на место: geo:, OpenStreetMap, OsmAnd, Google, Яндекс. */
    fun links(lat: Double, lon: Double, name: String?, zoom: Int = 15): List<Pair<String, String>> {
        val la = "%.6f".format(Locale.ROOT, lat); val lo = "%.6f".format(Locale.ROOT, lon)
        val q = name?.takeIf { it.isNotBlank() }?.let { "(" + URLEncoder.encode(it, "UTF-8").replace("+", "%20") + ")" } ?: ""
        return listOf(
            "geo" to "geo:$la,$lo?q=$la,$lo$q",
            "osm" to "https://www.openstreetmap.org/?mlat=$la&mlon=$lo#map=$zoom/$la/$lo",
            "osmand" to "https://osmand.net/map?pin=$la,$lo#$zoom/$la/$lo",
            "google" to "https://www.google.com/maps/search/?api=1&query=$la,$lo",
            "yandex" to "https://yandex.ru/maps/?pt=$lo,$la&z=$zoom&l=map",
        )
    }
}

/** Итог загрузки данных друга. [unsupported] — файлы, которые не прочитаны (формат, ошибка). */
data class FriendImportReport(
    val points: Int, val skipped: Int, val groups: Int, val tracks: Int,
    val tracksSkipped: Int = 0, val unsupported: List<String> = emptyList(),
)

/**
 * Данные друга — в подпапку импорта «Импорт/<into>/…» (по умолчанию <into> — имя друга): точки —
 * в группы с пометкой [Group.from], треки — планами в папку с тем же путём и меткой «от: <друг>».
 * «Был тут?» их не трогает: точки друга — не мои планы, его треки — не мои поездки. Читает GPX
 * (избранное OsmAnd или треки), KML и KMZ, OziExplorer (`.plt` — трек, `.wpt` — точки) и через GPSBabel —
 * Garmin (`.gdb`, `.fit`, `.tcx`). Папка — целиком,
 * с подпапками: их имена — в имена групп и папок треков. Повторный импорт ничего не удваивает:
 * точки узнаются по месту, имени и времени, треки — по содержимому.
 */
class FriendImport(private val store: DataStore) {
    /** Файл или папка; [progress] — (сделано, всего, текущий файл). */
    fun import(src: File, friend: String, progress: ((Int, Int, String) -> Unit)? = null, into: String? = null): FriendImportReport {
        val who = friend.trim().ifEmpty { ImportSort.suggestSub(src) }
        val dest = into?.takeIf { it.isNotBlank() } ?: who
        val roots = osmand.model.Roots.of(store)
        val root = ImportSort.folder(roots.importGroups.main, dest)
        val trackDir = ImportSort.folder(roots.importTracks.main, dest)
        val files = if (src.isDirectory) src.walkTopDown().onEnter { !it.name.startsWith(".") }.filter { it.isFile && !it.name.startsWith(".") }
            .sortedBy { it.path }.toList() else listOf(src)
        var added = 0; var skipped = 0; var groups = 0; var tracks = 0; var tracksSkipped = 0
        val unsupported = ArrayList<String>()
        val tmp = File.createTempFile("rumb-friend", ".gpx")
        try {
            store.change("Данные друга: $who (${src.name})") {
                val byName = store.allGroups.filter { !it.deleted }.associateBy { it.name }.toMutableMap()
                val known = store.allPoints.filter { !it.deleted }.map { OsmAndImporter.pointKey(it.lat, it.lon, it.name, it.time) }.toMutableSet()
                // та же точка из другого формата (.gdb рядом с .wpt) — без времени: имя и место до ~1 м
                fun loose(lat: Double, lon: Double, name: String) = String.format(java.util.Locale.ROOT, "%.5f,%.5f|%s", lat, lon, name.trim())
                val knownLoose = store.allPoints.filter { !it.deleted }.mapTo(HashSet()) { loose(it.lat, it.lon, it.name) }
                val knownTracks = store.allTracks.filter { !it.deleted }.mapTo(HashSet()) { it.sha256 }
                fun groupFor(name: String, d: osmand.model.gpx.GpxPointsGroup? = null): Group {
                    byName[name]?.let { return it }
                    groupRoot(store, FolderRole.IMPORT)
                    val g = Group(newId(), name, d?.color, d?.icon, d?.background, from = who)
                    put(g); byName[name] = g; groups++
                    return g
                }
                fun points(wpts: List<osmand.model.gpx.GpxWaypoint>, group: (osmand.model.gpx.GpxWaypoint) -> Group) {
                    for (w in wpts) {
                        val strictNew = known.add(OsmAndImporter.pointKey(w.lat, w.lon, w.name, w.time))
                        if (!knownLoose.add(loose(w.lat, w.lon, w.name)) || !strictNew) { skipped++; continue }
                        put(OsmAndImporter.toPoint(w, group(w).id)); added++
                    }
                }
                fun track(gpx: File, name: String, sub: String) {
                    val stats = gpx.inputStream().buffered().use { GpxReader.readTrackStats(it) }
                    if (stats.points == 0) return
                    val sha = OsmAndImporter.sha256(gpx)
                    if (!knownTracks.add(sha)) { tracksSkipped++; return }
                    trackRoot(store, FolderRole.IMPORT)
                    put(Track(newId(), name, folder = listOf(trackDir, sub).filter { it.isNotEmpty() }.joinToString("/"),
                        kind = TrackKind.PLAN, tags = listOf("от: $who"), sha256 = sha, sizeBytes = gpx.length(), stats = stats), gpx)
                    tracks++
                }
                fun gpx(f: File, name: String, base: String, sub: String) {
                    val fav = f.inputStream().buffered().use { GpxReader.readFavorites(it) }
                    val described = fav.groups.associateBy { it.name }
                    points(fav.waypoints) { w -> groupFor(if (w.type.isNullOrBlank()) base else "$base/${w.type}", w.type?.let { described[it] }) }
                    track(f, name, sub)
                }
                files.forEachIndexed { i, f ->
                    progress?.invoke(i, files.size, f.name)
                    // подпапка файла внутри импортируемой папки: «Ladoga2004»
                    val sub = if (src.isDirectory) f.parentFile.relativeTo(src).path.replace(File.separatorChar, '/') else ""
                    val base = listOf(root, sub).filter { it.isNotEmpty() }.joinToString("/")
                    runCatching {
                        when {
                            f.extension.equals("gpx", true) -> gpx(f, f.nameWithoutExtension, base, sub)
                            Kml.canRead(f) -> {
                                val k = Kml.read(f)
                                points(k.points) { w -> groupFor(if (w.type.isNullOrBlank()) base else "$base/${w.type}") }
                                for (l in k.lines) {
                                    val name = l.track.name.ifBlank { f.nameWithoutExtension }
                                    tmp.writeText(OziExplorer.toGpx(l.track.copy(name = name), "Rumb (KML)"))
                                    track(tmp, name, listOf(sub, l.folder).filter { it.isNotEmpty() }.joinToString("/"))
                                }
                            }
                            GpsBabel.canRead(f) -> {
                                GpsBabel.toGpx(f, tmp)
                                // точки — в группу по имени файла, как у .wpt
                                gpx(tmp, f.nameWithoutExtension, "$base/${f.nameWithoutExtension}", sub)
                            }
                            OziExplorer.isPlt(f) -> {
                                val t = OziExplorer.readPlt(f)
                                if (t.points > 0) {
                                    tmp.writeText(OziExplorer.toGpx(t))
                                    // имя файла понятнее имени внутри («ACTIVE LOG», дата)
                                    track(tmp, f.nameWithoutExtension, sub)
                                }
                            }
                            OziExplorer.isWpt(f) -> {
                                val g = "$base/${f.nameWithoutExtension}"
                                points(OziExplorer.readWpt(f)) { groupFor(g) }
                            }
                            else -> unsupported += f.relativeTo(if (src.isDirectory) src else f.parentFile).path
                        }
                    }.onFailure { unsupported += "${f.name}: ${it.message}" }
                }
                progress?.invoke(files.size, files.size, "")
            }
        } finally { tmp.delete() }
        osmand.model.log.Log.i("import", "файлы друга: файлов ${files.size}, точек +$added (повторов $skipped), групп +$groups, треков +$tracks (повторов $tracksSkipped), не прочитано ${unsupported.size}")
        unsupported.take(10).forEach { osmand.model.log.Log.w("import", "не прочитан: $it") }
        return FriendImportReport(added, skipped, groups, tracks, tracksSkipped, unsupported)
    }
}
