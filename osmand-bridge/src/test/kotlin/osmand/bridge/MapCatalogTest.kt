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
    fun parsesOnlyMaps() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <osmand_regions>
              <region type="map" date="01.12.2026" containerSize="159076620" contentSize="299964575" name="Georgia_asia_2.obf.zip" timestamp="1796083200000"/>
              <region type="road_map" name="Georgia_asia_2.road.obf.zip"/>
              <wiki type="wikimap" name="Georgia_asia_2.wiki.obf.zip"/>
            </osmand_regions>"""
        val maps = MapCatalog.parse(xml.byteInputStream())
        assertEquals(1, maps.size)
        assertEquals("Georgia_asia_2.obf", maps[0].obfName)
        assertEquals(159076620L, maps[0].sizeBytes)
    }
}
