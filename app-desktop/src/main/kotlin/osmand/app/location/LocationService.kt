package osmand.app.location

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import osmand.model.gpx.GpxReader
import osmand.model.gpx.TrackTimeline
import osmand.model.location.Fix
import osmand.model.location.GpsdParser
import osmand.model.location.NmeaParser
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.math.atan2
import kotlin.math.cos

/** Откуда брать местоположение. */
enum class LocationKind(val titleKey: String) {
    OFF("shared_string_off"),
    GPSD("app_location_gpsd"),
    NMEA_TCP("app_location_nmea_tcp"),
    NMEA_DEVICE("app_location_nmea_device"),
    ADB("app_location_adb"),
    SIMULATION("app_location_simulation");

    companion object {
        /** Что предлагать: службы gpsd на Windows нет ([current] — уже выбранное, оно остаётся видно). */
        fun offered(current: LocationKind, windows: Boolean = osmand.app.AppPaths.isWindows) =
            entries.filter { it != GPSD || !windows || it == current }
    }
}

/**
 * Настройка источника: [address] — «хост:порт» (gpsd, NMEA по сети) или устройство
 * (`/dev/ttyACM0`, можно с скоростью: `/dev/ttyUSB0:9600`); для симуляции — трек и ускорение.
 */
data class LocationConfig(
    val kind: LocationKind = LocationKind.OFF,
    val address: String = "",
    val simTrackId: String? = null,
    val simSpeedup: Int = 1,
) {
    fun encode() = listOf(kind.name, address, simTrackId.orEmpty(), simSpeedup.toString()).joinToString("|")

    companion object {
        fun decode(s: String?): LocationConfig {
            val v = s?.split('|') ?: return LocationConfig()
            return LocationConfig(
                kind = LocationKind.entries.firstOrNull { it.name == v.getOrNull(0) } ?: LocationKind.OFF,
                address = v.getOrNull(1).orEmpty(),
                simTrackId = v.getOrNull(2)?.takeIf { it.isNotEmpty() },
                simSpeedup = v.getOrNull(3)?.toIntOrNull()?.coerceIn(1, 100) ?: 1,
            )
        }

        fun defaultAddress(k: LocationKind) = when (k) {
            LocationKind.GPSD -> "127.0.0.1:2947"
            LocationKind.NMEA_TCP -> "192.168.1.2:50000"
            LocationKind.NMEA_DEVICE -> "/dev/ttyACM0"
            else -> ""
        }
    }
}

enum class LocationStatus { OFF, CONNECTING, NO_FIX, OK, ERROR }

/** Состояние для интерфейса: последнее место (может быть устаревшим) и что с источником. */
data class LocationState(val status: LocationStatus = LocationStatus.OFF, val fix: Fix? = null, val message: String? = null)

/**
 * Местоположение из сменного источника (решение плана: позиция приходит из «источника»).
 * Каждый источник — свой поток; при обрыве — переподключение через 3 с.
 */
class LocationService(private val trackFile: (String) -> File?) {
    private val _state = MutableStateFlow(LocationState())
    val state: StateFlow<LocationState> = _state
    private var config = LocationConfig()
    private var worker: Worker? = null

    @Synchronized
    fun configure(c: LocationConfig) {
        if (c == config && (worker != null || c.kind == LocationKind.OFF)) return
        config = c
        worker?.shutdown()
        worker = null
        if (c.kind == LocationKind.OFF) { _state.value = LocationState(); return }
        _state.value = LocationState(LocationStatus.CONNECTING)
        worker = Worker(c).also { it.start() }
    }

