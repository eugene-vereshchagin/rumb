package osmand.app

import osmand.bridge.MapLayer
import osmand.bridge.TerrainOverlay
import osmand.bridge.TileFileSpec
import osmand.bridge.TileSource
import kotlinx.serialization.json.JsonObject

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
        private const val TILES_AT_ONCE = 20_000

        /** Слои из сети и рельеф — data/layers.json; порядок файла — порядок показа. */
        val CATALOG: List<LayerInfo> by lazy { parse(DataFile.read("layers.json")) }

        internal fun parse(o: JsonObject): List<LayerInfo> = o.list("layers").map { l ->
            val id = l.text("id")!!
            val maxZoom = l.int("maxZoom") ?: 19
            fun source(id: String, url: String, next: TileSource?) = TileSource(id, url, maxZoom = maxZoom, subdomains = l.texts("subdomains"),
                transparent = l.flag("transparent"), tilePx = l.int("tilePx") ?: 256, fallback = next)
            // чего нет нигде — видна карта OsmAnd
            val fallback = l.list("fallback").foldRight(null as TileSource?) { f, next -> source(f.text("id")!!, f.text("url")!!, next) }
            LayerInfo(id, LayerKind.valueOf(l.text("kind")!!), l.text("name"), l.text("nameKey"), l.text("descrKey"), l.text("credit").orEmpty(),
                l.text("url")?.let { source(id, it, fallback) }, l.text("terrain")?.let(TerrainOverlay::valueOf), l.text("opacity")?.toFloat() ?: 1f,
                l.flag("labels"), l.int("offlineTiles") ?: 0, l.int("offlinePauseMs")?.toLong() ?: 200)
        }

        fun of(c: CustomLayer) = if (c.file != null) LayerInfo(c.id, LayerKind.BASE, c.name, null, null, "",
            TileSource(c.id, "", minZoom = c.file.minZoom, maxZoom = c.file.maxZoom, transparent = true, tilePx = c.file.tilePx, file = c.file))
        else LayerInfo(c.id, LayerKind.BASE, c.name, null, null, "", TileSource(c.id, c.url, maxZoom = 19, transparent = true), offlineTiles = TILES_AT_ONCE)
    }
}

fun AppSettings.layerCatalog(): List<LayerInfo> = LayerInfo.CATALOG + ownMaps().map(LayerInfo::of)

/** Свои карты: добавленные вручную и найденные в папке ([TileMaps]); один файл — одна карта. */
fun AppSettings.ownMaps(): List<CustomLayer> {
    val added = customLayers.mapNotNullTo(HashSet()) { it.file?.path }
    return customLayers + folderMaps.filter { it.file?.path !in added }
}

/** Карта лежит в папке карт: появляется и исчезает вместе с файлом, из списка её не убрать. */
fun AppSettings.inMapFolder(l: LayerInfo) = l.tiles?.file?.path.let { p -> p != null && folderMaps.any { it.file?.path == p } }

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

/** Вернуться к карте OsmAnd. Карту, файла которой сейчас нет, тоже выключаем: вернётся файл — сама она не вылезет. */
fun AppSettings.withOsmandMap(): AppSettings {
    val base = layerCatalog().filter { it.kind == LayerKind.BASE }.mapTo(HashSet()) { it.id }
    return copy(layers = layers.map { if (it.id in base || it.id.startsWith(TileMaps.FILE)) it.copy(on = false) else it })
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
            4 -> v[3].split(',').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 }?.let { (min, max, px, el) -> CustomLayer(v[0], v[1], "", TileFileSpec(v[2], min, max, px, el == 1)) }?.takeIf { it.file!!.valid }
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
