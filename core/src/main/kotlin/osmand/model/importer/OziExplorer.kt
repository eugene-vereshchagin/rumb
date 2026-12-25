package osmand.model.importer

import osmand.model.gpx.GpxWaypoint
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Файлы OziExplorer: трек `.plt` и путевые точки `.wpt` — текст через запятую, старые
 * (2000-е) обычно в cp1251. Даты — дни от 30.12.1899 с долей дня (как в Delphi и Excel),
 * считаем их UTC. Высота — в футах, −777 — нет высоты.
 */
object OziExplorer {
    data class TrackPoint(val lat: Double, val lon: Double, val ele: Double?, val time: Instant?)
    data class Track(val name: String, val segments: List<List<TrackPoint>>) {
        val points: Int get() = segments.sumOf { it.size }
    }

    private const val FEET = 0.3048
    private const val NO_ALT = -777.0
    private val EPOCH_1899 = Instant.parse("1899-12-30T00:00:00Z")

    /** Текст файла: UTF-8, если он корректен, иначе cp1251. */
    fun readText(f: File): String {
        val bytes = f.readBytes()
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1251"))
        }.removePrefix("\uFEFF")
    }

    fun isPlt(f: File) = f.extension.equals("plt", true)
    fun isWpt(f: File) = f.extension.equals("wpt", true)

    private fun date(s: String?): Instant? {
        val d = s?.trim()?.toDoubleOrNull() ?: return null
        if (d < 1.0) return null      // пусто или «0» — даты нет
        return EPOCH_1899.plusSeconds(Math.round(d * 86_400.0))   // доля дня — до секунды
    }

    private fun alt(s: String?): Double? {
        val a = s?.trim()?.toDoubleOrNull() ?: return null
        return if (a <= NO_ALT + 0.5) null else a * FEET
    }

    private fun coord(s: String?, max: Double): Double? = s?.trim()?.toDoubleOrNull()?.takeIf { !it.isNaN() && kotlin.math.abs(it) <= max }

    /**
     * Трек `.plt`: 6 строк заголовка (в 5-й — имя трека), дальше «широта, долгота, начало
     * отрезка (1), высота, дата, …». Пустые и испорченные строки пропускаются.
     */
    fun readPlt(f: File): Track {
        val lines = readText(f).lines()
        require(lines.firstOrNull()?.startsWith("OziExplorer Track Point File", true) == true) { "не трек OziExplorer: ${f.name}" }
        val name = lines.getOrNull(4)?.split(',')?.getOrNull(3)?.trim()?.ifEmpty { null } ?: f.nameWithoutExtension
        val segments = ArrayList<MutableList<TrackPoint>>()
        for (line in lines.drop(6)) {
            val c = line.split(',')
            val lat = coord(c.getOrNull(0), 90.0) ?: continue
            val lon = coord(c.getOrNull(1), 180.0) ?: continue
            if (lat == 0.0 && lon == 0.0) continue
            if (segments.isEmpty() || c.getOrNull(2)?.trim() == "1") segments.add(ArrayList())
            segments.last().add(TrackPoint(lat, lon, alt(c.getOrNull(3)), date(c.getOrNull(4))))
        }
        return Track(name, segments.filter { it.isNotEmpty() })
    }

    /**
     * Путевые точки `.wpt`: 4 строки заголовка, дальше «номер, имя, широта, долгота, дата,
     * значок, …, описание (11-е поле), …, высота (15-е)». Запятые в тексте Ozi пишет байтом 209:
     * в cp1251 это буква «С», поэтому заменяется только латинская «Ñ» (файл в UTF-8 или latin-1).
     */
    fun readWpt(f: File): List<GpxWaypoint> {
        val lines = readText(f).lines()
        require(lines.firstOrNull()?.startsWith("OziExplorer Waypoint File", true) == true) { "не точки OziExplorer: ${f.name}" }
        fun text(s: String?) = s?.replace('\u00D1', ',')?.trim()?.ifEmpty { null }
        return lines.drop(4).mapNotNull { line ->
            val c = line.split(',')
            val lat = coord(c.getOrNull(2), 90.0) ?: return@mapNotNull null
            val lon = coord(c.getOrNull(3), 180.0) ?: return@mapNotNull null
            GpxWaypoint(
                lat = lat, lon = lon, ele = alt(c.getOrNull(14)), time = date(c.getOrNull(4))?.toString(),
                name = text(c.getOrNull(1)) ?: "", desc = text(c.getOrNull(10)),
            )
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private val ISO = DateTimeFormatter.ISO_INSTANT

    /** Трек — в GPX 1.1 (UTF-8). */
    fun toGpx(t: Track, creator: String = "Rumb (OziExplorer .plt)"): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"").append(creator).append("\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        append("  <trk>\n    <name>").append(esc(t.name)).append("</name>\n")
        for (seg in t.segments) {
            append("    <trkseg>\n")
            for (p in seg) {
                append("      <trkpt lat=\"").append(String.format(Locale.ROOT, "%.7f", p.lat))
                    .append("\" lon=\"").append(String.format(Locale.ROOT, "%.7f", p.lon)).append('"')
                if (p.ele == null && p.time == null) { append("/>\n"); continue }
                append('>')
                p.ele?.let { append("<ele>").append(String.format(Locale.ROOT, "%.1f", it)).append("</ele>") }
                p.time?.let { append("<time>").append(ISO.format(it)).append("</time>") }
                append("</trkpt>\n")
            }
            append("    </trkseg>\n")
        }
        append("  </trk>\n</gpx>\n")
    }
}
