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
import net.osmand.core.jni.ColorARGB
import net.osmand.core.jni.TextRasterizer
import net.osmand.core.jni.VectorLinesCollection
import net.osmand.core.jni.PolygonBuilder
import net.osmand.core.jni.PolygonsCollection
import net.osmand.core.jni.ZoomLevel

/** Картинка значка: пиксели RGBA с premultiplied alpha; [key] — для кэша в ядре. */
class MarkerIcon(val key: String, val width: Int, val height: Int, val rgbaPremul: ByteArray)

/** Точка на карте (избранное). [id] — номер для выбора щелчком. */
data class MapPointMarker(val id: Int, val lat: Double, val lon: Double, val icon: MarkerIcon,
                          /** Подпись под значком и её размер в пикселях; null — без подписи. */
                          val caption: String? = null, val captionPx: Float = 0f,
                          /** Жирная подпись с плотной обводкой — читается поверх подписей карты. */
                          val captionBold: Boolean = false)

/**
 * Своё местоположение: точка (стоит) или стрелка по курсу [bearing] (едет), круг точности
 * [accuracy] в метрах.
 */
class LocationMarker(
    val lat: Double, val lon: Double, val bearing: Float?, val accuracy: Double?,
    val dot: MarkerIcon, val arrow: MarkerIcon,
)

/** Линия трека: точки в 31-битной сетке, цвет ARGB, ширина в пикселях. */
class MapTrackLine(
    val id: Int, val x31: IntArray, val y31: IntArray, val argb: Int, val widthPx: Float,
    /** Цвет у каждой точки (градиент: высота, скорость, уклон) или null — одним цветом. */
    val colors: IntArray? = null,
    /** Пунктир: длины штриха и промежутка в пикселях, или null — сплошная. */
    val dashPx: DoubleArray? = null,
    val outlineArgb: Int = 0xB0FFFFFF.toInt(),
)

/**
 * Свои слои поверх карты — средствами ядра, как в Android-версии OsmAnd: точки —
 * [MapMarkersCollection] (порядок как у слоя избранного), треки — [VectorLinesCollection]
 * (как у слоя GPX). Работает только в потоке отрисовки.
 */
