package osmand.app

import osmand.bridge.TerrainOverlay
import osmand.bridge.TileSource
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MapLayersTest {
    private val base = AppSettings(mapsDir = File("maps-test"))
    private fun AppSettings.ids() = shownLayers().map { it.first.id }
    private fun reload(vararg kv: Pair<String, String>) = AppSettings.fromProperties(java.util.Properties().apply { kv.forEach { (k, v) -> this[k] = v } }, base)

    @Test
    fun newMapGoesUnderLinesAndRelief() {
        val s = base.withLayer("hillshade", true).withLayer("osm", true).withLayer("wmt-hiking", true).withLayer("esri-sat", true)
        assertEquals(listOf("wmt-hiking", "hillshade", "esri-sat", "osm"), s.ids())
        // ядру — снизу вверх
        assertEquals(listOf("osm", "esri-sat", "hillshade", "wmt-hiking"), s.mapLayers().map { it.id })
        assertEquals(TerrainOverlay.HILLSHADE, s.mapLayers()[2].terrain)
        assertEquals(listOf("wmt-hiking", "esri-sat", "hillshade", "osm"), s.moveLayer("esri-sat", up = true).ids())
        assertEquals(s.ids(), s.moveLayer("osm", up = false).ids())
    }

    @Test
    fun hiddenLayerRemembersOpacityAndSurvivesSaving() {
        val custom = CustomLayer("my-1", "Моя: карта; тест", "https://a.b/{z}/{x}/{y}.png?k=1;2:3")
        val s = base.withLayer("esri-sat", true).withLayerOpacity("esri-sat", 0.4f).withLayer("esri-sat", false)
            .copy(customLayers = listOf(custom)).withLayer("my-1", true)
        val f = java.nio.file.Files.createTempFile("settings", ".properties").toFile()
        try {
            s.save(f)
            val back = AppSettings.load(f)
            assertEquals(listOf(custom), back.customLayers)
            assertEquals(listOf("my-1"), back.ids())
            assertEquals(0.4f, back.withLayer("esri-sat", true).layers.first { it.id == "esri-sat" }.opacity)
            assertEquals(emptyList(), back.withoutCustomLayer("my-1").ids())
        } finally { f.delete() }
    }

    @Test
    fun oldSettingsMove() {
        val a = reload("map.online" to "esri-sat", "map.onlineOverlay" to "false", "map.terrain.overlay" to "SLOPE", "map.terrain.opacity" to "0.35")
        assertEquals(listOf(LayerState("slope", 0.35f), LayerState("esri-sat", 1f)), a.layers)
        val b = reload("map.online" to "opentopo", "map.onlineOverlay" to "true", "map.onlineOpacity" to "0.7", "map.terrain.overlay" to "NONE")
        assertEquals(listOf(LayerState("opentopo", 0.7f)), b.layers)
        assertEquals(emptyList(), reload().layers)
    }

    @Test
    fun catalogIsUsable() {
        assertEquals(LayerInfo.CATALOG.size, LayerInfo.CATALOG.map { it.id }.toSet().size)
        for (l in LayerInfo.CATALOG) l.tiles?.let { assertTrue(TileSource.validUrl(it.url), l.id); assertTrue(l.credit.isNotEmpty(), l.id) }
        for (lang in listOf("ru", "en")) {
            val t = osmand.app.i18n.Strings.load(lang)
            for (l in LayerInfo.CATALOG) for (k in listOfNotNull(l.nameKey, l.descrKey)) assertTrue(t.raw(k) != null, "$lang $k")
        }
        assertEquals("https://a/3/2/6", TileSource("x", "https://a/{z}/{x}/{-y}").urlOf(3, 2, 1))
        assertFalse(TileSource.validUrl("https://a/{z}/{x}.png")); assertFalse(TileSource.validUrl("file:///{z}/{x}/{y}"))
    }
}
