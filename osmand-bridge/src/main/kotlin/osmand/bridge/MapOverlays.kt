package osmand.bridge

import net.osmand.core.jni.FColorARGB
import net.osmand.core.jni.IMapRenderer
import net.osmand.core.jni.MapMarker
import net.osmand.core.jni.FColorRGB
import net.osmand.core.jni.SWIGTYPE_p_void
import net.osmand.core.jni.MapMarkerBuilder
import net.osmand.core.jni.MapMarkersCollection
import net.osmand.core.jni.PointI
import net.osmand.core.jni.QVectorPointI
import net.osmand.core.jni.SingleSkImage
import net.osmand.core.jni.SkImages
import net.osmand.core.jni.VectorLineBuilder
import net.osmand.core.jni.VectorLinesCollection

/** Картинка значка: пиксели RGBA с premultiplied alpha; [key] — для кэша в ядре. */
class MarkerIcon(val key: String, val width: Int, val height: Int, val rgbaPremul: ByteArray)

/** Точка на карте (избранное). [id] — номер для выбора щелчком. */
data class MapPointMarker(val id: Int, val lat: Double, val lon: Double, val icon: MarkerIcon)

/**
 * Своё местоположение: точка (стоит) или стрелка по курсу [bearing] (едет), круг точности
 * [accuracy] в метрах.
 */
class LocationMarker(
    val lat: Double, val lon: Double, val bearing: Float?, val accuracy: Double?,
    val dot: MarkerIcon, val arrow: MarkerIcon,
)

/** Линия трека: точки в 31-битной сетке, цвет ARGB, ширина в пикселях. */
class MapTrackLine(val id: Int, val x31: IntArray, val y31: IntArray, val argb: Int, val widthPx: Float)

/**
 * Свои слои поверх карты — средствами ядра, как в Android-версии OsmAnd: точки —
 * [MapMarkersCollection] (порядок как у слоя избранного), треки — [VectorLinesCollection]
 * (как у слоя GPX). Работает только в потоке отрисовки.
 */
internal class MapOverlays(private val renderer: IMapRenderer) {
    private var markers: MapMarkersCollection? = null
    private var lines: VectorLinesCollection? = null
    private var highlight: MapMarkersCollection? = null
    private val icons = HashMap<String, SingleSkImage>()
    // Заменённые коллекции не отпускаем сразу: рендерер может ещё держать их символы
    private val retired = ArrayList<Any>()

    /** Значки по ключу «место + картинка»: при обновлении меняются только изменившиеся. */
    private val markerByKey = HashMap<String, ArrayDeque<MapMarker>>()
    private var nextMarkerId = 1