/** Порядки именованных слоёв ([MapRenderSession.setLayer]): меньше — выше. */
object LayerOrder {
    const val RECORDING = -250000
    const val SELECTED_TRACK = -95000
    /** Границы — под своими треками (−90000), над картой. */
    const val BORDERS = -80000
    const val TARGETS = -700000
    const val CIRCLES = -280000
    /** Подсвеченные места — поверх своих точек (значки на −490000), под точками маршрута. */
    const val HIGHLIGHT = -440000
    const val POI = -300000 // значки — на −350000: под своими точками (−400000)
}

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
     * Строители ядра, пока ими пользуются. Каждый вызов в цепочке возвращает новую обёртку без права владения, и
     * единственного владельца сборщик мусора мог удалить на полпути: карта зависала на чужом замке или падала
     * (найдено 25.12.2026). Держим последние — к этому времени предыдущие уже собраны.
     */
    private val alive = ArrayDeque<Any>()
    private fun <T : Any> keep(b: T): T {
        alive.addLast(b)
        if (alive.size > 64) alive.removeFirst()
        return b
    }

    /**
     * Обновить значки точек в том же наборе: убрать исчезнувшие, добавить новые. Замена набора
     * целиком гасила все значки, пока ядро не загрузит новый (на стоящей карте — секунды).
     */
    fun setMarkers(list: List<MapPointMarker>) {
        val c = markers ?: MapMarkersCollection().also { markers = it; renderer.addSymbolsProvider(it) }
        fun key(m: MapPointMarker) = "${m.lat},${m.lon},${m.icon.key},${m.caption.orEmpty()},${m.captionPx}"
        val wanted = list.groupingBy(::key).eachCount()
        // лишние (с учётом повторов на одном месте) — убрать
        for ((k, q) in markerByKey) {
            while (q.size > (wanted[k] ?: 0)) c.removeMarker(q.removeLast())
        }
        markerByKey.values.removeAll { it.isEmpty() }
        for (m in list) {
            val q = markerByKey.getOrPut(key(m)) { ArrayDeque() }
            if (q.size >= wanted.getValue(key(m))) continue
            q += keep(MapMarkerBuilder())
                .setMarkerId(nextMarkerId++)
                .setBaseOrder(FAVORITES_ORDER)
                .setIsAccuracyCircleSupported(false)
                .setPinIcon(icon(m.icon))
                .setPinIconVerticalAlignment(MapMarker.PinIconVerticalAlignment.CenterVertical)
                .setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.CenterHorizontal)
                .setPosition(PointI(MercatorMath.x31(m.lon), MercatorMath.y31(m.lat)))
                .also { b -> m.caption?.let { b.setCaption(it).setCaptionStyle(captionStyle(m.captionPx)).setCaptionTopSpace(0.0) } }
                .buildAndAddToCollection(c)
        }
        redraw()
    }

    private val captionStyles = HashMap<Pair<Float, Boolean>, TextRasterizer.Style>()
    /** Как подписи точек в OsmAnd: тёмный текст со светлой обводкой, до двух строк. */
    private fun captionStyle(px: Float, bold: Boolean = false) = captionStyles.getOrPut(px to bold) {
        TextRasterizer.Style().apply {
            setSize(px); setWrapWidth(20); setMaxLines(2)
            if (bold) setBold(true)
            setColor(ColorARGB(0xFF202020)); setHaloColor(ColorARGB(if (bold) 0xFFFFFFFF else 0xE0FFFFFF)); setHaloRadius(Math.round(px / if (bold) 3 else 4).toLong())
        }
    }

    /** Нарисованная линия: чем она отличается от других ([key]) и её место в порядке ([slot]). */
    private class ShownLine(val key: List<Any?>, val slot: Int, val line: net.osmand.core.jni.VectorLine)
    private var shownLines: List<ShownLine> = emptyList()

    /**
     * Треки. Меняются только отличающиеся линии: ядро готовит новую линию не сразу, и при полной
     * замене слоя карта на несколько секунд оставалась без всех треков.
     */
    fun setLines(list: List<MapTrackLine>) {
        val c = lines ?: VectorLinesCollection().also { lines = it; renderer.addSymbolsProvider(it) }
        val old = shownLines.groupByTo(HashMap()) { it.key }
        val keep = ArrayList<ShownLine>()
        val add = ArrayList<Pair<List<Any?>, MapTrackLine>>()
        for (l in list) {
            if (l.x31.size < 2) continue
            val key = listOf(l.x31.size, l.x31.contentHashCode(), l.y31.contentHashCode(), l.argb, l.widthPx, l.outlineArgb,
                l.colors?.contentHashCode(), l.dashPx?.contentHashCode())
            val was = old[key]?.removeLastOrNull()
            if (was != null) keep += was else add += key to l
        }
        for (gone in old.values.flatten()) { c.removeLine(gone.line); retired += gone.line }
        val busy = keep.mapTo(HashSet()) { it.slot }
        var slot = 0
        for ((key, l) in add) {
            while (!busy.add(slot)) slot++
            keep += ShownLine(key, slot, buildLine(l, TRACKS_ORDER - slot).setLineId(slot).buildAndAddToCollection(c))
        }
        shownLines = keep
        if (System.getProperty("osmand.debugOverlays") != null)
            System.err.println("overlays: lines=${keep.size} new=${add.size} points=${list.sumOf { it.x31.size }}")
        redraw()
    }

    // Скачанные регионы: заливка на мелких масштабах, как слой DownloadedRegionsLayer в OsmAnd
    private var regions: PolygonsCollection? = null
    /** Заливка отдана ядру. Только на её масштабах: вне их ядро считает её недогруженной и не
     *  успокаивается — кадры шли без остановки и грузили процессор (найдено 19.12.2026). */
    private var regionsAttached = false
    private var lastZoom = 0f

    /** Подключать заливку регионов только на мелких масштабах (зовётся перед каждым кадром). */
    fun syncRegions(zoom: Float) {
        lastZoom = zoom
        val want = regions != null && zoom < REGIONS_MAX_ZOOM
        if (want == regionsAttached) return
        regions?.let { if (want) renderer.addSymbolsProvider(it) else renderer.removeSymbolsProvider(it) }
        regionsAttached = want
    }

    /** Многоугольники (широта, долгота парами) с цветом заливки; пусто — убрать. */
    fun setRegions(list: List<Pair<FloatArray, Int>>) {
        regions?.let { if (regionsAttached) renderer.removeSymbolsProvider(it); retired += it }
        regions = null
        regionsAttached = false
        if (list.isEmpty()) return redraw()
        // как в OsmAnd: видно с 4-го по 7-й масштаб, ближе — уже сама карта
        val c = PolygonsCollection(ZoomLevel.ZoomLevel3, ZoomLevel.ZoomLevel7)
        var order = REGIONS_ORDER
        var id = 0
        // ядро заливает многоугольник «веером» из первой точки — вогнутые границы выходят криво;
        // поэтому режем контур на треугольники сами (отрезание ушей) и отдаём их по одному
        for ((poly, argb) in list) {
            val color = argb(argb)
            for (t in triangulate(poly)) {
                val pts = QVectorPointI()
                for (k in t)
                    pts.add(PointI(MercatorMath.x31(poly[2 * k + 1].toDouble()), MercatorMath.y31(poly[2 * k].toDouble())))
                keep(PolygonBuilder()).setBaseOrder(order).setIsHidden(false).setPolygonId(++id).setPoints(pts)
                    .setFillColor(color).buildAndAddToCollection(c)
            }
            order--
        }
        regions = c
        syncRegions(lastZoom)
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
            keep(VectorLineBuilder())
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
            for (i in lats.indices) keep(MapMarkerBuilder())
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

    private var routeLines: VectorLinesCollection? = null
    private var routeDots: MapMarkersCollection? = null

    /**
     * Маршрут: линии участков ([lines] — широты и долготы парами, [dashed] — прямые участки
     * рисуются тоньше) и значки точек маршрута ([icons] — свой у каждой точки).
     */
    fun setRoute(lines: List<Pair<DoubleArray, DoubleArray>>, straight: List<Boolean>, argb: Int, widthPx: Float,
                 pLats: DoubleArray, pLons: DoubleArray, icons: List<MarkerIcon>) {
        routeLines?.let { renderer.removeSymbolsProvider(it); retired += it }
        routeDots?.let { renderer.removeSymbolsProvider(it); retired += it }
        routeLines = null
        routeDots = null
        if (lines.any { it.first.size >= 2 }) {
            val c = VectorLinesCollection()
            lines.forEachIndexed { n, (lats, lons) ->
                if (lats.size < 2) return@forEachIndexed
                val pts = QVectorPointI()
                for (i in lats.indices) pts.add(PointI(MercatorMath.x31(lons[i]), MercatorMath.y31(lats[i])))
                val w = if (straight.getOrElse(n) { false }) widthPx * 0.5f else widthPx
                keep(VectorLineBuilder())
                    .setLineId(n + 1)
                    .setBaseOrder(ROUTE_LINE_ORDER)
                    .setLineWidth(w * LINE_SCALE)
                    .setFillColor(argb(argb))
                    .setOutlineWidth(w * LINE_SCALE * 0.35)
                    .setOutlineColor(argb(0xE0FFFFFF.toInt()))
                    .setIsHidden(false)
                    .setSurfaceLineVisibility(true)
                    .setElevatedLineVisibility(false)
                    .setPoints(pts)
                    .buildAndAddToCollection(c)
            }
            routeLines = c
            renderer.addSymbolsProvider(c)
        }
        if (pLats.isNotEmpty()) {
            val c = MapMarkersCollection()
            for (i in pLats.indices) keep(MapMarkerBuilder())
                .setBaseOrder(ROUTE_DOTS_ORDER)
                .setIsAccuracyCircleSupported(false)
                .setPinIcon(icon(icons[i.coerceAtMost(icons.size - 1)]))
                .setPinIconVerticalAlignment(MapMarker.PinIconVerticalAlignment.CenterVertical)
                .setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.CenterHorizontal)
                .setPosition(PointI(MercatorMath.x31(pLons[i]), MercatorMath.y31(pLats[i])))
                .buildAndAddToCollection(c)
            routeDots = c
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
        keep(MapMarkerBuilder())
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
    /** Возвращает true, если поменялся набор поставщиков символов (метка создана или убрана). */
    fun setLocation(m: LocationMarker?): Boolean {
        if (m == null) {
            val had = location != null
            location?.let { renderer.removeSymbolsProvider(it); retired += it }
            location = null; locationMarker = null
            redraw()
            return had
        }
        var rebuilt = false
        val arrow = m.bearing != null
        var mk = locationMarker
        if (mk == null || arrow != locationArrow) {
            location?.let { renderer.removeSymbolsProvider(it); retired += it }
            val c = MapMarkersCollection()
            val b = keep(MapMarkerBuilder())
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
            rebuilt = true
        }
        mk!!.setPosition(PointI(MercatorMath.x31(m.lon), MercatorMath.y31(m.lat)))
        if (arrow) mk.setOnMapSurfaceIconDirection(SURFACE_KEY, m.bearing!!)
        val acc = m.accuracy
        mk.setIsAccuracyCircleVisible(acc != null && acc > 0)
        if (acc != null) mk.setAccuracyCircleRadius(acc)
        redraw()
        return rebuilt
    }

    // Именованные слои: запись трека, цели, круги, выбранный трек — у каждого свой порядок
    private val layerLines = HashMap<String, VectorLinesCollection>()
    private val layerDots = HashMap<String, MapMarkersCollection>()

    /** Слой [key]: линии и значки; оба пусты — убрать слой. [order] — порядок (меньше — выше). */
    fun setLayer(key: String, list: List<MapTrackLine>, dots: List<MapPointMarker>, order: Int) {
        layerLines.remove(key)?.let { renderer.removeSymbolsProvider(it); retired += it }
        layerDots.remove(key)?.let { renderer.removeSymbolsProvider(it); retired += it }
        if (list.any { it.x31.size >= 2 }) {
            val c = VectorLinesCollection()
            for (l in list) if (l.x31.size >= 2) buildLine(l, order).buildAndAddToCollection(c)
            layerLines[key] = c
            renderer.addSymbolsProvider(c)
        }
        if (dots.isNotEmpty()) {
            val c = MapMarkersCollection()
            for (m in dots) keep(MapMarkerBuilder())
                .setMarkerId(m.id)
                .setBaseOrder(order - 50000)
                .setIsAccuracyCircleSupported(false)
                .setPinIcon(icon(m.icon))
                .setPinIconVerticalAlignment(MapMarker.PinIconVerticalAlignment.CenterVertical)
                .setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.CenterHorizontal)
                .setPosition(PointI(MercatorMath.x31(m.lon), MercatorMath.y31(m.lat)))
                .also { b -> m.caption?.let { b.setCaption(it).setCaptionStyle(captionStyle(m.captionPx, m.captionBold)).setCaptionTopSpace(0.0) } }
                .buildAndAddToCollection(c)
            layerDots[key] = c
            renderer.addSymbolsProvider(c)
        }
        redraw()
    }

    private fun buildLine(l: MapTrackLine, order: Int): VectorLineBuilder {
        val pts = QVectorPointI()
        for (i in l.x31.indices) pts.add(PointI(l.x31[i], l.y31[i]))
        val b = keep(VectorLineBuilder())
            .setLineId(l.id)
            .setBaseOrder(order)
            .setLineWidth(l.widthPx * LINE_SCALE)
            .setFillColor(argb(l.argb))
            .setOutlineWidth(l.widthPx * LINE_SCALE * 0.3)
            .setOutlineColor(argb(l.outlineArgb))
            .setIsHidden(false)
            .setSurfaceLineVisibility(true)
            .setElevatedLineVisibility(false)
            .setPoints(pts)
        l.colors?.takeIf { it.size == l.x31.size }?.let { cs ->
            val m = net.osmand.core.jni.QListFColorARGB()
            for (c in cs) m.add(argb(c))
            b.setColorizationMapping(m).setColorizationScheme(COLORIZATION_GRADIENT)
        }
        l.dashPx?.let { d ->
            val v = net.osmand.core.jni.VectorDouble()
            for (x in d) v.add(x * LINE_SCALE)
            b.setLineDash(v)
        }
        return b
    }

    /** Карта стоит — без этого ядро не перерисует кадр, и изменения появятся только при сдвиге. */
    private fun redraw() = renderer.forcedFrameInvalidate()

    /** После замены поставщиков карты ядро забывает все символы — вернуть свои. */
    fun reattach() {
        markers?.let { renderer.addSymbolsProvider(it) }
        lines?.let { renderer.addSymbolsProvider(it) }
        highlight?.let { renderer.addSymbolsProvider(it) }
        location?.let { renderer.addSymbolsProvider(it) }
        if (regionsAttached) regions?.let { renderer.addSymbolsProvider(it) }
        measureLine?.let { renderer.addSymbolsProvider(it) }
        measureDots?.let { renderer.addSymbolsProvider(it) }
        routeLines?.let { renderer.addSymbolsProvider(it) }
        routeDots?.let { renderer.addSymbolsProvider(it) }
        layerLines.values.forEach { renderer.addSymbolsProvider(it) }
        layerDots.values.forEach { renderer.addSymbolsProvider(it) }
    }

    private fun icon(i: MarkerIcon): SingleSkImage = icons.getOrPut(i.key) {
        SkImages.fromRgbaPremul(i.width.toLong(), i.height.toLong(), i.rgbaPremul) ?: error("SkImage ${i.key}")
    }

    private fun argb(c: Int) = FColorARGB(
        ((c ushr 24) and 255) / 255f, ((c ushr 16) and 255) / 255f, ((c ushr 8) and 255) / 255f, (c and 255) / 255f,
    )

    companion object {
        const val LINE_SCALE = 5.5
        /** Как GeometryWayStyle.COLORIZATION_GRADIENT в OsmAnd. */
        const val COLORIZATION_GRADIENT = 1


        /**
         * Треугольники простого многоугольника (широта, долгота парами; замкнутый — последняя точка
         * повторяет первую): индексы вершин, каждый треугольник — против часовой в долготе-широте.
         */
        fun triangulate(poly: FloatArray): List<IntArray> {
            var n = poly.size / 2
            if (n > 1 && poly[0] == poly[2 * n - 2] && poly[1] == poly[2 * n - 1]) n--
            if (n < 3) return emptyList()
            fun x(i: Int) = poly[2 * i + 1].toDouble()
            fun y(i: Int) = poly[2 * i].toDouble()
            var area = 0.0
            for (i in 0 until n) { val j = (i + 1) % n; area += x(i) * y(j) - x(j) * y(i) }
            val idx = ArrayList<Int>(n)
            if (area >= 0) for (i in 0 until n) idx += i else for (i in n - 1 downTo 0) idx += i
            fun cross(a: Int, b: Int, c: Int) = (x(b) - x(a)) * (y(c) - y(a)) - (y(b) - y(a)) * (x(c) - x(a))
            fun inside(p: Int, a: Int, b: Int, c: Int) = cross(a, b, p) >= 0 && cross(b, c, p) >= 0 && cross(c, a, p) >= 0
            val out = ArrayList<IntArray>(n)
            var guard = 0
            var i = 0
            while (idx.size > 3 && guard < idx.size * 2) {
                val m = idx.size
                val a = idx[(i + m - 1) % m]; val b = idx[i % m]; val c = idx[(i + 1) % m]
                val ear = cross(a, b, c) > 0 && idx.none { it != a && it != b && it != c && inside(it, a, b, c) }
                if (ear) { out += intArrayOf(a, b, c); idx.removeAt(i % m); guard = 0; if (i >= idx.size) i = 0 }
                else { i = (i + 1) % m; guard++ }
            }
            // остаток (вырожденные точки) — веером, чтобы не потерять площадь
            for (k in 1 until idx.size - 1) out += intArrayOf(idx[0], idx[k], idx[k + 1])
            return out
        }

        // Как в OsmAnd: слой избранного — z 4, слой GPX — z 0.9 (порядок = z · −100000)
        const val FAVORITES_ORDER = -400000
        const val TRACKS_ORDER = -90000
        // линейка — над треками и точками (в OsmAnd слой измерения тоже выше)
        const val MEASURE_LINE_ORDER = -300000
        // скачанные регионы — под треками
        const val REGIONS_ORDER = 1_100_000 // как в OsmAnd: z −11 · −100000
        /** Заливка видна до 7-го масштаба включительно (ZoomLevel7). */
        const val REGIONS_MAX_ZOOM = 8f
        const val MEASURE_DOTS_ORDER = -600000
        /** Маршрут: над треками, под линейкой. */
        const val ROUTE_LINE_ORDER = -200000
        const val ROUTE_DOTS_ORDER = -550000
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
