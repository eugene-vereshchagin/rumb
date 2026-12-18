package osmand.app

import java.io.File
import java.nio.file.Files
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LegacyMigrationTest {
    private fun props(f: File) = Properties().apply { f.inputStream().use { load(it) } }

    @Test
    fun movesDefaultFoldersAndSettings() {
        val root = Files.createTempDirectory("mig").toFile()
        try {
            val oldCfg = File(root, "config/osmand-desktop/settings.properties").apply { parentFile.mkdirs() }
            val legacyData = File(root, "data/osmand-desktop")
            File(legacyData, "store/.git").mkdirs(); File(legacyData, "store/points.json").writeText("{}")
            val dev = File(root, "project/tmp/obf")
            File(dev, "geotiff").mkdirs()
            File(dev, "Georgia_asia_2.obf").writeText("map"); File(dev, "geotiff/Heightmap_Georgia_asia.tif").writeText("tif")
            File(dev, ".World_basemap_2.obf.part").writeText("half")
            oldCfg.writeText("mapsDir=${dev.path}\nstoreDir=${File(legacyData, "store").path}\nmap.style=topo\n")
            val newCfg = File(root, "config/rumb/settings.properties")
            val newMaps = File(root, "data/rumb/maps").apply { mkdirs() }   // уже есть — перенос по файлам
            val newStore = File(root, "data/rumb/store")

            LegacyMigration.run(dev, newCfg, oldCfg, legacyData, newMaps, newStore)

            val p = props(newCfg)
            assertEquals(newMaps.absolutePath, p.getProperty("mapsDir"))
            assertEquals(newStore.absolutePath, p.getProperty("storeDir"))
            assertEquals("topo", p.getProperty("map.style"))
            assertEquals("map", File(newMaps, "Georgia_asia_2.obf").readText())
            assertEquals("tif", File(newMaps, "geotiff/Heightmap_Georgia_asia.tif").readText())
            assertFalse(File(newMaps, ".World_basemap_2.obf.part").exists())
            assertFalse(File(dev, "Georgia_asia_2.obf").exists())
            assertTrue(File(newStore, "points.json").isFile && File(newStore, ".git").isDirectory)
            assertTrue(oldCfg.isFile)                                        // старые настройки — для отката
            // второй запуск ничего не делает
            File(dev, "Georgia_asia_2.obf").writeText("new")
            LegacyMigration.run(dev, newCfg, oldCfg, legacyData, newMaps, newStore)
            assertTrue(File(dev, "Georgia_asia_2.obf").exists())
        } finally { root.deleteRecursively() }
    }

    @Test
    fun userChosenMapsFolderStays() {
        val root = Files.createTempDirectory("mig").toFile()
        try {
            val oldCfg = File(root, "config/osmand-desktop/settings.properties").apply { parentFile.mkdirs() }
            val mine = File(root, "my-maps").apply { mkdirs() }
            File(mine, "a.obf").writeText("x")
            oldCfg.writeText("mapsDir=${mine.path}\nstoreDir=${File(root, "elsewhere").path}\n")
            val newCfg = File(root, "config/rumb/settings.properties")
            LegacyMigration.run(null, newCfg, oldCfg, File(root, "data/osmand-desktop"), File(root, "data/rumb/maps"), File(root, "data/rumb/store"))
            val p = props(newCfg)
            assertEquals(mine.path, p.getProperty("mapsDir"))
            assertEquals(File(root, "elsewhere").path, p.getProperty("storeDir"))
            assertTrue(File(mine, "a.obf").isFile)
        } finally { root.deleteRecursively() }
    }
}
