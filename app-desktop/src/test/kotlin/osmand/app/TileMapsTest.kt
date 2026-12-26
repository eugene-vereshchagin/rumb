package osmand.app

import java.io.File
import java.sql.DriverManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Карты в списке — те, что лежат в папке: добавили, переименовали, убрали, испортили. */
class TileMapsTest {
    private val root = kotlin.io.path.createTempDirectory("tilemaps").toFile()
    private val dir = File(root, "tiles")
    private val maps = TileMaps(dir, File(root, "tmp"))
    private val base = AppSettings(mapsDir = File("maps-test"))

    @AfterTest fun clean() { root.deleteRecursively() }

    private fun map(name: String, title: String? = null): File {
        val f = File(dir, name).apply { parentFile.mkdirs() }
        val png = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(java.awt.image.BufferedImage(256, 256, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()
        DriverManager.getConnection("jdbc:sqlite:${f.path}").use { c ->
            c.autoCommit = false
            c.createStatement().use { st ->
                st.execute("CREATE TABLE tiles (zoom_level INT, tile_column INT, tile_row INT, tile_data BLOB)")
                st.execute("CREATE TABLE metadata (name TEXT, value TEXT)")
            }
            c.prepareStatement("INSERT INTO tiles VALUES (5, 3, 4, ?)").use { it.setBytes(1, png); it.execute() }
            if (title != null) c.prepareStatement("INSERT INTO metadata VALUES ('name', ?)").use { it.setString(1, title); it.execute() }
            c.commit()
        }
        return f
    }
    private fun names() = maps.scan().maps.map { it.name }

    @Test
    fun listFollowsFolder() {
        assertEquals(emptyList(), names()) // папки ещё нет
        val a = map("Щучья падь.mbtiles"); map("вложенная/б;в г.MBTILES", "Своё\tимя\nкарты")
        assertEquals(listOf("Своё имя карты", "Щучья падь"), names())
        File(dir, "записки.txt").writeText("не карта"); map(".скрытая/x.mbtiles")
        assertEquals(2, names().size)
        assertTrue(a.renameTo(File(dir, "Кривая гать.mbtiles")))
        assertEquals(listOf("Кривая гать", "Своё имя карты"), names())
        dir.listFiles()!!.forEach { it.deleteRecursively() }
        assertEquals(emptyList(), names())
    }

    @Test
    fun brokenFileDoesNotHideOthers() {
        map("Хорошая.mbtiles"); val bad = File(dir, "Плохая.sqlitedb").apply { writeText("это не база") }
        val f = maps.scan()
        assertEquals(listOf("Хорошая"), f.maps.map { it.name }); assertEquals(setOf("Плохая.sqlitedb"), f.broken.keys)
        // докачалась — появилась
        bad.delete(); map("Плохая.sqlitedb")
        assertEquals(2, maps.scan().maps.size); assertTrue(maps.scan().broken.isEmpty())
    }

    @Test
    fun manyMaps() {
        repeat(200) { map("Лист $it.mbtiles") }
        assertEquals(200, names().toSet().size)
    }

    @Test
    fun choiceSurvivesRestartAndProfile() {
        val file = map("а;б, в.mbtiles")
        val s = base.copy(folderMaps = maps.scan().maps)
        val id = s.folderMaps.single().id
        val on = s.withLayer(id, true)
        assertEquals(file.path, on.baseMap()?.tiles?.file?.path)
        assertTrue(on.inMapFolder(on.baseMap()!!))
        val f = File(root, "settings.properties"); on.save(f)
        val back = AppSettings.load(f)
        assertEquals(null, back.baseMap()) // папку ещё не смотрели
        assertEquals(id, back.copy(folderMaps = s.folderMaps).baseMap()?.id)
        assertEquals(s.folderMaps, on.switchProfile(AppProfile.MOVING).folderMaps)
    }

    @Test
    fun addedByHandIsNotDoubled() {
        map("Общая.mbtiles")
        val found = maps.scan().maps
        val s = base.copy(customLayers = listOf(CustomLayer("my-1", "Моё название", "", found.single().file)), folderMaps = found)
        assertEquals(listOf("Моё название"), s.ownMaps().map { it.name })
        assertTrue(s.inMapFolder(s.layerCatalog().first { it.id == "my-1" }))
    }

    @Test
    fun newLayerNeedsOnlyData() {
        val o = kotlinx.serialization.json.Json.parseToJsonElement("""{"layers":[{"id":"zz","kind":"BASE","name":"Зет","url":"https://a/{z}/{x}/{y}","maxZoom":7,"fallback":[{"id":"yy","url":"https://b/{z}/{x}/{y}"}]}]}""")
        val l = LayerInfo.parse(o as kotlinx.serialization.json.JsonObject).single()
        assertEquals("yy", l.tiles?.fallback?.id); assertEquals(7, l.tiles?.fallback?.maxZoom); assertEquals(0, l.offlineTiles)
        assertEquals(LayerInfo.CATALOG.size, LayerInfo.CATALOG.map { it.id }.toSet().size)
    }

    @Test
    fun downloadsFolderAsSystemNamesIt() {
        val home = File("/дом")
        assertEquals(File("/дом/Скачанное"), AppPaths.userDir(listOf("# x", "XDG_DESKTOP_DIR=\"\$HOME/Стол\"", "XDG_DOWNLOAD_DIR=\"\$HOME/Скачанное\""), "DOWNLOAD", home))
        assertEquals(null, AppPaths.userDir(emptyList(), "DOWNLOAD", home))
    }

    @Test
    fun replacedFileIsAnotherMap() {
        val f = map("а.mbtiles"); val was = maps.scan().maps.single()
        f.delete(); map("а.mbtiles"); f.setLastModified(1_000_000_000_000)
        val now = maps.scan().maps.single()
        assertEquals(was.id, now.id); assertTrue(was != now)
    }

    @Test
    fun goneMapDoesNotComeBackByItself() {
        map("а.mbtiles"); val found = maps.scan().maps
        val gone = base.copy(folderMaps = found).withLayer(found.single().id, true).copy(folderMaps = emptyList())
        val sat = LayerInfo.CATALOG.first { it.kind == LayerKind.BASE }.id
        assertEquals(null, gone.withOsmandMap().copy(folderMaps = found).baseMap())
        assertEquals(sat, gone.withLayer(sat, true).copy(folderMaps = found).baseMap()?.id)
        // ничего не выбирали — вернулся файл, вернулась и карта
        assertEquals(found.single().id, gone.copy(folderMaps = found).baseMap()?.id)
    }

    @Test
    fun linkedFoldersAndSameNames() {
        map("а.mbtiles"); File(dir, "п1").mkdirs(); File(dir, "п2").mkdirs()
        for (p in listOf("п1", "п2")) File(dir, "$p/плохая.mbtiles").writeText("нет")
        val linked = runCatching { repeat(3) { java.nio.file.Files.createSymbolicLink(File(dir, "с$it").toPath(), dir.toPath()) } }.isSuccess
        val f = maps.scan()
        assertEquals(1, f.maps.size, "ссылки: $linked"); assertEquals(setOf("п1/плохая.mbtiles", "п2/плохая.mbtiles"), f.broken.keys)
    }

    @Test
    fun badNumbersInSettingsAreDropped() {
        assertEquals(emptyList(), LayerCodec.decodeCustom("my-1\tx\t/a.mbtiles\t100,22,256,0"))
        assertEquals(1, LayerCodec.decodeCustom("my-1\tx\t/a.mbtiles\t5,9,256,0").size)
    }
}
