package osmand.app

import osmand.bridge.MapLayer
import osmand.bridge.TerrainOverlay
import osmand.bridge.TileFileSpec
import osmand.bridge.TileSource

/** Слой в настройках: включён ли и непрозрачность 0…1 (помнится и у выключенного). */
data class LayerState(val id: String, val opacity: Float, val on: Boolean = true)

/** Своя карта: по адресу тайлов или из файла ([file], тогда адреса нет). */
data class CustomLayer(val id: String, val name: String, val url: String, val file: TileFileSpec? = null)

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
    /** Сколько картинок за раз можно скачать впрок (0 — правила источника не разрешают или неизвестны) и пауза между ними. */
    val offlineTiles: Int = 0, val offlinePauseMs: Long = 200,
) {
    val custom: Boolean get() = id.startsWith(CUSTOM)

    companion object {
        const val CUSTOM = "my-"
        private const val OSM = "© OpenStreetMap"
        private val PHOTOS = setOf("esri-sat", "sentinel")
        // Проверено 25.12.2026. Sentinel-2 cloudless 2024 — CC BY-NC-SA, сервер ограничивает частоту; OpenTopoMap — можно, если
        // не нагружать массовыми загрузками. Нельзя: Esri (exportTilesAllowed=false), OpenStreetMap (офлайн запрещён правилами);
        // у остальных разрешения не нашли.
        private val OFFLINE = mapOf("sentinel" to 20_000, "opentopo" to 3_000)
        private val ABC = listOf("a", "b", "c")

        private fun base(id: String, name: String?, nameKey: String?, credit: String, url: String, maxZoom: Int, sub: List<String> = emptyList()) =
            LayerInfo(id, LayerKind.BASE, name, nameKey, "app_layer_" + id.replace('-', '_') + "_descr", credit, TileSource(id, url, maxZoom = maxZoom, subdomains = sub),
                labels = id !in PHOTOS, offlineTiles = OFFLINE[id] ?: 0, offlinePauseMs = if (id == "opentopo") 500 else 200)
        /** Генштаб: советские листы и, где их нет, — следующие из [maps]: Госгисцентр (большая часть России), Atlogis (1 км, весь СССР). Чего нет нигде — видна карта OsmAnd. */
        private fun genshtab(scale: String, maxZoom: Int, vararg maps: String): LayerInfo {
            val id = "genshtab-$scale"
            val src = maps.foldRight(null as TileSource?) { m, next ->
                // {-y}: строки снизу; не у всех карт этого сервера
                val row = if (m == "topomapper") "{y}" else "{-y}"
                TileSource(if (m == maps[0]) id else "genshtab-$m", "https://tiles.nakarte.me/$m/{z}/{x}/$row", maxZoom = maxZoom, transparent = true, fallback = next)
            }
            return LayerInfo(id, LayerKind.BASE, null, "app_layer_genshtab_$scale", "app_layer_genshtab_${scale}_descr", "nakarte.me", src, labels = true)
        }
        private fun lines(id: String, credit: String, url: String, maxZoom: Int, px: Int = 256) =
            LayerInfo(id, LayerKind.LINES, null, "app_layer_" + id.replace('-', '_'), null, credit, TileSource(id, url, maxZoom = maxZoom, transparent = true, tilePx = px))
        private fun trails(id: String, kind: String) = lines(id, "$OSM, Waymarked Trails", "https://tile.waymarkedtrails.org/$kind/{z}/{x}/{y}.png", 18)
        private fun terrain(id: String, nameKey: String, kind: TerrainOverlay) =
            LayerInfo(id, LayerKind.TERRAIN, null, nameKey, null, "", terrain = kind, opacity = 0.5f)

        val CATALOG: List<LayerInfo> = listOf(
            base("esri-sat", null, "app_layer_esri_sat", "Esri, Maxar, Earthstar Geographics", "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}", 19),
            base("sentinel", null, "app_layer_sentinel", "Sentinel-2 cloudless 2024 — EOX (CC BY-NC-SA 4.0), Copernicus", "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2024_3857/default/g/{z}/{y}/{x}.jpg", 15),
            genshtab("1km", 13, "topo1000", "ggc1000", "topomapper"),
            genshtab("500m", 14, "topo500", "ggc500"),
            genshtab("250m", 15, "topo250", "ggc250"),
            base("opentopo", "OpenTopoMap", null, "$OSM, SRTM, OpenTopoMap (CC BY-SA)", "https://{s}.tile.opentopomap.org/{z}/{x}/{y}.png", 17, ABC),
            base("esri-topo", "Esri Topo", null, "Esri", "https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/{z}/{y}/{x}", 19),
            base("osm", "OpenStreetMap", null, OSM, "https://tile.openstreetmap.org/{z}/{x}/{y}.png", 19),
            base("osm-hot", "OSM Humanitarian", null, "$OSM, HOT, OSM France", "https://{s}.tile.openstreetmap.fr/hot/{z}/{x}/{y}.png", 19, ABC),
            base("cyclosm", "CyclOSM", null, "$OSM, CyclOSM, OSM France", "https://{s}.tile-cyclosm.openstreetmap.fr/cyclosm/{z}/{x}/{y}.png", 18, ABC),
            base("opnv", "ÖPNVKarte", null, "$OSM, memomaps.de (CC BY-SA)", "https://tileserver.memomaps.de/tilegen/{z}/{x}/{y}.png", 17),
            lines("wikimapia", "Wikimapia (CC BY-SA)", "https://i{w}.wikimapia.org/?x={x}&y={y}&zoom={z}&type=hybrid&lng=1", 19),
            lines("osm-gps", OSM, "https://gps.tile.openstreetmap.org/lines/{z}/{x}/{y}.png", 19),
            trails("wmt-hiking", "hiking"), trails("wmt-cycling", "cycling"), trails("wmt-mtb", "mtb"), trails("wmt-riding", "riding"),
            lines("snow", "$OSM, OpenSnowMap (CC BY-SA)", "https://tiles.opensnowmap.org/pistes/{z}/{x}/{y}.png", 18),
            lines("railway", "$OSM, OpenRailwayMap (CC BY-SA)", "https://{s}.tiles.openrailwaymap.org/standard/{z}/{x}/{y}.png", 19, px = 512),
            lines("seamark", "$OSM, OpenSeaMap (CC BY-SA)", "https://tiles.openseamap.org/seamark/{z}/{x}/{y}.png", 18),
            terrain("hillshade", "shared_string_hillshade", TerrainOverlay.HILLSHADE),
            terrain("slope", "shared_string_slope", TerrainOverlay.SLOPE),
            terrain("height", "altitude", TerrainOverlay.HEIGHT),
        )

        fun of(c: CustomLayer) = if (c.file != null) LayerInfo(c.id, LayerKind.BASE, c.name, null, null, "",
            TileSource(c.id, "", minZoom = c.file.minZoom, maxZoom = c.file.maxZoom, transparent = true, tilePx = c.file.tilePx, file = c.file))
        else LayerInfo(c.id, LayerKind.BASE, c.name, null, null, "", TileSource(c.id, c.url, maxZoom = 19, transparent = true), offlineTiles = 20_000)
    }
}

