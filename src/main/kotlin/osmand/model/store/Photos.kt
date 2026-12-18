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
 * Пересжатие выбрасывает EXIF целиком — координаты съёмки и модель камеры в хранилище (и к
 * друзьям) не попадают.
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

    /** Ориентация из EXIF JPEG (1 — как есть; 3 — 180°; 6 — 90° по часовой; 8 — 90° против). */
    fun exifOrientation(b: ByteArray): Int {
        if (b.size < 4 || b[0] != 0xFF.toByte() || b[1] != 0xD8.toByte()) return 1
        var i = 2
        while (i + 4 < b.size) {
            if (b[i] != 0xFF.toByte()) return 1
            val marker = b[i + 1].toInt() and 0xFF
            val len = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
            if (marker == 0xE1 && i + 10 < b.size && String(b, i + 4, 4, Charsets.US_ASCII) == "Exif") {
                val t = i + 10 // начало TIFF
                if (t + 8 > b.size) return 1
                val le = b[t] == 'I'.code.toByte()
                fun u16(o: Int) = if (o + 1 >= b.size) 0 else if (le) (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
                    else ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)
                fun u32(o: Int) = if (le) u16(o) or (u16(o + 2) shl 16) else (u16(o) shl 16) or u16(o + 2)
                val ifd = t + u32(t + 4)
                val n = u16(ifd)
                for (e in 0 until n) {
                    val o = ifd + 2 + e * 12
                    if (o + 12 > b.size) break
                    if (u16(o) == 0x0112) return u16(o + 8).takeIf { it in 1..8 } ?: 1
                }
                return 1
            }
            if (marker == 0xDA || marker == 0xD9) return 1
            i += 2 + len
        }
        return 1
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
