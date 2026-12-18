package osmand.model.gpx

import java.io.InputStream
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants.END_ELEMENT
import javax.xml.stream.XMLStreamConstants.START_ELEMENT
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Профиль трека для графиков и раскраски: точки подряд (все сегменты), пройденное от начала,
 * высота (NaN — нет), время (мс, [TrackTimeline.NO_TIME] — нет); [segStart] — номера первых точек
 * сегментов. Уклон и скорость считаются здесь же.
 */
class TrackProfile(
    val lat: DoubleArray,
    val lon: DoubleArray,
    val ele: DoubleArray,
    val time: LongArray,
    val segStart: IntArray,
) {
    val size get() = lat.size

    /** Пройденное от начала, м (разрывы между сегментами не считаются). */
    val dist: DoubleArray = DoubleArray(size).also { d ->
        val starts = segStart.toHashSet()
        for (i in 1 until size) d[i] = d[i - 1] + if (i in starts) 0.0 else GpxReader.distanceMeters(lat[i - 1], lon[i - 1], lat[i], lon[i])
    }

    val length get() = if (size == 0) 0.0 else dist[size - 1]
    val hasEle get() = ele.any { !it.isNaN() }
    val hasTime get() = time.count { it != TrackTimeline.NO_TIME } >= 2

    /** Высота, сглаженная по ~[windowM] м пути (шум GPS и ступеньки файлов высот). */
    fun smoothEle(windowM: Double = 60.0): DoubleArray {
        val out = DoubleArray(size) { Double.NaN }
        var a = 0; var b = 0
        var sum = 0.0; var n = 0
        for (i in 0 until size) {
            while (b < size && dist[b] - dist[i] <= windowM / 2) { if (!ele[b].isNaN()) { sum += ele[b]; n++ }; b++ }
            while (a < i && dist[i] - dist[a] > windowM / 2) { if (!ele[a].isNaN()) { sum -= ele[a]; n-- }; a++ }
            out[i] = if (n > 0) sum / n else Double.NaN
        }
        return out
    }

    /** Уклон, % — по сглаженной высоте на отрезке ~[spanM] м вокруг точки. */
    fun slope(spanM: Double = 100.0): DoubleArray {
        val e = smoothEle()
        val out = DoubleArray(size) { Double.NaN }
        var a = 0; var b = 0
        for (i in 0 until size) {
            while (a < i && dist[i] - dist[a] > spanM / 2) a++
            while (b < size - 1 && dist[b] - dist[i] < spanM / 2) b++
            val dd = dist[b] - dist[a]
            if (dd > 10 && !e[a].isNaN() && !e[b].isNaN()) out[i] = (e[b] - e[a]) / dd * 100
        }
        return out
    }

    /** Скорость, м/с — по времени на ~[spanM] м пути; NaN — нет времени. */
    fun speed(spanM: Double = 60.0): DoubleArray {
        val out = DoubleArray(size) { Double.NaN }
        var a = 0; var b = 0
        for (i in 0 until size) {
            while (a < i && dist[i] - dist[a] > spanM / 2) a++
            while (b < size - 1 && dist[b] - dist[i] < spanM / 2) b++
            val ta = time[a]; val tb = time[b]
            if (ta != TrackTimeline.NO_TIME && tb != TrackTimeline.NO_TIME && tb > ta) out[i] = (dist[b] - dist[a]) / ((tb - ta) / 1000.0)
        }
        return out
    }

    /** Набор и сброс высоты, м (по сглаженной, с порогом [threshold] м против дрожания). */
    fun climbDescent(threshold: Double = 3.0): Pair<Double, Double> {
        val e = smoothEle()
        var up = 0.0; var down = 0.0
        var ref = Double.NaN
        for (v in e) {
            if (v.isNaN()) continue
            if (ref.isNaN()) { ref = v; continue }
            val d = v - ref
            if (d >= threshold) { up += d; ref = v } else if (d <= -threshold) { down -= d; ref = v }
        }
        return up to down
    }

    /** Время в движении, мс (паузы и стоянки медленнее [minSpeed] м/с не считаются). */
    fun movingMs(minSpeed: Double = 0.4): Long {
        var ms = 0L
        val starts = segStart.toHashSet()
        for (i in 1 until size) {
            if (i in starts) continue
            val ta = time[i - 1]; val tb = time[i]
            if (ta == TrackTimeline.NO_TIME || tb == TrackTimeline.NO_TIME || tb <= ta) continue
            val dt = tb - ta
            if ((dist[i] - dist[i - 1]) / (dt / 1000.0) >= minSpeed && dt < 10 * 60_000) ms += dt
        }
        return ms
    }

    fun eleRange(): Pair<Double, Double>? {
        val e = smoothEle().filter { !it.isNaN() }
        return if (e.isEmpty()) null else e.min() to e.max()
    }

    /** Номер точки, ближайшей по пути к [d] м от начала. */
    fun indexAt(d: Double): Int {
        var lo = 0; var hi = size - 1
        while (lo < hi) { val m = (lo + hi) / 2; if (dist[m] < d) lo = m + 1 else hi = m }
        return if (lo > 0 && abs(dist[lo - 1] - d) < abs(dist[lo] - d)) lo - 1 else lo
    }

    /** Копия с высотами [filled] там, где своих нет (из файлов высот). */
    fun withEle(filled: DoubleArray): TrackProfile =
        TrackProfile(lat, lon, DoubleArray(size) { if (ele[it].isNaN()) filled[it] else ele[it] }, time, segStart)

    companion object {
        private val factory = XMLInputFactory.newInstance().apply {
            setProperty(XMLInputFactory.SUPPORT_DTD, false)
            setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
        }

        /** Профиль из GPX: точки трека (trkpt); нет трека — точки маршрута (rtept). Битый хвост — сколько прочиталось. */
        fun read(input: InputStream): TrackProfile {
            val r = factory.createXMLStreamReader(input, "UTF-8")
            val la = ArrayList<Double>(); val lo = ArrayList<Double>(); val el = ArrayList<Double>(); val tm = ArrayList<Long>()
            val segs = ArrayList<Int>()
            val rla = ArrayList<Double>(); val rlo = ArrayList<Double>()
            var inPt = false
            try {
                while (r.hasNext()) {
                    when (r.next()) {
                        START_ELEMENT -> when (r.localName) {
                            "trkseg" -> segs += la.size
                            "trkpt" -> {
                                val a = r.getAttributeValue(null, "lat")?.toDoubleOrNull()
                                val b = r.getAttributeValue(null, "lon")?.toDoubleOrNull()
                                if (a != null && b != null) { la += a; lo += b; el += Double.NaN; tm += TrackTimeline.NO_TIME; inPt = true }
                            }
                            "ele" -> if (inPt) r.elementText.trim().toDoubleOrNull()?.let { el[el.size - 1] = it }
                            "time" -> if (inPt) runCatching { java.time.Instant.parse(r.elementText.trim()).toEpochMilli() }.getOrNull()?.let { tm[tm.size - 1] = it }
                            "rtept" -> {
                                val a = r.getAttributeValue(null, "lat")?.toDoubleOrNull()
                                val b = r.getAttributeValue(null, "lon")?.toDoubleOrNull()
                                if (a != null && b != null) { rla += a; rlo += b }
                            }
                        }
                        END_ELEMENT -> if (r.localName == "trkpt") inPt = false
                    }
                }
            } catch (_: javax.xml.stream.XMLStreamException) {
            } finally { r.close() }
            if (la.isEmpty() && rla.isNotEmpty()) {
                return TrackProfile(rla.toDoubleArray(), rlo.toDoubleArray(), DoubleArray(rla.size) { Double.NaN },
                    LongArray(rla.size) { TrackTimeline.NO_TIME }, intArrayOf(0))
            }
            val starts = segs.filter { it < la.size }.distinct().ifEmpty { listOf(0) }
            return TrackProfile(la.toDoubleArray(), lo.toDoubleArray(), el.toDoubleArray(), tm.toLongArray(), starts.toIntArray())
        }

        /** Цвет по значению [v] в пределах [lo]..[hi]: зелёный → жёлтый → красный (как в OsmAnd). */
        fun gradient(v: Double, lo: Double, hi: Double): Int {
            if (v.isNaN()) return 0xFF9E9E9E.toInt()
            val t = if (hi <= lo) 0.5 else ((v - lo) / (hi - lo)).coerceIn(0.0, 1.0)
            val (r, g) = if (t < 0.5) (t * 2 * 255).toInt() to 200 else 255 to (200 * (1 - (t - 0.5) * 2)).toInt()
            return (0xFF shl 24) or (min(255, max(0, r)) shl 16) or (min(255, max(0, g)) shl 8) or 0x30
        }
    }
}
