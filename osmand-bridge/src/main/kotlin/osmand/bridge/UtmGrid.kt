package osmand.bridge

import com.jwetherell.openmap.common.LatLonPoint
import com.jwetherell.openmap.common.UTMPoint
import kotlin.math.ceil
import kotlin.math.floor

/** Линии сетки UTM (она же сетка MGRS) в видимой области: широты и долготы точек каждой линии. */
object UtmGrid {
    /**
     * Линии сетки с шагом [stepM] м в прямоугольнике; не больше [maxLines] линий (иначе пусто —
     * шаг слишком мелкий). Границы зон (каждые 6° долготы) — тоже линиями.
     */
    fun lines(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, stepM: Double, maxLines: Int = 160): List<Pair<DoubleArray, DoubleArray>> {
        val lat0 = minLat.coerceIn(-80.0, 84.0); val lat1 = maxLat.coerceIn(-80.0, 84.0)
        if (lat1 <= lat0) return emptyList()
        val out = ArrayList<Pair<DoubleArray, DoubleArray>>()
        val z0 = zoneOf(minLon); val z1 = zoneOf(maxLon)
        for (zone in z0..z1) {
            val zw = -180.0 + (zone - 1) * 6; val ze = zw + 6
            val w = maxOf(minLon, zw); val e = minOf(maxLon, ze)
            if (e <= w) continue
            // граница зоны
            if (zw > minLon) out += doubleArrayOf(lat0, lat1) to doubleArrayOf(zw, zw)
            for (south in listOf(false, true)) {
                val la = if (south) lat0 else maxOf(lat0, 0.0)
                val lb = if (south) minOf(lat1, 0.0) else lat1
                if (lb <= la) continue
                val hemi = if (south) 'S' else 'N'
                // охват в метрах зоны: по углам и серединам краёв
                val pts = listOf(la, (la + lb) / 2, lb).flatMap { y -> listOf(w, (w + e) / 2, e).map { x -> utm(y, x, zone) } }
                val eMin = pts.minOf { it.first }; val eMax = pts.maxOf { it.first }
                val nMin = pts.minOf { it.second }; val nMax = pts.maxOf { it.second }
                val ne = ceil((eMax - eMin) / stepM).toInt(); val nn = ceil((nMax - nMin) / stepM).toInt()
                if (ne + nn + out.size > maxLines) return emptyList()
                // линии постоянного восточного смещения — вдоль севера, и наоборот; точки за пределами зоны отбрасываются
                var x = ceil(eMin / stepM) * stepM
                while (x <= eMax) { line(zone, hemi, x, x, nMin, nMax, w, e, la, lb)?.let { out += it }; x += stepM }
                var y = ceil(nMin / stepM) * stepM
                while (y <= nMax) { line(zone, hemi, eMin, eMax, y, y, w, e, la, lb)?.let { out += it }; y += stepM }
            }
        }
        return out
    }

    private fun zoneOf(lon: Double) = (floor((lon + 180) / 6).toInt() + 1).coerceIn(1, 60)

    private fun utm(lat: Double, lon: Double, zone: Int): Pair<Double, Double> {
        val u = UTMPoint.LLtoUTM(LatLonPoint(lat, lon))
        if (u.zone_number == zone) return u.easting to u.northing
        // точка у края считается в соседней зоне — пересчёт в нужную через ближайшую внутреннюю
        val inside = UTMPoint.LLtoUTM(LatLonPoint(lat, (-180.0 + (zone - 1) * 6 + 3)))
        return (if (lon < -180.0 + (zone - 1) * 6 + 3) 166_000.0 else 834_000.0) to inside.northing
    }

    private fun line(zone: Int, hemi: Char, e0: Double, e1: Double, n0: Double, n1: Double,
                     w: Double, e: Double, la: Double, lb: Double, n: Int = 40): Pair<DoubleArray, DoubleArray>? {
        val lats = ArrayList<Double>(); val lons = ArrayList<Double>()
        for (k in 0..n) {
            val ee = e0 + (e1 - e0) * k / n; val nn = n0 + (n1 - n0) * k / n
            val p = runCatching { UTMPoint(nn, ee, zone, hemi).toLatLonPoint() }.getOrNull() ?: continue
            val lat = p.latitude.toDouble(); val lon = p.longitude.toDouble()
            if (lon < w - 1e-6 || lon > e + 1e-6 || lat < la - 0.5 || lat > lb + 0.5) continue
            lats += lat; lons += lon
        }
        return if (lats.size >= 2) lats.toDoubleArray() to lons.toDoubleArray() else null
    }
}