fun AppSettings.layerCatalog(): List<LayerInfo> = LayerInfo.CATALOG + customLayers.map(LayerInfo::of)

/** Что на карте, верхний слой — первым: линии, рельеф, вторая карта, в самом низу — выбранная (кроме карты OsmAnd). */
fun AppSettings.shownLayers(): List<Pair<LayerInfo, LayerState>> {
    val byId = layerCatalog().associateBy { it.id }
    val on = layers.filter { it.on }.mapNotNull { st -> byId[st.id]?.let { it to st } }
    fun of(k: LayerKind) = on.filter { it.first.kind == k }
    return of(LayerKind.LINES) + of(LayerKind.TERRAIN) + listOfNotNull(secondMap()?.let { it to LayerState(it.id, overOpacity(it.id)) }) +
        // нижняя карта непрозрачна: сквозь неё смотреть не на что
        of(LayerKind.BASE).take(1).map { (l, st) -> l to st.copy(opacity = 1f) }
}

/** Выбранная карта; null — карта OsmAnd. */
fun AppSettings.baseMap(): LayerInfo? {
    val maps = layerCatalog().filter { it.kind == LayerKind.BASE }.associateBy { it.id }
    return layers.firstOrNull { it.on && it.id in maps }?.let { maps[it.id] }
}

/** Вторая карта поверх выбранной. */
fun AppSettings.secondMap(): LayerInfo? = overMap?.let { id -> layerCatalog().firstOrNull { it.id == id && it.kind == LayerKind.BASE } }?.takeIf { it.id != baseMap()?.id }

private fun AppSettings.overOpacity(id: String) = layers.firstOrNull { it.id == id }?.opacity ?: OVER_OPACITY
private const val OVER_OPACITY = 0.5f

/** Положить вторую карту (null — убрать): сразу полупрозрачной, иначе она просто закроет первую. */
fun AppSettings.withSecondMap(id: String?): AppSettings {
    if (id == null) return copy(overMap = null)
    val old = layers.firstOrNull { it.id == id }?.opacity ?: 1f
    return copy(overMap = id, layers = layers.filter { it.id != id } + LayerState(id, if (old < 1f) old else OVER_OPACITY, on = false))
}

