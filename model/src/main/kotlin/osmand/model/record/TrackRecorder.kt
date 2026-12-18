package osmand.model.record

import osmand.model.gpx.GpxReader
import osmand.model.location.Fix
import java.io.File
import java.io.Writer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Правила записи (как «Запись поездки» в OsmAnd): не чаще [minIntervalSec], не ближе
 * [minDistance] м к прошлой точке, точность не хуже [maxAccuracy] м (0 — любая); перерыв в
 * сигнале дольше [gapMinutes] — новый отрезок трека.
 */
data class RecordConfig(
    val minIntervalSec: Int = 2,
    val minDistance: Double = 5.0,
    val maxAccuracy: Double = 50.0,
    val gapMinutes: Int = 6,
)

/** Точка записи. */
data class RecPoint(val lat: Double, val lon: Double, val time: Long, val ele: Double?, val speed: Double?, val accuracy: Double?)

/**
 * Запись трека. Каждая принятая точка сразу дописывается в журнал [journal] (строка CSV;
 * «seg» — новый отрезок): при падении приложения запись не пропадает ([recover]).
 * Готовый трек — GPX ([writeGpx]).
 */
class TrackRecorder private constructor(private val journal: File, var config: RecordConfig) {
    private val segments = ArrayList<ArrayList<RecPoint>>()
    private var writer: Writer? = null
    private var newSegment = true

    /** Длина, м. */
    var distance = 0.0
        private set
    val pointCount: Int get() = segments.sumOf { it.size }
    val segmentsView: List<List<RecPoint>> get() = segments
    val last: RecPoint? get() = segments.lastOrNull()?.lastOrNull()
    val first: RecPoint? get() = segments.firstOrNull()?.firstOrNull()

    /** Время в движении (без перерывов между отрезками), мс. */
    val duration: Long get() = segments.sumOf { s -> if (s.size < 2) 0L else s.last().time - s.first().time }

    /** Набор высоты по записи (с порогом 2 м, чтобы не копить шум), м. */
    val climb: Double get() {
        var up = 0.0
        for (s in segments) {
            var ref: Double? = null
            for (p in s) {
                val e = p.ele ?: continue
                val r = ref
                if (r == null) ref = e
                else if (e - r > 2) { up += e - r; ref = e }
                else if (r - e > 2) ref = e
            }
        }
        return up
    }

    /** Следующая точка начнёт новый отрезок (после паузы). */
    fun breakSegment() { newSegment = true }

    /** Принять место от источника; true — точка записана. */
    fun add(f: Fix): Boolean {
        if (config.maxAccuracy > 0 && (f.accuracy ?: 0.0) > config.maxAccuracy) return false
        val prev = last
        if (prev != null && !newSegment) {
            val dt = f.time - prev.time
            if (dt < 0) return false
            if (dt > config.gapMinutes * 60_000L) newSegment = true
            else {
                if (dt < config.minIntervalSec * 1000L) return false
                if (GpxReader.distanceMeters(prev.lat, prev.lon, f.lat, f.lon) < config.minDistance) return false
            }
        }
        val p = RecPoint(f.lat, f.lon, f.time, f.altitude, f.speed, f.accuracy)
        if (newSegment || segments.isEmpty()) {
            segments += ArrayList<RecPoint>()
            if (segments.size > 1 || prev != null) append("seg")
            newSegment = false
        } else if (prev != null) distance += GpxReader.distanceMeters(prev.lat, prev.lon, p.lat, p.lon)
        segments.last() += p
        append(encode(p))
        return true
    }

    private fun append(line: String) {
        val w = writer ?: journal.also { it.parentFile?.mkdirs() }.let { java.io.FileWriter(it, true).buffered() }.also { writer = it }
        w.write(line); w.write("\n"); w.flush()
    }

    /** Закрыть журнал (запись остаётся на диске до [discard]). */
    fun close() { runCatching { writer?.close() }; writer = null }

