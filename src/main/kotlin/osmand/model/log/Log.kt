package osmand.model.log

import java.io.PrintWriter
import java.io.StringWriter

/**
 * Журнал приложения: строка «I/метка: текст». По умолчанию — в stderr (десктоп дублирует его в
 * файл, Android — в свой). Личного не пишем: ни координат, ни имён точек, ни токенов — только
 * id, счётчики, время и тексты ошибок. [debug] — подробности (переменная RUMB_DEBUG).
 */
object Log {
    @Volatile var sink: (String) -> Unit = { System.err.println(it) }
    @Volatile var debug: Boolean = System.getenv("RUMB_DEBUG") != null

    fun d(tag: String, msg: () -> String) { if (debug) write('D', tag, msg(), null) }
    fun i(tag: String, msg: String) = write('I', tag, msg, null)
    fun w(tag: String, msg: String, t: Throwable? = null) = write('W', tag, msg, t)
    fun e(tag: String, msg: String, t: Throwable? = null) = write('E', tag, msg, t)

    /** Выполнить [block] и записать, сколько заняло; ошибка — в журнал и дальше. */
    inline fun <T> timed(tag: String, what: String, block: () -> T): T {
        val t0 = System.nanoTime()
        try {
            val r = block()
            i(tag, "$what: %.0f мс".format((System.nanoTime() - t0) / 1e6))
            return r
        } catch (t: Throwable) {
            e(tag, "$what: ошибка через %.0f мс".format((System.nanoTime() - t0) / 1e6), t)
            throw t
        }
    }

    private fun write(level: Char, tag: String, msg: String, t: Throwable?) {
        val line = "$level/$tag: $msg" + (t?.let { "\n" + trace(it) } ?: "")
        runCatching { sink(line) }
    }

    private fun trace(t: Throwable): String {
        val sw = StringWriter(); t.printStackTrace(PrintWriter(sw))
        // хвост стека с десятками кадров Compose и корутин ничего не даёт
        return sw.toString().lineSequence().take(40).joinToString("\n").trimEnd()
    }
}
