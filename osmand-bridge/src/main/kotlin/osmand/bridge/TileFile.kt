package osmand.bridge

import java.awt.image.BufferedImage
import java.io.File
import java.sql.Connection
import java.sql.ResultSet
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tanh

/** Файл карты на диске и то, что о нём узнали при добавлении. [ellipsoid] — проекция Яндекса (EPSG:3395); [stamp] — какая это версия файла: заменили — открыть заново. */
data class TileFileSpec(val path: String, val minZoom: Int, val maxZoom: Int, val tilePx: Int = 256, val ellipsoid: Boolean = false, val stamp: Long = 0) {
    /** Числа, с которыми ядро карты не упадёт. */
    val valid: Boolean get() = minZoom in 0..maxZoom && maxZoom <= MAX_ZOOM && tilePx in setOf(256, 512)

    companion object { const val MAX_ZOOM = 22 }
}

/** Почему файл не открыть как карту. */
class TileFileError(val reason: Reason, cause: Throwable? = null) : java.io.IOException(reason.name, cause) {
    enum class Reason { NOT_A_MAP, EMPTY, VECTOR, IMAGE_FORMAT }
}

/**
 * Готовая карта одним файлом: `.sqlitedb` (OsmAnd, RMaps, Locus, SAS.Planet) или `.mbtiles`. Только чтение.
 * Файл мог сделать кто угодно: у запросов есть предел времени, у данных — предел размера.
 * У `.sqlitedb` масштаб обычно записан наоборот (17 − z, «BigPlanet»), у `.mbtiles` строки считаются снизу.
 */
class TileFile private constructor(private val db: Connection, private val clock: Clock, private val mbtiles: Boolean, private val info: Map<String, String>) : AutoCloseable {
    private val bigPlanet = !mbtiles && (info["tilenumbering"] ?: BIG_PLANET).equals(BIG_PLANET, true)
    private val fromBottom = if (mbtiles) !info["scheme"].equals("xyz", true) else info["inverted_y"] == "1"
    private val select = db.prepareStatement(
        if (mbtiles) "SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=?" else "SELECT image FROM tiles WHERE z=? AND x=? AND y=?")
    private var closed = false
    private var slow = 0

    private fun fileZoom(z: Int) = if (bigPlanet) 17 - z else z
    /** Масштаб из файла: там может быть любое 64-битное число. */
    private fun zoomAt(r: ResultSet, i: Int) = fileZoom(r.getLong(i).coerceIn(-1000, 1000).toInt())
    private fun row(z: Int, y: Int) = if (fromBottom) (1 shl z) - 1 - y else y

    /** Картинка из файла как есть; null — такой нет. */
    @Synchronized
    fun bytes(z: Int, x: Int, y: Int): ByteArray? {
        if (closed || slow >= GIVE_UP) return null
        select.setInt(1, fileZoom(z)); select.setInt(2, x); select.setInt(3, row(z, y))
        clock.start()
        return try { select.executeQuery().use { if (it.next()) it.getBytes(1) else null }?.takeIf { it.isNotEmpty() } }
            catch (e: java.sql.SQLException) { if (clock.over) slow++; throw e }
    }

