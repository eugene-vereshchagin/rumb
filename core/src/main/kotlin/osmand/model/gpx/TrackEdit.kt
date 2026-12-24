package osmand.model.gpx

import java.io.File

/**
 * Правка трека: часть, разрез, склейка, опорные точки для привязки к дорогам. Исходный трек не
 * трогаем — результат пишется новым файлом ([write]).
 */
object TrackEdit {
    /** Точки [from]..[to] включительно (сегменты сохраняются). */
    fun slice(p: TrackProfile, from: Int, to: Int): TrackProfile {
        val a = from.coerceIn(0, p.size - 1); val b = to.coerceIn(a, p.size - 1)
        val segs = (listOf(0) + p.segStart.filter { it in (a + 1)..b }.map { it - a }).distinct()
        return TrackProfile(p.lat.copyOfRange(a, b + 1), p.lon.copyOfRange(a, b + 1), p.ele.copyOfRange(a, b + 1),
            p.time.copyOfRange(a, b + 1), segs.toIntArray())
    }

    /** Разрез в точке [at]: она — конец первой части и начало второй. */
    fun split(p: TrackProfile, at: Int): Pair<TrackProfile, TrackProfile> = slice(p, 0, at) to slice(p, at, p.size - 1)

    /** [b] после [a]; если конец [a] и начало [b] дальше [gapM] м — второй трек отдельным сегментом. */
    fun join(a: TrackProfile, b: TrackProfile, gapM: Double = 50.0): TrackProfile {
        if (a.size == 0) return b
        if (b.size == 0) return a
        val near = GpxReader.distanceMeters(a.lat[a.size - 1], a.lon[a.size - 1], b.lat[0], b.lon[0]) <= gapM
        val segs = a.segStart.toList() + (if (near) b.segStart.filter { it > 0 } else b.segStart.toList()).map { it + a.size }
        return TrackProfile(a.lat + b.lat, a.lon + b.lon, a.ele + b.ele, a.time + b.time, segs.distinct().toIntArray())
    }

    /** Опорные точки для привязки к дорогам: примерно через [stepM] м, не больше [max]; концы — всегда. */
    fun sample(p: TrackProfile, stepM: Double, max: Int): List<Pair<Double, Double>> {
        if (p.size == 0) return emptyList()
        val step = maxOf(stepM, p.length / (max - 1).coerceAtLeast(1))
        val out = ArrayList<Pair<Double, Double>>()
        var next = 0.0
        for (i in 0 until p.size) if (p.dist[i] >= next) { out += p.lat[i] to p.lon[i]; next = p.dist[i] + step }
        val last = p.lat[p.size - 1] to p.lon[p.size - 1]
        if (out.last() != last) { if (out.size >= max) out[out.size - 1] = last else out += last }
        return out
    }

    /** Тот же путь обратно. Времени нет: оно пошло бы вспять. */
    fun reverse(p: TrackProfile): TrackProfile {
        val n = p.size
        val segs = listOf(0) + p.segStart.filter { it > 0 }.map { n - it }.sorted()
        return TrackProfile(p.lat.reversedArray(), p.lon.reversedArray(), p.ele.reversedArray(), LongArray(n) { TrackTimeline.NO_TIME }, segs.distinct().toIntArray())
    }

    /** Высоты [heights] вместо записанных; где высоты нет (null) — остаётся прежняя. */
    fun withHeights(p: TrackProfile, heights: List<Float?>): TrackProfile =
        TrackProfile(p.lat, p.lon, DoubleArray(p.size) { heights.getOrNull(it)?.takeIf { h -> !h.isNaN() }?.toDouble() ?: p.ele[it] }, p.time, p.segStart)

    /** Отрезок пути: от и до (м от начала), набор и сброс, время (мс; null — нет). */
    data class Interval(val from: Double, val to: Double, val up: Double, val down: Double, val timeMs: Long?)

    /** Разбивка трека на отрезки по [stepM] м; последний — какой остался. */
    fun intervals(p: TrackProfile, stepM: Double): List<Interval> {
        if (p.size < 2 || stepM <= 0) return emptyList()
        val out = ArrayList<Interval>()
        var a = 0
        while (a < p.size - 1) {
            val end = (out.size + 1) * stepM
            var b = a + 1
            while (b < p.size - 1 && p.dist[b] < end) b++
            val (up, down) = slice(p, a, b).climbDescent()
            val t = if (p.time[a] != TrackTimeline.NO_TIME && p.time[b] != TrackTimeline.NO_TIME && p.time[b] > p.time[a]) p.time[b] - p.time[a] else null
            out += Interval(p.dist[a], p.dist[b], up, down, t)
            a = b
        }
        return out
    }

    /** Трек в GPX: сегменты, высоты, время (если есть). */
    fun write(name: String, p: TrackProfile, out: File) {
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        val starts = p.segStart.toHashSet()
        out.bufferedWriter().use { w ->
            w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            w.write("<gpx version=\"1.1\" creator=\"Rumb\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
            w.write("  <metadata><name>${esc(name)}</name></metadata>\n")
            w.write("  <trk>\n    <name>${esc(name)}</name>\n    <trkseg>\n")
            for (i in 0 until p.size) {
                if (i > 0 && i in starts) w.write("    </trkseg>\n    <trkseg>\n")
                w.write("      <trkpt lat=\"%.7f\" lon=\"%.7f\">".format(java.util.Locale.ROOT, p.lat[i], p.lon[i]))
                if (!p.ele[i].isNaN()) w.write("<ele>%.1f</ele>".format(java.util.Locale.ROOT, p.ele[i]))
                if (p.time[i] != TrackTimeline.NO_TIME) w.write("<time>${java.time.Instant.ofEpochMilli(p.time[i])}</time>")
                w.write("</trkpt>\n")
            }
            w.write("    </trkseg>\n  </trk>\n</gpx>\n")
        }
    }
}
