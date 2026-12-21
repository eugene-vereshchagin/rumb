package osmand.model.importer

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Форматы, которые программа сама не читает (Garmin MapSource `.gdb`, Garmin `.fit`, `.tcx`),
 * — через GPSBabel, если он установлен: конвертация во временный GPX.
 */
object GpsBabel {
    /** Расширение → формат GPSBabel. */
    val formats = mapOf("gdb" to "gdb", "fit" to "garmin_fit", "tcx" to "gtrnctr")

    /** Путь к gpsbabel или null. */
    val path: String? by lazy {
        (System.getenv("PATH") ?: "").split(File.pathSeparatorChar).map { File(it, "gpsbabel") }
            .plus(File("/usr/bin/gpsbabel")).firstOrNull { it.canExecute() }?.path
    }

    fun canRead(f: File) = f.extension.lowercase() in formats

    /** [f] → [out] (GPX); ошибка — исключением с текстом GPSBabel. */
    fun toGpx(f: File, out: File) {
        val exe = path ?: error("нужен GPSBabel (gpsbabel.org) — или сохранить файл как GPX")
        val p = ProcessBuilder(exe, "-w", "-r", "-t", "-i", formats.getValue(f.extension.lowercase()), "-f", f.path, "-o", "gpx", "-F", out.path)
            .redirectErrorStream(true).start()
        val text = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); error("GPSBabel не ответил за минуту") }
        if (p.exitValue() != 0) error("GPSBabel: ${text.trim().lines().lastOrNull().orEmpty()}")
    }
}
