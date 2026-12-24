package osmand.model

import osmand.model.gpx.GpxReader
import osmand.model.share.FriendImport
import osmand.model.share.Share
import osmand.model.store.DataStore
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShareTest {
    private val g = Group("g1", "Plans/Сванети", color = "#ff0000", icon = "tourism_viewpoint", background = "circle")
    private val pts = listOf(
        Point("a", 43.0, 42.5, "Ушба <вид>", groupId = "g1", status = PointStatus.VERIFIED, address = "Местиа", ele = 2100.0),
        Point("b", 43.1, 42.6, "Без группы", description = "текст & ещё"),
    )

    @Test
    fun favoritesRoundTripThroughOsmAndReader() {
        val dir = Files.createTempDirectory(File("build").toPath(), "share").toFile()
        val f = File(dir, "fav.gpx")
        Share.writeFavorites(pts, mapOf("g1" to g), f)
        val fav = f.inputStream().use { GpxReader.readFavorites(it) }
        assertEquals(2, fav.waypoints.size)
        val a = fav.waypoints[0]
        assertEquals("Ушба <вид>", a.name)
        assertEquals("Plans/Сванети", a.type)
        assertEquals("square", a.extensions["background"]) // статус «посещена» — квадрат OsmAnd
        assertEquals("tourism_viewpoint", a.extensions["icon"])
        assertEquals(listOf("Plans/Сванети"), fav.groups.map { it.name })
        val kml = File(dir, "p.kml"); Share.writeKml(pts, mapOf("g1" to g), kml)
        assertTrue(kml.readText().contains("<coordinates>42.5000000,43.0000000,2100.0</coordinates>"))
        dir.deleteRecursively()
    }

    @Test
    fun friendDataGoesToSeparateGroups() {
        val dir = Files.createTempDirectory(File("build").toPath(), "friend").toFile()
        val f = File(dir, "from-vasya.gpx")
        Share.writeFavorites(pts, mapOf("g1" to g), f)
        DataStore.open(File(dir, "store")).use { store ->
            val r = FriendImport(store).import(f, "Вася")
            assertEquals(2, r.points); assertEquals(2, r.groups); assertEquals(0, r.tracks)
            val names = store.allGroups.map { it.name }.toSet()
            assertEquals(setOf("Импорт", "Импорт/Вася/Plans/Сванети", "Импорт/Вася"), names)
            assertTrue(store.allGroups.all { (it.from == "Вася") != (it.role == FolderRole.IMPORT) })
            // повторно — без дублей
            assertEquals(2, FriendImport(store).import(f, "Вася").skipped)
        }
        dir.deleteRecursively()
    }

    @Test
    fun links() {
        val l = Share.links(41.7, 44.8, "Тбилиси").toMap()
        assertEquals("geo:41.700000,44.800000?q=41.700000,44.800000(%D0%A2%D0%B1%D0%B8%D0%BB%D0%B8%D1%81%D0%B8)", l["geo"])
        assertTrue(l.getValue("osm").contains("mlat=41.700000"))
    }
}