    /** Стереть журнал (запись сохранена в хранилище или отброшена). */
    fun discard() { close(); journal.delete() }

    /** Имя трека по началу записи, как у OsmAnd: «2026-12-18_14-05_Fri». */
    fun defaultName(zone: ZoneId = ZoneId.systemDefault()): String {
        val t = first?.time ?: System.currentTimeMillis()
        return DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm_EEE", Locale.ENGLISH).format(Instant.ofEpochMilli(t).atZone(zone))
    }

    fun writeGpx(out: File, name: String) {
        out.bufferedWriter().use { w ->
            w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            w.write("<gpx version=\"1.1\" creator=\"Rumb\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:osmand=\"https://osmand.net\">\n")
            w.write("  <metadata><name>${esc(name)}</name>")
            first?.let { w.write("<time>${Instant.ofEpochMilli(it.time)}</time>") }
            w.write("</metadata>\n  <trk>\n    <name>${esc(name)}</name>\n")
            for (s in segments) {
                if (s.isEmpty()) continue
                w.write("    <trkseg>\n")
                for (p in s) {
                    w.write("      <trkpt lat=\"${f7(p.lat)}\" lon=\"${f7(p.lon)}\">")
                    p.ele?.let { w.write("<ele>${f1(it)}</ele>") }
                    w.write("<time>${Instant.ofEpochMilli(p.time)}</time>")
                    p.accuracy?.let { w.write("<hdop>${f1(it / osmand.model.location.NmeaParser.UERE)}</hdop>") }
                    p.speed?.let { w.write("<extensions><osmand:speed>${f1(it)}</osmand:speed></extensions>") }
                    w.write("</trkpt>\n")
                }
                w.write("    </trkseg>\n")
            }
            w.write("  </trk>\n</gpx>\n")
        }
    }

    companion object {
        private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        private fun f7(v: Double) = "%.7f".format(Locale.ROOT, v)
        private fun f1(v: Double) = "%.1f".format(Locale.ROOT, v)
        private fun opt(v: Double?) = v?.let { "%.2f".format(Locale.ROOT, it) }.orEmpty()

        private fun encode(p: RecPoint) = "${f7(p.lat)},${f7(p.lon)},${p.time},${opt(p.ele)},${opt(p.speed)},${opt(p.accuracy)}"

        /** Новая запись; старый журнал на этом месте стирается. */
        fun start(journal: File, config: RecordConfig = RecordConfig()): TrackRecorder {
            journal.delete()
            return TrackRecorder(journal, config)
        }

        /** Незавершённая запись из журнала (приложение закрылось во время записи) или null. */
        fun recover(journal: File, config: RecordConfig = RecordConfig()): TrackRecorder? {
            if (!journal.isFile) return null
            val r = TrackRecorder(journal, config)
            journal.forEachLine { l ->
                if (l == "seg") { r.newSegment = true; return@forEachLine }
                val v = l.split(',')
                val lat = v.getOrNull(0)?.toDoubleOrNull() ?: return@forEachLine
                val lon = v.getOrNull(1)?.toDoubleOrNull() ?: return@forEachLine
                val t = v.getOrNull(2)?.toLongOrNull() ?: return@forEachLine
                val p = RecPoint(lat, lon, t, v.getOrNull(3)?.toDoubleOrNull(), v.getOrNull(4)?.toDoubleOrNull(), v.getOrNull(5)?.toDoubleOrNull())
                val prev = r.last
                if (r.newSegment || r.segments.isEmpty()) { r.segments += ArrayList<RecPoint>(); r.newSegment = false }
                else if (prev != null) r.distance += GpxReader.distanceMeters(prev.lat, prev.lon, lat, lon)
                r.segments.last() += p
            }
            if (r.pointCount == 0) { journal.delete(); return null }
            // после перезапуска — новый отрезок
            r.newSegment = true
            return r
        }
    }
}
