package osmand.app

import androidx.compose.ui.graphics.ImageBitmap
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

    private val _image = MutableStateFlow<ImageBitmap?>(null)
    val image: StateFlow<ImageBitmap?> = _image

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
        onError = { t ->
            t.printStackTrace()
            _error.value = t.message ?: t.toString()
        },
    ).start()

    /** Дождаться запуска ядра (до создания окна, см. [MapRenderThread]). */
    fun awaitReady(): Throwable? = thread.awaitReady()

    // Отладка: OSMAND_DUMP_FRAMES=<папка> — сохранять кадры ядра (раз в 2 с и каждый дорисованный) и писать статистику
    private val dumpDir = System.getenv("OSMAND_DUMP_FRAMES")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }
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
        val p = f.rgbaBottomUp
        for (y in 0 until f.height) for (x in 0 until f.width) {
            val i = ((f.height - 1 - y) * f.width + x) * 4
            img.setRGB(x, y, ((p[i].toInt() and 255) shl 16) or ((p[i + 1].toInt() and 255) shl 8) or (p[i + 2].toInt() and 255))
        }
        runCatching { javax.imageio.ImageIO.write(img, "png", File(dumpDir, "frame-${f.frameNo}.png")) }
            .onFailure { System.err.println("кадр не сохранён: $it") }
    }

    private fun onFrame(f: MapFrame) {
        dump(f)
        val info = ImageInfo(f.width, f.height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE)
        _image.value = Image.makeRaster(info, f.rgbaBottomUp, f.width * 4).toComposeImageBitmap()
        _camera.value = f.camera
        _metersPerPixel.value = f.metersPerPixel
        if (f.idle) _firstFrameReady.value = true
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

    fun resize(w: Int, h: Int) = thread.post { resize(w, h) }
    fun panBy(dx: Float, dy: Float) = thread.post { panBy(dx, dy) }
    fun zoomAround(delta: Float, px: Float, py: Float) = thread.post { zoomAround(zoom + delta, px, py) }
    fun zoomBy(delta: Float) = thread.post { setZoomLevel(zoom + delta) }
    fun rotateBy(deg: Float) = thread.post { setAzimuth(azimuth + deg) }
    fun tiltBy(deg: Float) = thread.post { setElevationAngle(elevation + deg) }
    fun resetNorth() = thread.post { setAzimuth(0f); setElevationAngle(90f) }
    fun setLook(look: MapLook) = thread.post { setLook(look) }
    fun setMapsDir(dir: File) = thread.post { setMapsDir(dir) }
    /** Перечитать папку карт (после скачивания или удаления). */
    fun rescanMaps() = thread.post { setMapsDir(mapsDir, force = true) }
    fun goTo(camera: Camera) = thread.post { setCamera(camera) }

    /** Остановить отрисовку перед выходом. */
    fun stop() = thread.close()

    companion object {
        const val MIN_ZOOM = MapRenderSession.MIN_ZOOM
        const val MAX_ZOOM = MapRenderSession.MAX_ZOOM
    }
}