    /**
     * Обновить значки точек в том же наборе: убрать исчезнувшие, добавить новые. Замена набора
     * целиком гасила все значки, пока ядро не загрузит новый (на стоящей карте — секунды).
     */
    fun setMarkers(list: List<MapPointMarker>) {
        val c = markers ?: MapMarkersCollection().also { markers = it; renderer.addSymbolsProvider(it) }
        fun key(m: MapPointMarker) = "${m.lat},${m.lon},${m.icon.key}"
        val wanted = list.groupingBy(::key).eachCount()
        // лишние (с учётом повторов на одном месте) — убрать
        for ((k, q) in markerByKey) {
            while (q.size > (wanted[k] ?: 0)) c.removeMarker(q.removeLast())
        }
        markerByKey.values.removeAll { it.isEmpty() }
        for (m in list) {
            val q = markerByKey.getOrPut(key(m)) { ArrayDeque() }
            if (q.size >= wanted.getValue(key(m))) continue
            q += MapMarkerBuilder()
                .setMarkerId(nextMarkerId++)
                .setBaseOrder(FAVORITES_ORDER)
                .setIsAccuracyCircleSupported(false)
                .setPinIcon(icon(m.icon))
                .setPinIconVerticalAlignment(MapMarker.PinIconVerticalAlignment.CenterVertical)
                .setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.CenterHorizontal)
                .setPosition(PointI(MercatorMath.x31(m.lon), MercatorMath.y31(m.lat)))
                .buildAndAddToCollection(c)
        }
        redraw()
    }

    fun setLines(list: List<MapTrackLine>) {
        val c = VectorLinesCollection()
        var order = TRACKS_ORDER
        for (l in list) {
            if (l.x31.size < 2) continue
            val pts = QVectorPointI()
            for (i in l.x31.indices) pts.add(PointI(l.x31[i], l.y31[i]))
            VectorLineBuilder()
                .setLineId(l.id)
                .setBaseOrder(order--)
                // толщина у ядра — не в пикселях: замер (dev/LineProbe) даёт ≈5,5 единицы на пиксель
                .setLineWidth(l.widthPx * LINE_SCALE)
                .setFillColor(argb(l.argb))
                .setOutlineWidth(l.widthPx * LINE_SCALE * 0.3)
                .setIsHidden(false)
                // по умолчанию ядро рисует только «поднятую» линию (нужны высоты), а по земле — нет
                .setSurfaceLineVisibility(true)
                .setElevatedLineVisibility(false)
                .setOutlineColor(argb(0xB0FFFFFF.toInt()))
                .setPoints(pts)
                .buildAndAddToCollection(c)
        }
        if (System.getProperty("osmand.debugOverlays") != null)
            System.err.println("overlays: lines=${c.lines.size()} points=${list.sumOf { it.x31.size }} first=${list.firstOrNull()?.let { "${it.x31[0]},${it.y31[0]}" }}")
        lines?.let { renderer.removeSymbolsProvider(it); retired += it }
        lines = c
        renderer.addSymbolsProvider(c)
        redraw()
    }

    // Линейка: линия и точки измерения — свои коллекции, поверх треков и точек
    private var measureLine: VectorLinesCollection? = null
    private var measureDots: MapMarkersCollection? = null

    /** Линия измерения через точки ([lats], [lons]) и значки точек [dot]; пусто — убрать. */
    fun setMeasure(lats: DoubleArray, lons: DoubleArray, argb: Int, widthPx: Float, dot: MarkerIcon?) {
        measureLine?.let { renderer.removeSymbolsProvider(it); retired += it }
        measureDots?.let { renderer.removeSymbolsProvider(it); retired += it }
        measureLine = null
        measureDots = null
        if (lats.isEmpty()) return redraw()
        if (lats.size >= 2) {
            val c = VectorLinesCollection()
            val pts = QVectorPointI()
            for (i in lats.indices) pts.add(PointI(MercatorMath.x31(lons[i]), MercatorMath.y31(lats[i])))
            VectorLineBuilder()
                .setLineId(1)
                .setBaseOrder(MEASURE_LINE_ORDER)
                .setLineWidth(widthPx * LINE_SCALE)
                .setFillColor(argb(argb))
                .setOutlineWidth(widthPx * LINE_SCALE * 0.3)
                .setOutlineColor(argb(0xD0FFFFFF.toInt()))
                .setIsHidden(false)
                .setSurfaceLineVisibility(true)
                .setElevatedLineVisibility(false)
                .setPoints(pts)
                .buildAndAddToCollection(c)
            measureLine = c
            renderer.addSymbolsProvider(c)
        }
        if (dot != null) {
            val c = MapMarkersCollection()
            for (i in lats.indices) MapMarkerBuilder()
                .setBaseOrder(MEASURE_DOTS_ORDER)
                .setIsAccuracyCircleSupported(false)
                .setPinIcon(icon(dot))
                .setPinIconVerticalAlignment(MapMarker.PinIconVerticalAlignment.CenterVertical)
                .setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.CenterHorizontal)
                .setPosition(PointI(MercatorMath.x31(lons[i]), MercatorMath.y31(lats[i])))
                .buildAndAddToCollection(c)
            measureDots = c
            renderer.addSymbolsProvider(c)
        }
        redraw()
    }

    /** Подсветка выбранной точки (кольцо под значком); null — убрать. */
    fun setHighlight(lat: Double?, lon: Double?, ring: MarkerIcon?) {
        highlight?.let { renderer.removeSymbolsProvider(it); retired += it }
        highlight = null
        if (System.getProperty("osmand.debugOverlays") != null) System.err.println("overlays: highlight $lat,$lon ring=${ring?.key}")
        if (lat == null || lon == null || ring == null) return redraw()
        val c = MapMarkersCollection()
        MapMarkerBuilder()
            .setBaseOrder(FAVORITES_ORDER + 10)
            .setIsAccuracyCircleSupported(false)
            .setPinIcon(icon(ring))
            .setPinIconVerticalAlignment(MapMarker.PinIconVerticalAlignment.CenterVertical)
            .setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.CenterHorizontal)
            .setPosition(PointI(MercatorMath.x31(lon), MercatorMath.y31(lat)))
            .buildAndAddToCollection(c)
        highlight = c
        renderer.addSymbolsProvider(c)
        redraw()
    }

    private var location: MapMarkersCollection? = null
    private var locationMarker: MapMarker? = null
    private var locationArrow = false

    /**
     * Маркер своего места: двигается и поворачивается на месте (как слой местоположения
     * в Android-версии); пересоздаётся только при смене точка ↔ стрелка.
     */
    fun setLocation(m: LocationMarker?) {
        if (m == null) {
            location?.let { renderer.removeSymbolsProvider(it); retired += it }
            location = null; locationMarker = null
            return redraw()
        }
        val arrow = m.bearing != null
        var mk = locationMarker
        if (mk == null || arrow != locationArrow) {
            location?.let { renderer.removeSymbolsProvider(it); retired += it }
            val c = MapMarkersCollection()
            val b = MapMarkerBuilder()
                .setBaseOrder(LOCATION_ORDER)
                .setIsAccuracyCircleSupported(true)
                .setAccuracyCircleBaseColor(FColorRGB(0.2f, 0.45f, 0.9f))
                .setPinIconVerticalAlignment(MapMarker.PinIconVerticalAlignment.CenterVertical)
                .setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.CenterHorizontal)
                .setPosition(PointI(MercatorMath.x31(m.lon), MercatorMath.y31(m.lat)))
            if (arrow) b.addOnMapSurfaceIcon(SURFACE_KEY, icon(m.arrow)) else b.setPinIcon(icon(m.dot))
            mk = b.buildAndAddToCollection(c)
            location = c; locationMarker = mk; locationArrow = arrow
            renderer.addSymbolsProvider(c)
        }
        mk!!.setPosition(PointI(MercatorMath.x31(m.lon), MercatorMath.y31(m.lat)))
        if (arrow) mk.setOnMapSurfaceIconDirection(SURFACE_KEY, m.bearing!!)
        val acc = m.accuracy
        mk.setIsAccuracyCircleVisible(acc != null && acc > 0)
        if (acc != null) mk.setAccuracyCircleRadius(acc)
        redraw()
    }

    /** Карта стоит — без этого ядро не перерисует кадр, и изменения появятся только при сдвиге. */
    private fun redraw() = renderer.forcedFrameInvalidate()

    /** После замены поставщиков карты ядро забывает все символы — вернуть свои. */
    fun reattach() {
        markers?.let { renderer.addSymbolsProvider(it) }
        lines?.let { renderer.addSymbolsProvider(it) }
        highlight?.let { renderer.addSymbolsProvider(it) }
        location?.let { renderer.addSymbolsProvider(it) }
        measureLine?.let { renderer.addSymbolsProvider(it) }
        measureDots?.let { renderer.addSymbolsProvider(it) }
    }

    private fun icon(i: MarkerIcon): SingleSkImage = icons.getOrPut(i.key) {
        SkImages.fromRgbaPremul(i.width.toLong(), i.height.toLong(), i.rgbaPremul) ?: error("SkImage ${i.key}")
    }

    private fun argb(c: Int) = FColorARGB(
        ((c ushr 24) and 255) / 255f, ((c ushr 16) and 255) / 255f, ((c ushr 8) and 255) / 255f, (c and 255) / 255f,
    )

    companion object {
        const val LINE_SCALE = 5.5

        // Как в OsmAnd: слой избранного — z 4, слой GPX — z 0.9 (порядок = z · −100000)
        const val FAVORITES_ORDER = -400000
        const val TRACKS_ORDER = -90000
        // линейка — над треками и точками (в OsmAnd слой измерения тоже выше)
        const val MEASURE_LINE_ORDER = -300000
        const val MEASURE_DOTS_ORDER = -600000
        // слой местоположения в OsmAnd — выше всех
        const val LOCATION_ORDER = -1_000_000

        /**
         * Ключ значка «на поверхности карты» — в ядре это просто указатель-число
         * (в Android — SwigUtilities.getOnSurfaceIconKey(1), в настольной сборке её нет).
         */
        private val SURFACE_KEY: SWIGTYPE_p_void by lazy {
            SWIGTYPE_p_void::class.java.getDeclaredConstructor(Long::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                .apply { isAccessible = true }.newInstance(1L, false)
        }
    }
}
