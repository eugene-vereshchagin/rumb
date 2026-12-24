package osmand.app.offline

import com.sun.net.httpserver.HttpServer
import osmand.bridge.TileSource
import java.io.File
import java.net.InetSocketAddress
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OfflineMapTest {
    private fun TileArea.tiles(z: Int) = HashSet<Pair<Int, Int>>().also { s -> forEach(z..z) { _, x, y -> s.add(x to y) } }
    private fun tile(lat: Double, lon: Double, z: Int) = (osmand.bridge.MercatorMath.x31(lon) ushr (31 - z)) to (osmand.bridge.MercatorMath.y31(lat) ushr (31 - z))

    @Test
    fun outlineTakesInsideAndEdgesOnly() {
        // буква «Г»: внутренний угол не нужен
        val g = TileArea.polygon(listOf(42.0 to 44.0, 43.0 to 44.0, 43.0 to 45.0, 42.7 to 45.0, 42.7 to 44.3, 42.0 to 44.3))!!
        val t = g.tiles(12)
        assertTrue(tile(42.85, 44.6, 12) in t); assertTrue(tile(42.3, 44.15, 12) in t)
        assertFalse(tile(42.3, 44.7, 12) in t); assertFalse(tile(43.2, 44.5, 12) in t)
        // тайл контура, целиком лежащий внутри тайла, тоже берётся, и родители есть у всех
        assertEquals(1, TileArea.polygon(listOf(42.0 to 44.0, 42.0001 to 44.0, 42.0 to 44.0001))!!.count(5..5, 100))
        val up = g.tiles(11); assertTrue(t.all { (x, y) -> (x / 2 to y / 2) in up })
        assertEquals(101, g.count(1..16, 100))
    }

    @Test
    fun corridorHasTheAskedWidth() {
        val c = TileArea.corridor(listOf(42.0 to 44.0, 43.0 to 44.0), 5000.0)!!
        val t = c.tiles(14)
        val km = 1 / (111.32 * Math.cos(Math.toRadians(42.5)))
        assertTrue(tile(42.5, 44.0 + 4.9 * km, 14) in t); assertTrue(tile(42.5, 44.0 - 4.9 * km, 14) in t)
        // дальше полосы — не больше одного тайла (~1,8 км)
        assertFalse(tile(42.5, 44.0 + 7.0 * km, 14) in t)
        assertTrue(c.border(14).isNotEmpty())
    }

    @Test
    fun borderOfOneTileIsItsFourSides() {
        val b = TileArea.rect(42.01, 44.01, 42.02, 44.02).border(6)
        assertEquals(4, b.size)
    }

    @Test
    fun fileOpensAsOsmandWritesIt() {
        val dir = java.nio.file.Files.createTempDirectory("offline").toFile()
        val asked = java.util.concurrent.atomic.AtomicInteger()
        @Suppress("unused") val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                asked.incrementAndGet()
                val p = ex.requestURI.path
                if (p.startsWith("/bad")) ex.sendResponseHeaders(500, -1)
                else if (p.startsWith("/ok/3/")) ex.sendResponseHeaders(404, -1)
                else p.toByteArray().let { ex.sendResponseHeaders(200, it.size.toLong()); ex.responseBody.write(it) }
                ex.close()
            }
            start()
        }
        try {
            val url = "http://127.0.0.1:${srv.address.port}"
            val area = TileArea.rect(42.0, 44.0, 42.5, 44.5)
            val out = File(dir, "карта.sqlitedb")
            fun job(s: String) = OfflineDownload(TileSource(s, "$url/$s/{z}/{x}/{y}"), area, 1..9, "Карта", out, 0, File(dir, "tiles"))
            val j = job("ok")
            assertTrue(j.run()); assertEquals(j.total, j.done.get())
            DriverManager.getConnection("jdbc:sqlite:${out.path}").use { c ->
                fun one(q: String) = c.createStatement().executeQuery(q).use { it.next(); it.getString(1) }
                // картинок уровня 3 на сервере нет — дыра, а не ошибка
                assertEquals("${j.total - area.count(3..3, 1000)}", one("select count(*) from tiles"))
                val (x, y) = tile(42.2, 44.2, 9)
                assertEquals("/ok/9/$x/$y", one("select cast(image as text) from tiles where z=9 and x=$x and y=$y and s=0"))
                assertEquals("simple|1|9|Карта", one("select tilenumbering||'|'||minzoom||'|'||maxzoom||'|'||title from info"))
            }
            // второй раз — из кэша
            val before = asked.get(); assertTrue(job("ok").run()); assertEquals(before, asked.get())
            // сервер не отвечает — ошибка, готовый файл цел, мусора нет
            val size = out.length()
            assertFailsWith<java.io.IOException> { job("bad").run() }
            assertEquals(size, out.length())
            assertEquals(false, job("ok").also { it.stopped = true }.run())
            assertEquals(emptyList(), dir.walk().filter { it.name.endsWith(".part") }.toList())
        } finally { srv.stop(0); dir.deleteRecursively() }
    }
}
