package osmand.app

import osmand.app.search.PoiPreset
import osmand.app.ui.QuickAction
import osmand.app.ui.QuickBarCodec
import osmand.app.ui.QuickButton
import osmand.app.ui.QuickGroup
import osmand.app.ui.QuickToggle
import kotlin.test.Test
import kotlin.test.assertEquals

class QuickBarCodecTest {
    @Test
    fun roundTrip() {
        val bar = listOf(
            QuickButton(QuickAction.Toggle(QuickToggle.MY_POINTS)),
            QuickGroup("Вода; и | ночлег", "poi", listOf(QuickAction.Poi(PoiPreset.of("WATER")!!), QuickAction.Poi(PoiPreset.of("LODGING")!!))),
            QuickButton(QuickAction.Day(DayNight.NIGHT)),
            QuickGroup("@app_quick_trails", "hiking", emptyList()),
        )
        assertEquals(bar, QuickBarCodec.decode(QuickBarCodec.encode(bar)))
        assertEquals(QuickBarCodec.DEFAULT, QuickBarCodec.decode(QuickBarCodec.encode(QuickBarCodec.DEFAULT)))
        // неизвестные id пропускаются
        assertEquals(listOf(QuickButton(QuickAction.Toggle(QuickToggle.WIKI))), QuickBarCodec.decode("t:NOPE;t:WIKI"))
    }

    @Test
    fun clickActions() {
        val s = AppSettings(mapsDir = java.io.File("."))
        val water = QuickAction.Poi(PoiPreset.of("WATER")!!)
        val on = water.click(s.copy(poiLayerOn = false))
        assertEquals(true, water.isOn(on)); assertEquals(setOf(PoiPreset.of("WATER")!!), on.poiLayer)
        assertEquals(false, water.isOn(water.click(on)))
        // «Места на любом масштабе» и выбранные наборы — независимо друг от друга
        val any = QuickToggle.ANY_ZOOM_POI.set(s, true)
        assertEquals(true, any.anyZoom); assertEquals(false, any.poiLayerOn)
        assertEquals(DayNight.NIGHT, QuickAction.Day(DayNight.NIGHT).click(s).dayNight)
    }
}
