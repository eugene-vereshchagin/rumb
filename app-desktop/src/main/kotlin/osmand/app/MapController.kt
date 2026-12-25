package osmand.app

import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import osmand.bridge.Camera
import osmand.bridge.MapLook
import osmand.bridge.MapFrame
import osmand.bridge.MapRenderSession
import osmand.bridge.MapRenderThread
import java.io.File

/** Статистика отрисовки для отладочной плашки. */
data class RenderStats(val fps: Double = 0.0, val renderMs: Double = 0.0, val readMs: Double = 0.0, val size: String = "")

/**
 * Карта для интерфейса: держит поток отрисовки ядра, отдаёт кадры и положение камеры.
 * Методы можно звать из потока интерфейса — всё уходит командами в поток отрисовки.
 */
class MapController(settings: AppSettings, initialLook: MapLook, stylesDir: File?) {

    private val _image = MutableStateFlow<ShownFrame?>(null)
    val image: StateFlow<ShownFrame?> = _image

    // Отладка: OSMAND_DUMP_FRAMES=<папка> — сохранять кадры ядра (раз в 2 с и каждый дорисованный) и писать статистику
    private val dumpDir = System.getenv("OSMAND_DUMP_FRAMES")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
    // кадры — прямо в буферы Skia; для отладочных снимков нужны пиксели в кадре, поэтому старый путь
    private val buffers = if (dumpDir == null) MapFrameBuffers() else null

    /** Интерфейс нарисовал кадр: можно готовить следующий. */
    fun frameDrawn(f: ShownFrame) { buffers?.drawn(f) }

    private val _camera = MutableStateFlow(settings.camera)
    val camera: StateFlow<Camera> = _camera

    private val _stats = MutableStateFlow(RenderStats())
    val stats: StateFlow<RenderStats> = _stats

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    /** Первый полностью дорисованный кадр уже был. До него при первом запуске видеокарта компилирует шейдеры (~30 с). */
    /** Метров в пикселе в центре карты — для масштабной линейки. */
    private val _metersPerPixel = MutableStateFlow(0.0)
    val metersPerPixel: StateFlow<Double> = _metersPerPixel

    private val _firstFrameReady = MutableStateFlow(false)
    val firstFrameReady: StateFlow<Boolean> = _firstFrameReady

    private var firstFrameAt = 0L
    private var statsWindowStart = System.nanoTime()
    private var statsFrames = 0
    private var statsRender = 0.0
    private var statsRead = 0.0

    private val thread = MapRenderThread(
        mapsDir = settings.mapsDir,
        look = initialLook,
        stylesDir = stylesDir,
        initialCamera = settings.camera,
        onFrame = ::onFrame,
        target = buffers,
        mapsOff = settings.mapsOff,
        indexCacheDir = java.io.File(AppPaths.cacheDir, "obf-index"),
        onError = { t ->
            osmand.model.log.Log.e("map", "ошибка ядра карты", t)
            _error.value = t.message ?: t.toString()
        },
    ).start()

    /** Дождаться запуска ядра (до создания окна, см. [MapRenderThread]). */
    fun awaitReady(): Throwable? = thread.awaitReady()

    private var lastDump = 0L
    private var lastIdle = false

    private fun dump(f: MapFrame) {
        val now = System.currentTimeMillis()
        val settled = f.idle && !lastIdle
        lastIdle = f.idle
        if (dumpDir == null || (now - lastDump < 2000 && !settled)) return
        lastDump = now
        System.err.println("frame #${f.frameNo} ${f.width}x${f.height} render=%.1f idle=${f.idle} cam=${f.camera}".format(f.renderMs))
        val img = java.awt.image.BufferedImage(f.width, f.height, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until f.height) for (x in 0 until f.width) img.setRGB(x, y, f.rgb(x, y))
        runCatching { javax.imageio.ImageIO.write(img, "png", File(dumpDir, "frame-${f.frameNo}.png")) }
            .onFailure { System.err.println("кадр не сохранён: $it") }
    }

