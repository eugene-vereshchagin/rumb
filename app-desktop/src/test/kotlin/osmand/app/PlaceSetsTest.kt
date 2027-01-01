package osmand.app

import osmand.app.search.PlaceSets
import osmand.app.search.PoiPreset
import osmand.app.search.withPlaceSets
import osmand.app.search.withStandardPlaceSets
import osmand.app.ui.QuickAction
import osmand.app.ui.QuickButton
import osmand.app.ui.QuickGroup
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaceSetsTest {
    private val base = AppSettings(mapsDir = File("/tmp/claude-maps"))
    private val water = PoiPreset.of("WATER")!!
    private val mills = PoiPreset("my-1", null, 0xFF123456.toInt(), setOf("windmill", "watermill"), "Мельницы; | = , «все»")

    private fun reload(s: AppSettings): AppSettings {
        val f = File.createTempFile("sets", ".properties")
        try { s.save(f); return AppSettings.load(f) } finally { f.delete() }
    }

    @Test
    fun untouchedStayStandardAndAreNotWritten() {
        assertNull(reload(base).ownPlaceSets)
        assertEquals(PoiPreset.entries, reload(base).placeSets)
        assertFalse("places.sets" in base.flat().stringPropertyNames())
    }

    @Test
    fun ownSetSurvivesRestartWithButtonAndLayer() {
        val s = base.withPlaceSets(listOf(mills) + PoiPreset.entries)
            .copy(poiLayer = setOf(mills), poiLayerOn = true, anyZoom = true, quickBar = listOf(QuickButton(QuickAction.Poi(mills)), QuickGroup("г", "poi", listOf(QuickAction.Poi(mills)))))
        val r = reload(s)
        assertEquals(s.placeSets, r.placeSets); assertEquals(setOf(mills), r.poiLayer); assertTrue(r.poiLayerOn); assertEquals(s.quickBar, r.quickBar)
    }

    @Test
    fun deletingAllIsNotStandard() = assertEquals(emptyList(), reload(base.withPlaceSets(emptyList())).placeSets)

    @Test
    fun editReachesLayerAndButtonsDeleteRemovesThem() {
        val s = base.copy(poiLayer = setOf(water), poiLayerOn = true, quickBar = listOf(QuickButton(QuickAction.Poi(water))))
        val blue = water.copy(subtypes = setOf("spring"), title = "Родники", titleKey = null)
        val e = s.withPlaceSets(s.placeSets.map { if (it == water) blue else it })
        assertEquals(setOf(blue), e.poiLayer); assertEquals(listOf(QuickButton(QuickAction.Poi(blue))), e.quickBar); assertTrue(e.poiLayerOn)
        val d = e.withPlaceSets(e.placeSets - blue)
        assertTrue(d.poiLayer.isEmpty()); assertFalse(d.poiLayerOn); assertTrue(d.quickBar.isEmpty())
    }

    @Test
    fun otherProfileSeesEditedSets() {
        val s = base.copy(poiLayer = setOf(water), poiLayerOn = true, anyZoom = true).switchProfile(AppProfile.MOVING)
        val blue = water.copy(subtypes = setOf("spring"))
        assertEquals(setOf(blue), s.withPlaceSets(s.placeSets.map { if (it == water) blue else it }).switchProfile(AppProfile.BROWSE).poiLayer)
        assertTrue(s.withPlaceSets(s.placeSets - water).switchProfile(AppProfile.BROWSE).poiLayer.isEmpty())
    }

    @Test
    fun standardBackKeepsOwn() {
        val s = base.withPlaceSets(listOf(mills, water.copy(color = 1 or (0xFF shl 24))))
        assertEquals(PoiPreset.entries + mills, s.withStandardPlaceSets().placeSets)
        assertNull(s.withPlaceSets(listOf(water)).withStandardPlaceSets().ownPlaceSets)
    }

    @Test
    fun brokenLinesAreSkipped() {
        val good = PlaceSets.encode(listOf(mills))
        assertEquals(listOf(mills), PlaceSets.decode("мусор\nmy-2\tбез типов\t#112233\t\nmy-3\tцвет\tсиний\tspring\n$good\n$good"))
        // название, похожее на ключ, — просто название
        assertEquals("@привет", PlaceSets.decode("my-4\t@привет\t#112233\tspring").single().title)
    }
}
