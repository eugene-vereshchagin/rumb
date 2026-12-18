package osmand.app

import osmand.bridge.EglOffscreenContext
import osmand.bridge.MapRenderSession
import osmand.bridge.NativeExit
import osmand.bridge.OsmAndCoreRuntime
import java.io.File
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/**
 * Замер живой карты без интерфейса: кадры не ждут догрузки данных, как в настоящем окне.
 * Для каждого зума: время до полного кадра, затем 240 кадров перетаскивания и 60 кадров зума.
 * Аргументы: [ширина] [высота] [папка для скриншотов]
 */
fun main(args: Array<String>) {
    val w = args.getOrNull(0)?.toInt() ?: 1600
    val h = args.getOrNull(1)?.toInt() ?: 900
    val outDir = File(args.getOrNull(2) ?: "build/bench").apply { mkdirs() }
    val t0 = System.nanoTime()
    OsmAndCoreRuntime.init(OsmAndCoreRuntime.defaultCoreDir())
    EglOffscreenContext.create().use {
        MapRenderSession(OsmAndCoreRuntime.defaultMapsDir()).use { s ->
            s.resize(w, h)
            println("Инициализация ядра и контекста: %.0f мс, окно %dx%d".format(ms(t0), w, h))
            println("зум | до полного кадра | перетаскивание: кадр p50/p95/max, чтение p50 | зум-анимация p50/p95 | догрузка после")
            val zooms = (System.getProperty("bench.zooms") ?: "8,12,15,17").split(",").map { it.trim().toFloat() }
            for (z in zooms) {
                s.setLatLon(41.6941, 44.8015)
                s.setZoomLevel(z)
                val settle = settle(s)
                saveFrame(s, File(outDir, "live-z${z.toInt()}.png"))

                val pan = ArrayList<Double>()
                val read = ArrayList<Double>()
                repeat(240) { i ->
                    // ~8 пикселей за кадр, по кругу — как перетаскивание мышью
                    val a = i / 240.0 * 2 * Math.PI
                    s.panBy((8 * Math.cos(a)).toFloat(), (8 * Math.sin(a)).toFloat())
                    val f = s.renderFrame(readback = true)
                    if (f != null) {
                        pan += f.renderMs + f.readbackMs
                        read += f.readbackMs
                    }
                }
                val zoomTimes = ArrayList<Double>()
                repeat(60) { i ->
                    s.zoomAround(z + if (i < 30) i / 30f else (60 - i) / 30f, w * 0.6f, h * 0.4f)
                    s.renderFrame(readback = true)?.let { zoomTimes += it.renderMs + it.readbackMs }
                }
                val after = settle(s)
                println(
                    "%3d | %6.0f мс | %5.1f / %5.1f / %5.1f мс, %4.1f мс (%d кадров) | %5.1f / %5.1f мс | %5.0f мс".format(
                        z.toInt(), settle, pct(pan, 50), pct(pan, 95), pan.maxOrNull() ?: 0.0, pct(read, 50), pan.size,
                        pct(zoomTimes, 50), pct(zoomTimes, 95), after
                    )
                )
            }
            // Наклон и поворот
            s.setZoomLevel(15f)
            s.setElevationAngle(45f)
            s.setAzimuth(30f)
            settle(s)
            saveFrame(s, File(outDir, "live-z15-tilt.png"))
            println("Скриншоты: ${outDir.absolutePath}")
            System.out.flush()
        }
    }
    // Выход без деструкторов: иначе драйвер NVIDIA падает при завершении
    NativeExit.now(0)
}

/** Крутит кадры, пока ядро не догрузит всё; возвращает время в мс. */
private fun settle(s: MapRenderSession): Double {
    val t = System.nanoTime()
    var idleInRow = 0
    while (idleInRow < 3 && ms(t) < 60_000) {
        val f = s.renderFrame(readback = false)
        if (f == null) Thread.sleep(2)
        idleInRow = if (s.isIdle) idleInRow + 1 else 0
        if (s.isIdle) Thread.sleep(10)
    }
    return ms(t)
}

private fun saveFrame(s: MapRenderSession, file: File) {
    var f = s.renderFrame(readback = true)
    while (f == null) {
        Thread.sleep(2); f = s.renderFrame(readback = true)
    }
    val img = BufferedImage(f.width, f.height, BufferedImage.TYPE_INT_RGB)
    val px = f.rgbaBottomUp
    for (y in 0 until f.height) {
        val row = (f.height - 1 - y) * f.width * 4
        for (x in 0 until f.width) {
            val i = row + x * 4
            img.setRGB(x, y, ((px[i].toInt() and 255) shl 16) or ((px[i + 1].toInt() and 255) shl 8) or (px[i + 2].toInt() and 255))
        }
    }
    ImageIO.write(img, "png", file)
}

private fun ms(t: Long) = (System.nanoTime() - t) / 1e6

private fun pct(v: List<Double>, p: Int): Double {
    if (v.isEmpty()) return 0.0
    val s = v.sorted()
    return s[((p / 100.0 * s.size).toInt()).coerceAtMost(s.size - 1)]
}
