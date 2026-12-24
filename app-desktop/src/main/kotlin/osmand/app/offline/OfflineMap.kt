package osmand.app.offline

import osmand.app.AppPaths
import osmand.bridge.TileCache
import osmand.bridge.TileSource
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.sql.Connection
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Файл карты для телефона (`.sqlitedb`) — в том виде, в каком его создаёт сам OsmAnd
 * (SQLiteTileSource.createDataBase). Адреса сервера внутри нет: телефон ничего не докачивает.
 */
class TileDb(file: File, title: String, zooms: IntRange) : AutoCloseable {
    private val db: Connection
    private val insert: java.sql.PreparedStatement
    private var pending = 0

    init {
        System.setProperty("org.sqlite.tmpdir", AppPaths.cacheDir.apply { mkdirs() }.path)
        db = org.sqlite.JDBC.createConnection("jdbc:sqlite:${file.path}", java.util.Properties())
        db.createStatement().use { st ->
            st.execute("PRAGMA journal_mode=OFF"); st.execute("PRAGMA synchronous=OFF")
            st.execute("CREATE TABLE tiles (x int, y int, z int, s int, image blob, time long, PRIMARY KEY (x,y,z,s))")
            st.execute("CREATE TABLE info (tilenumbering, minzoom, maxzoom, title, ellipsoid, inverted_y, timecolumn, expireminutes)")
        }
        db.prepareStatement("INSERT INTO info VALUES ('simple', ?, ?, ?, '0', '0', 'no', '-1')").use {
            it.setString(1, "${zooms.first}"); it.setString(2, "${zooms.last}"); it.setString(3, title); it.execute()
        }
        db.autoCommit = false
        insert = db.prepareStatement("INSERT OR REPLACE INTO tiles (x, y, z, s, image, time) VALUES (?, ?, ?, 0, ?, 0)")
    }

    @Synchronized
    fun put(z: Int, x: Int, y: Int, image: ByteArray) {
        insert.setInt(1, x); insert.setInt(2, y); insert.setInt(3, z); insert.setBytes(4, image); insert.execute()
        if (++pending >= 500) { db.commit(); pending = 0 }
    }

    @Synchronized
    override fun close() { try { db.commit(); insert.close() } finally { db.close() } }
}

/** Скачивание области в файл. Картинки идут через общий кэш слоёв — остановленное продолжается с того же места. */
class OfflineDownload(private val source: TileSource, private val area: TileArea, private val zooms: IntRange, private val title: String,
                      private val target: File, private val pauseMs: Long, private val cacheDir: File = AppPaths.tilesDir) {
    val total = area.count(zooms, Int.MAX_VALUE - 1)
    val done = AtomicInteger()
    @Volatile var stopped = false

    /** Работает в вызвавшем потоке; false — остановили. Ошибка — исключением. */
    fun run(): Boolean {
        val tiles = TileCache(source, cacheDir)
        val dir = File(cacheDir.parentFile, "offline").apply { mkdirs() }
        val part = File.createTempFile("map", ".part", dir).also { it.delete() }
        val failure = AtomicReference<Throwable?>()
        try {
            TileDb(part, title, zooms).use { db ->
                val queue = java.util.concurrent.ArrayBlockingQueue<IntArray>(64)
                val end = intArrayOf()
                var nextAsk = 0L
                val lock = Any()
                fun load(t: IntArray) {
                    val (z, x, y) = t
                    repeat(4) { attempt ->
                        if (!tiles.cached(z, x, y)) {
                            val wait = synchronized(lock) { val now = System.currentTimeMillis(); val at = maxOf(now, nextAsk); nextAsk = at + pauseMs; at - now }
                            Thread.sleep(wait + attempt * attempt * 5 * pauseMs)
                        }
                        if (stopped) return
                        tiles.bytes(z, x, y, cacheOnly = false)?.let { db.put(z, x, y, it); return }
                        // пустой ответ в кэше — такой картинки на сервере нет, дыра в карте законна
                        if (tiles.cached(z, x, y)) return
                    }
                    if (!stopped) throw IOException("${source.id} $z/$x/$y")
                }
                val workers = List(2) {
                    thread(name = "offline-map-$it", isDaemon = true) {
                        while (true) {
                            val t = queue.take()
                            if (t === end) break
                            if (stopped) continue
                            runCatching { load(t) }.onSuccess { done.incrementAndGet() }.onFailure { failure.compareAndSet(null, it); stopped = true }
                        }
                    }
                }
                area.forEach(zooms) { z, x, y -> queue.put(intArrayOf(z, x, y)); !stopped }
                workers.forEach { _ -> queue.put(end) }
                workers.forEach { it.join() }
            }
            failure.get()?.let { throw it }
            if (stopped) return false
            // на флешку — одним куском в конце, чтобы там не осталось половины файла
            val tmp = File(target.path + ".part")
            try {
                Files.copy(part.toPath(), tmp.toPath(), StandardCopyOption.REPLACE_EXISTING)
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally { tmp.delete() }
            return true
        } finally { part.delete() }
    }
}
