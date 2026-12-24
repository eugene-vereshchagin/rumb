package osmand.app

import osmand.bridge.MapLayer
import osmand.bridge.TerrainOverlay
import osmand.bridge.TileSource

/** Слой в настройках: включён ли и непрозрачность 0…1 (помнится и у выключенного). */
data class LayerState(val id: String, val opacity: Float, val on: Boolean = true)

/** Свой слой по адресу тайлов. */
data class CustomLayer(val id: String, val name: String, val url: String)

enum class LayerKind(val titleKey: String) { BASE("app_layers_base"), LINES("app_layers_lines"), TERRAIN("app_layers_terrain") }

/**
 * Каталог слоёв: только то, что работает без ключа и регистрации. [name] — имя собственное
 * (или ключ перевода [nameKey]), [descrKey] — что это, [credit] — чьи данные (показываем на карте).
 */
class LayerInfo(
    val id: String, val kind: LayerKind, val name: String?, val nameKey: String?, val descrKey: String?, val credit: String,
    val tiles: TileSource? = null, val terrain: TerrainOverlay? = null, val opacity: Float = 1f,
) {
    val custom: Boolean get() = id.startsWith(CUSTOM)

    companion object {
        const val CUSTOM = "my-"
        private const val OSM = "© OpenStreetMap"
        private val ABC = listOf("a", "b", "c")

        private fun base(id: String, name: String?, nameKey: String?, credit: String, url: String, maxZoom: Int, sub: List<String> = emptyList()) =
            LayerInfo(id, LayerKind.BASE, name, nameKey, "app_layer_" + id.replace('-', '_') + "_descr", credit, TileSource(id, url, maxZoom = maxZoom, subdomains = sub))
        private fun lines(id: String, credit: String, url: String, maxZoom: Int, px: Int = 256) =
            LayerInfo(id, LayerKind.LINES, null, "app_layer_" + id.replace('-', '_'), null, credit, TileSource(id, url, maxZoom = maxZoom, transparent = true, tilePx = px))
        private fun trails(id: String, kind: String) = lines(id, "$OSM, Waymarked Trails", "https://tile.waymarkedtrails.org/$kind/{z}/{x}/{y}.png", 18)
        private fun terrain(id: String, nameKey: String, kind: TerrainOverlay) =
            LayerInfo(id, LayerKind.TERRAIN, null, nameKey, null, "", terrain = kind, opacity = 0.5f)

        val CATALOG: List<LayerInfo> = listOf(
            base("esri-sat", null, "app_layer_esri_sat", "Esri, Maxar, Earthstar Geographics", "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}", 19),
            base("sentinel", null, "app_layer_sentinel", "Sentinel-2 cloudless 2024 — EOX (CC BY-NC-SA 4.0), Copernicus", "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2024_3857/default/g/{z}/{y}/{x}.jpg", 15),
            base("opentopo", "OpenTopoMap", null, "$OSM, SRTM, OpenTopoMap (CC BY-SA)", "https://{s}.tile.opentopomap.org/{z}/{x}/{y}.png", 17, ABC),
            base("esri-topo", "Esri Topo", null, "Esri", "https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/{z}/{y}/{x}", 19),
            base("osm", "OpenStreetMap", null, OSM, "https://tile.openstreetmap.org/{z}/{x}/{y}.png", 19),
            base("osm-hot", "OSM Humanitarian", null, "$OSM, HOT, OSM France", "https://{s}.tile.openstreetmap.fr/hot/{z}/{x}/{y}.png", 19, ABC),
            base("cyclosm", "CyclOSM", null, "$OSM, CyclOSM, OSM France", "https://{s}.tile-cyclosm.openstreetmap.fr/cyclosm/{z}/{x}/{y}.png", 18, ABC),
            base("opnv", "ÖPNVKarte", null, "$OSM, memomaps.de (CC BY-SA)", "https://tileserver.memomaps.de/tilegen/{z}/{x}/{y}.png", 17),
            lines("osm-gps", OSM, "https://gps.tile.openstreetmap.org/lines/{z}/{x}/{y}.png", 19),
            trails("wmt-hiking", "hiking"), trails("wmt-cycling", "cycling"), trails("wmt-mtb", "mtb"), trails("wmt-riding", "riding"),
            lines("snow", "$OSM, OpenSnowMap (CC BY-SA)", "https://tiles.opensnowmap.org/pistes/{z}/{x}/{y}.png", 18),
            lines("railway", "$OSM, OpenRailwayMap (CC BY-SA)", "https://{s}.tiles.openrailwaymap.org/standard/{z}/{x}/{y}.png", 19, px = 512),
            lines("seamark", "$OSM, OpenSeaMap (CC BY-SA)", "https://tiles.openseamap.org/seamark/{z}/{x}/{y}.png", 18),
            terrain("hillshade", "shared_string_hillshade", TerrainOverlay.HILLSHADE),
            terrain("slope", "shared_string_slope", TerrainOverlay.SLOPE),
            terrain("height", "altitude", TerrainOverlay.HEIGHT),
        )

        fun of(c: CustomLayer) = LayerInfo(c.id, LayerKind.BASE, c.name, null, null, "", TileSource(c.id, c.url, maxZoom = 19, transparent = true))
    }
}

