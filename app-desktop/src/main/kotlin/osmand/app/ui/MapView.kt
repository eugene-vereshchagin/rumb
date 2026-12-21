package osmand.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import osmand.app.MapController
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/**
 * Карта на весь размер: картинка из ядра + мышь.
 * Левая кнопка — перетаскивание (с инерцией), колесо — зум вокруг курсора,
 * двойной щелчок — приблизить, правая кнопка — поворот (влево-вправо) и наклон (вверх-вниз),
 * правый щелчок без движения — меню точки карты.
 */
@Composable
fun MapView(
    map: MapController, modifier: Modifier = Modifier,
    onTap: (Offset) -> Unit = {},
    /** Правый щелчок без движения — контекстное меню точки карты (как долгое нажатие в OsmAnd). */
    onContextTap: (Offset) -> Unit = {},
    /** Мышь над картой (без нажатия); null — ушла с карты. */
    onHover: (Offset?) -> Unit = {},
    /** Карту сдвинули или повернули мышью — ведение за местом прекращается (как в OsmAnd). */
    onUserMove: () -> Unit = {},
    /** Нажатие левой кнопкой: true — перетаскивание забрал вызывающий (точка маршрута), карта не двигается. */
    onGrab: (Offset) -> Boolean = { false },
    /** Перетаскивание забранного: позиция мыши; [done] — кнопку отпустили. */
    onGrabMove: (Offset, done: Boolean) -> Unit = { _, _ -> },
) {
    val grab by androidx.compose.runtime.rememberUpdatedState(onGrab)
    val grabMove by androidx.compose.runtime.rememberUpdatedState(onGrabMove)
    val userMove by androidx.compose.runtime.rememberUpdatedState(onUserMove)
    val hover by androidx.compose.runtime.rememberUpdatedState(onHover)
    val tap by androidx.compose.runtime.rememberUpdatedState(onTap)
    val contextTap by androidx.compose.runtime.rememberUpdatedState(onContextTap)
    val image by map.image.collectAsState()
    val scope = rememberCoroutineScope()
    var inertia: Job? = null

    Canvas(
        modifier
            .fillMaxSize()
            .onSizeChanged { map.resize(it.width, it.height) }
            .pointerInput(Unit) {
                val tracker = VelocityTracker()
                var last = Offset.Zero
                var pressPos = Offset.Zero
                var rotating = false
                var dragging = false
                var moved = false
                var lastClickTime = 0L
                var lastClickPos = Offset.Zero
                var grabbed = false
                var lastMoveTime = 0L
                var pathPx = 0f; var pressTime = 0L
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        val ch = e.changes.firstOrNull() ?: continue
                        when (e.type) {
                            PointerEventType.Press -> {
                                inertia?.cancel()
                                last = ch.position
                                pressPos = ch.position
                                rotating = e.buttons.isSecondaryPressed
                                dragging = e.buttons.isPrimaryPressed || rotating
                                moved = false
                                tracker.resetTracking()
                                pathPx = 0f; pressTime = ch.uptimeMillis
                                tracker.addPosition(ch.uptimeMillis, ch.position)
                                grabbed = !rotating && e.buttons.isPrimaryPressed && grab(ch.position)
                            }
                            PointerEventType.Exit -> hover(null)
                            PointerEventType.Move -> if (grabbed) {
                                if (hypot(ch.position.x - pressPos.x, ch.position.y - pressPos.y) > 3) moved = true
                                if (moved) grabMove(ch.position, false)
                                ch.consume()
                            } else if (!dragging) hover(ch.position) else {
                                val d = ch.position - last
                                last = ch.position
                                if (!moved && hypot(ch.position.x - pressPos.x, ch.position.y - pressPos.y) > 3) { moved = true; userMove() }
                                if (rotating) {
                                    map.rotateBy(-d.x * 0.3f)
                                    map.tiltBy(d.y * 0.25f)
                                } else {
                                    map.panBy(d.x, d.y)
                                    pathPx += hypot(d.x, d.y)
                                    tracker.addPosition(ch.uptimeMillis, ch.position)
                                    lastMoveTime = ch.uptimeMillis
                                }
                                ch.consume()
                            }
                            PointerEventType.Release -> if (grabbed && moved) {
                                grabbed = false; dragging = false
                                grabMove(ch.position, true)
                            } else if (dragging) {
                                grabbed = false
                                dragging = false
                                if (rotating && !moved) {
                                    contextTap(ch.position)
                                } else if (!rotating && moved) {
                                    // отпускание — тоже отсчёт: остановился и отпустил — скорость ноль;
                                    // после паузы инерции нет вовсе; скорость ограничена (иначе два
                                    // события с близким временем давали прыжок за тысячи километров)
                                    tracker.addPosition(ch.uptimeMillis, ch.position)
                                    val v = tracker.calculateVelocity()
                                    val speed = hypot(v.x, v.y)
                                    val c = map.camera.value
                                    osmand.bridge.MapInputLog.log("перетаскивание: путь %.0f px за %d мс, смещение %.0f,%.0f, зум %.2f, наклон %.1f, скорость %.0f px/с, пауза перед отпусканием %d мс%s".format(
                                        pathPx, ch.uptimeMillis - pressTime, ch.position.x - pressPos.x, ch.position.y - pressPos.y, c.zoom, c.elevation, speed,
                                        ch.uptimeMillis - lastMoveTime, if (speed > 300f && ch.uptimeMillis - lastMoveTime < 80) " → инерция" else ""))
                                    if (speed > 300f && ch.uptimeMillis - lastMoveTime < 80) {
                                        val k = if (speed > MAX_FLING) MAX_FLING / speed else 1f
                                        inertia = scope.launch { fling(map, v.x * k, v.y * k) }
                                    }
                                } else if (!rotating && !moved) {
                                    // двойной щелчок — приблизить в точке
                                    val now = ch.uptimeMillis
                                    if (now - lastClickTime < 350 && (ch.position - lastClickPos).getDistance() < 8) {
                                        map.zoomAround(1f, ch.position.x, ch.position.y)
                                        lastClickTime = 0
                                    } else {
                                        lastClickTime = now
                                        lastClickPos = ch.position
                                        tap(ch.position)
                                    }
                                }
                            }
                            PointerEventType.Scroll -> {
                                inertia?.cancel()
                                val dy = ch.scrollDelta.y
                                osmand.bridge.MapInputLog.log("колесо: %.3f (x %.3f), зум %.2f".format(dy, ch.scrollDelta.x, map.camera.value.zoom))
                                if (abs(dy) > 0f) {
                                    map.zoomAround(-dy * 0.25f, ch.position.x, ch.position.y)
                                    // под мышью теперь другое место — пусть подсказка и координаты обновятся
                                    if (!dragging) hover(ch.position)
                                }
                                ch.consume()
                            }
                            else -> {}
                        }
                    }
                }
            }
    ) {
        val frame = image
        // фон, пока нет кадра (цвет суши в стиле OsmAnd); под кадром не заливаем — на 4K это
        // лишний проход по 32 МБ на каждый кадр
        if (frame == null || frame.image.width < size.width || frame.image.height < size.height) drawRect(Color(0xFFEDEAE6))
        if (frame == null) return@Canvas
        val img = frame.image
        // Кадр уже в порядке байт экрана и строками сверху вниз: рисуется простым копированием.
        // Любое преобразование здесь (отражение, фильтрация) на 4K стоит десятки миллисекунд на кадр.
        val sz = IntSize(img.width, img.height)
        drawImage(img, IntOffset.Zero, sz, IntOffset.Zero, sz, filterQuality = FilterQuality.None)
        map.frameDrawn(frame)
    }
}

/** Наибольшая скорость инерции, пикселей в секунду: дальше ~1000 px карта по инерции не уходит. */
private const val MAX_FLING = 3500f

/** Инерция после перетаскивания: скорость затухает за ~0,3 с. */
private suspend fun fling(map: MapController, vx0: Float, vy0: Float) {
    var vx = vx0
    var vy = vy0
    var t = System.nanoTime()
    val jumps = map.jumps
    // карту перевели из кода (к точке, к области) — инерция больше не нужна
    while (kotlinx.coroutines.currentCoroutineContext().isActive && hypot(vx, vy) > 20f && map.jumps == jumps) {
        delay(16)
        val now = System.nanoTime()
        val dt = (now - t) / 1e9f
        t = now
        map.panBy(vx * dt, vy * dt)
        val k = exp(-dt / 0.3f)
        vx *= k
        vy *= k
    }
}
