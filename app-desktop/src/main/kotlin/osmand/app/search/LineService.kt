package osmand.app.search

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import osmand.bridge.search.LinePicker
import osmand.bridge.search.PickedLine
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Выбранная щелчком линия карты: идёт поиск, найдена (line) или нет. */
data class LinePickState(val busy: Boolean = false, val line: PickedLine? = null, val nothing: Boolean = false)

/** Щелчок по реке, дороге, тропе: сборка линии целиком в своём потоке (новый щелчок отменяет старый). */
class LineService {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "line-pick").apply { isDaemon = true } }
    private val picker = LinePicker()
    private var mapsKey: List<Pair<String, Long>>? = null
    private val gen = AtomicInteger()
    private val _state = MutableStateFlow(LinePickState())
    val state: StateFlow<LinePickState> = _state

    fun clear() { gen.incrementAndGet(); _state.value = LinePickState() }

    /** Искать у ([x31], [y31]) в пределах [radius31]; [onDone] — нашлось ли (в потоке поиска). */
    fun pick(x31: Int, y31: Int, radius31: Double, maps: List<File>, hint: Map<String, String> = emptyMap(), hintName: String? = null, onDone: (Boolean) -> Unit = {}) {
        val my = gen.incrementAndGet()
        worker.execute {
            if (gen.get() != my) return@execute
            val mk = maps.map { it.absolutePath to it.lastModified() }
            if (mk != mapsKey) { picker.setMaps(maps); mapsKey = mk }
            val l = runCatching { picker.pick(x31, y31, radius31, hint = hint, hintName = hintName) { gen.get() != my } }.getOrNull()
            if (gen.get() != my) return@execute
            if (l != null) _state.value = LinePickState(line = l)
            onDone(l != null)
        }
    }

    /** Название вида линии: ключ строки интерфейса. */
    companion object {
        fun kindKey(l: PickedLine): String = when (l.tag) {
            "waterway" -> when (l.value) {
                "river" -> "app_line_river"; "stream", "brook" -> "app_line_stream"; "canal" -> "app_line_canal"
                "ditch", "drain" -> "app_line_ditch"; else -> "app_line_waterway"
            }
            "highway" -> when (l.value) {
                "path" -> "app_line_path"; "footway", "pedestrian", "steps" -> "app_line_footway"; "track" -> "app_line_track"
                "bridleway" -> "app_line_bridleway"; "cycleway" -> "app_line_cycleway"; else -> "app_line_road"
            }
            "railway" -> "app_line_railway"
            "aerialway" -> "app_line_aerialway"
            else -> "app_line_other"
        }
    }
}
