package osmand.model.store

import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/**
 * Фото к точке: небольшой JPEG (длинная сторона до [MAX_SIDE] px), повёрнутый по EXIF телефона.
 * Сам EXIF при пересжатии теряется, а место и время съёмки и камера берутся из него заранее
 * ([exif]) и хранятся в точке ([osmand.model.PhotoInfo]).
 */
object Photos {
    const val MAX_SIDE = 1280
    const val MAX_PER_POINT = 2
    private const val QUALITY = 0.82f

    /** Готовый JPEG из файла картинки (JPEG, PNG, …); null — не картинка. */
    fun prepare(file: File): ByteArray? {
        val bytes = file.readBytes()
        val src = runCatching { ImageIO.read(bytes.inputStream()) }.getOrNull() ?: return null
        val img = rotate(src, exifOrientation(bytes))
        val k = minOf(1.0, MAX_SIDE.toDouble() / maxOf(img.width, img.height))
        val w = maxOf(1, (img.width * k).toInt()); val h = maxOf(1, (img.height * k).toInt())
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        out.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            color = java.awt.Color.WHITE; fillRect(0, 0, w, h)
            drawImage(img, 0, 0, w, h, null)
            dispose()
        }
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val buf = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(buf).use { ios ->
            writer.output = ios
            val p = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = QUALITY }
            writer.write(null, IIOImage(out, null, null), p)
            writer.dispose()
        }
        return buf.toByteArray()
    }

    /** Что взять из EXIF: ориентация, место и время съёмки, камера. */
    data class Exif(
        val orientation: Int = 1, val lat: Double? = null, val lon: Double? = null, val ele: Double? = null,
        /** Время съёмки как в EXIF, «2024:07:13 14:02:11» → ISO «2024-07-13T14:02:11» (местное, без пояса). */
        val time: String? = null, val camera: String? = null,
    )

    /** Ориентация из EXIF JPEG (1 — как есть; 3 — 180°; 6 — 90° по часовой; 8 — 90° против). */
    fun exifOrientation(b: ByteArray): Int = exif(b).orientation

    /** Разобрать EXIF JPEG (APP1 «Exif», TIFF): основной каталог, Exif и GPS. Нет или битый — пусто. */
    fun exif(b: ByteArray): Exif = runCatching { parseExif(b) }.getOrNull() ?: Exif()

    private fun parseExif(b: ByteArray): Exif {
        if (b.size < 4 || b[0] != 0xFF.toByte() || b[1] != 0xD8.toByte()) return Exif()
        var i = 2
        while (i + 4 < b.size) {
            if (b[i] != 0xFF.toByte()) return Exif()
            val marker = b[i + 1].toInt() and 0xFF
            val len = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
            if (marker == 0xE1 && i + 10 < b.size && String(b, i + 4, 4, Charsets.US_ASCII) == "Exif") return tiff(b, i + 10, minOf(b.size, i + 2 + len))
            if (marker == 0xDA || marker == 0xD9) return Exif()
            i += 2 + len
        }
        return Exif()
    }

    private fun tiff(b: ByteArray, t: Int, end: Int): Exif {
        val le = b[t] == 'I'.code.toByte()
        fun u16(o: Int): Int { require(o >= 0 && o + 1 < end); return if (le) (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
            else ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF) }
        fun u32(o: Int): Long = if (le) u16(o).toLong() or (u16(o + 2).toLong() shl 16) else (u16(o).toLong() shl 16) or u16(o + 2).toLong()
        /** Записи каталога: тег → (тип, число, смещение поля значения). */
        fun ifd(off: Long): Map<Int, Triple<Int, Long, Int>> {
            if (off <= 0 || t + off >= end) return emptyMap()
            val at = (t + off).toInt(); val n = u16(at)
            return (0 until n).mapNotNull { e ->
                val o = at + 2 + e * 12
                if (o + 12 > end) null else u16(o) to Triple(u16(o + 2), u32(o + 4), o + 8)
            }.toMap()
        }
        val size = mapOf(1 to 1, 2 to 1, 3 to 2, 4 to 4, 5 to 8, 7 to 1, 9 to 4, 10 to 8)
        fun data(e: Triple<Int, Long, Int>): Int = if ((size[e.first] ?: 1) * e.second <= 4) e.third else t + u32(e.third).toInt()
        fun str(e: Triple<Int, Long, Int>?): String? = e?.takeIf { it.first == 2 }?.let { x ->
            val o = data(x); val n = x.second.toInt().coerceAtMost(end - o).coerceAtLeast(0)
            String(b, o, n, Charsets.UTF_8).trimEnd('\u0000').trim().ifEmpty { null }
        }
        fun rat(o: Int): Double { val d = u32(o + 4); return if (d == 0L) Double.NaN else u32(o).toDouble() / d }
        fun short(e: Triple<Int, Long, Int>?): Int? = e?.takeIf { it.first == 3 }?.let { u16(it.third) }

        val main = ifd(u32(t + 4))
        val orientation = short(main[0x0112])?.takeIf { it in 1..8 } ?: 1
        val camera = listOfNotNull(str(main[0x010F]), str(main[0x0110])).let { (it.firstOrNull()?.let { mk ->
            val model = it.getOrNull(1); if (model != null && model.startsWith(mk, true)) model else it.joinToString(" ") }) }?.ifEmpty { null }
        val exifIfd = main[0x8769]?.let { ifd(u32(it.third)) } ?: emptyMap()
        val time = (str(exifIfd[0x9003]) ?: str(main[0x0132]))?.let { tm ->
            Regex("""^(\d{4}):(\d{2}):(\d{2}) (\d{2}:\d{2}:\d{2})""").find(tm)?.let { m -> "${m.groupValues[1]}-${m.groupValues[2]}-${m.groupValues[3]}T${m.groupValues[4]}" }
        }
        var lat: Double? = null; var lon: Double? = null; var ele: Double? = null
        main[0x8825]?.let { ifd(u32(it.third)) }?.let { g ->
            fun deg(e: Triple<Int, Long, Int>?): Double? = e?.takeIf { it.first == 5 && it.second >= 3 }?.let { x ->
                val o = data(x); rat(o) + rat(o + 8) / 60 + rat(o + 16) / 3600
            }?.takeIf { !it.isNaN() }
            val la = deg(g[2]); val lo = deg(g[4])
            if (la != null && lo != null && !(la == 0.0 && lo == 0.0)) {
                lat = if (str(g[1]) == "S") -la else la
                lon = if (str(g[3]) == "W") -lo else lo
                if (lat!! !in -90.0..90.0 || lon!! !in -180.0..180.0) { lat = null; lon = null }
            }
            g[6]?.takeIf { it.first == 5 }?.let { x -> rat(data(x)).takeIf { !it.isNaN() } }?.let { h ->
                ele = if (g[5]?.let { (b[it.third].toInt() and 0xFF) } == 1) -h else h
            }
        }
        return Exif(orientation, lat, lon, ele, time, camera)
    }

    private fun rotate(img: BufferedImage, orientation: Int): BufferedImage {
        val deg = when (orientation) { 3 -> 180; 6 -> 90; 8 -> 270; else -> return img }
        val (w, h) = if (deg == 180) img.width to img.height else img.height to img.width
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val tr = AffineTransform().apply {
            translate(w / 2.0, h / 2.0); rotate(Math.toRadians(deg.toDouble())); translate(-img.width / 2.0, -img.height / 2.0)
        }
        out.createGraphics().apply { drawImage(img, tr, null); dispose() }
        return out
    }
}
