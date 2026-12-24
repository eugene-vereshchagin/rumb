package osmand.app.search

import osmand.app.AppSettings
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WikimapiaTest {
    private fun sq(id: Int, name: String, d: Double) = """{"id":"$id","name":"$name","polygon":[{"x":${44.6 - d},"y":${42.6 - d}},{"x":${44.6 + d},"y":${42.6 - d}},{"x":${44.6 + d},"y":${42.6 + d}},{"x":${44.6 - d},"y":${42.6 + d}}]}"""
    private val box = """{"version":"1.0","folder":[${sq(1, "Город", 0.01)},${sq(2, "Дом &quot;А&quot;", 0.001)},{"id":"3","name":""}],"found":"3"}"""
    private val limit = """{"debug":{"message":"You have reached the limit for this action. You need to wait for 9 seconds."}}"""
    private val dir = java.nio.file.Files.createTempDirectory("wm").toFile()

    private fun load(w: Wikimapia, offline: Boolean = false) = w.query(42.599, 44.599, 42.601, 44.601, 16f, "k", "ru", offline)
    private fun until(what: () -> Boolean) { val end = System.currentTimeMillis() + 5000; while (!what() && System.currentTimeMillis() < end) Thread.sleep(10); assertTrue(what()) }

    @Test
    fun smallestPlaceUnderMouseAndCache() {
        try {
            val asked = java.util.Collections.synchronizedList(ArrayList<String>())
            val w = Wikimapia(dir, { u -> asked += u; if (asked.size == 1) limit.toByteArray() else box.toByteArray() }, 0)
            load(w)
            until { w.at(42.6, 44.6, "ru") != null }
            assertEquals("Дом \"А\"", w.at(42.6, 44.6, "ru")!!.name)
            assertEquals("Город", w.at(42.605, 44.605, "ru")!!.name)
            assertNull(w.at(42.7, 44.6, "ru"))
            assertTrue(asked.all { "function=box" in it && "key=k" in it })
            until { dir.walk().count { it.isFile } == Wikimapia.cellsOf(42.599, 44.599, 42.601, 44.601, 16f).size }
            // без сети — из сохранённого
            val off = Wikimapia(dir, { error("в сеть нельзя") }, 0)
            load(off, offline = true)
            until { off.at(42.6, 44.6, "ru") != null }
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun badKeyAndDescription() {
        try {
            val bad = Wikimapia(dir, { """{"debug":{"code":1000,"message":"Invalid key"}}""".toByteArray() }, 0)
            assertEquals(Wikimapia.Check.BAD_KEY, bad.check("x"))
            load(bad); until { bad.badKey.value }
            assertEquals(0, dir.walk().count { it.isFile })
            assertEquals(Wikimapia.Check.NO_ANSWER, Wikimapia(dir, { null }, 0).check("x"))
            assertEquals(Wikimapia.Check.OK, Wikimapia(dir, { limit.toByteArray() }, 0).check("x"))
            val ok = Wikimapia(dir, { """{"id":55,"title":"Башня","description":"Одна<br>две [b]три[/b] <a href=\"x\">я</a>","photos":[{"960_url":"http://photos.wikimapia.org/p/1_960.jpg"}]}""".toByteArray() }, 0)
            val got = CountDownLatch(1); var i: WmInfo? = null
            ok.info(55, "k", "ru", false) { i = it; got.countDown() }
            assertTrue(got.await(5, TimeUnit.SECONDS))
            assertEquals(WmInfo("Башня", "Одна\nдве три я", "https://photos.wikimapia.org/p/1_960.jpg"), i)
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun keyIsSavedForAllProfilesAndHiddenFromReports() {
        val f = File(dir, "s.properties").also { dir.mkdirs() }
        try {
            AppSettings(mapsDir = File("m"), wikimapiaKey = "abc").save(f)
            assertEquals("abc", AppSettings.load(f).wikimapiaKey)
            val line = f.readLines().single { "abc" in it }
            assertTrue(line.startsWith("online.wikimapia.token"), line)
        } finally { dir.deleteRecursively() }
    }
}
