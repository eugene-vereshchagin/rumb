package osmand.bridge

import java.io.File
import java.time.LocalTime

/**
 * Журнал ввода карты для поиска «слишком чувствительной мыши»: перетаскивания, колесо, инерция
 * и расхождения масштаба ядра с расчётным. Файл задаёт приложение; до 2 МБ, потом начинается заново.
 */
object MapInputLog {
    @Volatile var file: File? = null
    private var lastAnomalyAt = 0L

    @Synchronized
    fun log(msg: String) {
        val f = file ?: return
        runCatching {
            if (f.length() > 2_000_000) f.delete()
            f.appendText("${LocalTime.now().withNano(0)} $msg\n")
        }
    }

    /** То же, но не чаще раза в 200 мс (для событий каждого кадра). */
    fun anomaly(msg: String) {
        val now = System.nanoTime()
        if (now - lastAnomalyAt < 200_000_000L) return
        lastAnomalyAt = now
        log(msg)
    }
}
