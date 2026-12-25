package osmand.app.places

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.Path
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.PathDirection
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.jetbrains.skia.svg.SVGDOM
import osmand.bridge.MarkerIcon
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Значки точек как в OsmAnd: фон — форма ([background]: circle, square, octagon) цветом точки,
 * поверх — белый символ OsmAnd (`mx_<icon>.svg` из third_party/osmand-icons).
 */
object MarkerIcons {
    /** Цвет точки OsmAnd по умолчанию. */
    const val DEFAULT_COLOR = 0xFFEECC22.toInt()

    /** Точка в архиве на карте: серая, полупрозрачная (только показ, в данных цвет свой). */
    const val ARCHIVED_COLOR = 0xFF808080.toInt()
    private const val ARCHIVED_ALPHA = 150

    private val iconsDir: File? by lazy {
        (System.getProperty("osmand.iconsDir")?.let(::File) ?: osmand.bridge.OsmAndCoreRuntime.appResources?.let { File(it, "icons") })
            ?.takeIf { it.isDirectory }
    }
    /** Пустой массив — значка нет (ConcurrentHashMap не хранит null). */
    private val svgCache = ConcurrentHashMap<String, ByteArray>()
    private val markerCache = ConcurrentHashMap<String, MarkerIcon>()
    private val bitmapCache = ConcurrentHashMap<String, ImageBitmap>()

    /** Все символы OsmAnd из папки значков (имена без «mx_» и «.svg»), по алфавиту. */
    val allIcons: List<String> by lazy {
        iconsDir?.listFiles()?.mapNotNull { f ->
            f.name.takeIf { it.startsWith("mx_") && it.endsWith(".svg") }?.removePrefix("mx_")?.removeSuffix(".svg")
        }?.sorted() ?: emptyList()
    }

    private val iconSet: Set<String> by lazy { allIcons.toHashSet() }

    /** Значок места OsmAnd: первый из вариантов, для которого есть `mx_<имя>.svg`. */
    fun poiIcon(vararg candidates: String?): String? = candidates.firstOrNull { it != null && it in iconSet }

    /** Палитра избранного OsmAnd (ColorDialogs), без прозрачности. */
    val PALETTE = listOf(
        "#eecc22", "#d00d0d", "#ff5020", "#eeee10", "#88e030", "#00842b",
        "#10c0f0", "#1010a0", "#a71de1", "#e044bb", "#8e2512", "#000001",
    )

    /** ARGB → «#rrggbb» (прозрачность у точек OsmAnd не используется). */
    fun formatColor(argb: Int): String = "#%06x".format(argb and 0xFFFFFF)

    /** «#RRGGBB» или «#AARRGGBB» → ARGB. */
    fun parseColor(s: String?): Int? {
        val h = s?.trim()?.removePrefix("#") ?: return null
        val v = h.toLongOrNull(16) ?: return null
        return when (h.length) {
            6 -> (0xFF000000 or v).toInt()
            8 -> v.toInt()
            else -> null
        }
    }

    /** Вид значка: обычный (как в OsmAnd), жирная обводка с тенью, плоский, перевёрнутый (белый с цветным символом). */
    enum class Look { NORMAL, BOLD, FLAT, INVERTED }

    /**
     * Значок для карты (пиксели для ядра). [pin] — булавкой: головка с символом, остриё —
     * в середине картинки (ядро ставит середину на место точки). [archived] — точка в архиве:
     * серая и полупрозрачная, [color] не важен.
     */
    fun marker(icon: String?, color: Int, background: String?, sizePx: Int, look: Look = Look.NORMAL, pin: Boolean = false,
               archived: Boolean = false): MarkerIcon {
        val shown = if (archived) ARCHIVED_COLOR else color
        val key = "$icon|$shown|$background|$sizePx|$look|$pin|$archived"
        return markerCache.getOrPut(key) {
            val (w, h, px) = render(icon, shown, background, sizePx, look, pin, if (archived) ARCHIVED_ALPHA else 255)
            MarkerIcon(key, w, h, px)
        }
    }

