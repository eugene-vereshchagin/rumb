package osmand.app.dev

import osmand.bridge.Camera
import osmand.bridge.EglOffscreenContext
import osmand.bridge.LocationMarker
import osmand.bridge.MapFrame
import osmand.bridge.MapRenderSession
import osmand.bridge.MarkerIcon
import osmand.bridge.NativeExit
import osmand.bridge.OsmAndCoreRuntime

/**
 * Сдвиг метки местоположения виден без выдержки символов: ставим метку, ждём покоя, двигаем
 * и рисуем кадры, пока ядро не в покое (но без settleSymbols). Красный квадрат должен уйти
 * со старого места и появиться на новом.
 * ./gradlew :app-desktop:dev -PdevMain=osmand.app.dev.LocationMoveCheckKt
 */
fun main() {
    OsmAndCoreRuntime.init(OsmAndCoreRuntime.defaultCoreDir())
    EglOffscreenContext.create()
    val s = MapRenderSession(OsmAndCoreRuntime.defaultMapsDir())
    s.setCamera(Camera(41.6941, 44.8015, 14f))
    s.resize(800, 600)
    val px = ByteArray(24 * 24 * 4)
    for (i in px.indices step 4) { px[i] = -1; px[i + 1] = 0; px[i + 2] = 0; px[i + 3] = -1 } // RGBA premul: красный
    val icon = MarkerIcon("red", 24, 24, px)
    fun settle(): MapFrame {
        var f: MapFrame? = null
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < 20_000) {
            f = s.renderFrame() ?: run { Thread.sleep(5); null } ?: continue
            if (f.idle || f.settlingOnly) break
        }
        // ещё пара кадров, без ожидания выдержки
        repeat(2) { f = s.renderFrame() ?: f }
        return f!!
    }
    fun red(f: MapFrame, lat: Double, lon: Double): Boolean {
        val (x, y) = s.screenOf(lat, lon) ?: return false
        val c = f.rgb(x.toInt(), y.toInt())
        return (c shr 16 and 255) > 200 && (c shr 8 and 255) < 60 && (c and 255) < 60
    }
    val a = 41.6941 to 44.8015
    val b = 41.6960 to 44.8050
    s.setLocation(LocationMarker(a.first, a.second, null, null, icon, icon))
    var f = settle()
    Thread.sleep(1600) // выдержка после создания метки
    repeat(5) { f = s.renderFrame() ?: f }
    println("создана: на A=${red(f, a.first, a.second)}, на B=${red(f, b.first, b.second)}")
    s.setLocation(LocationMarker(b.first, b.second, null, null, icon, icon))
    f = s.renderFrame() ?: f
    println("сдвиг, 1-й кадр: на A=${red(f, a.first, a.second)}, на B=${red(f, b.first, b.second)}, settlingOnly=${f.settlingOnly} idle=${f.idle}")
    NativeExit.now(0)
}
