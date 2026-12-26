package osmand.app.diag

import osmand.app.AppPaths
import osmand.app.AppSettings
import osmand.model.log.Log
import java.awt.GraphicsEnvironment
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Сведения для отчёта об ошибке: что за система (при запуске — в журнал) и архив журналов для
 * отправки. В архив не идут точки, треки, фото и пароли; из текста вычищается личное
 * ([Scrub]): домашняя папка и имя пользователя, токены, почта, координаты (до градусов).
 */
object Diagnostics {
    val version: String get() = BuildInfo.current.version

    fun system(): String = buildString {
        val rt = Runtime.getRuntime()
        val b = BuildInfo.current
        appendLine("Rumb $version")
        appendLine("сборка: коммит ${b.commit ?: "?"} от ${b.date ?: "?"}, ядро ${b.core ?: "?"}, OsmAnd ${b.osmand ?: "?"}")
        appendLine("ОС: ${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")}" +
            (System.getenv("XDG_CURRENT_DESKTOP")?.let { ", стол $it" } ?: "") + (System.getenv("XDG_SESSION_TYPE")?.let { ", сеанс $it" } ?: ""))
        appendLine("Java: ${System.getProperty("java.vendor")} ${System.getProperty("java.version")}, память до ${rt.maxMemory() / 1_048_576} МБ, ядер ${rt.availableProcessors()}")
        runCatching {
            if (!GraphicsEnvironment.isHeadless()) GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.forEachIndexed { i, d ->
                val m = d.displayMode
                val tr = d.defaultConfiguration.defaultTransform
                appendLine("экран ${i + 1}: ${m.width}×${m.height} @${m.refreshRate} Гц, масштаб системы ${tr.scaleX}")
            }
        }
        listOf("GDK_SCALE", "QT_SCALE_FACTOR", "LANG").forEach { k -> System.getenv(k)?.let { appendLine("$k=$it") } }
    }

    /** При запуске: система — в журнал. */
    fun startup() {
        Log.i("app", "запуск\n" + system().trimEnd())
    }

    /** Файлы, что войдут в архив: имя в архиве → файл. */
    fun files(): List<Pair<String, File>> {
        val state = AppPaths.stateDir
        // отчёты JVM установленного приложения пишутся во временную папку (см. app-desktop/build.gradle.kts) — забрать
        File(System.getProperty("java.io.tmpdir")).listFiles { f -> f.name.startsWith("rumb-hs_err") }?.forEach { f ->
            runCatching { state.mkdirs(); f.copyTo(File(state, f.name.removePrefix("rumb-")), overwrite = true); f.delete() }
        }
        // на Windows отчёт JVM ложится в рабочую папку — папку программы
        if (AppPaths.isWindows) File(".").absoluteFile.takeIf { File(it, "Rumb.bat").isFile }
            ?.listFiles { f -> f.name.startsWith("hs_err") }?.forEach { f ->
                runCatching { state.mkdirs(); f.copyTo(File(state, f.name), overwrite = true); f.delete() }
            }
        val list = ArrayList<Pair<String, File>>()
        for (n in listOf("rumb.log", "rumb.log.1", "core.log", "core.log.1", "crash.log")) File(state, n).takeIf { it.isFile }?.let { list += n to it }
        File(AppPaths.cacheDir, "map-input.log").takeIf { it.isFile }?.let { list += "map-input.log" to it }
        // падения ядра карты (отчёт JVM): два последних
        state.listFiles { f -> f.name.startsWith("hs_err") && f.name.endsWith(".log") }?.sortedByDescending { it.lastModified() }
            ?.take(2)?.forEach { list += it.name to it }
        return list
    }

    /**
     * Собрать архив в [out]: журналы (вычищенные), сведения о системе, сводка хранилища,
     * настройки без паролей и места на карте, [comment] — что случилось, словами человека.
     */
    fun bundle(out: File, comment: String, storeStats: String, settings: AppSettings): File {
        Log.i("app", "архив журналов: ${out.name}")
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(Scrub.text(text).toByteArray()); z.closeEntry() }
            put("README.txt", buildString {
                appendLine("Отчёт Rumb ${LocalDateTime.now().withNano(0)}")
                appendLine()
                appendLine("Что случилось:")
                appendLine(comment.ifBlank { "(не написано)" })
                appendLine()
                appendLine(system())
                appendLine("Хранилище:")
                appendLine(storeStats)
                appendLine("Карты: файлов ${osmand.bridge.maps.MapFolders.allObfs(settings.mapsDir).size}, " +
                    "высот ${osmand.bridge.maps.MapFolders.folders(settings.mapsDir).sumOf { osmand.bridge.maps.MapFolders.heights(it).size }}")
            })
            put("settings.properties", settingsText())
            for ((name, f) in files()) {
                val text = runCatching { f.readText() }.getOrElse { "не прочитан: ${it.message}" }
                put("logs/$name", if (name.startsWith("hs_err")) Scrub.hsErr(text) else text)
            }
        }
        return out
    }

    /** Настройки без прокси с паролем, места карты и путей. */
    private fun settingsText(): String {
        val f = File(AppPaths.configDir, "settings.properties")
        if (!f.isFile) return "(нет)"
        return f.readLines().filterNot { l ->
            val k = l.substringBefore('=').trim().lowercase()
            k.startsWith("camera.") || "proxy" in k || "password" in k || "token" in k || "secret" in k || k.startsWith("recent") || k.startsWith("search.history")
        }.joinToString("\n")
    }

    /** Куда сообщать об ошибках: задачи публичного репозитория (решение автора 21.12.2026). */
    const val ISSUES_URL = "${ProjectLinks.REPO}/issues/new"

    /** Страница новой задачи с готовым текстом: описание, система, сводка; архив прикрепляет человек. */
    fun issueUrl(comment: String, storeStats: String, archive: File): String {
        fun enc(s: String) = java.net.URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
        val title = comment.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(80) ?: "Ошибка в Rumb $version"
        val body = Scrub.text(buildString {
            appendLine("### Что случилось"); appendLine(comment.ifBlank { "(опишите)" }); appendLine()
            appendLine("### Журналы"); appendLine("Перетащите сюда архив `${archive.name}` (папка с ним открыта)."); appendLine()
            appendLine("### Система"); appendLine("```"); append(system()); appendLine("```")
            appendLine("### Хранилище"); appendLine("```"); append(storeStats.take(1500)); appendLine("```")
        }).take(6000)
        return "$ISSUES_URL?title=${enc(title)}&body=${enc(body)}"
    }

    fun defaultOut() = File(osmand.app.AppPaths.downloadsDir, "rumb-report-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))}.zip")
}

