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
