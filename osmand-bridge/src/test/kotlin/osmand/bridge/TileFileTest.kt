package osmand.bridge

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TileFileTest {
    private val root = Files.createTempDirectory("tilefile").toFile()
    @AfterTest fun clean() { root.deleteRecursively() }

    private fun png(px: Int = 256, color: (Int, Int) -> Int) = ByteArrayOutputStream().also { o ->
        val b = BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until px) for (x in 0 until px) b.setRGB(x, y, color(x, y) or (255 shl 24))
        javax.imageio.ImageIO.write(b, "png", o)
    }.toByteArray()

    private fun file(name: String, fill: Connection.() -> Unit) = File(root, name).also { f -> DriverManager.getConnection("jdbc:sqlite:${f.path}").use { it.fill() } }
    private fun Connection.sql(vararg s: String) = s.forEach { q -> createStatement().use { it.execute(q) } }
    private fun Connection.tile(sql: String, a: Int, b: Int, c: Int, image: ByteArray) =
        prepareStatement(sql).use { it.setInt(1, a); it.setInt(2, b); it.setInt(3, c); it.setBytes(4, image); it.execute() }
    private fun Connection.rmaps(info: String?, z: Int, x: Int, y: Int, image: ByteArray) {
        sql("CREATE TABLE IF NOT EXISTS tiles (x int, y int, z int, s int, image blob, PRIMARY KEY (x,y,z,s))")
        info?.let { sql(*it.split(';').toTypedArray()) }
        tile("INSERT INTO tiles (z,x,y,s,image) VALUES (?,?,?,0,?)", z, x, y, image)
    }
    private fun spec(f: File) = TileFile.probe(f, root) { _, s -> s }
    private fun red(i: BufferedImage?, x: Int, y: Int) = i!!.getRGB(x, y) shr 16 and 255

    @Test fun rmapsZoomIsReversedAndUpscaled() {
        val f = file("a.sqlitedb") {
            rmaps("CREATE TABLE info (minzoom int, maxzoom int);INSERT INTO info VALUES (7, 7)", 7, 600, 300, png { x, _ -> (if (x < 128) 10 else 200) shl 16 })
        }
        val s = spec(f)
        assertEquals(TileFileSpec(f.path, 10, 10), s)
        TileFile.open(f, root).use { t ->
            assertEquals(10, red(t.image(10, 600, 300, s), 0, 0)); assertEquals(200, red(t.image(10, 600, 300, s), 255, 255))
            // крупнее, чем есть в файле: правая половина той же картинки
            assertEquals(200, red(t.image(11, 1201, 600, s), 0, 0))
            assertNull(t.image(10, 601, 300, s)); assertNull(t.image(14, 600 shl 4, 300 shl 4, s))
        }
    }

    @Test fun simpleNumberingLocusAndUnfinishedInfo() {
        val simple = file("s.sqlitedb") { rmaps("CREATE TABLE info (tilenumbering, minzoom, maxzoom);INSERT INTO info VALUES ('simple', '12', '12')", 12, 1, 2, png { _, _ -> 0 }) }
        assertEquals(12 to 12, spec(simple).let { it.minZoom to it.maxZoom })
        val locus = file("l.sqlitedb") {
            rmaps("CREATE TABLE info (minzoom int, maxzoom int);INSERT INTO info VALUES (7, 3)", 7, 1, 2, png { _, _ -> 0 }); rmaps(null, 3, 1, 2, png { _, _ -> 0 })
        }
        assertEquals(10 to 14, spec(locus).let { it.minZoom to it.maxZoom })
        val broken = file("b.sqlitedb") { rmaps("CREATE TABLE info (minzoom int, maxzoom int);INSERT INTO info VALUES (0, 0)", 7, 1, 2, png(512) { _, _ -> 0 }); rmaps(null, 5, 1, 2, png(512) { _, _ -> 0 }) }
        assertEquals(TileFileSpec(broken.path, 10, 12, 512), spec(broken))
    }

    @Test fun mbtilesRowsFromBottom() {
        val f = file("m.mbtiles") {
            sql("CREATE TABLE metadata (name text, value text)", "INSERT INTO metadata VALUES ('name','Моя карта'),('minzoom','5'),('maxzoom','5'),('format','png')",
                "CREATE TABLE tiles (zoom_level integer, tile_column integer, tile_row integer, tile_data blob)")
            tile("INSERT INTO tiles VALUES (?,?,?,?)", 5, 20, 31 - 9, png { _, _ -> 77 shl 16 })
        }
        val s = spec(f)
        TileFile.open(f, root).use { t ->
            assertEquals("Моя карта", t.title); assertEquals(77, red(t.image(5, 20, 9, s), 1, 1)); assertNull(t.image(5, 20, 22, s))
            val (south, west, north, east) = t.somewhere(false)!!.toList()
            assertTrue(t.covers((south + north) / 2, (west + east) / 2, s)); assertTrue(!t.covers(-10.0, 0.0, s))
        }
    }

    /** Наша формула — против формулы самого OsmAnd. */
    @Test fun yandexProjectionMatchesOsmAnd() {
        for (lat in listOf(-60.0, 0.0, 42.0, 55.75, 69.0)) {
            val osmand = net.osmand.util.MapUtils.getTileEllipsoidNumberAndOffsetY(15, lat, 256)[0]
            val y = MercatorMath.y31(lat) / 2147483648.0
            assertEquals(osmand, TileFile.toEllipsoid(y) * (1 shl 15), 0.002, "$lat")
            assertEquals(y, TileFile.fromEllipsoid(TileFile.toEllipsoid(y)), 1e-10)
        }
    }

    @Test fun yandexMapIsAssembledFromNeighbours() {
        val z = 15; val x = 19806
        // Москва: каждая строка картинок покрашена номером своей строки, чтобы увидеть, откуда взята точка
        val y = MercatorMath.y31(55.75) ushr (31 - z)
        val first = (TileFile.toEllipsoid(y / 32768.0) * 32768).toInt()
        val f = file("y.sqlitedb") {
            rmaps("CREATE TABLE info (minzoom int, maxzoom int, tilenumbering text, ellipsoid text);INSERT INTO info VALUES (2, 2, 'BigPlanet', '1')", 2, x, first, png { _, r -> r shl 16 })
            rmaps(null, 2, x, first + 1, png { _, r -> r shl 16 or 1 })
        }
        val s = spec(f)
        assertTrue(s.ellipsoid)
        TileFile.open(f, root).use { t ->
            val img = assertNotNull(t.image(z, x, y, s))
            for (j in listOf(0, 100, 255)) {
                val want = TileFile.toEllipsoid((y + (j + 0.5) / 256) / 32768) * 32768 * 256 - first * 256.0
                assertEquals(want.toInt(), red(img, 5, j) + 256 * (img.getRGB(5, j) and 1), "строка $j")
            }
            assertTrue(t.covers(55.75, x * 360.0 / 32768 - 180 + 0.001, s))
        }
    }

    @Test fun marksOfSasPlanetAndRefusals() {
        val sas = file("sas.sqlitedb") { rmaps("CREATE TABLE info (minzoom int, maxzoom int, sasgis text);INSERT INTO info VALUES (7, 7, '{\"epsg\":3395,\"format\":\"image/png\"}')", 7, 1, 2, png { _, _ -> 0 }) }
        assertTrue(spec(sas).ellipsoid)
        fun mb(name: String, meta: String, data: ByteArray?) = file(name) {
            sql("CREATE TABLE metadata (name text, value text)", "INSERT INTO metadata VALUES $meta", "CREATE TABLE tiles (zoom_level integer, tile_column integer, tile_row integer, tile_data blob)")
            data?.let { tile("INSERT INTO tiles VALUES (?,?,?,?)", 5, 1, 1, it) }
        }
        assertTrue(spec(mb("c.mbtiles", "('crs','EPSG:3395')", png { _, _ -> 0 })).ellipsoid)
        fun why(f: File) = assertFailsWith<TileFileError> { spec(f) }.reason
        assertEquals(TileFileError.Reason.VECTOR, why(mb("v.mbtiles", "('format','pbf')", byteArrayOf(1))))
        assertEquals(TileFileError.Reason.IMAGE_FORMAT, why(mb("w.mbtiles", "('format','webp')", byteArrayOf(1, 2))))
        assertEquals(TileFileError.Reason.EMPTY, why(mb("e.mbtiles", "('format','png')", null)))
        assertEquals(TileFileError.Reason.NOT_A_MAP, why(File(root, "t.sqlitedb").apply { writeText("просто текст, не база данных, достаточно длинный".repeat(40)) }))
        assertEquals(TileFileError.Reason.NOT_A_MAP, why(File(root, "нет.mbtiles")))
    }

    private val mb = "CREATE TABLE t (zoom_level, tile_column, tile_row, tile_data BLOB)"
    private fun Connection.one(z: Any, image: ByteArray) = prepareStatement("INSERT INTO t VALUES (?, 3, 4, ?)").use { it.setObject(1, z); it.setBytes(2, image); it.execute() }
    private val ok get() = png(256) { _, _ -> 1 }
    private fun reason(f: File) = assertFailsWith<TileFileError> { spec(f) }.reason

    /** Чужой файл с любыми числами: масштабы — всегда такие, с какими ядро не упадёт. */
    @Test fun hostileZooms() {
        val big = listOf(Long.MIN_VALUE, -1L, 100L, 4294967296L + 100, Long.MAX_VALUE)
        for ((i, z) in big.withIndex()) {
            val f = file("z$i.mbtiles") { sql(mb, "CREATE VIEW tiles AS SELECT * FROM t"); one(5, ok); one(z, ok) }
            val s = spec(f); assertTrue(s.valid, "$z: $s"); assertTrue(5 in s.minZoom..s.maxZoom)
        }
        assertEquals(TileFileError.Reason.EMPTY, reason(file("only.mbtiles") { sql(mb, "CREATE VIEW tiles AS SELECT * FROM t"); one(100, ok) }))
        for (s in listOf(TileFileSpec("", 100, 22), TileFileSpec("", -1, 5), TileFileSpec("", 9, 5), TileFileSpec("", 1, 5, 9999))) assertTrue(!s.valid)
    }

    /** Бесконечные таблицы и огромные данные: ответ приходит за секунды и без гигабайтов памяти. */
    @Test fun endlessAndHuge() {
        val loop = "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n)"
        val start = System.nanoTime()
        val f = file("e.mbtiles") { sql(mb, "CREATE VIEW tiles AS SELECT * FROM t UNION ALL SELECT * FROM ($loop SELECT 5, 3, 9, x'' FROM n)"); one(5, ok) }
        val s = spec(f); assertEquals(0..22, s.minZoom..s.maxZoom) // края не найти — открываем без них
        TileFile.open(f, root).use { t -> repeat(9) { runCatching { t.image(5, 9, 9, s) } } }
        val m = file("m.mbtiles") { sql(mb, "CREATE VIEW tiles AS SELECT * FROM t", "CREATE VIEW metadata AS $loop SELECT 'name' AS name, 'имя' || i AS value FROM n"); one(5, ok) }
        assertTrue(TileFile.probe(m, root) { t, _ -> t.title }!!.startsWith("имя"))
        assertEquals(TileFileError.Reason.NOT_A_MAP, reason(file("q.mbtiles") { sql("CREATE VIEW tiles AS $loop SELECT 5 AS zoom_level, 3 AS tile_column, 4 AS tile_row, x'00' AS tile_data FROM n WHERE i < 0") }))
        assertEquals(TileFileError.Reason.NOT_A_MAP, reason(file("b.mbtiles") { sql("CREATE VIEW tiles AS SELECT 5 AS zoom_level, 3 AS tile_column, 4 AS tile_row, zeroblob(900000000) AS tile_data") }))
        assertEquals(TileFileError.Reason.IMAGE_FORMAT, reason(file("p.mbtiles") { sql(mb, "CREATE VIEW tiles AS SELECT * FROM t"); one(5, png(2100) { _, _ -> 0 }) }))
        assertTrue(System.nanoTime() - start < 60_000_000_000)
    }

    /** Знаки в имени — просто имя; рядом с картой ничего не появляется. */
    @Test fun oddNamesAndNoTraces() {
        val dir = File(root, "d").apply { mkdirs() }
        val src = file("w.mbtiles") { sql("PRAGMA journal_mode=WAL", mb, "CREATE VIEW tiles AS SELECT * FROM t"); one(5, ok) }
        val names = if (File.separatorChar == '/') listOf("a?enable_load_extension=true&x=.mbtiles", "б #1 100%25.mbtiles", "e\u0301 й.mbtiles") else listOf("б #1 100%25.mbtiles")
        for (n in names) { val f = File(dir, n); src.copyTo(f); assertEquals(5, spec(f).minZoom, n) }
        assertEquals(names.toSet(), dir.list()!!.toSet())
    }
}