/** Вычистка личного из текста журналов. */
object Scrub {
    private val home = System.getProperty("user.home")
    private val user = System.getProperty("user.name")
    private val rules: List<Pair<Regex, String>> = listOf(
        Regex("(gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,})") to "<токен>",
        Regex("(?i)(authorization|token|password|secret|passwd)(\\s*[=:]\\s*)\\S+") to "$1$2<…>",
        Regex("://[^/\\s:@]+:[^/\\s@]+@") to "://<…>@",
        Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}") to "<почта>",
    )
    // число с 4+ знаками после точки — координата: до целых градусов
    private val coord = Regex("(?<![\\w.])(-?\\d{1,3})\\.\\d{4,}(?![\\w.])")

    fun text(s: String): String {
        var r = s
        if (home.length > 1) r = r.replace(home, "~")
        if (user.length > 2) r = r.replace(Regex("\\b" + Regex.escape(user) + "\\b"), "<user>")
        for ((re, to) in rules) r = re.replace(r, to)
        return coord.replace(r) { "${it.groupValues[1]}.*" }
    }

    /** Отчёт JVM о падении: без переменных окружения (там бывают токены) и командной строки. */
    fun hsErr(s: String): String {
        val out = StringBuilder()
        var skip = false
        for (l in s.lines()) {
            if (l.startsWith("Environment Variables:") || l.startsWith("jvm_args:") || l.startsWith("java_command:")) { skip = true; out.appendLine("$l <убрано>"); continue }
            if (skip && l.isBlank()) skip = false
            if (!skip) out.appendLine(l)
        }
        return out.toString()
    }
}
