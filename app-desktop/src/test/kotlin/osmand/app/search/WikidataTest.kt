package osmand.app.search

import osmand.bridge.search.PoiHit
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WikidataTest {
    private val caves = HighlightTypes.of("caves")
    private val area = HighlightArea(41.1, 40.2, 43.5, 46.6)
    private val answer = """{"results":{"bindings":[
      {"i":{"value":"http://www.wikidata.org/entity/Q42202"},"c":{"value":"Point(40.81 43.0906)"},"iLabel":{"value":"Новоафонская пещера"},"iDescription":{"value":"пещера"},
       "img":{"value":"http://commons.wikimedia.org/wiki/Special:FilePath/New%20Athos%20cave%20%281%29.jpg"},"we":{"value":"https://en.wikipedia.org/wiki/New_Athos_Cave"}},
      {"i":{"value":"http://www.wikidata.org/entity/Q42202"},"c":{"value":"Point(40.81 43.0906)"},"iLabel":{"value":"Новоафонская пещера"}},
      {"i":{"value":"http://www.wikidata.org/entity/Q7"},"c":{"value":"Point(44 42)"},"iLabel":{"value":"Q7"}}]}}""".toByteArray()

    private fun osm(id: Long, lat: Double, lon: Double, name: String = "", tags: Map<String, String> = emptyMap()) =
        HighlightHit(PoiHit(id, lat, lon, name, "cave_entrance", "natural", null, null, tags), "caves")
    private fun wd(q: Long, lat: Double, lon: Double, name: String) = WdPlace(q, lat, lon, name, "", null, null)

    private fun <T> temp(f: (File) -> T): T { val d = Files.createTempDirectory("wd").toFile(); try { return f(d) } finally { d.deleteRecursively() } }

    @Test
    fun answerIsParsed() {
        val p = Wikidata.parse(answer)
        assertEquals(listOf(42202L, 7L), p.map { it.q })
        assertEquals("New Athos cave (1).jpg", p[0].image)
        assertEquals("https://en.wikipedia.org/wiki/New_Athos_Cave", p[0].article)
        assertEquals(43.0906, p[0].lat)
        assertEquals("", p[1].name) // номер вместо названия — названия нет
    }

    @Test
    fun answerIsKeptForOfflineAndNotAskedTwice() = temp { dir ->
        var asked = 0
        val w = Wikidata(dir) { _, _ -> asked++; answer }
        assertEquals(2, w.places(caves, area, "ru", false)?.size)
        // сдвиг внутри тех же градусов
        assertEquals(2, w.places(caves, HighlightArea(41.3, 40.5, 43.2, 46.1), "ru", false)?.size)
        assertEquals(2, asked) // понятия и сами места
        assertEquals(2, Wikidata(dir) { _, _ -> error("сеть") }.places(caves, area, "ru", true)?.size)
        assertNull(Wikidata(dir) { _, _ -> error("сеть") }.places(HighlightTypes.of("peaks"), area, "ru", true))
    }

    @Test
    fun silentServerIsNotAskedOnEveryMove() = temp { dir ->
        var asked = 0
        val w = Wikidata(dir) { _, _ -> asked++; null }
        repeat(3) { assertNull(w.places(caves, area, "ru", false)) }
        assertEquals(1, asked)
        w.retry()
        w.places(caves, area, "ru", false)
        assertEquals(2, asked)
    }

    @Test
    fun placesAreMatchedWithOsm() {
        val hits = listOf(osm(1, 42.0, 44.0), osm(2, 42.5, 44.0, "Пещера Прометея"), osm(3, 41.5, 44.0, "Грот", mapOf("wikidata" to "Q30")), osm(4, 41.2, 44.0, "Пещера Белая"))
        val r = Wikidata.merge(hits, listOf(
            wd(10, 42.0005, 44.0, "Безымянная"),       // 55 м
            wd(20, 42.509, 44.0, "Прометея"),           // 1 км, то же слово
            wd(30, 41.9, 45.0, "Далеко, но номер тот"),
            wd(40, 41.209, 44.0, "Пещера Чёрная"),      // 1 км, общее только «пещера»
        ), caves, "ru", false)
        assertEquals(listOf(10L, 20L, 30L, null), r.take(4).map { it.wd?.q })
        assertEquals(1, r.size - 4)
        assertTrue(r.last().onlyWikidata)
        assertEquals("Пещера Чёрная", r.last().hit.name)
        assertEquals("cave_entrance", r.last().hit.key)
        assertTrue(r.take(4).none { it.onlyWikidata })
    }

    @Test
    fun queryUsesOsmTagsAndClasses() {
        val q = Wikidata.query(listOf("Q35666"), listOf(40, 41, 47, 44), "ru")
        assertTrue("wd:Q35666" in q && "Point(40 41)" in q && "Point(47 44)" in q)
    }
}
