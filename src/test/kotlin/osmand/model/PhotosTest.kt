package osmand.model

import osmand.model.store.DataStore
import osmand.model.store.Photos
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotosTest {
    @Test
    fun prepareShrinksAndStore() {
        val dir = kotlin.io.path.createTempDirectory("photos").toFile()
        try {
            val src = File(dir, "big.png")
            ImageIO.write(BufferedImage(4000, 3000, BufferedImage.TYPE_INT_RGB), "png", src)
            val jpeg = assertNotNull(Photos.prepare(src))
            val img = ImageIO.read(jpeg.inputStream())
            assertEquals(1280, img.width); assertEquals(960, img.height)
            assertNull(Photos.prepare(File(dir, "big.png").also { File(dir, "x.txt").writeText("no") }.let { File(dir, "x.txt") }))

            DataStore.open(File(dir, "store")).use { s ->
                val p = Point(id = "p1", lat = 1.0, lon = 2.0, name = "A")
                s.change("new") { put(p) }
                s.change("photo") { putPhoto("p1", "a.jpg", jpeg); put(p.copy(photos = listOf("a.jpg"))) }
                assertTrue(s.photoFile("p1", "a.jpg").isFile)
                assertEquals(listOf("a.jpg"), s.point("p1")!!.photos)
                val c = s.change("remove") { removePhoto("p1", "a.jpg"); put(p) }
                assertNotNull(c)
                assertFalse(s.photoFile("p1", "a.jpg").exists())
                // без фото поле в JSON не пишется — старые файлы точек не меняются
                assertFalse(File(dir, "store/points/p1.json").readText().contains("photos"))
            }
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun exifOrientation() {
        // минимальный JPEG с APP1/Exif, TIFF little-endian, один тег 0x0112 = 6
        val tiff = byteArrayOf('I'.code.toByte(), 'I'.code.toByte(), 42, 0, 8, 0, 0, 0, 1, 0,
            0x12, 0x01, 3, 0, 1, 0, 0, 0, 6, 0, 0, 0, 0, 0, 0, 0)
        val app1 = "Exif".toByteArray() + byteArrayOf(0, 0) + tiff
        val len = app1.size + 2
        val b = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), len.toByte()) + app1 + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
        assertEquals(6, Photos.exifOrientation(b))
        assertEquals(1, Photos.exifOrientation(byteArrayOf(1, 2, 3, 4)))
    }
}

class RemoteCheckTest {
    @Test
    fun localRemote() {
        val dir = kotlin.io.path.createTempDirectory("remote").toFile()
        try {
            val bare = File(dir, "srv.git"); osmand.model.store.StoreSync.initBare(bare)
            val url = osmand.model.store.StoreSync.normalizeRemote(bare.path).getOrThrow()
            assertNull(osmand.model.store.StoreSync.checkRemote(url, null))
            val empty = File(dir, "empty").also { it.mkdirs() }
            assertTrue(osmand.model.store.StoreSync.normalizeRemote(empty.path).isFailure)
        } finally { dir.deleteRecursively() }
    }
}

class ExifGpsTest {
    /** JPEG с EXIF: Make/Model, DateTimeOriginal, GPS 41°39'37" N, 44°40'46.5" E, 1375 м (big-endian TIFF). */
    private fun jpeg(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val d = java.io.DataOutputStream(out)
        // TIFF: заголовок; IFD0 c 4 записями @8; данные дальше
        val ifd0 = 8; val n0 = 4; val ifd0End = ifd0 + 2 + n0 * 12 + 4
        val makeOff = ifd0End; val make = "Google\u0000".toByteArray()
        val modelOff = makeOff + make.size; val model = "Pixel 7\u0000".toByteArray()
        val exifOff = modelOff + model.size; val exifEnd = exifOff + 2 + 12 + 4
        val dtOff = exifEnd; val dt = "2023:07:13 14:02:11\u0000".toByteArray()
        val gpsOff = dtOff + dt.size; val nG = 6; val gpsEnd = gpsOff + 2 + nG * 12 + 4
        val latOff = gpsEnd; val lonOff = latOff + 24; val altOff = lonOff + 24
        d.write("MM".toByteArray()); d.writeShort(42); d.writeInt(ifd0)
        fun entry(tag: Int, type: Int, count: Int, value: Int) { d.writeShort(tag); d.writeShort(type); d.writeInt(count); d.writeInt(value) }
        d.writeShort(n0)
        entry(0x010F, 2, make.size, makeOff); entry(0x0110, 2, model.size, modelOff)
        entry(0x8769, 4, 1, exifOff); entry(0x8825, 4, 1, gpsOff); d.writeInt(0)
        d.write(make); d.write(model)
        d.writeShort(1); entry(0x9003, 2, dt.size, dtOff); d.writeInt(0)
        d.write(dt)
        d.writeShort(nG)
        entry(1, 2, 2, 'N'.code shl 24); entry(2, 5, 3, latOff); entry(3, 2, 2, 'E'.code shl 24); entry(4, 5, 3, lonOff)
        entry(5, 1, 1, 0); entry(6, 5, 1, altOff); d.writeInt(0)
        fun r(a: Int, b: Int) { d.writeInt(a); d.writeInt(b) }
        r(41, 1); r(39, 1); r(37, 1); r(44, 1); r(40, 1); r(465, 10); r(1375, 1)
        val tiff = out.toByteArray()
        val app1 = "Exif".toByteArray() + byteArrayOf(0, 0) + tiff
        val len = app1.size + 2
        return byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), len.toByte()) + app1 + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
    }

    @Test
    fun gps() {
        val e = Photos.exif(jpeg())
        assertEquals(41 + 39 / 60.0 + 37 / 3600.0, e.lat!!, 1e-9)
        assertEquals(44 + 40 / 60.0 + 46.5 / 3600.0, e.lon!!, 1e-9)
        assertEquals(1375.0, e.ele!!, 1e-9)
        assertEquals("2023-07-13T14:02:11", e.time)
        assertEquals("Google Pixel 7", e.camera)
        assertEquals(1, e.orientation)
        assertEquals(Photos.Exif(), Photos.exif(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0, 3, 1)))
    }

    @Test
    fun codecIsPluggable() {
        // На Android сжимает платформа: Photos отдаёт ей байты, ориентацию из EXIF и пределы
        assertEquals("osmand.model.store.AwtImageCodec", Photos.codec!!.javaClass.name)
        val dir = kotlin.io.path.createTempDirectory("codec").toFile()
        val saved = Photos.codec
        try {
            val f = File(dir, "a.png").also { ImageIO.write(BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB), "png", it) }
            var got: Triple<Int, Int, Float>? = null
            Photos.codec = object : osmand.model.store.ImageCodec {
                override fun toJpeg(bytes: ByteArray, orientation: Int, maxSide: Int, quality: Float): ByteArray? {
                    got = Triple(orientation, maxSide, quality); return byteArrayOf(1)
                }
            }
            assertEquals(listOf<Byte>(1), Photos.prepare(f)!!.toList())
            assertEquals(Triple(1, Photos.MAX_SIDE, Photos.QUALITY), got)
        } finally {
            Photos.codec = saved
            dir.deleteRecursively()
        }
    }
}
