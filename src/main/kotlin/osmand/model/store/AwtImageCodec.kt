package osmand.model.store

import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** Сжатие картинок на ПК (AWT, ImageIO). На Android не используется: там своё. */
object AwtImageCodec : ImageCodec {
    override fun toJpeg(bytes: ByteArray, orientation: Int, maxSide: Int, quality: Float): ByteArray? {
        val src = runCatching { ImageIO.read(bytes.inputStream()) }.getOrNull() ?: return null
        val img = rotate(src, orientation)
        val k = minOf(1.0, maxSide.toDouble() / maxOf(img.width, img.height))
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
            val p = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = quality }
            writer.write(null, IIOImage(out, null, null), p)
            writer.dispose()
        }
        return buf.toByteArray()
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
