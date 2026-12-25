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
    fun oneMapAtATimeUnderReliefAndLines() {
        val s = base.withLayer("wmt-hiking", true).withLayer("osm", true).withLayer("hillshade", true).withLayer("esri-sat", true)
        assertEquals(listOf("wmt-hiking", "hillshade", "esri-sat"), s.ids())
        // ядру — снизу вверх
        assertEquals(listOf("esri-sat", "hillshade", "wmt-hiking"), s.mapLayers().map { it.id })
        assertEquals("esri-sat", s.baseMap()?.id)
        assertFalse(s.layerOn("osm"))
        // карта OsmAnd возвращается выбором, слои поверх остаются
        assertEquals(listOf("wmt-hiking", "hillshade"), s.withOsmandMap().ids())
        assertEquals(null, s.withLayer("esri-sat", false).baseMap())
        // из 0.5.x могло остаться несколько карт сразу — остаётся верхняя
        assertEquals(listOf("opentopo"), reload("map.layers" to "opentopo:1.0:1;esri-sat:1.0:1", "map.main" to "false").ids())
    }

    @Test
    fun osmandLabelsGoOnlyUnderOpaqueMapWithItsOwn() {
        assertTrue(base.osmandLabels())
        assertTrue(base.withLayer("esri-sat", true).osmandLabels())
        val topo = base.withLayer("opentopo", true)
        assertFalse(topo.osmandLabels())
        assertTrue(topo.withOsmandMap().osmandLabels())
        // полупрозрачная карта над картой OsmAnd — названия нужны, над снимком — двоились бы
        val over = base.withSecondMap("osm")
        assertTrue(over.osmandLabels())
        assertFalse(over.withLayerOpacity("osm", 1f).osmandLabels())
        assertFalse(over.withLayer("esri-sat", true).osmandLabels())
        assertTrue(base.withLayer("esri-sat", true).withSecondMap("sentinel").osmandLabels())
    }

    @Test
    fun secondMapLiesOverTheChosenOne() {
        val s = base.withLayer("genshtab-1km", true).withLayer("hillshade", true).withSecondMap("osm").withLayer("wikimapia", true)
        assertEquals(listOf("wikimapia", "hillshade", "osm", "genshtab-1km"), s.ids())
        assertEquals(listOf(1f, 0.5f), s.mapLayers().take(2).map { it.opacity })
        assertEquals("genshtab-1km", s.baseMap()?.id)
        // первой выбрали ту же карту — второй больше нет
        assertEquals(listOf("wikimapia", "hillshade", "osm"), s.withLayer("osm", true).ids())
        assertEquals(null, s.withLayer("osm", true).secondMap())
        assertEquals("genshtab-1km", s.withSecondMap(null).ids().last())
        assertEquals(null, s.withLayer("osm", false).secondMap())
        // хранится; «нет» — тоже
        val f = java.nio.file.Files.createTempFile("settings", ".properties").toFile()
        try {
            s.save(f); assertEquals(s.ids(), AppSettings.load(f).ids())
            s.withSecondMap(null).save(f); assertEquals(null, AppSettings.load(f).secondMap())
        } finally { f.delete() }
        // 0.5.1: полупрозрачная карта над другой
        val old = reload("map.layers" to "osm:0.4:1;esri-sat:1.0:1")
        assertEquals(listOf("osm", "esri-sat"), old.ids()); assertEquals("osm", old.secondMap()?.id)
        assertEquals(0.4f, old.mapLayers().last().opacity)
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
    fun mapFromFileSurvivesSaving() {
        val file = CustomLayer("my-2", "Яндекс, спутник", "", osmand.bridge.TileFileSpec("/карты/a b;c.sqlitedb", 3, 17, 512, ellipsoid = true))
        val url = CustomLayer("my-1", "По адресу", "https://a.b/{z}/{x}/{y}.png")
        val back = LayerCodec.decodeCustom(LayerCodec.encodeCustom(listOf(url, file)))
        assertEquals(listOf(url, file), back)
        val s = base.copy(customLayers = back).withLayer("my-2", true)
        assertEquals(file.file, s.mapLayers().single().tiles?.file)
        // готовый файл заново не скачиваем
        assertEquals(0, s.layerCatalog().first { it.id == "my-2" }.offlineTiles)
    }

    @Test
    fun oldSettingsMove() {
        val a = reload("map.online" to "esri-sat", "map.onlineOverlay" to "false", "map.terrain.overlay" to "SLOPE", "map.terrain.opacity" to "0.35")
        assertEquals(listOf(LayerState("slope", 0.35f), LayerState("esri-sat", 1f)), a.layers)
        val b = reload("map.online" to "opentopo", "map.onlineOverlay" to "true", "map.onlineOpacity" to "0.7", "map.terrain.overlay" to "NONE")
        // полупрозрачная карта поверх карты OsmAnd — теперь вторая
        assertEquals(null, b.baseMap()); assertEquals("opentopo", b.secondMap()?.id)
        assertEquals(listOf("opentopo" to 0.7f), b.mapLayers().map { it.id to it.opacity })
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
        assertEquals("https://i6.x/2/1/3", TileSource("x", "https://i{w}.x/{x}/{y}/{z}").urlOf(3, 2, 1))
        assertEquals("https://a/3/2/6", TileSource("x", "https://a/{z}/{x}/{-y}").urlOf(3, 2, 1))
        assertFalse(TileSource.validUrl("https://a/{z}/{x}.png")); assertFalse(TileSource.validUrl("file:///{z}/{x}/{y}"))
    }
}
