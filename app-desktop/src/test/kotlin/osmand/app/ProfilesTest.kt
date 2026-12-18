package osmand.app

import osmand.app.location.LocationConfig
import osmand.app.location.LocationKind
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class ProfilesTest {
    private val base = AppSettings(mapsDir = File("/tmp/maps"))

    @Test
    fun switchKeepsEachProfileOwnValues() {
        val browse = base.copy(mapStyle = "topo", textScale = 1.1f, uiLanguage = "de",
            location = LocationConfig(LocationKind.GPSD, "127.0.0.1:2947"))
        val car = browse.switchProfile(AppProfile.MOVING)
        assertEquals(AppProfile.MOVING, car.profile)
        assertEquals("road", car.mapStyle)                      // умолчание «Автомобиля»
        assertEquals(MapOrientation.BEARING, car.mapOrientation)
        assertEquals("de", car.uiLanguage)                      // общее не меняется
        assertEquals(LocationKind.GPSD, car.location.kind)
        assertEquals(true, car.widgets.any { it.kind == WidgetKind.SPEED })
        val car2 = car.copy(mapStyle = "offroad", units = LengthUnits.MI_FT)
        val back = car2.switchProfile(AppProfile.BROWSE)
        assertEquals("topo", back.mapStyle)
        assertEquals(1.1f, back.textScale)
        assertEquals(LengthUnits.KM_M, back.units)
        val again = back.switchProfile(AppProfile.MOVING)
        assertEquals("offroad", again.mapStyle)                 // правки профиля запомнились
        assertEquals(LengthUnits.MI_FT, again.units)
    }

    @Test
    fun saveAndLoadWithProfiles() {
        val f = Files.createTempFile("settings", ".properties").toFile()
        try {
            val car = base.copy(mapStyle = "topo").switchProfile(AppProfile.MOVING).copy(mapStyle = "offroad")
            car.save(f)
            val loaded = AppSettings.load(f)
            assertEquals(AppProfile.MOVING, loaded.profile)
            assertEquals("offroad", loaded.mapStyle)
            assertEquals("topo", loaded.switchProfile(AppProfile.BROWSE).mapStyle)
        } finally { f.delete() }
    }

    @Test
    fun oldFileBecomesBrowseProfile() {
        val f = Files.createTempFile("settings", ".properties").toFile()
        try {
            f.writeText("map.style=topo\nuiLanguage=ru\nmapsDir=/tmp/maps\n")
            val s = AppSettings.load(f)
            assertEquals(AppProfile.BROWSE, s.profile)
            assertEquals("topo", s.mapStyle)
            assertEquals("road", s.switchProfile(AppProfile.MOVING).mapStyle)
        } finally { f.delete() }
    }

    @Test
    fun carProfileRenamedToMoving() {
        val f = Files.createTempFile("settings", ".properties").toFile()
        try {
            f.writeText("profile=CAR\nprofile.CAR.map.style=offroad\nprofile.BROWSE.map.style=topo\nmapsDir=/tmp/maps\n")
            val s = AppSettings.load(f)
            assertEquals(AppProfile.MOVING, s.profile)
            assertEquals("offroad", s.mapStyle)
            assertEquals("topo", s.switchProfile(AppProfile.BROWSE).mapStyle)
        } finally { f.delete() }
    }

    @Test
    fun hiddenElementsArePerProfile() {
        val browse = base.copy(hidden = setOf(ScreenElement.PANEL_RIGHT, ScreenElement.SEARCH))
        val moving = browse.switchProfile(AppProfile.MOVING).copy(hidden = setOf(ScreenElement.MENU))
        assertEquals(setOf(ScreenElement.PANEL_RIGHT, ScreenElement.SEARCH), moving.switchProfile(AppProfile.BROWSE).hidden)
        assertEquals(setOf(ScreenElement.MENU), moving.switchProfile(AppProfile.BROWSE).switchProfile(AppProfile.MOVING).hidden)
    }
}
