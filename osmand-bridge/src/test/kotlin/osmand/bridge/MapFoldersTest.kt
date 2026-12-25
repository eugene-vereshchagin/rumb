package osmand.bridge

import osmand.bridge.maps.MapFolders
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class MapFoldersTest {
    private fun inDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("maps").toFile()
        try { block(dir) } finally { dir.deleteRecursively() }
    }

    private fun put(dir: File, vararg paths: String) = paths.forEach { p -> File(dir, p).apply { parentFile.mkdirs() }.writeText(p) }
    private fun tree(dir: File) = dir.walk().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath }.sorted().toList()

    @Test
    fun looseFilesMoveIntoRegionFolders() = inDir { dir ->
        put(dir, "Georgia_asia_2.obf", "Georgia_asia_2.srtm.obf", "Georgia_asia_2.wiki.obf", "geotiff/Heightmap_Georgia_asia.tif",
            "World_basemap_2.obf", "Genshtab.obf", "Genshtab.render.xml", ".X_2.obf.zip.part", "Моя/карта.obf")
        assertEquals(7, MapFolders.tidy(dir))
        val want = listOf(".X_2.obf.zip.part", "Genshtab/Genshtab.obf", "Genshtab/Genshtab.render.xml", "Georgia_asia/Georgia_asia_2.obf",
            "Georgia_asia/Georgia_asia_2.srtm.obf", "Georgia_asia/Georgia_asia_2.wiki.obf", "Georgia_asia/Heightmap_Georgia_asia.tif",
            "World_basemap/World_basemap_2.obf", "Моя/карта.obf")
        assertEquals(want, tree(dir))
        assertFalse(File(dir, "geotiff").exists())
        assertEquals("Georgia_asia_2.obf", File(dir, "Georgia_asia/Georgia_asia_2.obf").readText())
        assertEquals(0, MapFolders.tidy(dir)) // второй раз делать нечего
    }

    @Test
    fun nothingIsOverwrittenAndLeftoversStillWork() = inDir { dir ->
        put(dir, "A_2.obf", "geotiff/readme.txt")
        File(dir, "A").mkdirs(); File(dir, "A/A_2.obf").writeText("старая")
        assertEquals(0, MapFolders.tidy(dir))
        assertEquals("старая", File(dir, "A/A_2.obf").readText())
        assertEquals(listOf("A/A_2.obf", "A_2.obf"), MapFolders.allObfs(dir).map { it.relativeTo(dir).invariantSeparatorsPath })
        assertEquals(listOf("A/A_2.obf"), MapFolders.allObfs(dir, setOf(MapFolders.LOOSE)).map { it.relativeTo(dir).invariantSeparatorsPath })
        assertEquals("readme.txt", File(dir, "geotiff").list()!!.single())
    }

    @Test
    fun folderIsSwitchedOffAsAWholeAndHasItsStyle() = inDir { dir ->
        put(dir, "Генштаб/север.obf", "Генштаб/юг.obf", "Генштаб/стиль.render.xml", "B/B_2.obf", "Пустая/note.txt")
        assertEquals(listOf("B", "Генштаб"), MapFolders.folders(dir).map { it.name })
        assertEquals(listOf("B_2.obf"), MapFolders.allObfs(dir, setOf("Генштаб")).map { it.name })
        assertEquals("стиль.render.xml", MapFolders.styleOf(File(dir, "Генштаб"))?.name)
        assertNull(MapFolders.styleOf(File(dir, "B")))
    }
}
