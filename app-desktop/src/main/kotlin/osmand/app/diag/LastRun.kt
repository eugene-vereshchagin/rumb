package osmand.app.diag

import osmand.model.log.Log
import java.io.File

/**
 * Прошлый запуск кончился сам или оборвался. Падение ядра карты Java не видит: программа исчезает, а в журнале
 * ни слова. Обычный выход пишет в журнал «выход»; нет его — отмечаем и показываем последнее, что сказало ядро
 * (`core.log`, на Windows его ведёт Rumb.bat). Выключение компьютера выглядит так же, поэтому это не «ошибка».
 */
object LastRun {
    const val EXIT = "выход"
    /** Предел журнала одного запуска, байт. */
    const val MAX_LOG = 5_000_000L
    private val exit = Regex("I/app: $EXIT$")
    private val start = Regex("I/app: запуск$")

    /** [log] — журнал прошлого запуска, пока его не сменил новый. */
    fun cutShort(log: File): Boolean = runCatching {
        // в файле бывает несколько запусков (две копии сразу) — важен последний
        // дальше предела журнал не пишется — «выхода» там не будет и у обычного запуска
        log.isFile && log.length() <= MAX_LOG && log.useLines { l -> l.fold(false) { cut, s -> if (start.containsMatchIn(s)) true else if (exit.containsMatchIn(s)) false else cut } }
    }.getOrDefault(false)

    fun report(stateDir: File) {
        val core = File(stateDir, "core.log.1").takeIf { it.isFile }?.let { f -> runCatching { f.readLines().takeLast(6) }.getOrNull() }.orEmpty()
        Log.w("app", "прошлый запуск не дошёл до выхода: оборвался или ещё работает вторая копия (журнал — rumb.log.1)" +
            if (core.isEmpty()) "" else "; последнее в core.log.1:\n" + core.joinToString("\n"))
    }
}
