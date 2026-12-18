package osmand.app.dev

import net.osmand.core.jni.FColorARGB
import net.osmand.core.jni.PointI
import net.osmand.core.jni.QVectorPointI
import net.osmand.core.jni.VectorLineBuilder
import net.osmand.core.jni.VectorLinesCollection
import osmand.bridge.Camera
import osmand.bridge.MapFrame
import osmand.bridge.MapLook
import osmand.bridge.MapRenderThread
import osmand.bridge.MercatorMath
import osmand.bridge.NativeExit
import osmand.bridge.OsmAndCoreRuntime
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Опыт: какие настройки VectorLine ядро рисует. --args=<out.png> <вариант> */
fun main(args: Array<String>) {
    val out = File(args[0])
    val variant = args.getOrElse(1) { "default" }
    var last: MapFrame? = null
    val t = MapRenderThread(OsmAndCoreRuntime.defaultMapsDir(), MapLook(), OsmAndCoreRuntime.defaultStylesDir(), Camera(41.6941, 44.8015, 12f),
        onFrame = { last = it })
    t.start()
    println("ready: ${t.awaitReady()}")
    t.post { resize(800, 600) }
    Thread.sleep(3000)
    t.post {
        val r = renderer
        val c = VectorLinesCollection()
        val pts = QVectorPointI()
        for (i in 0..20) pts.add(PointI(MercatorMath.x31(44.75 + i * 0.005), MercatorMath.y31(41.67 + i * 0.002)))
        val b = VectorLineBuilder().setLineId(1).setBaseOrder(-90000).setLineWidth(20.0)
            .setFillColor(FColorARGB(1f, 1f, 0f, 0f)).setPoints(pts).setIsHidden(false)
        when (variant) {
            "surface" -> b.setSurfaceLineVisibility(true).setElevatedLineVisibility(false)
            "noapprox" -> b.setApproximationEnabled(false)
            "both" -> b.setSurfaceLineVisibility(true).setApproximationEnabled(false)
            "scale1" -> b.setScreenScale(1f)
            "scale4" -> b.setScreenScale(4f)
            "outline" -> b.setOutlineWidth(6.0).setOutlineColor(FColorARGB(1f, 1f, 1f, 1f))
        }
        b.buildAndAddToCollection(c)
        r.addSymbolsProvider(c)
        keep = c
        println("lines=${c.lines.size()}")
    }
    Thread.sleep(4000)
    val f = last!!
    val img = BufferedImage(f.width, f.height, BufferedImage.TYPE_INT_RGB)
    for (y in 0 until f.height) for (x in 0 until f.width) {
        val i = ((f.height - 1 - y) * f.width + x) * 4
        val p = f.rgbaBottomUp
        img.setRGB(x, y, ((p[i].toInt() and 255) shl 16) or ((p[i + 1].toInt() and 255) shl 8) or (p[i + 2].toInt() and 255))
    }
    ImageIO.write(img, "png", out)
    NativeExit.now(0)
}

private var keep: Any? = null
