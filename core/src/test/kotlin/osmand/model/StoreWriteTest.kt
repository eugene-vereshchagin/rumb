package osmand.model

import org.eclipse.jgit.api.Git
import osmand.model.store.DataStore
import osmand.model.store.StoreSync
import osmand.model.store.SyncResult
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.*

/** Отдельные процессы: их убивают посреди записи. */
object SyncChild { @JvmStatic fun main(a: Array<String>) { println(StoreSync(File(a[0])).sync()) } }
object HoldWriteChild {
    @JvmStatic fun main(a: Array<String>) {
        DataStore.open(File(a[0])).change("долго") {
            put(Point(id = "held", name = "Долго", lat = 1.0, lon = 2.0))
            println("ПИШУ"); System.out.flush(); System.`in`.read()
        }
    }
}

class StoreWriteTest {
    private val root = createTempDirectory("storewrite").toFile()
    private val dir = File(root, "a")
    private val lock = File(dir, ".git/index.lock")
    private val mark = File(dir, ".git/rumb.writing")
    private fun p(id: String, n: String) = Point(id = id, name = n, lat = 1.0, lon = 2.0)
    private fun child(cls: String, vararg a: String) = ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-Dfile.encoding=UTF-8",
        "-Dstdout.encoding=UTF-8", "-cp", System.getProperty("java.class.path"), cls, *a).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    private fun holding(): Process = child("osmand.model.HoldWriteChild", dir.path).also { c ->
        val r = c.inputStream.bufferedReader(); while (true) if ((r.readLine() ?: error("процесс умер")) == "ПИШУ") break
    }
    private fun clean() = Git.open(dir).use { it.status().call().isClean }

    @AfterTest fun drop() { root.deleteRecursively() }

    @Test fun `обычная запись не оставляет следов`() {
        DataStore.open(dir).use { it.change("точка") { put(p("p", "А")) } }
        assertFalse(mark.exists()); assertFalse(lock.exists()); assertTrue(clean())
    }

    @Test fun `убитый посреди записи — правка сохранена и пишется дальше`() {
        DataStore.open(dir).close()
        holding().destroyForcibly().waitFor()
        lock.writeText(""); File(dir, ".git/refs/heads/main.lock").writeText("")
        assertTrue(mark.exists())
        DataStore.open(dir).use { s ->
            assertEquals("Долго", s.point("held")?.name)
            assertNotNull(s.change("ещё") { put(p("p", "А")) })
        }
        assertTrue(clean())
    }

    @Test fun `живую запись другой копии не трогаем`() {
        DataStore.open(dir).close()
        val c = holding()
        lock.writeText("")
        DataStore.open(dir).close()
        assertTrue(lock.exists()); assertTrue(mark.exists())
        lock.delete(); c.outputStream.write(10); c.outputStream.flush(); c.waitFor()
        assertTrue(clean()); assertFalse(mark.exists())
    }

    @Test fun `чужой свежий замок git не трогаем, давний убираем`() {
        DataStore.open(dir).use { s ->
            lock.writeText("")
            repeat(2) { assertFails { s.change("точка") { put(p("p", "А")) } }; assertTrue(lock.exists()) }
        }
        DataStore.open(dir).close()
        assertTrue(lock.exists()); assertFalse(mark.exists())
        File(dir, "points").mkdirs(); File(dir, "points/p.json").writeText("""{"id":"p","name":"А","lat":1.0,"lon":2.0}""")
        lock.setLastModified(System.currentTimeMillis() - 3_600_000)
        DataStore.open(dir).use { assertEquals("А", it.point("p")?.name) }
        assertFalse(lock.exists()); assertTrue(clean())
    }

    @Test fun `оборванное создание хранилища`() {
        Git.init().setDirectory(dir).setInitialBranch("main").call().close()
        lock.writeText(""); mark.writeText("")
        DataStore.open(dir).use { assertNotNull(it.change("точка") { put(p("p", "А")) }) }
    }

    @Test fun `испорченный файл возвращается прежним, копия остаётся`() {
        DataStore.open(dir).use { it.change("точка") { put(p("p", "А")); put(p("q", "Б")) } }
        File(dir, "points/p.json").writeText("<<<<<<< HEAD\n{"); File(dir, "points/q.json").delete(); mark.writeText("")
        DataStore.open(dir).use { assertEquals("А", it.point("p")?.name); assertEquals("Б", it.point("q")?.name) }
        assertTrue(File(dir, ".git/rumb-lost").walk().any { it.name == "p.json" }); assertTrue(clean())
    }

    @Test fun `отказ до записи не считается обрывом`() {
        DataStore.open(dir).use { s ->
            assertFailsWith<IllegalStateException> { s.change("x") { error("нет") } }
            assertFalse(mark.exists())
        }
    }

    @Test fun `чужое незаконченное слияние — отказ, а не откат`() {
        DataStore.open(dir).use { s ->
            s.change("точка") { put(p("p", "А")) }
            File(dir, ".git/MERGE_HEAD").writeText(s.history(1)[0].id + "\n")
            assertFails { s.change("ещё") { put(p("q", "Б")) } }
            assertTrue(File(dir, ".git/MERGE_HEAD").exists())
        }
    }

    private fun server(): File {
        val srv = File(root, "srv"); StoreSync.initBare(srv)
        DataStore.open(dir).use { it.change("начало") { put(p("p", "А")) } }
        StoreSync(dir).apply { setRemote(srv.path); sync() }
        return File(root, "b").also { StoreSync.clone(srv.path, it) }
    }

    @Test fun `недописанное слиянием возвращается прежним, новое с сервера приходит обменом`() {
        val b = server()
        val gpx = "<gpx>" + "<wpt/>".repeat(100) + "</gpx>"
        DataStore.open(b).use { s -> s.change("b") { put(p("n", "Новая")); put(p("p", "Б")) } }
        File(b, "future").mkdirs(); File(b, "future/x.json").writeText("{}"); File(b, "tracks").mkdirs(); File(b, "tracks/t.gpx").writeText(gpx)
        Git.open(b).use { it.add().addFilepattern(".").call(); it.commit().setMessage("b").call() }
        StoreSync(b).sync()
        val rem = Git.open(dir).use { it.fetch().setRemote("origin").call(); it.repository.resolve("refs/remotes/origin/main").name }
        File(dir, "points/n.json").writeText(""); File(dir, "future").mkdirs(); File(dir, "future/x.json").writeText("{}")
        File(dir, "tracks").mkdirs(); File(dir, "tracks/t.gpx").writeText(gpx.take(50)); mark.writeText("MERGE $rem -")
        DataStore.open(dir).use { s -> assertEquals("А", s.point("p")?.name); s.change("a") { put(p("a", "A")) } }
        assertIs<SyncResult.Ok>(StoreSync(dir).sync())
        DataStore.open(dir).use { assertEquals("Новая", it.point("n")?.name); assertEquals("Б", it.point("p")?.name) }
        assertEquals(gpx, File(dir, "tracks/t.gpx").readText()); assertTrue(File(dir, "future/x.json").isFile); assertTrue(clean())
    }

    @Test fun `замок оборванного получения — ошибка, а не «нового нет», и скоро проходит`() {
        val b = server()
        DataStore.open(b).use { it.change("b") { put(p("n", "Новая")) } }; StoreSync(b).sync()
        val l = File(dir, ".git/refs/remotes/origin/main.lock").apply { writeText("") }
        assertIs<SyncResult.Failed>(StoreSync(dir).sync())
        l.setLastModified(System.currentTimeMillis() - 20_000)
        assertEquals(SyncResult.Ok(1, 0), StoreSync(dir).sync())
    }

    @Test fun `повреждён последний коммит или ссылка — история продолжается`() {
        for (how in listOf("пусто", "нули", "объект")) {
            dir.deleteRecursively()
            DataStore.open(dir).use { s -> s.change("1") { put(p("p", "А")) }; s.change("2") { put(p("p", "Б")) } }
            val ref = File(dir, ".git/refs/heads/main"); val id = ref.readText().trim()
            when (how) {
                "пусто" -> ref.writeText("")
                "нули" -> ref.writeBytes(ByteArray(41))
                else -> File(dir, ".git/objects/${id.take(2)}/${id.drop(2)}").let { it.setWritable(true); it.writeText("") }
            }
            DataStore.open(dir).use { s ->
                assertEquals("Б", s.point("p")?.name, how)
                assertNotNull(s.change("3") { put(p("q", "В")) }, how)
                assertTrue(s.history().any { it.message == "1" }, how)
            }
            assertTrue(clean(), how)
        }
    }

    @Test fun `повреждённый и непривычный трек при починке остаётся`() {
        DataStore.open(dir).close()
        File(dir, "tracks").mkdirs()
        File(dir, "tracks/cut.gpx").writeText("<gpx><trk><trkseg><trkpt"); File(dir, "tracks/u16.gpx").writeText("<gpx></gpx>", Charsets.UTF_16BE)
        File(dir, "tracks/zero.gpx").writeText(""); File(dir, "tracks/zero.json").writeText("{}")
        mark.writeText("CHANGE - -")
        DataStore.open(dir).close()
        assertTrue(File(dir, "tracks/cut.gpx").isFile); assertTrue(File(dir, "tracks/u16.gpx").isFile)
        assertFalse(File(dir, "tracks/zero.gpx").exists()); assertFalse(File(dir, "tracks/zero.json").exists()); assertTrue(clean())
    }

    @Test fun `пустая отметка — чужое за своё не выдаётся`() {
        val b = server()
        DataStore.open(b).use { it.change("b") { put(p("p", "Новое")) } }; StoreSync(b).sync()
        Git.open(dir).use { it.fetch().setRemote("origin").call() }
        File(b, "points/p.json").copyTo(File(dir, "points/p.json"), overwrite = true); mark.writeText("")
        DataStore.open(b).use { it.change("b2") { put(p("p", "А")) } }; StoreSync(b).sync()
        DataStore.open(dir).use { assertEquals("А", it.point("p")?.name) }
        StoreSync(dir).sync(); StoreSync(b).sync()
        DataStore.open(b).use { assertEquals("А", it.point("p")?.name) }
    }

    @Test fun `потерян коммит, который уже на сервере`() {
        val b = server()
        DataStore.open(dir).use { it.change("2") { put(p("p", "Б")) } }; StoreSync(dir).sync()
        val id = Git.open(dir).use { it.repository.resolve("HEAD").name }
        File(dir, ".git/objects/${id.take(2)}/${id.drop(2)}").let { it.setWritable(true); it.writeText("") }
        DataStore.open(dir).use { s -> assertEquals("Б", s.point("p")?.name); assertNotNull(s.change("3") { put(p("q", "В")) }) }
        assertIs<SyncResult.Ok>(StoreSync(dir).sync()); assertIs<SyncResult.Ok>(StoreSync(b).sync())
        DataStore.open(b).use { assertEquals("Б", it.point("p")?.name); assertEquals("В", it.point("q")?.name) }
        assertTrue(clean())
    }

    @Test fun `файл вне истории на пути слияния`() {
        val b = server()
        DataStore.open(b).use { it.change("b") { put(p("n", "Н")); put(p("m", "М")) } }; StoreSync(b).sync()
        File(b, "points/n.json").copyTo(File(dir, "points/n.json"))
        DataStore.open(dir).use { it.change("a") { put(p("a", "A")) } }
        assertIs<SyncResult.Ok>(StoreSync(dir).sync())
        DataStore.open(b).use { it.change("b") { put(p("k", "К")) } }; StoreSync(b).sync(); DataStore.open(b).use { it.change("b") { put(p("k", "К")) } }; StoreSync(b).sync()
        File(dir, "points/k.json").writeText("""{"id":"k","name":"Своя","lat":1.0,"lon":2.0}""")
        assertIs<SyncResult.Conflict>(StoreSync(dir).sync())
        assertTrue("Своя" in File(dir, "points/k.json").readText())
    }

    @Test fun `убитая починка после исключения не блокирует`() {
        DataStore.open(dir).use { s -> assertFails { s.change("x") { put(p("p", "А")); error("сбой") } } }
        assertTrue(mark.readText().endsWith("alive"))
        DataStore.open(dir).use { assertEquals("А", it.point("p")?.name) }
        assertFalse(mark.exists()); assertTrue(clean())
    }

    /** Обмен убит, когда выполнено [at]; потом на A правят и обмениваются — правки B должны уцелеть у обоих. */
    private fun killedSync(diverged: Boolean, at: () -> Boolean) {
        val n = 1500; val back = 700
        val srv = File(root, "srv"); StoreSync.initBare(srv)
        val b = File(root, "b")
        DataStore.open(dir).use { it.change("начало") { repeat(n) { i -> put(p("b$i", "Старое")) } } }
        StoreSync(dir).apply { setRemote(srv.path); sync() }
        StoreSync.clone(srv.path, b)
        DataStore.open(b).use { it.change("b") { repeat(n) { i -> put(p("b$i", "Новое")) } } }
        assertIs<SyncResult.Ok>(StoreSync(b).sync())
        if (diverged) DataStore.open(dir).use { it.change("a") { put(p("a1", "Точка A")) } }
        val c = child("osmand.model.SyncChild", dir.path)
        while (c.isAlive && !at()) Thread.sleep(0, 200_000)
        assertTrue(c.isAlive, "обмен закончился раньше, чем его убили")
        c.destroyForcibly().waitFor()
        assertTrue(mark.exists())
        // пока A лежал, на B часть вернули как было — это тоже должно уцелеть
        DataStore.open(b).use { it.change("b2") { repeat(back) { i -> put(p("b$i", "Старое")) } } }
        assertIs<SyncResult.Ok>(StoreSync(b).sync())
        DataStore.open(dir).use { assertNotNull(it.change("правка") { put(p("a2", "После")) }) }
        assertIs<SyncResult.Ok>(StoreSync(dir).sync())
        assertIs<SyncResult.Ok>(StoreSync(b).sync())
        for (d in listOf(dir, b)) DataStore.open(d).use { s ->
            assertEquals(n - back, s.allPoints.count { it.name == "Новое" }, d.name)
            assertEquals(back, s.allPoints.count { it.name == "Старое" }, d.name)
            assertEquals("После", s.point("a2")?.name)
            if (diverged) assertEquals("Точка A", s.point("a1")?.name)
        }
        assertTrue(clean())
    }

    private fun written(k: Int) = File(dir, "points/b$k.json").let { runCatching { "Новое" in it.readText() }.getOrDefault(false) }
    @Test fun `обрыв в начале слияния`() = killedSync(true) { File(dir, ".git/MERGE_HEAD").exists() }
    @Test fun `обрыв посреди слияния`() = killedSync(true) { written(500) }
    @Test fun `обрыв посреди перемотки вперёд`() = killedSync(false) { written(500) }
}
