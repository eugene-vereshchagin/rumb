package osmand.app.dev

import osmand.app.Palettes
import osmand.bridge.Camera
import osmand.bridge.GlContext
import osmand.bridge.MapLook
import osmand.bridge.MapRenderSession
import osmand.bridge.NativeExit
import osmand.bridge.OsmAndCoreRuntime
import osmand.bridge.Terrain
import osmand.bridge.TerrainOverlay
import java.io.File

/**
 * Время догрузки карты до покоя при разных способах крутить ядро.
 * ./gradlew :app-desktop:dev -PdevMain=osmand.app.dev.LoadSpeedKt --args="<режим> [WxH]"
 * Режимы: paced (кадр с чтением раз в 33 мс), fast (кадры подряд без чтения),
 * pump (update() подряд, кадр с чтением раз в 33 мс).
 */
fun main(args: Array<String>) {
    val mode = args.getOrElse(0) { "paced" }
    val (w, h) = args.getOrElse(1) { "3840x2100" }.split("x").map(String::toInt)
    OsmAndCoreRuntime.init(OsmAndCoreRuntime.defaultCoreDir())
    GlContext.create()
    val s = MapRenderSession(OsmAndCoreRuntime.defaultMapsDir(), MapLook(), OsmAndCoreRuntime.defaultStylesDir())
    s.setCamera(Camera(40.5263, 45.1570, 11.75f, azimuth = 0f, elevation = 30f))
    s.resize(w, h)
    s.setTerrain(Terrain(relief = true, paletteDir = Palettes.dir), File("build/geotiff-render"))
    s.setLayers(listOf(osmand.bridge.MapLayer("hillshade", 0.5f, terrain = TerrainOverlay.HILLSHADE)), File("build/tiles"), offline = true)
    // прогрев: шейдеры и т. п.
    val warm = System.nanoTime()
    while (s.renderFrame(readback = false) == null && System.nanoTime() - warm < 60e9) Thread.sleep(5)
    val t0 = System.nanoTime()
    var frames = 0; var updates = 0; var last = 0L
    var cpu0 = java.lang.management.ManagementFactory.getThreadMXBean().currentThreadCpuTime
    while (System.nanoTime() - t0 < 120e9) {
        val now = System.nanoTime()
        val f = when (mode) {
            "fast" -> { frames++; s.renderFrame(readback = false) }
            "pump" -> {
                if (now - last >= 33_000_000) { last = now; frames++; s.renderFrame(readback = true) }
                else { s.updateOnly(); updates++; Thread.sleep(1); null }
            }
            "req" -> {
                // кадр с чтением раз в 33 мс; между ними — кадры без чтения, только по запросу ядра
                if (now - last >= 33_000_000) { last = now; frames++; s.renderFrame(readback = true) }
                else if (s.takeFrameRequest()) { updates++; s.renderFrame(readback = false) }
                else { Thread.sleep(1); null }
            }
            else -> {
                val wait = 33_000_000 - (now - last)
                if (wait > 0) Thread.sleep(wait / 1_000_000)
                last = System.nanoTime(); frames++; s.renderFrame(readback = true)
            }
        }
        if (f != null && f.idle) break
    }
    val sec = (System.nanoTime() - t0) / 1e9
    val cpu = (java.lang.management.ManagementFactory.getThreadMXBean().currentThreadCpuTime - cpu0) / 1e9
    println("РЕЗУЛЬТАТ $mode ${w}x$h: покой через %.1f с, кадров $frames, update $updates, процессор потока %.1f с".format(sec, cpu))
    NativeExit.now(0)
}
