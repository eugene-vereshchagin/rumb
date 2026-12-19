package osmand.bridge

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Отдельный поток, владеющий OpenGL-контекстом и рендерером ядра.
 * Интерфейс шлёт команды ([post]) и получает готовые кадры через [onFrame].
 * Кадры рисуются, пока ядро не простаивает или пока приходят команды; в покое поток спит.
 *
 * Ядро запускается сразу в [start] (контекст EGL и initializeRendering), чтобы успеть до того,
 * как интерфейс создаст свой OpenGL-контекст: иначе инициализация ядра срывается
 * (наблюдалось под Xvfb и на NVIDIA). Дождаться готовности — [awaitReady].
 */
class MapRenderThread(
    private val mapsDir: File,
    private val look: MapLook,
    private val stylesDir: File?,
    private val initialCamera: Camera,
    private val onFrame: (MapFrame) -> Unit,
    private val onError: (Throwable) -> Unit = { it.printStackTrace() },
    /** Читать кадры прямо в память интерфейса (см. [FrameTarget]); без него — в [MapFrame.bgra]. */
    private val target: FrameTarget? = null,
) : AutoCloseable {

    private val commands = LinkedBlockingQueue<MapRenderSession.() -> Unit>()
    @Volatile
    private var running = true
    private val ready = CountDownLatch(1)
    private val stopped = CountDownLatch(1)
    @Volatile
    var startError: Throwable? = null
        private set
    private val thread = Thread(::loop, "osmand-map-render").apply { isDaemon = true }

    fun start() = apply { thread.start() }

    /** Ждёт запуска ядра. Возвращает ошибку запуска или null, если всё хорошо. */
    fun awaitReady(timeoutSec: Long = 20): Throwable? {
        if (!ready.await(timeoutSec, TimeUnit.SECONDS)) return IllegalStateException("ядро не запустилось за $timeoutSec с")
        return startError
    }

    /** Выполнить действие над сессией в потоке отрисовки. */
    /** Запрос без изменения карты (координаты точки экрана и т. п.): кадр после него не рисуется. */
    private class Query(val block: MapRenderSession.() -> Unit) : (MapRenderSession) -> Unit {
        override fun invoke(s: MapRenderSession) = s.block()
    }

    fun query(block: MapRenderSession.() -> Unit) {
        commands.add(Query(block))
    }

    fun post(cmd: MapRenderSession.() -> Unit) {
        commands.add(cmd)
    }

    private fun loop() {
        // Ни контекст, ни сессию не освобождаем: см. parkForever()
        val session: MapRenderSession
        try {
            OsmAndCoreRuntime.init(OsmAndCoreRuntime.defaultCoreDir())
            EglOffscreenContext.create()
            session = MapRenderSession(mapsDir, look, stylesDir)
            session.setCamera(initialCamera)
            session.resize(16, 16) // initializeRendering — сразу, до окна
        } catch (t: Throwable) {
            startError = t
            ready.countDown()
            onError(t)
            parkForever()
        }
        ready.countDown()
        try {
            var settledFrames = 0
            var sizeKnown = false
            while (running) {
                // Всё нарисовано и ядро простаивает — ждём команду, иначе крутим кадры
                val waiting = settledFrames >= 2 || !sizeKnown
                val cmd = if (waiting) commands.poll(50, TimeUnit.MILLISECONDS) else commands.poll()
                // ядро просило кадр (догрузились символы или тайлы) — рисуем, даже если команд нет
                val requested = session.takeFrameRequest()
                if (requested) settledFrames = 0
                else if (cmd == null && waiting) continue
                if (cmd != null) {
                    var changed = cmd !is Query
                    session.cmd()
                    while (true) {
                        val next = commands.poll() ?: break
                        if (next !is Query) changed = true
                        session.next()
                    }
                    if (changed) settledFrames = 0
                    else if (waiting && !requested) continue  // одни запросы — карта не менялась, кадр не нужен
                }
                sizeKnown = session.width > 16 || session.height > 16
                if (!sizeKnown) continue
                // кадры только ради догрузки (без команд) — не чаще ~30 в секунду, а когда ядро
                // уже в покое и ждём лишь обновления символов (после правки слоёв, например
                // метки местоположения раз в секунду) — раз в интервал их обновления; команда
                // (движение карты) прерывает ожидание и рисуется сразу
                if (cmd == null) {
                    val minGap = if (lastSettlingOnly && !requested) MapRenderSession.SYMBOLS_UPDATE_INTERVAL_MS * 1_000_000L else MIN_LOADING_FRAME_NANOS
                    val wait = minGap - (System.nanoTime() - lastFrameAt)
                    if (wait > 1_000_000) commands.poll(wait / 1_000_000, TimeUnit.MILLISECONDS)?.let { c -> session.c(); settledFrames = 0 }
                }
                if (DEBUG_LOOP) {
                    when { cmd != null -> dbgCmd++; requested -> dbgReq++; else -> dbgBusy++ }
                    val now = System.nanoTime()
                    if (now - dbgAt > 2_000_000_000L) {
                        System.err.println("[loop] за 2 с: команды $dbgCmd, запросы ядра $dbgReq, ядро не в покое $dbgBusy (idle ядра ${session.isIdle})")
                        dbgCmd = 0; dbgReq = 0; dbgBusy = 0; dbgAt = now
                    }
                }
                // интерфейс ещё не показал прошлый кадр — ждём, выполняя команды (запросы
                // координат и т. п. не должны стоять); свёрнутое окно кадров не получает вовсе
                if (target != null) {
                    while (running && !target.canAccept()) commands.poll(4, TimeUnit.MILLISECONDS)?.let { c -> session.c() }
                    if (!running) break
                }
                val frame = session.renderFrame(readback = true, target = target)
                if (frame == null) {
                    Thread.sleep(2)
                    continue
                }
                lastFrameAt = System.nanoTime()
                lastSettlingOnly = frame.settlingOnly
                onFrame(frame)
                settledFrames = if (frame.idle) settledFrames + 1 else 0
            }
        } catch (t: Throwable) {
            onError(t)
        }
        parkForever()
    }

    /**
     * Поток с текущим EGL-контекстом не должен завершаться: драйвер NVIDIA падает, освобождая
     * данные потока (как и при releaseRendering/eglMakeCurrent(NO_CONTEXT)). Спим до выхода процесса.
     */
    private var lastFrameAt = 0L
    private var lastSettlingOnly = false
    private val MIN_LOADING_FRAME_NANOS = 33_000_000L
    private var dbgCmd = 0; private var dbgReq = 0; private var dbgBusy = 0; private var dbgAt = 0L
    private val DEBUG_LOOP = System.getProperty("osmand.debugLoop") != null

    private fun parkForever(): Nothing {
        stopped.countDown()
        while (true) {
            try {
                Thread.sleep(Long.MAX_VALUE)
            } catch (_: InterruptedException) {
            }
        }
    }

    /** Останавливает отрисовку (без освобождения ресурсов ядра); после этого процесс можно завершать. */
    override fun close() {
        running = false
        stopped.await(3, TimeUnit.SECONDS)
    }
}
