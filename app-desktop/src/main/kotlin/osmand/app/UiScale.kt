package osmand.app

import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.util.concurrent.TimeUnit

/**
 * Масштаб интерфейса, который задан в системе.
 *
 * Java на Linux/X11 не знает о масштабе KDE и GNOME (если не задан GDK_SCALE): окно рисуется
 * в 100 %, и на 4K всё мелкое. Берём, по порядку: масштаб, уже применённый Java (тогда свой
 * не добавляем); Xft.dpi из ресурсов X (его ставят KDE и GNOME; 120 = 125 %); DPI экрана.
 */
object UiScale {
    /** Варианты для настройки (как ряд масштабов в системах). */
    val choices = listOf(1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

    val system: Float by lazy { detect() }

    private fun detect(): Float {
        if (GraphicsEnvironment.isHeadless()) return 1f
        val awt = runCatching {
            GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.defaultTransform.scaleX
        }.getOrDefault(1.0)
        if (awt > 1.01) return 1f
        System.getenv("OSMAND_UI_SCALE")?.toFloatOrNull()?.let { return it }
        val dpi = xftDpi() ?: runCatching { Toolkit.getDefaultToolkit().screenResolution }.getOrNull()?.takeIf { it > 0 }
            ?: return 1f
        return roundScale(dpi / 96f)
    }

    /** До ближайшей четверти, в пределах 1–3. */
    fun roundScale(v: Float): Float = (Math.round(v * 4) / 4f).coerceIn(1f, 3f)

    private fun xftDpi(): Int? = runCatching {
        val p = ProcessBuilder("xrdb", "-query").redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor(2, TimeUnit.SECONDS)
        Regex("""(?m)^Xft\.dpi:\s*(\d+)""").find(out)?.groupValues?.get(1)?.toInt()
    }.getOrNull()
}