    private inner class Worker(val c: LocationConfig) : Thread("location-${c.kind}") {
        @Volatile var stopped = false
        @Volatile var resource: Closeable? = null
        init { isDaemon = true }

        fun shutdown() { stopped = true; runCatching { resource?.close() }; interrupt() }

        private fun publish(s: LocationState) { if (!stopped) _state.value = s }
        private fun fix(f: Fix) = publish(LocationState(LocationStatus.OK, f))

        override fun run() {
            // устарело: 10 с без нового места — «нет сигнала», последнее место остаётся
            val watchdog = Thread {
                while (!stopped) {
                    runCatching { sleep(2000) }
                    val st = _state.value
                    val f = st.fix
                    if (!stopped && st.status == LocationStatus.OK && f != null && System.currentTimeMillis() - lastFixAt > 10_000)
                        publish(st.copy(status = LocationStatus.NO_FIX))
                }
            }.apply { isDaemon = true; start() }
            while (!stopped) {
                try {
                    when (c.kind) {
                        LocationKind.GPSD -> tcp(c.address, 2947, GpsdParser.WATCH) { GpsdParser().let { p -> { l: String -> p.feed(l) } } }
                        LocationKind.NMEA_TCP -> tcp(c.address, 50000, null) { NmeaParser().let { p -> { l: String -> p.feed(l) } } }
                        LocationKind.NMEA_DEVICE -> device(c.address)
                        LocationKind.ADB -> adb(c.address)
                        LocationKind.SIMULATION -> simulate()
                        LocationKind.OFF -> return
                    }
                    if (!stopped) publish(_state.value.copy(status = LocationStatus.ERROR, message = "конец потока"))
                } catch (e: Exception) {
                    if (stopped) break
                    publish(_state.value.copy(status = LocationStatus.ERROR, message = e.message ?: e.toString()))
                }
                if (!stopped) runCatching { sleep(3000) }
            }
            watchdog.interrupt()
        }

        @Volatile private var lastFixAt = 0L

        private fun lines(input: InputStream, parse: (String) -> Fix?) {
            publish(_state.value.copy(status = LocationStatus.NO_FIX, message = null))
            input.bufferedReader(Charsets.US_ASCII).useLines { seq ->
                for (l in seq) {
                    if (stopped) return
                    parse(l)?.let { lastFixAt = System.currentTimeMillis(); fix(it) }
                }
            }
        }

        private fun tcp(addr: String, defPort: Int, hello: String?, parser: () -> (String) -> Fix?) {
            val host = addr.substringBeforeLast(':').ifBlank { "127.0.0.1" }
            val port = addr.substringAfterLast(':', "").toIntOrNull() ?: defPort
            Socket().use { s ->
                resource = s
                s.connect(InetSocketAddress(host, port), 5000)
                hello?.let { s.getOutputStream().apply { write(it.toByteArray()); flush() } }
                lines(s.getInputStream(), parser())
            }
        }

        private fun device(addr: String) {
            // «/dev/ttyUSB0:9600» — скорость порта ставим stty (USB CDC-приёмникам она не важна)
            val path = addr.substringBefore(':').ifBlank { "/dev/ttyACM0" }
            addr.substringAfter(':', "").toIntOrNull()?.let { baud ->
                runCatching { ProcessBuilder("stty", if (osmand.app.AppPaths.isMac) "-f" else "-F", path, baud.toString(), "raw", "-echo").start().waitFor() }
            }
            File(path).inputStream().use { inp ->
                resource = inp
                lines(inp) { l -> parser.feed(l) }
            }
        }
        private val parser = NmeaParser()

        /** Android-телефон через adb (по USB или adb по Wi-Fi); [serial] — устройство, если их несколько. */
        private fun adb(serial: String) {
            val p = ProcessBuilder(AdbLocationParser.command(serial)).redirectErrorStream(true).start()
            resource = Closeable { p.destroy() }
            try {
                val ap = AdbLocationParser()
                var err: String? = null
                lines(p.inputStream) { l ->
                    if (l.startsWith("error:") || l.startsWith("adb:")) err = l
                    ap.feed(l)
                }
                p.waitFor()
                err?.let { error(it) }
            } finally { p.destroy() }
        }

        /** Поездка по треку: виртуальные часы бегут в [LocationConfig.simSpeedup] раз быстрее. */
        private fun simulate() {
            val f = c.simTrackId?.let(trackFile) ?: error("трек для симуляции не выбран")
            val t = f.inputStream().buffered().use { GpxReader.readTimeline(it) }
            if (t.size < 2) error("в треке нет точек")
            val times = timesOf(t)
            publish(LocationState(LocationStatus.NO_FIX))
            while (!stopped) {
                var virt = times[0]
                var i = 0
                while (!stopped && i < t.size - 1) {
                    while (i < t.size - 2 && times[i + 1] <= virt) i++
                    val dt = (times[i + 1] - times[i]).coerceAtLeast(1)
                    val k = ((virt - times[i]).toDouble() / dt).coerceIn(0.0, 1.0)
                    val lat = t.lat[i] + (t.lat[i + 1] - t.lat[i]) * k
                    val lon = t.lon[i] + (t.lon[i + 1] - t.lon[i]) * k
                    val dist = GpxReader.distanceMeters(t.lat[i], t.lon[i], t.lat[i + 1], t.lon[i + 1])
                    val speed = dist / (dt / 1000.0)
                    val brg = bearing(t.lat[i], t.lon[i], t.lat[i + 1], t.lon[i + 1])
                    lastFixAt = System.currentTimeMillis()
                    fix(Fix(lat, lon, System.currentTimeMillis(), altitude = null, speed = speed,
                        bearing = brg.takeIf { speed > 0.5 }, accuracy = 5.0, satellites = 12))
                    sleep(STEP_MS)
                    virt += STEP_MS * c.simSpeedup
                    if (virt >= times[t.size - 1]) break
                }
            }
        }

        /** Время точек: из трека, а где его нет — 15 м/с. Стоянки сжимаются. */
        private fun timesOf(t: TrackTimeline): LongArray {
            val out = LongArray(t.size)
            for (i in 1 until t.size) {
                val a = t.time[i - 1]; val b = t.time[i]
                val byTrack = if (a != TrackTimeline.NO_TIME && b != TrackTimeline.NO_TIME && b > a) b - a else null
                val d = GpxReader.distanceMeters(t.lat[i - 1], t.lon[i - 1], t.lat[i], t.lon[i])
                // стоянка (медленнее 1 м/с: дрожание GPS на месте) — секунда, а не часы
                val dt = byTrack?.let { if (d / (it / 1000.0) < 1.0) minOf(it, 1000L) else it.coerceAtMost(120_000) }
                out[i] = out[i - 1] + (dt ?: (d / 15.0 * 1000).toLong().coerceAtLeast(1))
            }
            return out
        }
    }

    companion object {
        private const val STEP_MS = 250L

        fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dx = (lon2 - lon1) * cos(Math.toRadians((lat1 + lat2) / 2))
            val dy = lat2 - lat1
            return (Math.toDegrees(atan2(dx, dy)) + 360) % 360
        }
    }
}
