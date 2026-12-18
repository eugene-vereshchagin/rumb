package osmand.model.gpx

import java.io.File
import java.io.InputStream
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants

/**
 * План маршрута в GPX: линия по дорогам (trk), точки, через которые строили (rte), и
 * профиль (type трека) — чтобы план можно было открыть и править дальше.
 */
data class RoutePlanGpx(
    val name: String,
    val profile: String,
    /** Точки маршрута, через которые строили: (широта, долгота). */
    val points: List<Pair<Double, Double>>,
    /** Линия по дорогам: участки между точками маршрута, каждый — широты, долготы, высоты (или null). */
    val legs: List<Triple<DoubleArray, DoubleArray, DoubleArray?>>,
)

object GpxWriter {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun f(v: Double) = "%.7f".format(java.util.Locale.ROOT, v)

    fun writePlan(plan: RoutePlanGpx, out: File) {
        out.bufferedWriter().use { w ->
            w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            w.write("<gpx version=\"1.1\" creator=\"Rumb\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
            w.write("  <metadata><name>${esc(plan.name)}</name></metadata>\n")
            w.write("  <trk>\n    <name>${esc(plan.name)}</name>\n    <type>${esc(plan.profile)}</type>\n    <trkseg>\n")
            var last: Pair<Double, Double>? = null
            for ((lats, lons, eles) in plan.legs) for (i in lats.indices) {
                val p = lats[i] to lons[i]
                if (p == last) continue
                last = p
                w.write("      <trkpt lat=\"${f(lats[i])}\" lon=\"${f(lons[i])}\">")
                eles?.getOrNull(i)?.let { w.write("<ele>%.1f</ele>".format(java.util.Locale.ROOT, it)) }
                w.write("</trkpt>\n")
            }
            w.write("    </trkseg>\n  </trk>\n")
            w.write("  <rte>\n    <name>${esc(plan.name)}</name>\n    <type>${esc(plan.profile)}</type>\n")
            for ((la, lo) in plan.points) w.write("    <rtept lat=\"${f(la)}\" lon=\"${f(lo)}\"/>\n")
            w.write("  </rte>\n</gpx>\n")
        }
    }

    /** Линия карты (река, тропа): каждый кусок — свой trkseg; rte — концы кусков, чтобы открывалась как план. */
    fun writeLines(name: String, profile: String, segs: List<Pair<DoubleArray, DoubleArray>>, out: File) {
        out.bufferedWriter().use { w ->
            w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            w.write("<gpx version=\"1.1\" creator=\"Rumb\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
            w.write("  <metadata><name>${esc(name)}</name></metadata>\n")
            w.write("  <trk>\n    <name>${esc(name)}</name>\n    <type>${esc(profile)}</type>\n")
            for ((la, lo) in segs) {
                w.write("    <trkseg>\n")
                for (i in la.indices) w.write("      <trkpt lat=\"${f(la[i])}\" lon=\"${f(lo[i])}\"/>\n")
                w.write("    </trkseg>\n")
            }
            w.write("  </trk>\n</gpx>\n")
        }
    }

    /** Точки маршрута и профиль из GPX (rte); нет rte — null. */
    fun readPlanPoints(input: InputStream): Pair<String?, List<Pair<Double, Double>>>? {
        val r = XMLInputFactory.newInstance().apply {
            setProperty(XMLInputFactory.SUPPORT_DTD, false)
            setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
        }.createXMLStreamReader(input)
        val pts = ArrayList<Pair<Double, Double>>()
        var profile: String? = null
        var inRte = false
        var depth = 0
        while (r.hasNext()) {
            when (r.next()) {
                XMLStreamConstants.START_ELEMENT -> {
                    when (r.localName) {
                        "rte" -> { if (pts.isEmpty()) inRte = true; depth = 0 }
                        "rtept" -> if (inRte) {
                            val la = r.getAttributeValue(null, "lat")?.toDoubleOrNull()
                            val lo = r.getAttributeValue(null, "lon")?.toDoubleOrNull()
                            if (la != null && lo != null) pts += la to lo
                        }
                        "type" -> if (inRte && depth == 0) profile = r.elementText.trim()
                    }
                    if (inRte && r.isStartElement && r.localName == "rtept") depth++
                }
                XMLStreamConstants.END_ELEMENT -> when (r.localName) {
                    "rtept" -> if (inRte) depth--
                    "rte" -> if (inRte) inRte = false
                }
            }
        }
        return if (pts.size >= 2) profile to pts else null
    }
}
