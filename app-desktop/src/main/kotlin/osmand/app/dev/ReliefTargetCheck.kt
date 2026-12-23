package osmand.app.dev

import osmand.app.Palettes
import osmand.bridge.Camera
import osmand.bridge.GlContext
import osmand.bridge.MapLook
import osmand.bridge.MapRenderSession
import osmand.bridge.MercatorMath
import osmand.bridge.NativeExit
import osmand.bridge.OsmAndCoreRuntime
import osmand.bridge.Terrain
import java.io.File

/**
 * Переход к месту в горах с рельефом: точка в середине видимой части, в заданном масштабе;
 * координаты под курсором, перетаскивание и масштаб колесом — по поверхности.
 * ./gradlew :app-desktop:dev -PdevMain=osmand.app.dev.ReliefTargetCheckKt --args="relief|flat 90|45" (нужны карта и высоты Грузии)
 */
fun main(args: Array<String>) {
    OsmAndCoreRuntime.init(OsmAndCoreRuntime.defaultCoreDir())
    // свой кэш высот у каждого запуска: запуски идут параллельно
    val cache = File("build/geotiff-check-${ProcessHandle.current().pid()}").also { d -> Runtime.getRuntime().addShutdownHook(Thread { d.deleteRecursively() }) }
    GlContext.create()
    val s = MapRenderSession(OsmAndCoreRuntime.defaultMapsDir(), MapLook(), OsmAndCoreRuntime.defaultStylesDir())
    s.resize(1400, 900)
    s.setTerrain(Terrain(relief = true, paletteDir = Palettes.dir), cache)
    val la = 42.42707; val lo = 44.5158
    fun settle() { val t = System.currentTimeMillis(); while (System.currentTimeMillis() - t < 5_000) { val f = s.renderFrame(readback = false); if (f != null && f.idle) break; Thread.sleep(16) } }
    var bad = 0
    fun check(what: String, ok: Boolean) { println("ПРОВЕРКА ${if (ok) "OK " else "НЕТ"} $what"); if (!ok) bad++ }
    val inset = 630f
    for (relief in listOf(args.getOrElse(0) { "relief" } == "relief")) {
        s.setTerrain(Terrain(relief = relief, paletteDir = Palettes.dir), cache)
        for (az in listOf(0f, 50f)) for (tilt in listOf(args.getOrElse(1) { "90" }.toFloat())) for (z in listOf(14f, 17f, 18f)) {
            s.setCamera(Camera(la - 0.004, lo - 0.004, 14f, az, tilt)); settle()
            s.showGround(la, lo, z, inset); settle()
            val at = s.screenOf(la, lo)
            val back = s.locate(1015f, 450f)
            val off = back?.let { Math.hypot((it.first - la) * 111_200, (it.second - lo) * 82_100) }
            val name = "рельеф=$relief азимут=$az наклон=$tilt масштаб=$z"
            check("$name: точка на $at, под серединой промах %.1f м, видимый масштаб %.2f".format(off ?: -1.0, s.groundZoom),
                at != null && Math.abs(at.first - 1015) < 12 && Math.abs(at.second - 450) < 12 && off != null &&
                    off < 12 * s.unitsPerPixel() * MercatorMath.metersPerUnit31(la) + 1 && Math.abs(s.groundZoom - z) < 0.25f)
        }
        // перетаскивание: место идёт за мышью; масштаб колесом: место под курсором стоит
        s.setCamera(Camera(la, lo, 14f, 0f, 90f)); s.showGround(la, lo, 17f, 0f); settle()
        s.panBy(200f, 100f); settle()
        val d = s.screenOf(la, lo)
        check("рельеф=$relief перетаскивание на 200,100: точка на $d", d != null && Math.abs(d.first - 900) < 12 && Math.abs(d.second - 550) < 12)
        s.zoomAround(s.zoom - 0.5f, 900f, 550f); settle()
        val w = s.screenOf(la, lo)
        check("рельеф=$relief масштаб под курсором: точка на $w", w != null && Math.abs(w.first - 900) < 12 && Math.abs(w.second - 550) < 12)
    }
    println("ПРОВЕРКА ИТОГ: ошибок $bad")
    NativeExit.now(if (bad == 0) 0 else 1)
}
