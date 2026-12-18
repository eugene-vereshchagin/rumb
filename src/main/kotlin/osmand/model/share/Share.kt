package osmand.model.share

import osmand.model.Group
import osmand.model.Point
import osmand.model.Track
import osmand.model.TrackKind
import osmand.model.gpx.GpxReader
import osmand.model.importer.OsmAndImporter
import osmand.model.newId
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
                (p.background ?: p.status?.osmandBackground ?: g?.background)?.let { ext["background"] = it }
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
                    g.background?.let { w.write(" background=\"${esc(it)}\"") }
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

/** Итог загрузки данных друга. */
data class FriendImportReport(val points: Int, val skipped: Int, val groups: Int, val tracks: Int)

/**
 * Данные друга (GPX: избранное OsmAnd или треки) — в отдельные группы «<друг>/<группа>» с
 * пометкой [Group.from]; треки — планами в папку «Друзья/<друг>». «Был тут?» их не трогает:
 * точки друга — не мои планы, его треки — не мои поездки.
 */
class FriendImport(private val store: DataStore) {
    fun import(file: File, friend: String): FriendImportReport {
        val who = friend.trim().ifEmpty { file.nameWithoutExtension }
        val fav = file.inputStream().buffered().use { GpxReader.readFavorites(it) }
        val stats = file.inputStream().buffered().use { GpxReader.readTrackStats(it) }
        var added = 0; var skipped = 0; var groups = 0; var tracks = 0
        store.change("Данные друга: $who (${file.name})") {
            val byName = store.allGroups.filter { !it.deleted }.associateBy { it.name }.toMutableMap()
            val known = store.allPoints.filter { !it.deleted }.map { OsmAndImporter.pointKey(it.lat, it.lon, it.name, it.time) }.toMutableSet()
            val described = fav.groups.associateBy { it.name }
            fun groupFor(name: String?): Group {
                val full = if (name.isNullOrBlank()) who else "$who/$name"
                byName[full]?.let { return it }
                val d = name?.let { described[it] }
                val g = Group(newId(), full, d?.color, d?.icon, d?.background, from = who)
                put(g); byName[full] = g; groups++
                return g
            }
            for (w in fav.waypoints) {
                val key = OsmAndImporter.pointKey(w.lat, w.lon, w.name, w.time)
                if (!known.add(key)) { skipped++; continue }
                put(OsmAndImporter.toPoint(w, groupFor(w.type).id)); added++
            }
            if (stats.points > 0) {
                val t = Track(newId(), file.nameWithoutExtension, folder = "Друзья/$who", kind = TrackKind.PLAN,
                    tags = listOf("от: $who"), sha256 = OsmAndImporter.sha256(file), sizeBytes = file.length(), stats = stats)
                put(t, file); tracks++
            }
        }
        return FriendImportReport(added, skipped, groups, tracks)
    }
}
