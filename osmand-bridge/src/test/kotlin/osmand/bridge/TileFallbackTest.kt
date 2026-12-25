package osmand.bridge

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TileFallbackTest {
    @Test
    fun missingTileComesFromTheNextSource() {
        val dir = Files.createTempDirectory("tiles").toFile()
        try {
            val src = TileSource("a", "http://a/{z}/{x}/{y}", fallback = TileSource("b", "http://b/{z}/{x}/{y}"))
            fun put(id: String, x: Int, text: String) = TileCache(TileSource(id, ""), dir).file(5, x, 1).apply { parentFile.mkdirs() }.writeText(text)
            put("a", 1, "свой"); put("b", 1, "запасной")
            put("a", 2, ""); put("b", 2, "запасной") // пустой файл — на сервере картинки нет
            put("a", 3, ""); put("b", 3, "")
            put("b", 4, "запасной") // в первом источнике ещё не спрашивали
            val c = TileCache(src, dir)
            fun get(x: Int) = c.bytes(5, x, 1, cacheOnly = true)?.decodeToString()
            assertEquals("свой", get(1))
            assertEquals("запасной", get(2))
            assertNull(get(3))
            assertNull(get(4))
        } finally { dir.deleteRecursively() }
    }
}
