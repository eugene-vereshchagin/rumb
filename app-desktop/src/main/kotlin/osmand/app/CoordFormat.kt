package osmand.app

import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Формат координат — как «Формат координат» в OsmAnd (Единицы и форматы). */
enum class CoordFormat(val titleKey: String) {
    DD("navigate_point_format_D"),
    DM("navigate_point_format_DM"),
    DMS("navigate_point_format_DMS"),
    UTM("navigate_point_format_utm"),
    MGRS("navigate_point_format_mgrs"),
    OLC("navigate_point_olc"),
    ;

    /** Широта и долгота строкой в этом формате. */
    fun format(lat: Double, lon: Double): String = when (this) {
        DD -> "%.5f, %.5f".format(Locale.ROOT, lat, lon)
        DM -> "${dm(lat, 'N', 'S')} ${dm(lon, 'E', 'W')}"
        DMS -> "${dms(lat, 'N', 'S')} ${dms(lon, 'E', 'W')}"
        UTM -> Utm.of(lat, lon)?.let { "${it.zone}${it.band} %.0f %.0f".format(Locale.ROOT, it.easting, it.northing) } ?: DD.format(lat, lon)
        MGRS -> Utm.mgrs(lat, lon) ?: DD.format(lat, lon)
        OLC -> Olc.encode(lat, lon)
    }

    companion object {
        private fun dm(v: Double, pos: Char, neg: Char): String {
            val a = abs(v)
            var d = floor(a).toInt()
            var m = (a - d) * 60
            if (m >= 59.9995) { d++; m = 0.0 }
            return "%d°%06.3f′%c".format(Locale.ROOT, d, m, if (v >= 0) pos else neg)
        }

        private fun dms(v: Double, pos: Char, neg: Char): String {
            val a = abs(v)
            var d = floor(a).toInt()
            var m = floor((a - d) * 60).toInt()
            var s = ((a - d) * 60 - m) * 60
            if (s >= 59.95) { s = 0.0; m++ }
            if (m >= 60) { m = 0; d++ }
            return "%d°%02d′%04.1f″%c".format(Locale.ROOT, d, m, s, if (v >= 0) pos else neg)
        }
    }
}

/** UTM и MGRS (эллипсоид WGS 84). Вне 80° ю. ш. — 84° с. ш. UTM не определена: null. */
object Utm {
    data class Point(val zone: Int, val band: Char, val easting: Double, val northing: Double)

    private const val A = 6378137.0
    private const val F = 1 / 298.257223563
    private const val K0 = 0.9996
    private const val BANDS = "CDEFGHJKLMNPQRSTUVWXX"

    fun of(lat: Double, lon: Double): Point? {
        if (lat < -80 || lat > 84) return null
        var zone = floor((lon + 180) / 6).toInt() + 1
        if (zone > 60) zone = 60
        // исключения: Норвегия и Шпицберген
        if (lat >= 56 && lat < 64 && lon >= 3 && lon < 12) zone = 32
        if (lat >= 72) when {
            lon >= 0 && lon < 9 -> zone = 31
            lon >= 9 && lon < 21 -> zone = 33
            lon >= 21 && lon < 33 -> zone = 35
            lon >= 33 && lon < 42 -> zone = 37
        }
        val lon0 = Math.toRadians((zone - 1) * 6 - 180 + 3.0)
        val phi = Math.toRadians(lat)
        val e2 = F * (2 - F)
        val ep2 = e2 / (1 - e2)
        val n = A / sqrt(1 - e2 * sin(phi) * sin(phi))
        val t = tan(phi) * tan(phi)
        val c = ep2 * cos(phi) * cos(phi)
        val a = cos(phi) * (Math.toRadians(lon) - lon0)
        val m = A * ((1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 * e2 * e2 / 256) * phi -
            (3 * e2 / 8 + 3 * e2 * e2 / 32 + 45 * e2 * e2 * e2 / 1024) * sin(2 * phi) +
            (15 * e2 * e2 / 256 + 45 * e2 * e2 * e2 / 1024) * sin(4 * phi) -
            (35 * e2 * e2 * e2 / 3072) * sin(6 * phi))
        val easting = K0 * n * (a + (1 - t + c) * a * a * a / 6 + (5 - 18 * t + t * t + 72 * c - 58 * ep2) * a * a * a * a * a / 120) + 500000.0
        var northing = K0 * (m + n * tan(phi) * (a * a / 2 + (5 - t + 9 * c + 4 * c * c) * a * a * a * a / 24 +
            (61 - 58 * t + t * t + 600 * c - 330 * ep2) * a * a * a * a * a * a / 720))
        if (lat < 0) northing += 10000000.0
        val band = BANDS[((lat + 80) / 8).toInt().coerceIn(0, BANDS.length - 1)]
        return Point(zone, band, easting, northing)
    }

    /** MGRS с точностью 1 м: «38T LM 12345 67890». */
    fun mgrs(lat: Double, lon: Double): String? {
        val p = of(lat, lon) ?: return null
        val set = (p.zone - 1) % 6
        val colLetters = arrayOf("ABCDEFGH", "JKLMNPQR", "STUVWXYZ")[set % 3]
        val rowLetters = "ABCDEFGHJKLMNPQRSTUV"
        val col = colLetters[(floor(p.easting / 100000).toInt() - 1).coerceIn(0, 7)]
        val rowOffset = if (set % 2 == 1) 5 else 0
        val row = rowLetters[((floor(p.northing / 100000).toInt() % 20) + rowOffset) % 20]
        val e = floor(p.easting % 100000).toInt()
        val nn = floor(p.northing % 100000).toInt()
        return "%d%c %c%c %05d %05d".format(Locale.ROOT, p.zone, p.band, col, row, e, nn)
    }
}

/** Open Location Code (plus code), 10 знаков (~14 м). */
object Olc {
    private const val ALPHABET = "23456789CFGHJMPQRVWX"

    /** Целочисленно, как эталонная реализация: 10 знаков = шаг 1/8000°. */
    fun encode(lat: Double, lon: Double): String {
        var la = floor((lat.coerceIn(-90.0, 90.0) + 90) * 8000).toLong().coerceAtMost(180L * 8000 - 1)
        var lo = floor((((lon + 180) % 360 + 360) % 360) * 8000).toLong()
        val pairs = CharArray(10)
        for (i in 4 downTo 0) {
            pairs[i * 2] = ALPHABET[(la % 20).toInt()]
            pairs[i * 2 + 1] = ALPHABET[(lo % 20).toInt()]
            la /= 20
            lo /= 20
        }
        val code = String(pairs)
        return code.substring(0, 8) + "+" + code.substring(8)
    }

    /** Центр области кода (для проверки). */
    fun decodeCenter(code: String): Pair<Double, Double> {
        val c = code.replace("+", "")
        var la = 0.0
        var lo = 0.0
        var res = 20.0
        for (i in 0 until 5) {
            la += ALPHABET.indexOf(c[i * 2]) * res
            lo += ALPHABET.indexOf(c[i * 2 + 1]) * res
            if (i < 4) res /= 20
        }
        return (la + res / 2 - 90) to (lo + res / 2 - 180)
    }
}
