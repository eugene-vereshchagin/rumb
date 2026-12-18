package osmand.bridge

import osmand.bridge.maps.MapCatalog
import osmand.bridge.maps.MapDownloader
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Настоящее скачивание маленькой карты (~2 МБ) с download.osmand.net.
 * Только по запросу: ./gradlew :osmand-bridge:test -PnetTest=<папка>
 */
class MapDownloaderNetTest {
    @Test
    fun downloadsSmallMap() {
        val dir = System.getProperty("osmand.netTest")?.let(::File) ?: return
        val catalog = MapCatalog(File(dir, "indexes.xml.gz")).load(refresh = false)
        val map = catalog.first { it.fileName == "South-georgia-and-south-sandwich-islands_southamerica_2.obf.zip" }
        val maps = File(dir, "maps")
        val steps = mutableListOf<Float>()
        val file = MapDownloader().download(map, maps, AtomicBoolean(false)) { steps += it }
        assertTrue(file.isFile && file.length() == map.unpackedBytes, "размер ${file.length()} ≠ ${map.unpackedBytes}")
        assertEquals(map.timestamp, file.lastModified())
        assertTrue(steps.isNotEmpty() && steps.last() >= 0.95f)
        assertTrue(maps.listFiles()!!.none { it.name.endsWith(".part") }, "остались временные файлы")
    }
}
