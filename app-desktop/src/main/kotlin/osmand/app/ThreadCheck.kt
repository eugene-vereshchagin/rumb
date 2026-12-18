package osmand.app

import osmand.bridge.Camera
import osmand.bridge.MapLook
import osmand.bridge.MapFrame
import osmand.bridge.MapRenderThread
import osmand.bridge.NativeExit
import osmand.bridge.OsmAndCoreRuntime
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Проверка потока отрисовки без интерфейса: ждёт первый дорисованный кадр, двигает карту,
 * последний кадр — в PNG. ./gradlew :app-desktop:threadCheck --args=out.png
 * Свойства: -PcheckWait=<с> (ждать первый кадр, по умолчанию 3), -PcheckSize=WxH, -PcheckNoPan=1.
 * С пустым кэшем шейдеров видеокарты первый кадр — через ~35 с.
 */
fun main(args: Array<String>) {
    val out = File(args.getOrElse(0) { "build/thread-check.png" })
    var last: MapFrame? = null
    var count = 0
    var sum = 0.0
    val t = MapRenderThread(OsmAndCoreRuntime.defaultMapsDir(), MapLook(), OsmAndCoreRuntime.defaultStylesDir(), Camera(41.6941, 44.8015, 12f),
        onFrame = {
            last = it; count++; sum += it.renderMs
        })
    t.start()
    println("ready: ${t.awaitReady()}")
    val sz = (System.getProperty("check.size") ?: "1280x800").split("x").map(String::toInt)
    t.post { resize(sz[0], sz[1]) }
    val t0 = System.currentTimeMillis()
    val limit = (System.getProperty("check.waitSec") ?: "3").toLong() * 1000
    var firstIdle = -1L
    while (System.currentTimeMillis() - t0 < limit) {
        if (firstIdle < 0 && last?.idle == true) { firstIdle = System.currentTimeMillis() - t0; println("первый готовый кадр через $firstIdle мс (кадр #${last?.frameNo})"); break }
        Thread.sleep(20)
    }
    if (System.getProperty("check.noPan") == null) repeat(60) { t.post { panBy(5f, 0f) }; Thread.sleep(16) }
    Thread.sleep(2000)
    val f = last
    println("кадров $count, среднее %.1f мс".format(sum / count.coerceAtLeast(1)))
    if (f != null) {
        val img = BufferedImage(f.width, f.height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until f.height) for (x in 0 until f.width) {
            val i = ((f.height - 1 - y) * f.width + x) * 4
            val p = f.rgbaBottomUp
            img.setRGB(x, y, ((p[i].toInt() and 255) shl 16) or ((p[i + 1].toInt() and 255) shl 8) or (p[i + 2].toInt() and 255))
        }
        ImageIO.write(img, "png", out)
    }
    NativeExit.now(0)
}
