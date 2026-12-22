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
 * -Dcheck.at=lat,lon,zoom — место; -Dcheck.minColors=N — код 1, если в кадре меньше N цветов
 * (карта не нарисовалась) — для проверки в CI.
 * С пустым кэшем шейдеров видеокарты первый кадр — через ~35 с.
 */
fun main(args: Array<String>) {
    val out = File(args.getOrElse(0) { "build/thread-check.png" })
    var last: MapFrame? = null
    var count = 0
    var sum = 0.0
    val at = (System.getProperty("check.at") ?: "41.6941,44.8015,12").split(",")
    val t = MapRenderThread(OsmAndCoreRuntime.defaultMapsDir(), MapLook(), OsmAndCoreRuntime.defaultStylesDir(), Camera(at[0].toDouble(), at[1].toDouble(), at[2].toFloat()),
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
    // после сдвига — дождаться новых плиток: кадр «готов» секунду подряд (не дольше checkWait)
    val t1 = System.currentTimeMillis()
    var idleSince = 0L
    while (System.currentTimeMillis() - t1 < limit) {
        val now = System.currentTimeMillis()
        if (last?.idle != true) idleSince = 0L else if (idleSince == 0L) idleSince = now
        if (idleSince > 0 && now - idleSince >= 1000) break
        Thread.sleep(20)
    }
    println("дорисовано после сдвига: ${last?.idle == true}, ещё ${System.currentTimeMillis() - t1} мс")
    val f = last
    println("кадров $count, среднее %.1f мс".format(sum / count.coerceAtLeast(1)))
    var colors = 0
    if (f != null) {
        val img = BufferedImage(f.width, f.height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until f.height) for (x in 0 until f.width) {
            img.setRGB(x, y, f.rgb(x, y))
        }
        ImageIO.write(img, "png", out)
        colors = img.getRGB(0, 0, f.width, f.height, null, 0, f.width).toHashSet().size
        println("цветов в кадре: $colors")
    }
    val min = System.getProperty("check.minColors")?.toInt() ?: 0
    NativeExit.now(if (colors < min) 1 else 0)
}