    /**
     * Картинка для обычного тайла карты, [n]×[n] точек. Карту в проекции Яндекса собираем построчно из соседних
     * картинок; где нужного масштаба нет, увеличиваем более общий (до [UPSCALE] шагов). null — пусто.
     */
    fun image(z: Int, x: Int, y: Int, spec: TileFileSpec): BufferedImage? {
        val n = spec.tilePx
        for (d in 0..UPSCALE) {
            val zs = z - d
            if (zs < spec.minZoom) break
            if (zs > spec.maxZoom) continue
            val xs = x shr d; val col = (x - (xs shl d)) * n
            val parts = HashMap<Int, IntArray?>()
            val out = IntArray(n * n)
            var any = false
            for (j in 0 until n) {
                val world = (y + (j + 0.5) / n) / (1 shl z)
                val r = floor((if (spec.ellipsoid) toEllipsoid(world) else world) * (1 shl zs) * n).toInt()
                val src = parts.getOrPut(Math.floorDiv(r, n)) { pixels(zs, xs, Math.floorDiv(r, n), n) } ?: continue
                any = true
                val from = Math.floorMod(r, n) * n
                if (d == 0) System.arraycopy(src, from, out, j * n, n) else for (i in 0 until n) out[j * n + i] = src[from + ((col + i) shr d)]
            }
            if (any) return BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, n, n, out, 0, n) }
        }
        return null
    }

    private fun pixels(z: Int, x: Int, y: Int, n: Int): IntArray? {
        if (y < 0 || y >= 1 shl z) return null
        var img = decode(bytes(z, x, y) ?: return null) ?: return null
        if (img.width != n || img.height != n) img = BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB).also { b ->
            b.createGraphics().apply { drawImage(img, 0, 0, n, n, null); dispose() }
        }
        return img.getRGB(0, 0, n, n, null, 0, n)
    }

    /** Есть ли карта в этом месте хоть в каком-то масштабе. */
    fun covers(lat: Double, lon: Double, spec: TileFileSpec): Boolean = (spec.minZoom..spec.maxZoom).any { z ->
        val s = MercatorMath.y31(lat) / WORLD
        bytes(z, MercatorMath.x31(lon) ushr (31 - z), ((if (spec.ellipsoid) toEllipsoid(s) else s) * (1 shl z)).toInt()) != null
    }

    /** Где эта карта: рамка первой картинки (юг, запад, север, восток). */
    fun somewhere(ellipsoid: Boolean): DoubleArray? = first()?.let { (z, x, y) ->
        fun lat(row: Int) = (row.toDouble() / (1 shl z)).let { Math.toDegrees(atan(sinh(PI * (1 - 2 * if (ellipsoid) fromEllipsoid(it) else it)))) }
        fun lon(c: Int) = c * 360.0 / (1 shl z) - 180
        doubleArrayOf(lat(y + 1), lon(x), lat(y), lon(x + 1))
    }

    @Synchronized
    private fun first(): Triple<Int, Int, Int>? = query(if (mbtiles) "SELECT zoom_level, tile_column, tile_row FROM tiles LIMIT 1" else "SELECT z, x, y FROM tiles LIMIT 1") { r ->
        val z = zoomAt(r, 1)
        if (z in 0..TileFileSpec.MAX_ZOOM) Triple(z, r.getInt(2), row(z, r.getInt(3))) else null
    }

    private fun <T> query(sql: String, read: (ResultSet) -> T?): T? = clock.start().let { db.createStatement().use { st -> st.executeQuery(sql).use { if (it.next()) read(it) else null } } }

    private fun spec(path: String): TileFileSpec {
        if (mbtiles && info["format"]?.lowercase() in setOf("pbf", "mvt")) throw TileFileError(TileFileError.Reason.VECTOR)
        val (z, x, y) = first() ?: throw TileFileError(TileFileError.Reason.EMPTY)
        val img = decode(bytes(z, x, y) ?: throw TileFileError(TileFileError.Reason.EMPTY)) ?: throw TileFileError(TileFileError.Reason.IMAGE_FORMAT)
        // Locus пишет наименьший и наибольший масштаб наоборот; недописанный файл — нули. Тогда смотрим сами картинки
        val col = if (mbtiles) "zoom_level" else "z"
        val said = listOf("minzoom", "maxzoom").mapNotNull { info[it]?.trim()?.toDoubleOrNull()?.toInt() }.map(::fileZoom).sorted()
        val zooms = said.takeIf { it.size == 2 && it[0] >= 0 && it[1] <= TileFileSpec.MAX_ZOOM && z in it[0]..it[1] }
            ?: try {
                // по отдельности: так SQLite берёт край указателя, а не читает всю таблицу
                listOf("min", "max").map { f -> query("SELECT $f($col) FROM tiles") { zoomAt(it, 1) } ?: z }.plus(z).map { it.coerceIn(0, TileFileSpec.MAX_ZOOM) }.sorted().let { listOf(it.first(), it.last()) }
            } catch (e: java.sql.SQLException) {
                // большой файл без указателя: масштабы неизвестны, но картинки открываются
                if (clock.over) listOf(0, TileFileSpec.MAX_ZOOM) else throw e
            }
        val epsg = info["sasgis"]?.let { Regex("\"epsg\"\\s*:\\s*(\\d+)").find(it)?.groupValues?.get(1) } ?: info["crs"]?.substringAfterLast(':')
        return TileFileSpec(path, zooms[0], zooms[1], if (img.width > 256) 512 else 256, info["ellipsoid"] == "1" || epsg == "3395")
    }

    /** Имя карты, записанное в самом файле. */
    val title: String? = (info["name"] ?: info["title"])?.trim()?.ifEmpty { null }

    @Synchronized
    override fun close() { if (!closed) { closed = true; db.close() } }

    /** Предел времени одного запроса: SQLite сам спрашивает, не пора ли бросить. */
    private class Clock : org.sqlite.ProgressHandler() {
        @Volatile private var until = Long.MAX_VALUE
        val over get() = System.nanoTime() > until
        fun start() { until = System.nanoTime() + QUERY_NS }
        override fun progress() = if (over) 1 else 0
    }

    companion object {
        private const val QUERY_NS = 3_000_000_000L
        /** Как часто (в шагах SQLite) смотреть на часы. */
        private const val STEPS = 200
        /** Столько раз не успели — картинок из файла больше не ждём. */
        private const val GIVE_UP = 3
        private const val MAX_BYTES = 16 shl 20
        private const val MAX_TEXT = 65536
        private const val MAX_PX = 2048
        /** Что нужно из описания карты; остальное не читаем. */
        private val KEYS = setOf("tilenumbering", "scheme", "inverted_y", "format", "minzoom", "maxzoom", "sasgis", "crs", "ellipsoid", "name", "title")
        private const val BIG_PLANET = "BigPlanet"
        private const val UPSCALE = 3
        private const val WORLD = 2147483648.0
        /** Эксцентриситет WGS 84. */
        private val E = (1 / 298.257223563).let { sqrt(it * (2 - it)) }
        private fun shift(psi: Double) = (E * tanh(psi)).let { E * ln((1 + it) / (1 - it)) / 2 }

        /** Доля мира сверху (0…1): обычный меркатор → меркатор на эллипсоиде (Яндекс). */
        internal fun toEllipsoid(y: Double): Double { val psi = PI * (1 - 2 * y); return 0.5 - (psi - shift(psi)) / (2 * PI) }
        internal fun fromEllipsoid(y: Double): Double {
            val m = PI * (1 - 2 * y)
            var psi = m
            repeat(6) { psi = m + shift(psi) }
            return 0.5 - psi / (2 * PI)
        }

        /** Картинка; null — не картинка или огромная (размер узнаём до распаковки: крошечный файл может занять гигабайты). */
        internal fun decode(b: ByteArray): BufferedImage? = runCatching {
            javax.imageio.stream.MemoryCacheImageInputStream(b.inputStream()).use { s ->
                val r = javax.imageio.ImageIO.getImageReaders(s).asSequence().firstOrNull() ?: return null
                try { r.setInput(s, true, true); if (r.getWidth(0) > MAX_PX || r.getHeight(0) > MAX_PX) null else r.read(0) } finally { r.dispose() }
            }
        }.getOrNull()

        /**
         * Адрес файла для SQLite: знак «?» в имени — часть имени, а не параметры. Базу в режиме WAL, которую сейчас
         * никто не пишет, открываем как неизменную, иначе SQLite создаёт рядом свои файлы.
         */
        private fun url(f: File): String {
            val wal = runCatching { f.inputStream().use { it.readNBytes(20) }.let { it.size == 20 && it[18].toInt() == 2 } }.getOrDefault(false)
            return "jdbc:sqlite:file://" + f.absoluteFile.toURI().rawPath + if (wal && !File(f.path + "-wal").exists()) "?immutable=1" else ""
        }

        /** Открыть; [tmp] — куда библиотеке SQLite распаковать себя. Не карта — [TileFileError]. */
        fun open(file: File, tmp: File): TileFile {
            System.setProperty("org.sqlite.tmpdir", tmp.apply { mkdirs() }.path)
            fun fail(e: Throwable? = null): Nothing = throw TileFileError(TileFileError.Reason.NOT_A_MAP, e)
            if (!file.isFile) fail()
            val db = runCatching { org.sqlite.SQLiteConfig().apply { setReadOnly(true) }.createConnection(url(file)) }.getOrElse { fail(it) }
            try {
                val clock = Clock().apply { start() }
                org.sqlite.ProgressHandler.setHandler(db, STEPS, clock)
                (db as org.sqlite.SQLiteConnection).setLimit(org.sqlite.SQLiteLimits.SQLITE_LIMIT_LENGTH, MAX_BYTES)
                fun columns(table: String) = db.createStatement().use { st -> st.executeQuery("PRAGMA table_info($table)").use { r -> buildSet { while (r.next()) add(r.getString(2).lowercase()) } } }
                val c = columns("tiles")
                val mb = c.containsAll(listOf("zoom_level", "tile_column", "tile_row", "tile_data"))
                if (!mb && !c.containsAll(listOf("x", "y", "z", "image"))) fail()
                val info = HashMap<String, String>()
                db.createStatement().use { st ->
                    if (mb && columns("metadata").containsAll(listOf("name", "value"))) st.executeQuery(
                        "SELECT lower(name), substr(value, 1, $MAX_TEXT) FROM metadata WHERE lower(name) IN (${KEYS.joinToString { "'$it'" }}) LIMIT 100").use { r ->
                        while (r.next()) r.getString(2)?.let { info[r.getString(1)] = it }
                    }
                    val about = if (mb) emptyList() else columns("info").filter { it in KEYS }
                    if (about.isNotEmpty()) st.executeQuery("SELECT ${about.joinToString { "substr($it, 1, $MAX_TEXT)" }} FROM info LIMIT 1").use { r ->
                        if (r.next()) about.forEachIndexed { i, k -> r.getString(i + 1)?.let { info[k] = it } }
                    }
                }
                return TileFile(db, clock, mb, info)
            } catch (e: Throwable) {
                db.close()
                if (e is java.sql.SQLException) fail(e) else throw e
            }
        }

        /** Что это за карта: масштабы, размер картинок, проекция. */
        fun <T> probe(file: File, tmp: File, use: (TileFile, TileFileSpec) -> T): T = open(file, tmp).use { f ->
            try { use(f, f.spec(file.path)) } catch (e: java.sql.SQLException) { throw TileFileError(TileFileError.Reason.NOT_A_MAP, e) }
        }
    }
}
