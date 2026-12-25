package osmand.bridge

import osmand.bridge.maps.MapCatalog
import kotlin.test.Test
import kotlin.test.assertEquals

class MapCatalogTest {
    @Test
    fun describesRegionNames() {
        assertEquals("Georgia" to "asia", MapCatalog.describe("Georgia_asia_2.obf.zip"))
        assertEquals("Russia moscow" to "asia", MapCatalog.describe("Russia_moscow_asia_2.obf.zip"))
        assertEquals("World basemap" to "world", MapCatalog.describe("World_basemap_2.obf.zip"))
        assertEquals("Fiji" to "australia-oceania", MapCatalog.describe("Fiji_australia-oceania_2.obf.zip"))
    }

    @Test
    fun parsesMapsAndHeightmaps() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <osmand_regions>
              <region type="map" date="01.12.2026" containerSize="159076620" contentSize="299964575" name="Georgia_asia_2.obf.zip" timestamp="1796083200000"/>
              <region type="road_map" name="Georgia_asia_2.road.obf.zip"/>
              <wiki type="wikimap" name="Georgia_asia_2.wiki.obf.zip"/>
              <heightmap type="geotiff" date="05.11.2024" containerSize="140184968" name="Heightmap_Georgia_asia.tif" timestamp="1730813300000"/>
              <hillshade type="hillshade" name="Hillshade_Georgia_asia.sqlitedb"/>
              <srtmcountry type="srtm_map" containerSize="1" name="Georgia_asia_2.srtm.obf.zip"/>
              <srtmfeetcountry type="srtm_map" containerSize="1" name="Georgia_asia_2.srtmf.obf.zip"/>
            </osmand_regions>"""
        val all = MapCatalog.parse(xml.byteInputStream())
        assertEquals(5, all.size)
        assertEquals("https://download.osmand.net/download?wiki=yes&file=Georgia_asia_2.wiki.obf.zip", all.single { it.kind == osmand.bridge.maps.MapKind.WIKI }.downloadUrl)
        val c = all.single { it.kind == osmand.bridge.maps.MapKind.CONTOURS }
        assertEquals("Georgia" to "asia", c.title to c.continent)
        assertEquals("Georgia_asia/Georgia_asia_2.srtm.obf", c.targetPath)
        assertEquals("https://download.osmand.net/download?srtmcountry=yes&file=Georgia_asia_2.srtm.obf.zip", c.downloadUrl)
        val h = all.single { it.kind == osmand.bridge.maps.MapKind.HEIGHTMAP }
        assertEquals("Georgia" to "asia", h.title to h.continent)
        assertEquals("Georgia_asia/Heightmap_Georgia_asia.tif", h.targetPath)
        assertEquals("https://download.osmand.net/download?heightmap=yes&file=Heightmap_Georgia_asia.tif", h.downloadUrl)
        val maps = all.filter { it.kind == osmand.bridge.maps.MapKind.MAP }
        assertEquals(1, maps.size)
        assertEquals("Georgia_asia_2.obf", maps[0].obfName)
        assertEquals(159076620L, maps[0].sizeBytes)
    }
}
