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

    private fun spot(id: Int, name: String, lat: Double, lon: Double, d: Double = 0.001) =
        """{"id":"$id","name":"$name","location":{"north":${lat + d},"south":${lat - d},"east":${lon + d},"west":${lon - d},"lon":$lon,"lat":$lat}}"""
    private val caves = HighlightTypes.of("caves")
    private fun budget(n: Int = 60) = java.util.concurrent.atomic.AtomicInteger(n)

    @Test
    fun placesOfTypeAreCollectedByDegreesAndKept() {
        try {
            val asked = ArrayList<String>()
            val w = Wikimapia(dir, { u ->
                asked += u
                when {
                    "bbox=44,41," in u && "page=1" in u -> """{"found":"101","folder":[${spot(1, "მღვიმე (ka)", 41.5, 44.5)}]}"""
                    "bbox=44,41," in u -> """{"found":"101","folder":[${spot(2, "Пещеры", 41.6, 44.5)}]}"""
                    else -> """{"found":0,"folder":[${spot(1, "повтор на границе", 41.5, 44.5)}]}"""
                }.toByteArray()
            }, 0)
            val area = HighlightArea(41.2, 43.3, 41.8, 44.8)
            val parts = ArrayList<Int>()
            val r = w.spots(caves, area, 41.5 to 44.4, "k", "ru", false, budget(), { false }) { parts += it.done }
            assertEquals(listOf(1L to "მღვიმე", 2L to "Пещеры"), r.list.map { it.id to it.name })
            assertEquals(listOf(2, 2), listOf(r.done, r.total)); assertEquals(listOf(0, 1, 2), parts)
            // ближний участок — первым, у него две страницы
            assertEquals(3, asked.size); assertTrue("bbox=44,41,45,42" in asked[0] && "category=1751" in asked[0] && "page=2" in asked[1] && "bbox=43,41,44,42" in asked[2])
            val off = Wikimapia(dir, { error("в сеть нельзя") }, 0)
            assertEquals(r.list, off.spots(caves, area, 41.5 to 44.4, "k", "ru", true, budget(), { false }) {}.list)
            assertEquals(r.list, off.spots(caves, area, 41.5 to 44.4, "k", "ru", false, budget(), { false }) {}.list)
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun loadingStopsAtBudgetAndContinuesLater() {
        try {
            var asked = 0
            val w = Wikimapia(dir, { asked++; """{"found":0,"folder":[]}""".toByteArray() }, 0)
            val area = HighlightArea(41.2, 40.2, 41.8, 44.8)
            fun go(n: Int) = w.spots(caves, area, 41.5 to 42.5, "k", "ru", false, budget(n), { false }) {}
            go(3).let { assertEquals(listOf(3, 5), listOf(it.done, it.total)); assertEquals(false, it.failed) }
            assertEquals(5, go(3).done); assertEquals(5, asked)
            // не ответил — на каждом сдвиге карты заново не спрашиваем
            var tries = 0
            val dead = Wikimapia(File(dir, "x"), { tries++; null }, 0)
            repeat(3) { assertTrue(dead.spots(caves, area, 41.5 to 42.5, "k", "ru", false, budget(), { false }) {}.failed) }
            assertEquals(1, tries)
            dead.retry(); dead.spots(caves, area, 41.5 to 42.5, "k", "ru", false, budget(), { false }) {}
            assertEquals(2, tries)
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun keyLimitIsWaitedOutNotTakenForSilence() {
        try {
            var asked = 0
            val w = Wikimapia(dir, { (if (++asked == 1) """{"debug":{"code":1004,"message":"Key limit has been reached"}}""" else """{"found":1,"folder":[${spot(1, "Грот", 41.5, 44.5)}]}""").toByteArray() }, 0)
            val r = w.spots(caves, HighlightArea(41.2, 44.2, 41.8, 44.8), 41.5 to 44.5, "k", "ru", false, budget(), { false }) {}
            assertEquals(listOf("Грот"), r.list.map { it.name }); assertEquals(false, r.failed); assertEquals(false, w.badKey.value)
            assertEquals(60L, Wikimapia.waitSeconds(kotlinx.serialization.json.Json.parseToJsonElement("""{"debug":{"code":1004,"message":"Key limit has been reached"}}""") as kotlinx.serialization.json.JsonObject))
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun onlyDegreesTouchingCountryAreAsked() {
        // треугольник: дальний угол рамки пуст
        val a = HighlightArea.of(listOf(floatArrayOf(40.1f, 40.1f, 40.1f, 43.9f, 43.9f, 40.1f)))!!
        val d = Wikimapia.degrees(a, 40.5 to 40.5)
        assertEquals(40 to 40, d.first())
        assertTrue(43 to 43 !in d && 41 to 41 in d)
    }

    @Test
    fun placesAreMatchedWithOsm() {
        fun osm(id: Long, lat: Double, name: String = "") = HighlightHit(osmand.bridge.search.PoiHit(id, lat, 44.0, name, "castle", "historic", null, null), "castles")
        fun wm(id: Long, lat: Double, name: String, d: Double = 0.001) = WmSpot(id, lat, 44.0, name, lat - d, 43.999, lat + d, 44.001)
        val r = Wikidata.merge(listOf(osm(1, 42.0), osm(2, 42.1, "Крепость Белая")), listOf(
            wm(10, 42.004, "Большая", 0.006),   // точка OSM внутри контура
            wm(20, 42.109, "Крепость Чёрная"),  // 1 км, общее только «крепость»
        ), HighlightTypes.of("castles"), "ru", false)
        assertEquals(listOf(10L, null, 20L), r.map { it.wm?.id })
        assertEquals(listOf(false, false, true), r.map { it.onlyWikimapia })
        assertEquals("castle", r.last().hit.key)
    }

    @Test
    fun categoryIsTakenByExactName() {
        val o = kotlinx.serialization.json.Json.parseToJsonElement("""{"categories":[{"id":1,"name":"windmill"},{"id":1,"name":"windmills"},{"id":2,"name":"windmill museum"},{"id":3,"name":"mill / windmill"}]}""") as kotlinx.serialization.json.JsonObject
        assertEquals(listOf(1, 3), Wikimapia.parseCategories(o, "windmill"))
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
