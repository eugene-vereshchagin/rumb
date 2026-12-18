package osmand.app.location

import osmand.model.location.Fix

/**
 * Место с Android-телефона через adb, без своей программы на телефоне: `dumpsys location`
 * показывает последнее место GNSS. Новое место приходит, только пока GPS телефона кто-то
 * держит включённым (OsmAnd, карты) — иначе строка не меняется.
 *
 * Строка вида: `last location=Location[gps 41.69,44.80 hAcc=4.5 et=+5m39s530ms alt=499.0
 * vAcc=3.0 vel=1.2 sAcc=0.5 bear=90.0 bAcc=10.0 {Bundle[{satellites=5, …}]}]`.
 */
class AdbLocationParser {
    private var lastEt: String? = null

    /** Новое место из строки; null — не та строка или место не изменилось. */
    fun feed(line: String): Fix? {
        val m = LOCATION.find(line) ?: return null
        val body = m.groupValues[1]
        val ll = LATLON.find(body) ?: return null
        val et = Regex("""\bet=(\S+)""").find(body)?.groupValues?.get(1)
        if (et != null && et == lastEt) return null
        lastEt = et
        fun num(key: String) = Regex("""\b$key=(-?[0-9.]+)""").find(body)?.groupValues?.get(1)?.toDoubleOrNull()
        return Fix(
            lat = ll.groupValues[1].toDouble(), lon = ll.groupValues[2].toDouble(),
            altitude = num("alt"), speed = num("vel"), bearing = num("bear"), accuracy = num("hAcc"),
            satellites = Regex("""satellites=(\d+)""").find(body)?.groupValues?.get(1)?.toIntOrNull(),
        )
    }

    companion object {
        private val LOCATION = Regex("""last location=Location\[gps (.*)""")
        private val LATLON = Regex("""^(-?[0-9.]+),(-?[0-9.]+)""")

        /** Команда: раз в секунду строка места GNSS (первая в выводе — у самого gps-провайдера). */
        fun command(serial: String): List<String> = listOf("adb") + (if (serial.isNotBlank()) listOf("-s", serial.trim()) else emptyList()) +
            listOf("shell", "while true; do dumpsys location 2>/dev/null | grep -m1 'last location=Location\\[gps'; sleep 1; done")
    }
}
