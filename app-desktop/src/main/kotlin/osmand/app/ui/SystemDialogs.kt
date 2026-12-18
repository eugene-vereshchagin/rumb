package osmand.app.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/** Системные диалоги файлов (KDE — kdialog, иначе GNOME — zenity); null — отменено или нечем. */
object SystemDialogs {
    private val home get() = System.getProperty("user.home")

    private suspend fun run(vararg variants: List<String>): String? = withContext(Dispatchers.IO) {
        for (c in variants) {
            val p = runCatching { ProcessBuilder(c).redirectErrorStream(false).start() }.getOrNull() ?: continue
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor(10, TimeUnit.MINUTES)
            return@withContext out.takeIf { p.exitValue() == 0 && it.isNotEmpty() }
        }
        null
    }

    suspend fun folder(title: String) = run(
        listOf("kdialog", "--title", title, "--getexistingdirectory", home),
        listOf("zenity", "--file-selection", "--directory", "--title=$title"),
    )

    /** Открыть файл; [filter] — например «*.gpx *.kml». */
    suspend fun openFile(title: String, filter: String) = run(
        listOf("kdialog", "--title", title, "--getopenfilename", home, filter),
        listOf("zenity", "--file-selection", "--title=$title", "--file-filter=$filter"),
    )

    /** Куда сохранить; [name] — имя по умолчанию. */
    suspend fun saveFile(title: String, name: String, filter: String) = run(
        listOf("kdialog", "--title", title, "--getsavefilename", File(home, name).path, filter),
        listOf("zenity", "--file-selection", "--save", "--confirm-overwrite", "--title=$title", "--filename=${File(home, name).path}", "--file-filter=$filter"),
    )
}

/** Имя файла без запрещённых символов. */
fun safeFileName(s: String) = s.replace(Regex("[/\\\\:*?\"<>|]"), "_").trim().ifEmpty { "rumb" }
