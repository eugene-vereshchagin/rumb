package osmand.model.importer

import osmand.model.gpx.GpxWaypoint
import osmand.model.gpx.XmlReader
import osmand.model.gpx.XmlReader.Companion.CHARACTERS
import osmand.model.gpx.XmlReader.Companion.END_ELEMENT
import osmand.model.gpx.XmlReader.Companion.START_ELEMENT
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.time.OffsetDateTime
import java.util.zip.ZipInputStream

/**
 * KML и KMZ (Google Earth, «Мои карты», Organic Maps, SAS.Planet): точки, линии, записанные треки (`gx:Track`) и внешние
 * границы многоугольников — линиями. Папки KML — в [GpxWaypoint.type] точки и [Line.folder]. Оформление и картинки
 * не читаем, по ссылкам (`NetworkLink`) не ходим.
 */
object Kml {
    data class Line(val track: OziExplorer.Track, val folder: String)
    data class Data(val points: List<GpxWaypoint>, val lines: List<Line>)

    fun canRead(f: File) = f.extension.lowercase().let { it == "kml" || it == "kmz" }

    /** Ничего полезного внутри — исключение с объяснением. */
    fun read(f: File): Data = f.inputStream().buffered().use { s ->
        if (!f.extension.equals("kmz", true)) return@use parse(s)
        // главный — первый .kml архива; имена в старых архивах бывают не в UTF-8
        val zip = ZipInputStream(s, Charsets.ISO_8859_1)
        generateSequence { zip.nextEntry }.firstOrNull { !it.isDirectory && it.name.endsWith(".kml", true) } ?: error("в архиве нет файла .kml")
        parse(zip)
    }

    private class Placemark {
        var name = ""; var desc: String? = null; var time: String? = null
        val points = ArrayList<OziExplorer.TrackPoint>()
        val segments = ArrayList<List<OziExplorer.TrackPoint>>()
    }

    fun parse(input: InputStream): Data {
        val points = ArrayList<GpxWaypoint>(); val lines = ArrayList<Line>()
        val path = ArrayList<String>()
        val folders = ArrayList<String>()
        var links = false
        var pm: Placemark? = null
        val whens = ArrayList<Instant?>(); val coords = ArrayList<OziExplorer.TrackPoint?>()
        XmlReader(input).use { r ->
            while (r.hasNext()) when (r.next()) {
                START_ELEMENT -> {
                    val tag = r.localName; val parent = path.lastOrNull(); val p = pm
                    when {
                        tag == "name" && parent == "Folder" -> folders[folders.size - 1] = text(r).trim()
                        p != null && tag == "name" && parent == "Placemark" -> p.name = text(r).trim()
                        p != null && tag == "description" && parent == "Placemark" -> p.desc = plain(text(r))
                        p != null && tag == "when" && parent == "Track" -> whens += instant(text(r))
                        p != null && tag == "when" -> p.time = instant(text(r))?.toString()
                        p != null && tag == "coord" -> coords += point(text(r).trim().split(Regex("\\s+")))
                        p != null && tag == "coordinates" -> {
                            val c = text(r).replace(Regex("\\s*,\\s*"), ",").trim().split(Regex("\\s+")).mapNotNull { point(it.split(',')) }
                            if (parent == "Point") c.firstOrNull()?.let { p.points += it } else if ("innerBoundaryIs" !in path) p.segments += c
                        }
                        else -> {
                            when (tag) {
                                "Folder" -> folders += ""
                                "Placemark" -> pm = Placemark()
                                "Track" -> { whens.clear(); coords.clear() }
                                "NetworkLink" -> links = true
                            }
                            path += tag
                        }
                    }
                }
                END_ELEMENT -> when (path.removeLastOrNull()) {
                    "Folder" -> folders.removeLast()
                    "Track" -> pm?.let { it.segments += coords.mapIndexedNotNull { i, c -> c?.copy(time = whens.getOrNull(i)) } }
                    "Placemark" -> pm?.let { p ->
                        val folder = folders.filter { it.isNotEmpty() }.joinToString("/")
                        // высота 0 у точек и линий KML значит «на земле», а не уровень моря
                        p.points.mapTo(points) { GpxWaypoint(it.lat, it.lon, it.ele?.takeIf { e -> e != 0.0 }, p.time, p.name, p.desc, folder.ifEmpty { null }) }
                        val flat = p.segments.all { s -> s.all { (it.ele ?: 0.0) == 0.0 } }
                        val segs = p.segments.filter { it.size > 1 }.map { s -> if (flat) s.map { it.copy(ele = null) } else s }
                        if (segs.isNotEmpty()) lines += Line(OziExplorer.Track(p.name, segs), folder)
                        pm = null
                    }
                }
            }
        }
        if (points.isEmpty() && lines.isEmpty()) error(if (links) "в файле только ссылка на данные в интернете" else "нет ни точек, ни линий")
        return Data(points, lines)
    }

    private fun point(c: List<String>): OziExplorer.TrackPoint? {
        val lon = c.getOrNull(0)?.toDoubleOrNull()?.takeIf { it in -180.0..180.0 } ?: return null
        val lat = c.getOrNull(1)?.toDoubleOrNull()?.takeIf { it in -90.0..90.0 } ?: return null
        return OziExplorer.TrackPoint(lat, lon, c.getOrNull(2)?.toDoubleOrNull()?.takeIf { it.isFinite() }, null)
    }

    /** Время с точностью до дня и грубее («2008», «2008-06») не берём. */
    private fun instant(s: String): Instant? = s.trim().let { v -> runCatching { OffsetDateTime.parse(v).toInstant() }.getOrNull() }

    /** Весь текст элемента, даже если внутри разметка; после вызова стоим на его конце. */
    private fun text(r: XmlReader): String = buildString {
        var depth = 1
        while (depth > 0 && r.hasNext()) when (r.next()) {
            START_ELEMENT -> { depth++; if (r.localName.equals("br", true)) append('\n') }
            END_ELEMENT -> depth--
            CHARACTERS -> append(r.text)
        }
    }

    /** Описание из HTML — простым текстом; адреса ссылок и картинок остаются. */
    internal fun plain(s: String): String {
        if (!Regex("<[a-zA-Z/!][^>]*>").containsMatchIn(s)) return s.trim()
        return s.replace(Regex("(?is)<(script|style)\\b.*?</\\1>"), "")
            .replace(Regex("(?is)<img\\b[^>]*?src\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>"), "\n$1\n")
            .replace(Regex("(?is)<a\\b[^>]*?href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>")) { m ->
                val (url, label) = m.destructured
                if (label.isBlank() || label.trim() == url) url else "$label ($url)"
            }
            .replace(Regex("(?i)<br\\s*/?>|</(p|div|tr|li|h\\d)>"), "\n").replace(Regex("(?i)</t[dh]>"), " ").replace(Regex("<[a-zA-Z/!][^>]*>"), "")
            .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
            .lines().joinToString("\n") { it.trim() }.replace(Regex("\n{3,}"), "\n\n").trim()
    }
}
