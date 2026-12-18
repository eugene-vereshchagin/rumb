package osmand.app.record

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import osmand.app.AppPaths
import osmand.app.location.LocationService
import osmand.app.location.LocationStatus
import osmand.app.places.PlacesController
import osmand.model.location.Fix
import osmand.model.record.RecPoint
import osmand.model.record.RecordConfig
import osmand.model.record.TrackRecorder
import java.io.File
import java.util.concurrent.Executors

/** Состояние записи для интерфейса. */
data class RecordState(
    val active: Boolean = false,
    val paused: Boolean = false,
    /** Запись восстановлена после закрытия приложения (стоит на паузе). */
    val recovered: Boolean = false,
    val points: Int = 0,
    val distance: Double = 0.0,
    val durationMs: Long = 0,
    val climb: Double = 0.0,
    /** Отрезки для карты (снимок). */
    val segments: List<List<RecPoint>> = emptyList(),
    val revision: Int = 0,
    /** Последний сохранённый трек: имя и id (для «показать»). */
    val savedName: String? = null,
    val savedId: String? = null,
)

/**
 * Запись трека с источника местоположения (решение плана, этап 10, п. 1). Точки — в журнал
 * на диске (переживает падение), по «Сохранить» — трек в хранилище (папка rec) и сразу
 * «Был тут?» по нему.
 */
class RecordService(
    private val location: LocationService,
    private val places: PlacesController,
    private val journal: File = File(AppPaths.dataDir, "recording/current.csv"),
) {
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "record").apply { isDaemon = true } }
    private val scope = CoroutineScope(SupervisorJob() + io.asCoroutineDispatcher())
    private val _state = MutableStateFlow(RecordState())
    val state: StateFlow<RecordState> = _state
    private var rec: TrackRecorder? = null
    @Volatile var config = RecordConfig()
        set(v) { field = v; scope.launch { rec?.config = v } }

    init {
        scope.launch {
            rec = runCatching { TrackRecorder.recover(journal, config) }.getOrNull()
            if (rec != null) publish(active = true, paused = true, recovered = true)
            var lastFix: Fix? = null
            location.state.collect { st ->
                val f = st.fix
                if (st.status != LocationStatus.OK || f == null || f === lastFix) return@collect
                lastFix = f
                val r = rec ?: return@collect
                if (_state.value.paused) return@collect
                if (r.add(f)) publish()
            }
        }
    }

    private fun publish(active: Boolean = _state.value.active, paused: Boolean = _state.value.paused,
                        recovered: Boolean = _state.value.recovered) {
        val r = rec
        _state.value = _state.value.copy(
            active = active && r != null, paused = paused, recovered = recovered,
            points = r?.pointCount ?: 0, distance = r?.distance ?: 0.0, durationMs = r?.duration ?: 0,
            climb = r?.climb ?: 0.0,
            segments = r?.segmentsView?.map { it.toList() } ?: emptyList(),
            revision = _state.value.revision + 1,
        )
    }

    fun start() = scope.launch {
        if (rec == null) rec = TrackRecorder.start(journal, config)
        else rec?.breakSegment()
        publish(active = true, paused = false, recovered = false)
    }

    fun pause() = scope.launch { rec?.breakSegment(); publish(paused = true) }

    fun resume() = scope.launch { rec?.breakSegment(); publish(paused = false, recovered = false) }

    /** Закончить: [save] — в хранилище под именем [name] (пусто — по времени начала). */
    fun stop(save: Boolean, name: String = "") = scope.launch {
        val r = rec ?: return@launch
        var savedName: String? = null
        var savedId: String? = null
        if (save && r.pointCount >= 2) {
            val n = name.trim().ifEmpty { r.defaultName() }
            val gpx = File(AppPaths.cacheDir, "recording-${System.currentTimeMillis()}.gpx").also { it.parentFile.mkdirs() }
            r.writeGpx(gpx, n)
            savedId = places.saveRecordedTrack(gpx, n)
            savedName = n
        }
        r.discard()
        rec = null
        _state.value = RecordState(revision = _state.value.revision + 1, savedName = savedName, savedId = savedId)
    }

    fun dismissSaved() { _state.value = _state.value.copy(savedName = null, savedId = null) }

    /** Выход из приложения: журнал закрыть (запись продолжится при следующем запуске). */
    fun close() { rec?.close() }
}
