package osmand.model.gpx

import osmand.model.TrackStats
import java.io.InputStream
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants.CHARACTERS
import javax.xml.stream.XMLStreamConstants.CDATA
import javax.xml.stream.XMLStreamConstants.END_ELEMENT
import javax.xml.stream.XMLStreamConstants.START_ELEMENT
import javax.xml.stream.XMLStreamReader
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Путевая точка GPX как есть: стандартные поля и расширения OsmAnd (`osmand:имя` без префикса). */
data class GpxWaypoint(
    val lat: Double,
    val lon: Double,
    val ele: Double? = null,
    val time: String? = null,
    val name: String = "",
    val desc: String? = null,
    val type: String? = null,
    val extensions: Map<String, String> = emptyMap(),
)

/** Группа из `<osmand:points_groups>` файла избранного. */
data class GpxPointsGroup(
    val name: String,
    val color: String? = null,
    val icon: String? = null,
    val background: String? = null,
    val pinned: Boolean = false,
    val hidden: Boolean = false,
)

data class GpxFavorites(val name: String?, val waypoints: List<GpxWaypoint>, val groups: List<GpxPointsGroup>)

/**
 * Чтение GPX потоком (StAX): файлы треков бывают до 70 МБ, в память целиком не берём.
 * Только то, что нужно модели; сам файл трека хранится без изменений.
 */
object GpxReader {
    private val factory: XMLInputFactory = XMLInputFactory.newInstance().apply {
        setProperty(XMLInputFactory.SUPPORT_DTD, false)
        setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
        setProperty(XMLInputFactory.IS_COALESCING, true)
    }

    /** Избранное OsmAnd: точки `<wpt>` и описания групп. */
    fun readFavorites(input: InputStream): GpxFavorites {
        val r = factory.createXMLStreamReader(input, "UTF-8")
        var name: String? = null
        val wpts = ArrayList<GpxWaypoint>()
        val groups = ArrayList<GpxPointsGroup>()
        var inMetadata = false
        var inGroups = false
        try {
            while (r.hasNext()) {
                when (r.next()) {
                    START_ELEMENT -> when (r.localName) {
                        "metadata" -> inMetadata = true
                        "name" -> if (inMetadata) name = r.elementText
                        "wpt" -> wpts += readWaypoint(r)
                        "points_groups" -> inGroups = true
                        "group" -> if (inGroups) {
                            val a = attrs(r)
                            a["name"]?.let { n ->
                                groups += GpxPointsGroup(
                                    name = n, color = a["color"], icon = a["icon"], background = a["background"],
                                    pinned = a["pinned"] == "true", hidden = a["hidden"] == "true",
                                )
                            }
                        }
                    }
                    END_ELEMENT -> when (r.localName) {
                        "metadata" -> inMetadata = false
                        "points_groups" -> inGroups = false
                    }
                }
            }
        } finally {
            r.close()
        }
        return GpxFavorites(name, wpts, groups)
    }

    /** Сводка по треку: точки, длина, время, рамка; заодно путевые точки трека. */
    fun readTrackStats(input: InputStream): TrackStats {
        val r = factory.createXMLStreamReader(input, "UTF-8")
        var points = 0
        var segments = 0
        var waypoints = 0
        var routePoints = 0
        var length = 0.0
        var start: String? = null
        var end: String? = null
        var minLat = 90.0
        var minLon = 180.0
        var maxLat = -90.0
        var maxLon = -180.0
        var prevLat = Double.NaN
        var prevLon = Double.NaN
        var inTrkpt = false
        var damaged = false
        fun box(lat: Double, lon: Double) {
            minLat = min(minLat, lat); maxLat = max(maxLat, lat)
            minLon = min(minLon, lon); maxLon = max(maxLon, lon)
        }
        try {
            while (r.hasNext()) {
                when (r.next()) {
                    START_ELEMENT -> when (r.localName) {
                        "trkseg" -> { segments++; prevLat = Double.NaN }
                        "trkpt" -> {
                            val lat = r.getAttributeValue(null, "lat")?.toDoubleOrNull()
                            val lon = r.getAttributeValue(null, "lon")?.toDoubleOrNull()
                            if (lat != null && lon != null) {
                                points++
                                box(lat, lon)
                                if (!prevLat.isNaN()) length += distanceMeters(prevLat, prevLon, lat, lon)
                                prevLat = lat; prevLon = lon
                            }
                            inTrkpt = true
                        }
                        "time" -> if (inTrkpt) {
                            val t = r.elementText.trim()
                            if (start == null) start = t
                            end = t
                        }
                        "wpt" -> {
                            waypoints++
                            val lat = r.getAttributeValue(null, "lat")?.toDoubleOrNull()
                            val lon = r.getAttributeValue(null, "lon")?.toDoubleOrNull()
                            if (lat != null && lon != null) box(lat, lon)
                        }
                        "rtept" -> {
                            routePoints++
                            val lat = r.getAttributeValue(null, "lat")?.toDoubleOrNull()
                            val lon = r.getAttributeValue(null, "lon")?.toDoubleOrNull()
                            if (lat != null && lon != null) {
                                box(lat, lon)
                                // Длина плана по маршруту, если в нём нет трека
                                if (points == 0) {
                                    if (!prevLat.isNaN()) length += distanceMeters(prevLat, prevLon, lat, lon)
                                    prevLat = lat; prevLon = lon
                                }
                            }
                        }
                    }
                    END_ELEMENT -> if (r.localName == "trkpt") inTrkpt = false
                }
            }
        } catch (e: javax.xml.stream.XMLStreamException) {
            // Битый хвост файла (бывает у OsmAnd: лишний «</gpx>» посреди записи) — сводка по прочитанному
            damaged = true
        } finally {
            r.close()
        }
        val hasBox = minLat <= maxLat
        return TrackStats(
            points = points, segments = segments, waypoints = waypoints, routePoints = routePoints,
            lengthMeters = length, start = start, end = end,
            minLat = minLat.takeIf { hasBox }, minLon = minLon.takeIf { hasBox },
            maxLat = maxLat.takeIf { hasBox }, maxLon = maxLon.takeIf { hasBox },
            damaged = damaged,
        )
    }