    private var wasIdle = false
    private val _settled = MutableStateFlow(0)
    /** Меняется, когда карта дорисовалась (после сдвига или загрузки рельефа): места на экране считать уже можно. */
    val settled: StateFlow<Int> = _settled

    private fun onFrame(f: MapFrame) {
        dump(f)
        if (f.idle && !wasIdle) _settled.value++
        wasIdle = f.idle
        _image.value = buffers?.publish() ?: run {
            val info = ImageInfo(f.width, f.height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
            ShownFrame(Image.makeRaster(info, f.bgra, f.width * 4).toComposeImageBitmap(), f.frameNo)
        }
        _camera.value = f.camera
        _metersPerPixel.value = f.metersPerPixel
        if (routePts.isNotEmpty()) updateRouteScreen()
        grabPoint?.let { g -> thread.query { grabScreen = screenOf(g.first, g.second) } }
        // готово: карта дорисовалась или кадры идут уже 4 с (при ведении за местом карта
        // всё время в движении и «покоя» может не быть)
        if (firstFrameAt == 0L) firstFrameAt = System.nanoTime()
        if (f.idle || System.nanoTime() - firstFrameAt > 4_000_000_000L) _firstFrameReady.value = true
        statsFrames++
        statsRender += f.renderMs
        statsRead += f.readbackMs
        val now = System.nanoTime()
        val dt = (now - statsWindowStart) / 1e9
        if (dt >= 0.5) {
            _stats.value = RenderStats(statsFrames / dt, statsRender / statsFrames, statsRead / statsFrames, "${f.width}×${f.height}")
            statsWindowStart = now
            statsFrames = 0
            statsRender = 0.0
            statsRead = 0.0
        }
    }

    fun resize(w: Int, h: Int) { widthPx = w; heightPx = h; thread.post { resize(w, h) } }
    fun panBy(dx: Float, dy: Float) = thread.post { panBy(dx, dy) }
    fun zoomAround(delta: Float, px: Float, py: Float) = thread.post { zoomAround(zoom + delta, px, py) }
    fun zoomBy(delta: Float) = thread.post { setZoomLevel(zoom + delta) }
    fun rotateBy(deg: Float) = thread.post { setAzimuth(azimuth + deg) }
    fun tiltBy(deg: Float) = thread.post { setElevationAngle(elevation + deg) }
    /** Режим 3D (кнопка, как в OsmAnd): плоская карта ↔ наклон 45°. */
    fun toggle3d() = thread.post { setElevationAngle(if (elevation > 80f) 45f else 90f) }
    fun resetNorth() = thread.post { setAzimuth(0f); setElevationAngle(90f) }
    fun setLook(look: MapLook) { osmand.model.log.Log.i("map", "вид: стиль ${look.style}, увеличение ${look.magnifier}, текст ${look.textScale}, плотность ${look.density}, язык ${look.labels}"); thread.post { setLook(look) } }
    fun setMapsDir(dir: File) { osmand.model.log.Log.i("map", "папка карт сменена"); thread.post { setMapsDir(dir) } }
    /** Рельеф (объёмный и цветной слой) по файлам высот папки карт. */
    fun setTerrain(t: osmand.bridge.Terrain) = osmand.model.log.Log.i("map", "рельеф: $t").let { thread.post { setTerrain(t, File(AppPaths.cacheDir, "geotiff-render")) } }
    /** Слои над картой, снизу вверх; тайлы кэшируются в `<cache>/tiles`. */
    fun setMapsOff(off: Set<String>) { thread.post { setMapsOff(off) } }
    fun setMapLabels(on: Boolean) { thread.post { setMapLabels(on) } }
    fun setLayers(l: List<osmand.bridge.MapLayer>, offline: Boolean) { thread.post { setLayers(l, AppPaths.tilesDir, offline) } }
    /** Перечитать папку карт (после скачивания или удаления). */
    fun rescanMaps(obf: Boolean = true, heights: Boolean = true) = thread.post { setMapsDir(mapsDir, force = true, obf = obf, heights = heights) }
    fun goTo(camera: Camera) = jump { setCamera(camera) }

    /** Слева карту закрывает панель (пикселей): точки и треки показываются правее неё. */
    @Volatile
    var leftInsetPx: Float = 0f

    /** Растёт при каждом переходе карты из кода: инерция перетаскивания на нём останавливается. */
    @Volatile
    var jumps = 0
        private set

    private fun jump(block: osmand.bridge.MapRenderSession.() -> Unit) { jumps++; thread.post(block) }

    /** Перейти к точке; зум — не меньше [minZoom]. */
    fun showPoint(lat: Double, lon: Double, minZoom: Float = 14f) = jump {
        showGround(lat, lon, maxOf(groundZoom, minZoom), leftInsetPx)
    }

    /** Показать область целиком (с полями) — по размеру окна карты. */
    fun showArea(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double) = jump {
        val w = maxOf(width - leftInsetPx.toInt(), 1) * 0.8
        val h = maxOf(height, 1) * 0.8
        val dx = (osmand.bridge.MercatorMath.x31(maxLon) - osmand.bridge.MercatorMath.x31(minLon)).toDouble().coerceAtLeast(1.0)
        val dy = (osmand.bridge.MercatorMath.y31(minLat) - osmand.bridge.MercatorMath.y31(maxLat)).toDouble().coerceAtLeast(1.0)
        // единиц сетки на пиксель, чтобы влезло
        val need = maxOf(dx / w, dy / h)
        showGround((minLat + maxLat) / 2, (minLon + maxLon) / 2, groundZoomFor(need).coerceAtMost(17f), leftInsetPx)
    }

    fun setMarkers(list: List<osmand.bridge.MapPointMarker>) = thread.post { setMarkers(list) }
    fun setLines(list: List<osmand.bridge.MapTrackLine>) = thread.post { setLines(list) }
    /** Именованный слой (запись, цели, круги…): линии и значки; пусто — убрать. */
    fun setLayer(key: String, lines: List<osmand.bridge.MapTrackLine>, dots: List<osmand.bridge.MapPointMarker>, order: Int) =
        thread.post { setLayer(key, lines, dots, order) }
    fun setHighlight(lat: Double?, lon: Double?, ring: osmand.bridge.MarkerIcon?) = thread.post { setHighlight(lat, lon, ring) }
    fun setLocation(m: osmand.bridge.LocationMarker?) = thread.post { setLocation(m) }
    /** Заливка скачанных регионов: многоугольники (широта, долгота парами) и цвет. */
    fun setRegions(list: List<Pair<FloatArray, Int>>) = thread.post { setRegions(list) }
    /** Линейка: линия через точки и их значки. */
    fun setMeasure(points: List<Pair<Double, Double>>, argb: Int, widthPx: Float, dot: osmand.bridge.MarkerIcon?) {
        val lats = DoubleArray(points.size) { points[it].first }
        val lons = DoubleArray(points.size) { points[it].second }
        thread.post { setMeasure(lats, lons, argb, widthPx, dot) }
    }
    /** Маршрут: линии участков, какие из них прямые, точки маршрута и их значки. */
    fun setRoute(lines: List<Pair<DoubleArray, DoubleArray>>, straight: List<Boolean>, argb: Int, widthPx: Float,
                 points: List<Pair<Double, Double>>, icons: List<osmand.bridge.MarkerIcon>) {
        val lats = DoubleArray(points.size) { points[it].first }
        val lons = DoubleArray(points.size) { points[it].second }
        routePts = points
        thread.post { setRoute(lines, straight, argb, widthPx, lats, lons, icons) }
        updateRouteScreen()
    }

    /** Точка, которую можно тащить мышью (выбранная своя точка), и где она на экране. */
    @Volatile var grabPoint: Pair<Double, Double>? = null
        set(v) { field = v; if (v == null) grabScreen = null else thread.query { grabScreen = screenOf(v.first, v.second) } }
    @Volatile var grabScreen: Pair<Float, Float>? = null
        private set

    /** Точки маршрута на экране (обновляются после каждого кадра): для перетаскивания мышью. */
    @Volatile var routeScreen: List<Pair<Float, Float>?> = emptyList()
        private set
    @Volatile private var routePts: List<Pair<Double, Double>> = emptyList()
    private fun updateRouteScreen() {
        val pts = routePts
        if (pts.isEmpty()) { routeScreen = emptyList(); return }
        thread.query { routeScreen = pts.map { screenOf(it.first, it.second) } }
    }
    /** Вести карту за местом; [low] — место в нижней части экрана (на 1/4 высоты ниже центра). */
    fun follow(lat: Double, lon: Double, azimuth: Float?, zoom: Float?, low: Boolean) = thread.post {
        follow(lat, lon, azimuth, zoom, if (low) height * 0.25f else 0f, leftInsetPx)
    }

    /** Что под точкой экрана: координаты, значки (свои и объекты карты) и масштаб — в потоке отрисовки. */
    fun pick(px: Float, py: Float, radius: Int, result: (Pair<Double, Double>?, List<osmand.bridge.PickedSymbol>, Double) -> Unit) =
        thread.query { result(locate(px, py), pickAt(px, py, radius), unitsPerPixel()) }

    /** Координаты точки экрана (асинхронно, ответ — в потоке отрисовки). */
    fun locate(px: Float, py: Float, result: (Pair<Double, Double>?, Double) -> Unit) =
        thread.query { result(locate(px, py), unitsPerPixel()) }

    /**
     * Видимая часть карты (правее панели): охват точек экрана по краям и в середине.
     * При сильном наклоне верх экрана может смотреть в небо — такие точки пропускаются.
     */
    fun visibleArea(result: (GeoBounds?) -> Unit) = thread.query {
        val x0 = leftInsetPx.coerceIn(0f, (width - 1).toFloat())
        val xs = listOf(x0, (x0 + width) / 2, width - 1f)
        val ys = listOf(0f, height / 2f, height - 1f)
        val pts = xs.flatMap { x -> ys.mapNotNull { y -> locate(x, y) } }
        result(if (pts.size < 2) null else GeoBounds(pts.minOf { it.first }, pts.minOf { it.second }, pts.maxOf { it.first }, pts.maxOf { it.second }))
    }

    /** Где места на экране (с учётом рельефа); null — не видно. */
    fun project(pts: List<Pair<Double, Double>>, result: (List<Pair<Float, Float>?>) -> Unit) = thread.query { result(pts.map { screenOf(it.first, it.second) }) }
    @Volatile var widthPx = 0; private set
    @Volatile var heightPx = 0; private set

    /** Экран сеткой точек на местности: строки сверху вниз, null — небо. Вместе с тем, что под панелью: её открытие ничего не меняет. */
    fun screenGrid(result: (List<List<Pair<Double, Double>?>>) -> Unit) = thread.query {
        val cols = 9; val rows = 7
        result((0 until rows).map { r -> (0 until cols).map { c -> locate(width * (c + 0.5f) / cols, height * (r + 0.5f) / rows) } })
    }

    /** Остановить отрисовку перед выходом. */
    fun stop() = thread.close()

    companion object {
        const val MIN_ZOOM = MapRenderSession.MIN_ZOOM
        const val MAX_ZOOM = MapRenderSession.MAX_ZOOM
    }
}

/** Прямоугольник широт и долгот. */
data class GeoBounds(val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double) {
    fun contains(lat: Double, lon: Double) = lat in minLat..maxLat && lon in minLon..maxLon
    fun intersects(aMinLat: Double, aMinLon: Double, aMaxLat: Double, aMaxLon: Double) =
        aMinLat <= maxLat && aMaxLat >= minLat && aMinLon <= maxLon && aMaxLon >= minLon
}
