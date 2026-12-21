package osmand.model

import osmand.model.cleanup.CleanupDecisions
import osmand.model.cleanup.Duplicates
import osmand.model.cleanup.ImportSort
import osmand.model.store.DataStore
import osmand.model.visits.VisitConfig
import osmand.model.visits.VisitRules
import osmand.model.visits.VisitStats
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CleanupTest {
    private fun pt(id: String, lat: Double, lon: Double, name: String = id, groupId: String? = null) =
        Point(id = id, lat = lat, lon = lon, name = name, groupId = groupId)

    @Test
    fun findsNearAndSimilar() {
        val pts = listOf(
            pt("a", 41.0, 44.0, "Горячий источник"),
            pt("b", 41.0002, 44.0, "Совсем другое"),          // ~22 м — рядом, имя не важно
            pt("c", 41.002, 44.0, "Горячий  источник!"),       // ~220 м — похожее имя
            pt("d", 41.002, 44.001, "Кафе"),                   // ~230 м от a, имя другое — нет
            pt("e", 41.1, 44.0, "Горячий источник"),           // 11 км — нет
        )
        val pairs = Duplicates.find(pts)
        val keys = pairs.map { it.key }.toSet()
        assertTrue("a|b" in keys)
        assertTrue("a|c" in keys)
        assertTrue("a|e" !in keys)
        assertTrue("a|d" !in keys)
        assertEquals("a|b", pairs.first().key, "ближние — первыми")
        // «это разные» больше не предлагаются
        assertTrue(Duplicates.find(pts, distinct = setOf(CleanupDecisions.pairKey("b", "a"))).none { it.key == "a|b" })
    }

    @Test
    fun similarity() {
        assertEquals(1.0, Duplicates.similarity(Duplicates.normalize("Дача Берии"), Duplicates.normalize("дача, берии")))
        assertTrue(Duplicates.similarity(Duplicates.normalize("Хинкальная Mapshalia"), Duplicates.normalize("Mapshalia")) > 0.6)
        assertTrue(Duplicates.similarity(Duplicates.normalize("Кафе"), Duplicates.normalize("Пещера")) < 0.2)
    }

    @Test
    fun mergeKeepsBoth() {
        val keep = pt("a", 41.0, 44.0, "Источник").copy(description = "Тёплый", status = PointStatus.PLANNED, background = "circle",
            tags = listOf("вода"), log = listOf(LogEntry("2024-01-01T00:00:00Z", "был")), time = "2024-01-01T00:00:00Z")
        val drop = pt("b", 41.0001, 44.0, "Hot spring").copy(description = "Яндекс › Еда", address = "Тбилиси",
            status = PointStatus.VERIFIED, background = "square", tags = listOf("вода", "яндекс"), time = "2020-05-05T00:00:00Z",
            extensions = mapOf("phone" to "1"))
        val m = Duplicates.merge(keep, drop, "Импорт", "2026-12-20T00:00:00Z")
        assertEquals("Источник", m.name)
        assertEquals("Тёплый\n\nЯндекс › Еда", m.description)
        assertEquals("Тбилиси", m.address)
        assertEquals(listOf("вода", "яндекс"), m.tags)
        assertEquals("2020-05-05T00:00:00Z", m.time)
        assertEquals(PointStatus.VERIFIED, m.status)
        assertEquals("square", m.background)
        assertEquals("1", m.extensions["phone"])
        assertEquals("Слита с «Hot spring» (Импорт)", m.log.last().text)
        // повтор описания не дублируется
        assertEquals("Тёплый", Duplicates.merge(keep, drop.copy(description = "Тёплый"), null, "t").description)
    }

    @Test
    fun verifyGroupsGiveVerifiedOnPass() {
        val p = pt("a", 41.0, 44.0, groupId = "camp")
        val pass = VisitStats(minDistance = 30.0, radius = 150.0, stayMillis = 0, nearTime = 0)
        assertEquals(PointStatus.VERIFIED, VisitRules.suggest(p, "t", pass)!!.to)
        val s = VisitRules.suggest(p, "t", pass, VisitConfig(verifyGroups = setOf("camp")))!!
        assertEquals(PointStatus.VERIFIED, s.to)
        assertTrue(s.confident)
    }

    @Test
    fun decisionsPersist() {
        val dir = Files.createTempDirectory("cleanup").toFile()
        try {
            DataStore.open(dir).use { s -> s.change("разные") { put(CleanupDecisions(setOf("a|b"), mapOf("Яндекс › Еда" to "food"))) } }
            DataStore.open(dir).use { s -> assertEquals(setOf("a|b"), s.cleanupDecisions.distinct); assertEquals("food", s.cleanupDecisions.importGroups["Яндекс › Еда"]) }
        } finally { dir.deleteRecursively() }
    }

    @Test
    fun importSort() {
        val p = Point(id = "p", lat = 0.0, lon = 0.0, name = "x", description = "Google › Сохранено › Shops\nУже есть в OsmAnd: …")
        assertEquals("Google › Сохранено › Shops", ImportSort.sourceOf(p))
        assertEquals(null, ImportSort.sourceOf(p.copy(description = "просто описание")))
        assertEquals("Shops", ImportSort.leaf("Google › Сохранено › Shops"))
        val groups = listOf(Group("shop", "Shop"), Group("food", "Food"), Group("camp", "Camping"))
        assertEquals("shop", ImportSort.suggest("Google › Сохранено › Shops", groups, emptyMap())?.id)
        assertEquals(null, ImportSort.suggest("Яндекс › Еда", groups, emptyMap()))
        assertEquals("food", ImportSort.suggest("Яндекс › Еда", groups, mapOf("Яндекс › Еда" to "food"))?.id)
        // запомненная группа удалена — подбор по имени
        assertEquals("camp", ImportSort.suggest("Google › My Camping", groups, mapOf("Google › My Camping" to "gone"))?.id)
    }

    @Test
    fun namePrefixes() {
        assertEquals("Карелия", osmand.model.cleanup.NamePrefixes.prefixOf("Карелия. Волома. Щука"))
        assertEquals("Местия, Ушгули", osmand.model.cleanup.NamePrefixes.prefixOf("Местия, Ушгули. Башня"))
        assertEquals(null, osmand.model.cleanup.NamePrefixes.prefixOf("Point 5. x"))
        assertEquals(null, osmand.model.cleanup.NamePrefixes.prefixOf("3. 31500"))
        assertEquals(null, osmand.model.cleanup.NamePrefixes.prefixOf("Garden I. Street"))
        assertEquals(null, osmand.model.cleanup.NamePrefixes.prefixOf("Без префикса"))
        val pts = listOf(pt("a", 0.0, 0.0, "Карелия. A"), pt("b", 0.0, 0.0, "Карелия. B").copy(tags = listOf("карелия")),
            pt("c", 0.0, 0.0, "Карелия. C"), pt("d", 0.0, 0.0, "Грузия. D"))
        val c = osmand.model.cleanup.NamePrefixes.candidates(pts)
        assertEquals(setOf("Карелия"), c.keys)              // «Грузия» — одна точка
        assertEquals(listOf("a", "c"), c.getValue("Карелия").map { it.id })   // у b метка уже есть
    }
}