    /** Тот же значок для списков интерфейса. */
    fun bitmap(icon: String?, color: Int, background: String?, sizePx: Int): ImageBitmap {
        val key = "$icon|$color|$background|$sizePx"
        return bitmapCache.getOrPut(key) {
            val (w, h, px) = render(icon, color, background, sizePx)
            val bmp = Bitmap()
            bmp.allocPixels(ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
            bmp.installPixels(px)
            org.jetbrains.skia.Image.makeFromBitmap(bmp).toComposeImageBitmap()
        }
    }

    /**
     * Кольцо выделения выбранной точки; [liftPx] — поднять кольцо над точкой (у булавки точка —
     * остриё, а значок выше): картинка выше на 2×lift, кольцо в её верхней части.
     */
    fun ring(sizePx: Int, argb: Int, liftPx: Int = 0): MarkerIcon = markerCache.getOrPut("ring|$sizePx|$argb|$liftPx") {
        val s = sizePx
        val h = s + 2 * liftPx
        val surface = Surface.makeRaster(ImageInfo(s, h, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
        val c = surface.canvas
        val stroke = s * 0.09f
        c.drawCircle(s / 2f, s / 2f, s / 2f - stroke, Paint().apply {
            color = 0xFFFFFFFF.toInt(); mode = PaintMode.STROKE; strokeWidth = stroke * 2.2f; isAntiAlias = true
        })
        c.drawCircle(s / 2f, s / 2f, s / 2f - stroke, Paint().apply {
            color = argb; mode = PaintMode.STROKE; strokeWidth = stroke; isAntiAlias = true
        })
        MarkerIcon("ring|$s|$argb|$liftPx", s, h, pixels(surface, s, h))
    }

    /** Своё место на стоянке: синяя точка с белой обводкой (как в OsmAnd). */
    fun locationDot(sizePx: Int): MarkerIcon = markerCache.getOrPut("locdot|$sizePx") {
        val s = sizePx
        val surface = Surface.makeRaster(ImageInfo(s, s, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
        val c = surface.canvas
        val r = s / 2f
        c.drawCircle(r, r, r - 1f, Paint().apply { color = 0x40000000; isAntiAlias = true })
        c.drawCircle(r, r, r * 0.86f, Paint().apply { color = 0xFFFFFFFF.toInt(); isAntiAlias = true })
        c.drawCircle(r, r, r * 0.62f, Paint().apply { color = LOCATION_COLOR; isAntiAlias = true })
        MarkerIcon("locdot|$s", s, s, pixels(surface, s, s))
    }

    /** Своё место в движении: стрелка носом вверх (ядро поворачивает её по курсу). */
    fun locationArrow(sizePx: Int): MarkerIcon = markerCache.getOrPut("locarrow|$sizePx") {
        val s = sizePx
        val surface = Surface.makeRaster(ImageInfo(s, s, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
        val c = surface.canvas
        val path = org.jetbrains.skia.PathBuilder()
            // остриём вниз: значок на поверхности карты ядро кладёт перевёрнутым (проверено
            // по сдвигу карты при ведении курсом вверх)
            .moveTo(s * 0.5f, s * 0.94f).lineTo(s * 0.86f, s * 0.1f).lineTo(s * 0.5f, s * 0.3f).lineTo(s * 0.14f, s * 0.1f).closePath()
            .detach()
        c.drawPath(path, Paint().apply { color = 0x50000000; isAntiAlias = true; mode = PaintMode.STROKE; strokeWidth = s * 0.1f })
        c.drawPath(path, Paint().apply { color = 0xFFFFFFFF.toInt(); isAntiAlias = true; mode = PaintMode.STROKE; strokeWidth = s * 0.07f })
        c.drawPath(path, Paint().apply { color = LOCATION_COLOR; isAntiAlias = true })
        MarkerIcon("locarrow|$s", s, s, pixels(surface, s, s))
    }

    const val LOCATION_COLOR = 0xFF2F6FE4.toInt()

    /** Точка линейки: белый круг с цветной обводкой. */
    fun measureDot(sizePx: Int, argb: Int): MarkerIcon = markerCache.getOrPut("mdot|$sizePx|$argb") {
        val s = sizePx
        val surface = Surface.makeRaster(ImageInfo(s, s, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
        val c = surface.canvas
        val r = s / 2f
        c.drawCircle(r, r, r - 1f, Paint().apply { color = argb; isAntiAlias = true })
        c.drawCircle(r, r, r * 0.55f, Paint().apply { color = 0xFFFFFFFF.toInt(); isAntiAlias = true })
        MarkerIcon("mdot|$s|$argb", s, s, pixels(surface, s, s))
    }

    /** Начало трека: зелёный круг с белой обводкой и белым треугольником «▶». */
    fun trackStart(sizePx: Int): MarkerIcon = markerCache.getOrPut("tstart|$sizePx") {
        val s = sizePx
        val surface = Surface.makeRaster(ImageInfo(s, s, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
        val c = surface.canvas
        val r = s / 2f
        c.drawCircle(r, r, r - 1f, Paint().apply { color = 0x66000000; isAntiAlias = true })
        c.drawCircle(r, r, r - 2f, Paint().apply { color = 0xFFFFFFFF.toInt(); isAntiAlias = true })
        c.drawCircle(r, r, r * 0.74f, Paint().apply { color = 0xFF2E7D32.toInt(); isAntiAlias = true })
        val tri = PathBuilder().moveTo(s * 0.40f, s * 0.31f).lineTo(s * 0.71f, s * 0.5f).lineTo(s * 0.40f, s * 0.69f).closePath().detach()
        c.drawPath(tri, Paint().apply { color = 0xFFFFFFFF.toInt(); isAntiAlias = true })
        MarkerIcon("tstart|$s", s, s, pixels(surface, s, s))
    }

    /** Конец трека: финишный клетчатый круг с белой обводкой. */
    fun trackFinish(sizePx: Int): MarkerIcon = markerCache.getOrPut("tfinish|$sizePx") {
        val s = sizePx
        val surface = Surface.makeRaster(ImageInfo(s, s, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
        val c = surface.canvas
        val r = s / 2f
        c.drawCircle(r, r, r - 1f, Paint().apply { color = 0x66000000; isAntiAlias = true })
        c.drawCircle(r, r, r - 2f, Paint().apply { color = 0xFFFFFFFF.toInt(); isAntiAlias = true })
        val inner = r * 0.74f
        c.save()
        c.clipPath(PathBuilder().addCircle(r, r, inner).detach(), true)
        val n = 4
        val cell = 2 * inner / n
        for (i in 0 until n) for (j in 0 until n) {
            c.drawRect(Rect.makeXYWH(r - inner + i * cell, r - inner + j * cell, cell + 0.5f, cell + 0.5f),
                Paint().apply { color = if ((i + j) % 2 == 0) 0xFF212121.toInt() else 0xFFFFFFFF.toInt() })
        }
        c.restore()
        c.drawCircle(r, r, inner, Paint().apply { color = 0xFF212121.toInt(); mode = PaintMode.STROKE; strokeWidth = s * 0.05f; isAntiAlias = true })
        MarkerIcon("tfinish|$s", s, s, pixels(surface, s, s))
    }

    /** Метка найденного места: цветной круг с белой обводкой и точкой. */
    fun pin(sizePx: Int, argb: Int): MarkerIcon = markerCache.getOrPut("pin|$sizePx|$argb") {
        val s = sizePx
        val surface = Surface.makeRaster(ImageInfo(s, s, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
        val c = surface.canvas
        val r = s / 2f
        c.drawCircle(r, r, r - 1f, Paint().apply { color = 0x55000000; isAntiAlias = true })
        c.drawCircle(r, r, r - 2f, Paint().apply { color = 0xFFFFFFFF.toInt(); isAntiAlias = true })
        c.drawCircle(r, r, r * 0.72f, Paint().apply { color = argb; isAntiAlias = true })
        c.drawCircle(r, r, r * 0.22f, Paint().apply { color = 0xFFFFFFFF.toInt(); isAntiAlias = true })
        MarkerIcon("pin|$s|$argb", s, s, pixels(surface, s, s))
    }

    private val flagFace: org.jetbrains.skia.Typeface? by lazy {
        val m = org.jetbrains.skia.FontMgr.default
        listOf("Noto Sans", "DejaVu Sans", "Segoe UI", "Helvetica Neue", "Arial").firstNotNullOfOrNull { m.matchFamilyStyle(it, org.jetbrains.skia.FontStyle.BOLD) }
            ?: m.legacyMakeTypeface("", org.jetbrains.skia.FontStyle.BOLD)
    }
    private fun flagFont(size: Float) = org.jetbrains.skia.Font(flagFace, size)
    private fun short(name: String) = if (name.length > 20) name.take(19).trimEnd() + "…" else name

    /** Размер полотнища флажка: высота вершины и, если есть, название строкой ниже. */
    fun flagSize(ele: String, name: String?, px: Float): Pair<Float, Float> {
        val w = maxOf(flagFont(13 * px).measureTextWidth(ele), name?.let { flagFont(10 * px).measureTextWidth(short(it)) } ?: 0f)
        return w + 12 * px to (if (name == null) 19 else 32) * px
    }

    /** Флажок вершины: остриё древка — в середине картинки, поэтому стоит ровно на месте. */
    fun flag(ele: String, name: String?, px: Float, lift: Float): MarkerIcon = markerCache.getOrPut("flag|$px|$ele|${name.orEmpty()}") {
        val (fw, fh) = flagSize(ele, name, px)
        val pad = 3 * px
        val w = ((fw + pad) * 2).toInt() + 1; val h = ((fh + lift + pad) * 2).toInt() + 1
        val surface = Surface.makeRaster(ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
        val c = surface.canvas
        val x = w / 2f; val y = h / 2f
        fun paint(argb: Int, stroke: Float = 0f) = Paint().apply { color = argb; isAntiAlias = true; if (stroke > 0) { mode = PaintMode.STROKE; strokeWidth = stroke } }
        c.drawLine(x, y, x, y - lift - fh, paint(0xFFFFFFFF.toInt(), 4 * px))
        c.drawLine(x, y, x, y - lift - fh, paint(FLAG_COLOR, 2 * px))
        c.drawCircle(x, y, 3 * px, paint(0xFFFFFFFF.toInt())); c.drawCircle(x, y, 2 * px, paint(FLAG_COLOR))
        val cloth = RRect.makeXYWH(x, y - lift - fh, fw, fh, 0f, 4 * px, 4 * px, 0f)
        c.drawRRect(cloth, paint(FLAG_COLOR)); c.drawRRect(cloth, paint(0xFFFFFFFF.toInt(), 1.5f * px))
        c.drawString(ele, x + 6 * px, y - lift - fh + 14 * px, flagFont(13 * px), paint(0xFFFFFFFF.toInt()))
        if (name != null) c.drawString(short(name), x + 6 * px, y - lift - fh + 26 * px, flagFont(10 * px), paint(0xFFFFFFFF.toInt()))
        MarkerIcon("flag|$px|$ele|${name.orEmpty()}", w, h, pixels(surface, w, h))
    }
    private const val FLAG_COLOR = 0xFF4E342E.toInt()

    private fun render(icon: String?, color: Int, background: String?, sizePx: Int,
                       look: Look = Look.NORMAL, pin: Boolean = false, alpha: Int = 255): Triple<Int, Int, ByteArray> {
        val pad = (sizePx * (if (look == Look.BOLD) 0.2f else 0.12f)).toInt().coerceAtLeast(2)
        val w = sizePx + pad * 2
        // булавка: головка сверху, остриё — ровно в середине по высоте (картинка вдвое выше)
        val headCy = if (pin) w / 2f else w / 2f
        val h = if (pin) (headCy + sizePx * 0.95f).let { tip -> (tip * 2).toInt() + 1 } else w
        val surface = Surface.makeRaster(ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
        val c = surface.canvas
        val cx = w / 2f
        val r = sizePx / 2f
        val cy = if (pin) h / 2f - sizePx * 0.95f else headCy
        val shape = if (pin) pinPath(background, cx, cy, r, h / 2f) else shapePath(background, cx, cy, r)
        val fill = if (look == Look.INVERTED) 0xFFFFFFFF.toInt() else color
        val rim = if (look == Look.INVERTED) color else 0xFFFFFFFF.toInt()
        val rimW = sizePx * when (look) { Look.BOLD -> 0.14f; Look.FLAT -> 0.0f; Look.INVERTED -> 0.09f; else -> 0.07f }
        // прозрачность — всему значку сразу: иначе сквозь символ и обводку просвечивала бы заливка
        if (alpha < 255) c.saveLayer(null, Paint().apply { this.alpha = alpha })
        // тень
        if (look != Look.FLAT) {
            c.save(); c.translate(0f, pad * (if (look == Look.BOLD) 0.5f else 0.35f))
            c.drawPath(shape, Paint().apply {
                this.color = if (look == Look.BOLD) 0x70000000 else 0x40000000; isAntiAlias = true
                if (look == Look.BOLD) maskFilter = org.jetbrains.skia.MaskFilter.makeBlur(org.jetbrains.skia.FilterBlurMode.NORMAL, pad * 0.4f)
            })
            c.restore()
        }
        c.drawPath(shape, Paint().apply { this.color = fill; isAntiAlias = true })
        if (rimW > 0f) c.drawPath(shape, Paint().apply {
            this.color = rim; mode = PaintMode.STROKE; strokeWidth = rimW; isAntiAlias = true
        })
        val svg = svg(icon) ?: svg("special_star")
        if (svg != null) {
            runCatching {
                val dom = SVGDOM(Data.makeFromBytes(svg))
                val g = sizePx * 0.58f
                // перевёрнутый — символ цветом точки (перекраска слоя)
                if (look == Look.INVERTED) c.saveLayer(null, Paint().apply {
                    colorFilter = org.jetbrains.skia.ColorFilter.makeBlend(color, org.jetbrains.skia.BlendMode.SRC_IN)
                }) else c.save()
                c.translate(cx - g / 2, cy - g / 2)
                // символы OsmAnd нарисованы в квадрате 12×12
                val vb = 12f
                c.scale(g / vb, g / vb)
                dom.setContainerSize(vb, vb)
                dom.render(c)
                c.restore()
            }
        }
        if (alpha < 255) c.restore()
        return Triple(w, h, pixels(surface, w, h))
    }

    /** Булавка: головка формы [background] с центром ([cx], [cy]) и остриё в ([cx], [tipY]). */
    private fun pinPath(background: String?, cx: Float, cy: Float, r: Float, tipY: Float): Path {
        val head = shapePath(background, cx, cy, r)
        val tail = PathBuilder().apply {
            moveTo(cx - r * 0.55f, cy + r * 0.6f)
            lineTo(cx, tipY)
            lineTo(cx + r * 0.55f, cy + r * 0.6f)
            closePath()
        }.detach()
        return Path.makeCombining(head, tail, org.jetbrains.skia.PathOp.UNION) ?: head
    }

    private fun shapePath(background: String?, cx: Float, cy: Float, r: Float): Path = when (background) {
        "square" -> PathBuilder().addRRect(
            RRect.makeLTRB(cx - r * 0.9f, cy - r * 0.9f, cx + r * 0.9f, cy + r * 0.9f, r * 0.25f), PathDirection.CLOCKWISE, 0,
        ).detach()
        "octagon" -> PathBuilder().apply {
            for (i in 0 until 8) {
                val a = PI / 8 + i * PI / 4
                val x = cx + (r * cos(a)).toFloat()
                val y = cy + (r * sin(a)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            closePath()
        }.detach()
        else -> PathBuilder().addOval(Rect.makeLTRB(cx - r, cy - r, cx + r, cy + r), PathDirection.CLOCKWISE, 0).detach()
    }

    private fun svg(icon: String?): ByteArray? {
        if (icon.isNullOrBlank()) return null
        return svgCache.getOrPut(icon) {
            iconsDir?.let { File(it, "mx_$icon.svg") }?.takeIf { it.isFile }?.readBytes() ?: ByteArray(0)
        }.takeIf { it.isNotEmpty() }
    }

    private fun pixels(surface: Surface, w: Int, h: Int): ByteArray {
        val bmp = Bitmap()
        bmp.allocPixels(ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
        surface.readPixels(bmp, 0, 0)
        return bmp.readPixels() ?: ByteArray(w * h * 4)
    }
}
