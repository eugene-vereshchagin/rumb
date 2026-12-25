package osmand.app.diag

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import osmand.app.AppSettings
import osmand.app.ui.ScreenState
import osmand.model.log.Log
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent

/**
 * Журнал действий в интерфейсе — чтобы по отчёту об ошибке восстановить, что человек делал:
 * щелчки (кнопка, место в окне, число щелчков), сочетания клавиш и служебные клавиши (набранный
 * текст — нет), открытые экраны, вкладки, карточки и окна. Без имён и координат на карте.
 */
object UiLog {
    private var installed = false
    private var lastWheelAt = 0L
    private var wheelSum = 0.0

    /** Слушать все щелчки и клавиши окна (AWT). */
    fun install() {
        if (installed) return
        installed = true
        Toolkit.getDefaultToolkit().addAWTEventListener({ e -> onEvent(e) },
            AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK or AWTEvent.KEY_EVENT_MASK)
    }

    private fun onEvent(e: AWTEvent) {
        when (e) {
            is MouseWheelEvent -> {
                // колесо — сводкой раз в секунду, а не каждым шагом
                wheelSum += e.preciseWheelRotation
                val now = System.currentTimeMillis()
                if (now - lastWheelAt > 1000) { Log.i("ui", "колесо: %+.1f".format(wheelSum)); wheelSum = 0.0; lastWheelAt = now }
            }
            is MouseEvent -> if (e.id == MouseEvent.MOUSE_PRESSED) {
                val b = when (e.button) { MouseEvent.BUTTON1 -> "левой"; MouseEvent.BUTTON2 -> "средней"; MouseEvent.BUTTON3 -> "правой"; else -> "кнопкой ${e.button}" }
                val w = e.component?.let { c -> javax.swing.SwingUtilities.getWindowAncestor(c) ?: c }
                Log.i("ui", "щелчок $b ${e.x},${e.y}" + (if (e.clickCount > 1) " ×${e.clickCount}" else "") +
                    (w?.let { " (окно ${it.width}×${it.height})" } ?: "") + mods(e.modifiersEx))
            }
            is KeyEvent -> if (e.id == KeyEvent.KEY_PRESSED) {
                val m = e.modifiersEx and (KeyEvent.CTRL_DOWN_MASK or KeyEvent.ALT_DOWN_MASK or KeyEvent.META_DOWN_MASK)
                val service = e.keyCode in KeyEvent.VK_F1..KeyEvent.VK_F12 || e.keyCode in SERVICE
                if (m != 0 || service) Log.i("ui", "клавиша ${KeyEvent.getKeyText(e.keyCode)}${mods(e.modifiersEx)}")
            }
        }
    }

    private val SERVICE = setOf(KeyEvent.VK_ESCAPE, KeyEvent.VK_ENTER, KeyEvent.VK_DELETE, KeyEvent.VK_TAB,
        KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_PAGE_UP, KeyEvent.VK_PAGE_DOWN)

    private fun mods(m: Int): String = buildList {
        if (m and KeyEvent.CTRL_DOWN_MASK != 0) add("Ctrl")
        if (m and KeyEvent.ALT_DOWN_MASK != 0) add("Alt")
        if (m and KeyEvent.SHIFT_DOWN_MASK != 0) add("Shift")
        if (m and KeyEvent.META_DOWN_MASK != 0) add("Meta")
    }.takeIf { it.isNotEmpty() }?.joinToString("+", " [", "]") ?: ""

    /** Окно или меню открылось/закрылось: имя — по тому, кто его показал (функция Compose). */
    fun popup(opened: Boolean, name: String) = Log.i("ui", "${if (opened) "открыто" else "закрыто"} окно: $name")

    /** Кто показал окно: первая функция стека вне служебных. */
    fun caller(): String = Throwable().stackTrace.asSequence()
        .filter { it.className.startsWith("osmand.app") && !it.className.startsWith("osmand.app.diag") && "TrackPopup" !in it.methodName && "SettingsWidgets" !in it.className }
        .map { it.methodName.substringBefore('$').substringBefore('-') }
        .firstOrNull { it.isNotEmpty() && it[0].isUpperCase() } ?: "?"
}

/** Экраны, вкладки и карточки — в журнал при каждой смене. */
@Composable
fun UiStateLog(screen: ScreenState, s: AppSettings) {
    LaunchedEffect(screen.panel) { Log.i("ui", "экран: ${screen.panel?.name ?: "карта"}") }
    LaunchedEffect(screen.menuOpen) { Log.i("ui", "меню ${if (screen.menuOpen) "открыто" else "закрыто"}") }
    LaunchedEffect(screen.places.tab) { Log.i("ui", "мои места: вкладка ${if (screen.places.tab == 0) "точки" else "треки"}") }
    LaunchedEffect(screen.places.pointId) { screen.places.pointId?.let { Log.i("ui", "карточка точки ${it.take(8)}") } }
    LaunchedEffect(screen.places.trackId) { screen.places.trackId?.let { Log.i("ui", "карточка трека ${it.take(8)}") } }
    LaunchedEffect(screen.places.draft != null) { if (screen.places.draft != null) Log.i("ui", "новая точка: карточка") }
    LaunchedEffect(screen.cleanup.tab) { Log.i("ui", "чистка: вкладка ${screen.cleanup.tab}") }
    LaunchedEffect(screen.importOpen) { if (screen.importOpen) Log.i("ui", "импорт: окно") }
    LaunchedEffect(screen.highlight.types) { if (screen.highlight.active) Log.i("ui", "подсветка: ${screen.highlight.types.joinToString { it.first.id }}") }
    LaunchedEffect(screen.measure.active) { if (screen.measure.active) Log.i("ui", "линейка") }
    LaunchedEffect(screen.areaSelect) { if (screen.areaSelect) Log.i("ui", "выбор области") }
    LaunchedEffect(screen.recordOpen) { if (screen.recordOpen) Log.i("ui", "запись трека: окно") }
    LaunchedEffect(s.profile) { Log.i("ui", "профиль: ${s.profile.name}") }
    LaunchedEffect(s.effectiveScale) { Log.i("ui", "масштаб интерфейса: ${s.effectiveScale}") }
}
