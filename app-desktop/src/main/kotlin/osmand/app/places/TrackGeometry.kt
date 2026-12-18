package osmand.app.places

import osmand.bridge.MercatorMath
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants.START_ELEMENT
import javax.xml.stream.XMLStreamException

/** Отрезки трека в 31-битной сетке, уже упрощённые для показа. */
class TrackShape(val segments: List<Pair<IntArray, IntArray>>)

/**
 * Геометрия треков для карты: точки из GPX (`trkseg`, а у планов без трека — `rte`),
 * упрощение Дугласа — Пекера до ~3 м (трек на 314 тыс. точек — несколько тысяч) и кэш
 * на диске по SHA-256 содержимого.
 */
class TrackGeometry(private val cacheDir: File) {
    private val factory = XMLInputFactory.newInstance().apply {
        setProperty(XMLInputFactory.SUPPORT_DTD, false)
        setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
    }

    fun load(gpx: File, sha256: String): TrackShape {
        val cache = File(cacheDir, "$sha256.v1")
        if (cache.isFile) runCatching { return read(cache) }
        val shape = gpx.inputStream().buffered().use { parse(it) }
        runCatching {
            cacheDir.mkdirs()
            val tmp = File(cacheDir, cache.name + ".tmp")
            DataOutputStream(tmp.outputStream().buffered()).use { out ->
                out.writeInt(shape.segments.size)
                for ((xs, ys) in shape.segments) {
                    out.writeInt(xs.size)
                    for (i in xs.indices) { out.writeInt(xs[i]); out.writeInt(ys[i]) }
                }
            }
            tmp.renameTo(cache)
        }
        return shape
    }

    private fun read(f: File): TrackShape = DataInputStream(f.inputStream().buffered()).use { inp ->
        val n = inp.readInt()
        TrackShape(List(n) {
            val m = inp.readInt()
            val xs = IntArray(m); val ys = IntArray(m)
            for (i in 0 until m) { xs[i] = inp.readInt(); ys[i] = inp.readInt() }
            xs to ys
        })
    }

    private fun parse(input: InputStream): TrackShape {
        val trk = ArrayList<Pair<IntArray, IntArray>>()
        val rte = ArrayList<Pair<IntArray, IntArray>>()
        var xs = IntList(); var ys = IntList()
        var cur: String? = null
        fun flush() {
            if (xs.size >= 2) {
                val s = simplify(xs.toArray(), ys.toArray(), TOLERANCE)
                if (cur == "trkseg") trk += s else rte += s
            }
            xs = IntList(); ys = IntList()
        }
        val r = factory.createXMLStreamReader(input, "UTF-8")
        try {
            while (r.hasNext()) {
                val ev = r.next()
                if (ev == START_ELEMENT) when (r.localName) {
                    "trkseg", "rte" -> { flush(); cur = r.localName }
                    "trkpt", "rtept" -> {
                        val lat = r.getAttributeValue(null, "lat")?.toDoubleOrNull()
                        val lon = r.getAttributeValue(null, "lon")?.toDoubleOrNull()
                        if (lat != null && lon != null) { xs.add(MercatorMath.x31(lon)); ys.add(MercatorMath.y31(lat)) }
                    }
                } else if (ev == javax.xml.stream.XMLStreamConstants.END_ELEMENT && r.localName in setOf("trkseg", "rte")) flush()
            }
        } catch (_: XMLStreamException) {
            // битый хвост (бывает у записей OsmAnd) — берём прочитанное
        } finally {
            flush()
            r.close()
        }
        return TrackShape(trk.ifEmpty { rte })
    }

    private class IntList {
        var a = IntArray(1024); var size = 0
        fun add(v: Int) { if (size == a.size) a = a.copyOf(size * 2); a[size++] = v }
        fun toArray() = a.copyOf(size)
    }

    companion object {
        /** Допуск упрощения: ~3 м (единица сетки на экваторе ≈ 1,9 см). */
        const val TOLERANCE = 160.0

        /** Дуглас — Пекер без рекурсии. */
        fun simplify(xs: IntArray, ys: IntArray, tol: Double): Pair<IntArray, IntArray> {
            val n = xs.size
            if (n <= 2) return xs to ys
            val keep = BooleanArray(n)
            keep[0] = true; keep[n - 1] = true
            val stack = ArrayDeque<Long>()
            stack.addLast((0L shl 32) or (n - 1).toLong())
            val tol2 = tol * tol
            while (stack.isNotEmpty()) {
                val v = stack.removeLast()
                val a = (v ushr 32).toInt(); val b = (v and 0xFFFFFFFFL).toInt()
                if (b - a < 2) continue
                val ax = xs[a].toDouble(); val ay = ys[a].toDouble()
                val dx = xs[b] - ax; val dy = ys[b] - ay
                val len2 = dx * dx + dy * dy
                var best = -1.0; var bi = -1
                for (i in a + 1 until b) {
                    val px = xs[i] - ax; val py = ys[i] - ay
                    val d2 = if (len2 == 0.0) px * px + py * py else {
                        val c = px * dy - py * dx
                        c * c / len2
                    }
                    if (d2 > best) { best = d2; bi = i }
                }
                if (best > tol2) {
                    keep[bi] = true
                    stack.addLast((a.toLong() shl 32) or bi.toLong())
                    stack.addLast((bi.toLong() shl 32) or b.toLong())
                }
            }
            val m = keep.count { it }
            val rx = IntArray(m); val ry = IntArray(m)
            var j = 0
            for (i in 0 until n) if (keep[i]) { rx[j] = xs[i]; ry[j] = ys[i]; j++ }
            return rx to ry
        }
    }
}
