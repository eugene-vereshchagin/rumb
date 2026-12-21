package osmand.model.location

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

/**
 * Местоположение от источника (GPS-приёмник, gpsd, телефон, симуляция).
 * [speed] — м/с, [bearing] — курс в градусах от севера, [accuracy] — м.
 */
data class Fix(
    val lat: Double,
    val lon: Double,
    val time: Long = System.currentTimeMillis(),
    val altitude: Double? = null,
    val speed: Double? = null,
    val bearing: Double? = null,
    val accuracy: Double? = null,
    val satellites: Int? = null,
)

/**
 * Разбор потока NMEA 0183 (USB-приёмники, телефонные «GPS по сети»): RMC — место, время,
 * скорость, курс; GGA — высота, спутники, HDOP. Строки с неверной контрольной суммой
 * пропускаются. Новое место отдаёт [feed] по каждой годной RMC.
 */
class NmeaParser {
    private var altitude: Double? = null
    private var satellites: Int? = null
    private var hdop: Double? = null

    /** Одна строка NMEA; возвращает место, если строка его дала. */
    fun feed(line: String): Fix? {
        val s = line.trim()
        if (!s.startsWith("$") || !checksumOk(s)) return null
        val body = s.substring(1).substringBefore('*')
        val f = body.split(',')
        if (f.isEmpty() || f[0].length < 5) return null
        return when (f[0].substring(2)) {
            "GGA" -> {
                // $GPGGA,hhmmss,lat,N,lon,E,quality,sats,hdop,alt,M,...
                if ((f.getOrNull(6)?.toIntOrNull() ?: 0) > 0) {
                    satellites = f.getOrNull(7)?.toIntOrNull()
                    hdop = f.getOrNull(8)?.toDoubleOrNull()
                    altitude = f.getOrNull(9)?.toDoubleOrNull()
                }
                null
            }
            "RMC" -> {
                // $GPRMC,hhmmss.ss,A,lat,N,lon,E,speed(kn),course,ddmmyy,...
                if (f.getOrNull(2) != "A") return null
                val lat = coord(f.getOrNull(3), f.getOrNull(4)) ?: return null
                val lon = coord(f.getOrNull(5), f.getOrNull(6)) ?: return null
                val speed = f.getOrNull(7)?.toDoubleOrNull()?.times(KNOT)
                val course = f.getOrNull(8)?.toDoubleOrNull()
                Fix(
                    lat, lon,
                    time = time(f.getOrNull(1), f.getOrNull(9)) ?: System.currentTimeMillis(),
                    altitude = altitude, speed = speed,
                    // курс на стоянке — шум
                    bearing = course?.takeIf { (speed ?: 0.0) > 0.5 },
                    accuracy = hdop?.times(UERE), satellites = satellites,
                )
            }
            else -> null
        }
    }

    companion object {
        const val KNOT = 0.514444
        /** Типичная ошибка одного спутника, м: точность ≈ HDOP × UERE. */
        const val UERE = 5.0

        fun checksumOk(s: String): Boolean {
            val star = s.lastIndexOf('*')
            if (star < 0) return true // без суммы — принимаем (так шлют некоторые телефоны)
            val want = s.substring(star + 1).take(2).toIntOrNull(16) ?: return false
            var x = 0
            for (i in 1 until star) x = x xor s[i].code
            return x == want
        }

        /** «4124.8963» + «N» → 41.41494; долгота — «08151.6838» + «W». */
        fun coord(v: String?, hemi: String?): Double? {
            val d = v?.toDoubleOrNull() ?: return null
            val deg = (d / 100).toInt()
            val r = deg + (d - deg * 100) / 60
            return if (hemi == "S" || hemi == "W") -r else r
        }

        private fun time(hms: String?, dmy: String?): Long? = runCatching {
            val t = hms!!
            val d = dmy!!
            val yy = d.substring(4, 6).toInt()
            // двузначный год: 80–99 — прошлый век (старые записи и примеры), иначе 20xx
            val date = LocalDate.of(if (yy >= 80) 1900 + yy else 2000 + yy, d.substring(2, 4).toInt(), d.substring(0, 2).toInt())
            val sec = t.substring(4).toDouble()
            val time = LocalTime.of(t.substring(0, 2).toInt(), t.substring(2, 4).toInt(), sec.toInt(), ((sec % 1) * 1e9).toInt())
            date.atTime(time).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
    }
}

/** Разбор сообщений gpsd (JSON по строке): берём TPV с фиксацией 2D/3D, SKY — число спутников. */
class GpsdParser {
    private var satellites: Int? = null
    private val json = Json { ignoreUnknownKeys = true }

    fun feed(line: String): Fix? {
        val o: JsonObject = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return null
        fun d(k: String) = o[k]?.jsonPrimitive?.doubleOrNull
        return when (o["class"]?.jsonPrimitive?.content) {
            "SKY" -> {
                satellites = o["uSat"]?.jsonPrimitive?.intOrNull
                    ?: (o["satellites"] as? kotlinx.serialization.json.JsonArray)?.count { s ->
                        s.jsonObject["used"]?.jsonPrimitive?.content == "true"
                    }
                null
            }
            "TPV" -> {
                if ((o["mode"]?.jsonPrimitive?.intOrNull ?: 0) < 2) return null
                val lat = d("lat") ?: return null
                val lon = d("lon") ?: return null
                val speed = d("speed")
                Fix(
                    lat, lon,
                    time = o["time"]?.jsonPrimitive?.content?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
                        ?: System.currentTimeMillis(),
                    altitude = d("altMSL") ?: d("alt"),
                    speed = speed,
                    bearing = d("track")?.takeIf { (speed ?: 0.0) > 0.5 },
                    accuracy = d("eph") ?: listOfNotNull(d("epx"), d("epy")).maxOrNull(),
                    satellites = satellites,
                )
            }
            else -> null
        }
    }

    companion object {
        /** Что послать gpsd после подключения. */
        const val WATCH = "?WATCH={\"enable\":true,\"json\":true}\n"
    }
}