fun AppSettings.layerCatalog(): List<LayerInfo> = LayerInfo.CATALOG + customLayers.map(LayerInfo::of)

/** Включённые слои, верхний — первым. */
fun AppSettings.shownLayers(): List<Pair<LayerInfo, LayerState>> {
    val byId = layerCatalog().associateBy { it.id }
    return layers.filter { it.on }.mapNotNull { st -> byId[st.id]?.let { it to st } }
}

fun AppSettings.layerOn(id: String) = layers.any { it.id == id && it.on }

/**
 * Включить или выключить слой. Включённый встаёт наверх своих: карта или снимок — над другими
 * картами, но под линиями и рельефом, чтобы не закрыть их.
 */
fun AppSettings.withLayer(id: String, on: Boolean): AppSettings {
    val old = layers.firstOrNull { it.id == id }
    if (!on) return copy(layers = layers.map { if (it.id == id) it.copy(on = false) else it })
    if (old?.on == true) return this
    val kinds = layerCatalog().associate { it.id to it.kind }
    val info = layerCatalog().firstOrNull { it.id == id } ?: return this
    val rest = layers.filter { it.id != id }
    val at = if (info.kind != LayerKind.BASE) 0 else rest.indexOfFirst { it.on && kinds[it.id] == LayerKind.BASE }.let { if (it < 0) rest.size else it }
    return copy(layers = rest.toMutableList().apply { add(at, LayerState(id, old?.opacity ?: info.opacity)) })
}

fun AppSettings.withLayerOpacity(id: String, opacity: Float) = copy(layers = layers.map { if (it.id == id) it.copy(opacity = opacity) else it })

/** Поднять ([up]) или опустить включённый слой на одно место среди включённых. */
fun AppSettings.moveLayer(id: String, up: Boolean): AppSettings {
    val on = layers.filter { it.on }.toMutableList()
    val i = on.indexOfFirst { it.id == id }
    val j = if (up) i - 1 else i + 1
    if (i < 0 || j !in on.indices) return this
    on[i] = on[j].also { on[j] = on[i] }
    return copy(layers = on + layers.filter { !it.on })
}

fun AppSettings.withoutCustomLayer(id: String) = copy(customLayers = customLayers.filter { it.id != id }, layers = layers.filter { it.id != id })

/** Слои для ядра: снизу вверх. */
fun AppSettings.mapLayers(): List<MapLayer> = shownLayers().asReversed().map { (i, st) -> MapLayer(i.id, st.opacity, i.tiles, i.terrain) }

internal object LayerCodec {
    fun encode(l: List<LayerState>) = l.joinToString(";") { "${it.id}:${it.opacity}:${if (it.on) 1 else 0}" }
    fun decode(s: String) = s.split(';').mapNotNull { e ->
        val v = e.split(':')
        if (v.size < 3) null else LayerState(v[0], (v[1].toFloatOrNull() ?: return@mapNotNull null).coerceIn(0.05f, 1f), v[2] == "1")
    }.distinctBy { it.id }

    fun encodeCustom(l: List<CustomLayer>) = l.joinToString("\n") { "${it.id}\t${it.name}\t${it.url}" }
    fun decodeCustom(s: String) = s.split('\n').mapNotNull { e -> e.split('\t').takeIf { it.size == 3 }?.let { (id, n, u) -> CustomLayer(id, n, u) } }

    /** До 0.5.0: одна подложка (вместо карты или поверх) и один слой рельефа — отдельными настройками. */
    fun migrate(p: (String) -> String?): List<LayerState> {
        val online = p("map.online")?.takeIf { it.isNotEmpty() }
        val over = p("map.onlineOverlay") == "true"
        val a = online?.let { LayerState(it, if (over) (p("map.onlineOpacity")?.toFloatOrNull() ?: 0.6f).coerceIn(0.05f, 1f) else 1f) }
        val b = p("map.terrain.overlay")?.takeIf { it != "NONE" }?.let { LayerState(it.lowercase(), (p("map.terrain.opacity")?.toFloatOrNull() ?: 0.5f).coerceIn(0.05f, 1f)) }
        return if (over) listOfNotNull(a, b) else listOfNotNull(b, a)
    }
}
