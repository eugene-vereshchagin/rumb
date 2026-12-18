package osmand.bridge

import net.osmand.core.jni.AreaI
import net.osmand.core.jni.IBillboardMapSymbol
import net.osmand.core.jni.IMapRenderer
import net.osmand.core.jni.MapObjectsSymbolsProvider
import net.osmand.core.jni.MapSymbol
import net.osmand.core.jni.PointI
import net.osmand.core.jni.RasterMapSymbol

/**
 * Что под мышью (как MapSelectionHelper в OsmAnd): значки с поверхности карты.
 * [mapObject] — объект карты (POI, вершина, дорога…) с названием и тегами OSM;
 * иначе — свой значок (точка, место), у него есть только позиция.
 */
class PickedSymbol(
    val lat: Double,
    val lon: Double,
    val mapObject: Boolean,
    val id: Long = 0,
    val name: String? = null,
    val tags: Map<String, String> = emptyMap(),
)

internal object MapPicking {
    fun pick(renderer: IMapRenderer, px: Int, py: Int, radius: Int): List<PickedSymbol> {
        val list = renderer.getSymbolsIn(AreaI(PointI(px - radius, py - radius), PointI(px + radius, py + radius)), false)
        val out = ArrayList<PickedSymbol>()
        for (i in 0 until list.size().toInt()) {
            val sym = list.get(i).mapSymbol ?: continue
            if (sym.ignoreClick) continue
            val billboard = runCatching { IBillboardMapSymbol.dynamic_pointer_cast(sym) }.getOrNull()
            val obj = runCatching { MapObjectsSymbolsProvider.MapObjectSymbolsGroup.dynamic_cast(sym.groupPtr)?.mapObject }.getOrNull()
            if (obj != null) {
                val pairs = obj.resolvedAttributesListPairs
                val tags = LinkedHashMap<String, String>()
                for (k in 0 until pairs.size().toInt()) pairs.get(k).let { tags[it.first] = it.second }
                val caption = runCatching {
                    RasterMapSymbol.dynamic_pointer_cast(sym.groupPtr.getFirstSymbolWithContentClass(MapSymbol.ContentClass.Caption))?.content
                }.getOrNull()
                val name = caption?.takeIf { it.isNotBlank() } ?: runCatching { obj.captionInNativeLanguage }.getOrNull()?.takeIf { it.isNotBlank() }
                val id = runCatching { net.osmand.core.jni.ObfMapObject.dynamic_pointer_cast(obj)?.id?.id?.toLong() }.getOrNull() ?: 0L
                val x = obj.labelCoordinateX; val y = obj.labelCoordinateY
                val pos = billboard?.position31
                val lx = pos?.x ?: x; val ly = pos?.y ?: y
                out += PickedSymbol(MercatorMath.lat(ly), MercatorMath.lon(lx), true, id, name, tags)
            } else if (billboard != null) {
                val p = billboard.position31
                out += PickedSymbol(MercatorMath.lat(p.y), MercatorMath.lon(p.x), false)
            }
        }
        return out
    }
}