/** Вернуться к карте OsmAnd. */
fun AppSettings.withOsmandMap(): AppSettings {
    val base = layerCatalog().filter { it.kind == LayerKind.BASE }.mapTo(HashSet()) { it.id }
    return copy(layers = layers.map { if (it.id in base) it.copy(on = false) else it })
}

/** Подписи и значки карты OsmAnd: не нужны, если названия есть на картах, которые её закрывают. */
fun AppSettings.osmandLabels(): Boolean {
    val base = baseMap(); val over = secondMap()
    return if (base == null) over == null || !over.labels || overOpacity(over.id) < 1f else !base.labels && over?.labels != true
}

fun AppSettings.layerOn(id: String) = shownLayers().any { it.first.id == id }

/** Включить или выключить слой; карта (BASE) заменяет прежнюю, выключенная — возвращает карту OsmAnd. */
fun AppSettings.withLayer(id: String, on: Boolean): AppSettings {
    val over = overMap.takeIf { it != id }
    if (!on) return copy(overMap = over, layers = layers.map { if (it.id == id) it.copy(on = false) else it })
    val info = layerCatalog().firstOrNull { it.id == id } ?: return this
    val s = if (info.kind == LayerKind.BASE) withOsmandMap() else this
    return s.copy(overMap = over, layers = listOf(LayerState(id, layers.firstOrNull { it.id == id }?.opacity ?: info.opacity)) + s.layers.filter { it.id != id })
}

fun AppSettings.withLayerOpacity(id: String, opacity: Float) = copy(layers = layers.map { if (it.id == id) it.copy(opacity = opacity) else it })

fun AppSettings.withoutCustomLayer(id: String) =
    copy(customLayers = customLayers.filter { it.id != id }, layers = layers.filter { it.id != id }, overMap = overMap.takeIf { it != id })

/** До 0.5.2 второй карты не было: полупрозрачная карта лежала над картой OsmAnd или над другой картой — она и становится второй. */
internal fun AppSettings.splitOldMaps(): AppSettings {
    val top = baseMap() ?: return this
    if (layers.first { it.id == top.id }.opacity >= 1f) return this
    return copy(overMap = top.id, layers = layers.map { if (it.id == top.id) it.copy(on = false) else it })
}

/** Слои для ядра: снизу вверх. */
fun AppSettings.mapLayers(): List<MapLayer> = shownLayers().asReversed().map { (i, st) -> MapLayer(i.id, st.opacity, i.tiles, i.terrain) }

internal object LayerCodec {
    fun encode(l: List<LayerState>) = l.joinToString(";") { "${it.id}:${it.opacity}:${if (it.on) 1 else 0}" }
    fun decode(s: String) = s.split(';').mapNotNull { e ->
        val v = e.split(':')
        if (v.size < 3) null else LayerState(v[0], (v[1].toFloatOrNull() ?: return@mapNotNull null).coerceIn(0.05f, 1f), v[2] == "1")
    }.distinctBy { it.id }

    fun encodeCustom(l: List<CustomLayer>) = l.joinToString("\n") { c ->
        "${c.id}\t${c.name}\t" + (c.file?.run { "$path\t$minZoom,$maxZoom,$tilePx,${if (ellipsoid) 1 else 0}" } ?: c.url)
    }
    fun decodeCustom(s: String) = s.split('\n').mapNotNull { e ->
        val v = e.split('\t')
        when (v.size) {
            3 -> CustomLayer(v[0], v[1], v[2])
            4 -> v[3].split(',').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 }?.let { (min, max, px, el) -> CustomLayer(v[0], v[1], "", TileFileSpec(v[2], min, max, px, el == 1)) }
            else -> null
        }
    }

    /** До 0.5.0: одна подложка (вместо карты или поверх) и один слой рельефа — отдельными настройками. */
    fun migrate(p: (String) -> String?): List<LayerState> {
        val online = p("map.online")?.takeIf { it.isNotEmpty() }
        val over = p("map.onlineOverlay") == "true"
        val a = online?.let { LayerState(it, if (over) (p("map.onlineOpacity")?.toFloatOrNull() ?: 0.6f).coerceIn(0.05f, 1f) else 1f) }
        val b = p("map.terrain.overlay")?.takeIf { it != "NONE" }?.let { LayerState(it.lowercase(), (p("map.terrain.opacity")?.toFloatOrNull() ?: 0.5f).coerceIn(0.05f, 1f)) }
        return if (over) listOfNotNull(a, b) else listOfNotNull(b, a)
    }
}

/** Включить или выключить карту: [name] — её папка. */
fun AppSettings.toggleMap(name: String) = copy(mapsOff = if (name in mapsOff) mapsOff - name else mapsOff + name)