    /**
     * Точки записи трека подряд (все сегменты одной цепочкой): широта, долгота и время
     * (мс от эпохи, [TrackTimeline.NO_TIME] — нет). Битый хвост — сколько прочиталось.
     * [routeFallback] — если точек трека нет, взять точки маршрута (rtept; план без trk).
     */
    fun readTimeline(input: InputStream, routeFallback: Boolean = false): TrackTimeline {
        val r = factory.createXMLStreamReader(input, "UTF-8")
        val lat = DoubleList(); val lon = DoubleList(); val time = LongList()
        val rLat = DoubleList(); val rLon = DoubleList()
        var inTrkpt = false
        try {
            while (r.hasNext()) {
                when (r.next()) {
                    START_ELEMENT -> when (r.localName) {
                        "trkpt" -> {
                            val la = r.getAttributeValue(null, "lat")?.toDoubleOrNull()
                            val lo = r.getAttributeValue(null, "lon")?.toDoubleOrNull()
                            inTrkpt = la != null && lo != null
                            if (inTrkpt) { lat.add(la!!); lon.add(lo!!); time.add(TrackTimeline.NO_TIME) }
                        }
                        "rtept" -> if (routeFallback) {
                            val la = r.getAttributeValue(null, "lat")?.toDoubleOrNull()
                            val lo = r.getAttributeValue(null, "lon")?.toDoubleOrNull()
                            if (la != null && lo != null) { rLat.add(la); rLon.add(lo) }
                        }
                        "time" -> if (inTrkpt) {
                            val t = runCatching { java.time.Instant.parse(r.elementText.trim()).toEpochMilli() }.getOrNull()
                            if (t != null) time.set(time.size - 1, t)
                        }
                    }
                    END_ELEMENT -> if (r.localName == "trkpt") inTrkpt = false
                }
            }
        } catch (e: javax.xml.stream.XMLStreamException) {
            // битый хвост — что прочиталось
        } finally {
            r.close()
        }
        if (lat.size == 0 && rLat.size > 0) return TrackTimeline(rLat.toArray(), rLon.toArray(), LongArray(rLat.size) { TrackTimeline.NO_TIME })
        return TrackTimeline(lat.toArray(), lon.toArray(), time.toArray())
    }

    private class DoubleList {
        var a = DoubleArray(1024); var size = 0
        fun add(v: Double) { if (size == a.size) a = a.copyOf(size * 2); a[size++] = v }
        fun toArray() = a.copyOf(size)
    }

    private class LongList {
        var a = LongArray(1024); var size = 0
        fun add(v: Long) { if (size == a.size) a = a.copyOf(size * 2); a[size++] = v }
        fun set(i: Int, v: Long) { a[i] = v }
        fun toArray() = a.copyOf(size)
    }

    private fun readWaypoint(r: XMLStreamReader): GpxWaypoint {
        val lat = r.getAttributeValue(null, "lat").toDouble()
        val lon = r.getAttributeValue(null, "lon").toDouble()
        var ele: Double? = null
        var time: String? = null
        var name = ""
        var desc: String? = null
        var type: String? = null
        val ext = LinkedHashMap<String, String>()
        var inExt = false
        while (r.hasNext()) {
            when (r.next()) {
                START_ELEMENT -> if (inExt) {
                    val key = r.localName
                    val text = readTextOrSkip(r)
                    if (text != null) ext[key] = text
                } else when (r.localName) {
                    "ele" -> ele = r.elementText.trim().toDoubleOrNull()
                    "time" -> time = r.elementText.trim()
                    "name" -> name = r.elementText
                    "desc" -> desc = r.elementText
                    "type" -> type = r.elementText
                    "extensions" -> inExt = true
                    else -> skip(r)
                }
                END_ELEMENT -> when (r.localName) {
                    "extensions" -> inExt = false
                    "wpt" -> return GpxWaypoint(lat, lon, ele, time, name, desc, type, ext)
                }
            }
        }
        return GpxWaypoint(lat, lon, ele, time, name, desc, type, ext)
    }

    /** Текст простого элемента; у составного (с вложенными элементами) — null, элемент пропущен. */
    private fun readTextOrSkip(r: XMLStreamReader): String? {
        val sb = StringBuilder()
        var nested = false
        var depth = 1
        while (r.hasNext() && depth > 0) {
            when (r.next()) {
                START_ELEMENT -> { depth++; nested = true }
                END_ELEMENT -> depth--
                CHARACTERS, CDATA -> if (depth == 1) sb.append(r.text)
            }
        }
        return if (nested) null else sb.toString()
    }

    private fun skip(r: XMLStreamReader) {
        var depth = 1
        while (r.hasNext() && depth > 0) {
            when (r.next()) {
                START_ELEMENT -> depth++
                END_ELEMENT -> depth--
            }
        }
    }

    private fun attrs(r: XMLStreamReader): Map<String, String> =
        (0 until r.attributeCount).associate { r.getAttributeLocalName(it) to r.getAttributeValue(it) }

    /** Расстояние по большому кругу, метры. */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371008.8
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }
}

/** Точки записи трека: параллельные массивы. */
class TrackTimeline(val lat: DoubleArray, val lon: DoubleArray, val time: LongArray) {
    val size get() = lat.size

    companion object {
        const val NO_TIME = Long.MIN_VALUE
    }
}
