package osmand.bridge

import osmand.bridge.maps.MapCatalog
import osmand.bridge.maps.Regions
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RegionsTest {
    private val regions by lazy { Regions.load(createTempDirectory("regions").toFile(), "ru") }

    @Test
    fun namesAndTree() {
        val v = regions.byDownloadName("russia_voronezh_asia")!!
        assertEquals("Воронежская область", v.name)
        assertEquals(listOf("russia", "Центральный федеральный округ"), v.ancestors.map { if (it.downloadName == null) it.id else it.name })
        assertTrue(regions.world.children.size >= 8)
        assertEquals("russia_voronezh_asia", MapCatalog.regionKey("Russia_voronezh_asia_2.wiki.obf.zip"))
        assertEquals("russia_voronezh_asia", MapCatalog.regionKey("Heightmap_Russia_voronezh_asia.tif"))
        assertEquals("georgia_asia", MapCatalog.regionKey("Georgia_asia_2.srtm.obf.zip"))
    }

    @Test
    fun area() {
        // окрестности Казбеги задевают Грузию и Северную Осетию
        val r = regions.intersecting(42.4, 44.3, 42.9, 44.9).mapNotNull { it.downloadName }
        assertTrue("georgia_asia" in r && "russia_osetiya_asia" in r, r.toString())
        assertEquals("georgia_asia", regions.at(41.7, 44.8).first().downloadName)
    }

    @Test
    fun countries() {
        assertEquals("georgia_asia", regions.countryAt(41.7, 44.8)?.id)
        assertEquals("russia", regions.countryAt(55.75, 37.6)?.id)
        assertEquals("armenia_asia", regions.countryAt(40.18, 44.51)?.id)
        assertEquals("germany_europe", regions.countryAt(48.14, 11.58)?.id)
        assertEquals("Армения", regions.byId("armenia_asia")?.name)
        assertEquals("Россия", regions.countryAt(55.75, 37.6)?.name)
    }

    /** Без этого поиск OsmAnd-java сам пишет regions.ocbf в текущую папку — и падает, если туда нельзя. */
    @Test
    fun `поиску отдаются уже прочитанные регионы`() {
        Regions.ensureShared(createTempDirectory("shared").toFile(), "ru")
        val shared = net.osmand.PlatformUtil.getOsmandRegions()
        assertTrue(shared.isInitialized)
        assertTrue(shared.worldRegion.subregions.isNotEmpty())
    }
}
