package osmand.app

import osmand.bridge.MapLayer
import osmand.bridge.TerrainOverlay
import osmand.bridge.TileSource

/** Слой в настройках: включён ли и непрозрачность 0…1 (помнится и у выключенного). */
data class LayerState(val id: String, val opacity: Float, val on: Boolean = true)

/** Свой слой по адресу тайлов. */
data class CustomLayer(val id: String, val name: String, val url: String)

/** BASE — сама карта, всегда одна на выбор (ни одна не выбрана — карта OsmAnd); остальные кладутся поверх неё. */
enum class LayerKind(val titleKey: String) { BASE("app_layers_base"), LINES("app_layers_lines"), TERRAIN("app_layers_terrain") }

/**
 * Каталог слоёв: только то, что работает без ключа и регистрации. [name] — имя собственное
 * (или ключ перевода [nameKey]), [descrKey] — что это, [credit] — чьи данные (показываем на карте).
 */
class LayerInfo(
    val id: String, val kind: LayerKind, val name: String?, val nameKey: String?, val descrKey: String?, val credit: String,
    val tiles: TileSource? = null, val terrain: TerrainOverlay? = null, val opacity: Float = 1f,
    /** На картинках есть свои названия (карта, а не снимок). */
    val labels: Boolean = false,
) {
    val custom: Boolean get() = id.startsWith(CUSTOM)

    companion object {
        const val CUSTOM = "my-"
        private const val OSM = "© OpenStreetMap"
        private val PHOTOS = setOf("esri-sat", "sentinel")
        private val ABC = listOf("a", "b", "c")

        private fun base(id: String, name: String?, nameKey: String?, credit: String, url: String, maxZoom: Int, sub: List<String> = emptyList()) =
            LayerInfo(id, LayerKind.BASE, name, nameKey, "app_layer_" + id.replace('-', '_') + "_descr", credit, TileSource(id, url, maxZoom = maxZoom, subdomains = sub),
                labels = id !in PHOTOS)
        private fun lines(id: String, credit: String, url: String, maxZoom: Int, px: Int = 256) =
            LayerInfo(id, LayerKind.LINES, null, "app_layer_" + id.replace('-', '_'), null, credit, TileSource(id, url, maxZoom = maxZoom, transparent = true, tilePx = px))
        private fun trails(id: String, kind: String) = lines(id, "$OSM, Waymarked Trails", "https://tile.waymarkedtrails.org/$kind/{z}/{x}/{y}.png", 18)
        private fun terrain(id: String, nameKey: String, kind: TerrainOverlay) =
            LayerInfo(id, LayerKind.TERRAIN, null, nameKey, null, "", terrain = kind, opacity = 0.5f)

        val CATALOG: List<LayerInfo> = listOf(
            base("esri-sat", null, "app_layer_esri_sat", "Esri, Maxar, Earthstar Geographics", "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}", 19),
            base("sentinel", null, "app_layer_sentinel", "Sentinel-2 cloudless 2024 — EOX (CC BY-NC-SA 4.0), Copernicus", "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2024_3857/default/g/{z}/{y}/{x}.jpg", 15),
            // {-y}: строки у этого сервера снизу; карты — на бывший СССР и соседей
            base("genshtab-1km", null, "app_layer_genshtab_1km", "nakarte.me", "https://tiles.nakarte.me/topo1000/{z}/{x}/{-y}", 13),
            base("genshtab-500m", null, "app_layer_genshtab_500m", "nakarte.me", "https://tiles.nakarte.me/topo500/{z}/{x}/{-y}", 14),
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

/** Что на карте, верхний слой — первым: линии, под ними рельеф, в самом низу — выбранная карта (кроме карты OsmAnd). */
fun AppSettings.shownLayers(): List<Pair<LayerInfo, LayerState>> {
    val byId = layerCatalog().associateBy { it.id }
    val on = layers.filter { it.on }.mapNotNull { st -> byId[st.id]?.let { it to st } }
    fun of(k: LayerKind) = on.filter { it.first.kind == k }
    return of(LayerKind.LINES) + of(LayerKind.TERRAIN) + of(LayerKind.BASE).take(1)
}

/** Выбранная карта; null — карта OsmAnd. */
fun AppSettings.baseMap(): LayerInfo? = shownLayers().lastOrNull()?.first?.takeIf { it.kind == LayerKind.BASE }

/** Вернуться к карте OsmAnd. */
fun AppSettings.withOsmandMap(): AppSettings {
    val base = layerCatalog().filter { it.kind == LayerKind.BASE }.mapTo(HashSet()) { it.id }
    return copy(layers = layers.map { if (it.id in base) it.copy(on = false) else it })
}

/** Подписи и значки карты OsmAnd: не нужны, когда её целиком закрывает карта со своими названиями. */
fun AppSettings.osmandLabels(): Boolean = shownLayers().none { (l, st) -> l.kind == LayerKind.BASE && l.labels && st.opacity >= 1f }

fun AppSettings.layerOn(id: String) = shownLayers().any { it.first.id == id }

/** Включить или выключить слой; карта (BASE) заменяет прежнюю, выключенная — возвращает карту OsmAnd. */
fun AppSettings.withLayer(id: String, on: Boolean): AppSettings {
    if (!on) return copy(layers = layers.map { if (it.id == id) it.copy(on = false) else it })
    val info = layerCatalog().firstOrNull { it.id == id } ?: return this
    val s = if (info.kind == LayerKind.BASE) withOsmandMap() else this
    return s.copy(layers = listOf(LayerState(id, layers.firstOrNull { it.id == id }?.opacity ?: info.opacity)) + s.layers.filter { it.id != id })
}

fun AppSettings.withLayerOpacity(id: String, opacity: Float) = copy(layers = layers.map { if (it.id == id) it.copy(opacity = opacity) else it })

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
