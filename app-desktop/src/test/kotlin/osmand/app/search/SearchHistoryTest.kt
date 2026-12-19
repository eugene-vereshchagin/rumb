package osmand.app.search

import osmand.bridge.search.Found
import osmand.bridge.search.FoundKind
import kotlin.test.Test
import kotlin.test.assertEquals

class SearchHistoryTest {
    private fun f(name: String, lat: Double = 42.0, kind: FoundKind = FoundKind.POI) = Found(name, kind, "кафе", "Тбилиси\tцентр", lat, 44.0, 16)

    @Test
    fun recentFirstNoDuplicatesLimitedAndPersistent() {
        val file = kotlin.io.path.createTempDirectory("hist").toFile().resolve("h.tsv")
        val h = SearchHistory(file)
        h.add(f("A")); h.add(f("B")); h.add(f("A"))
        h.add(f("Кафе", kind = FoundKind.POI_TYPE))                   // категория в историю не идёт
        assertEquals(listOf("A", "B"), h.items.map { it.name })
        h.add(f("A", lat = 43.0))                                       // то же имя в другом месте — другое место
        assertEquals(3, h.items.size)
        repeat(40) { h.add(f("P$it", lat = 10.0 + it)) }
        assertEquals(SearchHistory.MAX, h.items.size)
        val again = SearchHistory(file).items
        assertEquals(h.items.map { it.name to it.lat }, again.map { it.name to it.lat })
        assertEquals("Тбилиси центр", again.first().where)
        h.clear(); assertEquals(0, SearchHistory(file).items.size)
        file.parentFile.deleteRecursively()
    }
}
