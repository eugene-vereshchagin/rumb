package osmand.app.ui

import osmand.bridge.style.StyleProperty
import osmand.bridge.style.StyleDefinition
import osmand.bridge.style.MapStyles
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import osmand.app.AppPaths
import osmand.app.AppSettings
import osmand.app.CustomLayer
import osmand.app.LayerInfo
import osmand.app.LayerKind
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.i18n.tr
import osmand.app.baseMap
import androidx.compose.material.icons.filled.Folder
import osmand.app.inMapFolder
import osmand.app.layerCatalog
import osmand.app.layerOn
import osmand.app.secondMap
import osmand.app.shownLayers
import osmand.app.withFoldersShown
import osmand.app.withLayer
import osmand.app.withTracksShown
import osmand.app.withOsmandMap
import osmand.app.withSecondMap
import osmand.app.toggleMap
import osmand.app.withLayerOpacity
import osmand.app.withoutCustomLayer
import osmand.bridge.MercatorMath
import osmand.bridge.OnlineTileProvider
import osmand.bridge.TileFile
import osmand.bridge.TileFileError
import osmand.bridge.TileFileSpec
import osmand.bridge.TileSource
import java.io.File
import kotlin.math.roundToInt

internal fun LayerInfo.title(t: Strings) = name ?: t(nameKey!!)

/**
 * «Что на карте» — единственное место, где включается всё видимое: карта, свои точки, места, рельеф,
 * тропы, слои из сети, сетка. Как это выглядит (стиль, язык, размер) — «Стиль и подписи».
 * Под заголовком свёрнутого раздела видно, что в нём включено.
 */
@Composable
fun LayersPanel(s: AppSettings, styles: MapStyles?, map: MapController, wikimapia: osmand.app.search.Wikimapia, own: List<osmand.app.InstalledMap>, data: osmand.app.places.PlacesData,
                onChange: ((AppSettings) -> AppSettings) -> Unit, onOpen: (Panel) -> Unit) {
    val t = LocalStrings.current
    var adding by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf<File?>(null) }
    val catalog = s.layerCatalog()
    val def = styles?.definition(s.mapStyle.takeIf { id -> styles.styles.any { it.id == id } } ?: MapStyles.DEFAULT)
    fun setStyle(key: String, v: String) = onChange { it.copy(styleValues = it.styleValues + (key to v)) }
    @Composable fun Toggle(q: QuickToggle, descr: String? = null) = SwitchRow(t(q.key), descr, checked = q.isOn(s)) { v -> onChange { q.set(it, v) } }
    @Composable fun Group(title: String, items: List<Pair<String, Boolean>>, open: Boolean = false, content: @Composable () -> Unit) {
        SectionDivider()
        val on = items.filter { it.second }.map { it.first }
        ExpandableGroup(title, if (on.isEmpty()) t("app_on_nothing", items.joinToString(", ") { it.first }) else on.joinToString(", "), open, items.map { it.first }) {
            content(); Spacer(Modifier.height(8.dp))
        }
    }
    fun toggles(g: MapGroup) = QuickToggle.entries.filter { it.group == g }.map { t(it.key) to it.isOn(s) }
    fun props(l: List<StyleProperty>) = l.map { t.attrName(it) to it.isSet(s.styleValues) }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        val bases = listOf(t("app_layer_osmand") to (s.baseMap() == null)) + catalog.filter { it.kind == LayerKind.BASE }.map { it.title(t) to (s.baseMap()?.id == it.id) }
        // название раздела — тоже среди искомого: поиск настроек ведёт к картам по нему
        ExpandableGroup(t("app_layers_base"), bases.firstOrNull { it.second }?.first, names = listOf(t("app_layers_base"))) {
            BaseMaps(s, catalog, onChange, onAdd = { adding = true }, onOpenFile = { opening = it })
            LinkRow(t("app_on_style"), t("map_locale") + ": " + if (s.labelsByCountry) t("app_labels_by_country_short") else t.mapLanguageName(s.labels.locale)) { onOpen(Panel.CONFIGURE_MAP) }
        }
        val lines = catalog.filter { it.kind == LayerKind.LINES }
        Group(t(MapGroup.OVER.titleKey), listOf(t(PageRow.SECOND_MAP.key) to (s.secondMap() != null)) + lines.map { it.title(t) to s.layerOn(it.id) }) {
            SecondMap(s, catalog, onChange)
            for (l in lines) {
                LayerSwitch(s, l, onChange)
                if (l.id == "wikimapia" && s.layerOn(l.id)) WikimapiaKey(s, wikimapia, onChange)
            }
        }
        Group(t(MapGroup.OWN.titleKey), toggles(MapGroup.OWN), open = true) {
            val folders = data.groups.filter { !it.deleted }.map { it.id }
            val seen = folders.count { it !in s.hiddenGroups }
            Toggle(QuickToggle.MY_POINTS, if (folders.isEmpty()) null else t("app_own_folders_n", seen, folders.size))
            if (folders.isNotEmpty()) AllOrNone(showAll = seen < folders.size || !s.showPoints, hideAll = seen > 0,
                onShow = { onChange { it.withFoldersShown(folders) } }, onHide = { onChange { it.copy(hiddenGroups = it.hiddenGroups + folders) } })
            if (s.showPoints) {
                FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (st in osmand.model.PointStatus.entries) FilterChip(st in s.pointStatuses, onClick = {
                        onChange { it.copy(pointStatuses = if (st in it.pointStatuses) it.pointStatuses - st else it.pointStatuses + st) }
                    }, label = { Text(t.statusName(st)) })
                }
                Toggle(QuickToggle.MY_NAMES, t("app_point_names_descr"))
            }
            val tracks = data.tracks.map { it.id }
            val marked = tracks.count { it in s.visibleTracks }
            Toggle(QuickToggle.MY_TRACKS, if (tracks.isEmpty()) t("app_show_tracks_descr") else if (marked == 0) t("app_own_tracks_none") else t("app_own_tracks_n", marked, tracks.size))
            if (tracks.isNotEmpty()) AllOrNone(showAll = marked < tracks.size || !s.showTracks, hideAll = marked > 0,
                onShow = { onChange { it.withTracksShown(tracks) } }, onHide = { onChange { it.copy(visibleTracks = it.visibleTracks - tracks.toSet()) } })
            LinkRow(t("app_own_pick"), t("app_own_pick_descr")) { onOpen(Panel.MY_PLACES) }
            LinkRow(t("app_cfg_points"), t("app_menu_cfg_points_hint")) { onOpen(Panel.POINTS_SETTINGS) }
        }
        Group(t(MapGroup.PLACES.titleKey), toggles(MapGroup.PLACES), open = true) {
            Toggle(QuickToggle.PEAKS, t("app_peaks_descr"))
            Toggle(QuickToggle.BORDERS, t("app_borders_descr"))
            if (s.borders) BorderKinds(s, onChange)
            Toggle(QuickToggle.MAP_POI, t("app_on_poi_descr"))
            Toggle(QuickToggle.POI_LABELS)
            Toggle(QuickToggle.BUILDINGS)
            Toggle(QuickToggle.WIKI, t("app_on_wiki_descr"))
            Toggle(QuickToggle.ANY_ZOOM_POI, t("app_on_any_zoom_descr"))
            Text(t(PageRow.PLACES_ANY_ZOOM.key), Modifier.anchored(t(PageRow.PLACES_ANY_ZOOM.key)).padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyLarge)
            FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in s.placeSets) QuickAction.Poi(p).let { a ->
                    FilterChip(a.isOn(s), onClick = { onChange { a.click(it) } }, label = { Text(p.title(t)) },
                        leadingIcon = { Box(Modifier.size(10.dp).background(Color(p.color), CircleShape)) })
                }
            }
            PlaceSetsEditor(s, onChange)
            LinkRow(t("app_highlight"), t("app_menu_highlight_hint")) { onOpen(Panel.HIGHLIGHT) }
        }
        val terrain = catalog.filter { it.kind == LayerKind.TERRAIN }
        Group(t(MapGroup.TERRAIN.titleKey), listOf(QuickToggle.CONTOURS, QuickToggle.RELIEF).map { t(it.key) to it.isOn(s) } + terrain.map { it.title(t) to s.layerOn(it.id) }) {
            Contours(s, def, { Toggle(QuickToggle.CONTOURS, t("app_contours_hint")) }, ::setStyle)
            Toggle(QuickToggle.RELIEF, t("app_relief_descr"))
            if (s.terrainRelief) {
                ChoiceRow(t(PageRow.EXAGGERATION.key), EXAGGERATION.map { Choice(it, "×" + (if (it % 1f == 0f) "%.0f" else "%.1f").format(t.locale, it)) },
                    selected = EXAGGERATION.minBy { kotlin.math.abs(it - s.terrainExaggeration) }, indent = 16.dp) { v -> onChange { it.copy(terrainExaggeration = v) } }
                SwitchRow(t(PageRow.RELIEF_SHADOWS.key), t("app_relief_shadows_descr"), checked = s.terrainShadows, indent = 16.dp) { v -> onChange { it.copy(terrainShadows = v) } }
            }
            for (l in terrain) LayerSwitch(s, l, onChange)
            LinkRow(t("app_layers_terrain_get"), t("app_terrain_hint")) { onOpen(Panel.MAPS) }
        }
        if (def != null) styleProps(def, MapGroup.TRAILS).let { l ->
            if (l.isNotEmpty()) Group(t(MapGroup.TRAILS.titleKey), props(l)) { l.forEach { p -> PropertyRow(t, def, p, s.styleValues, ::setStyle) } }
        }
        if (own.isNotEmpty()) own.distinctBy { it.folder }.let { l ->
            Group(t("app_layers_own"), l.map { it.title to (it.folder !in s.mapsOff) }, open = true) {
                for (m in l) SwitchRow(m.title, t(if (osmand.bridge.maps.MapFolders.styleOf(m.file.parentFile) != null) "app_layers_own_styled" else "app_layers_own_plain"),
                    checked = m.folder !in s.mapsOff) { onChange { it.toggleMap(m.folder) } }
            }
        }
        Group(t(MapGroup.MARKS.titleKey), toggles(MapGroup.MARKS)) {
            Toggle(QuickToggle.CENTER, t("app_center_mark_descr"))
            Toggle(QuickToggle.RINGS, t("app_on_rings_descr"))
            Toggle(QuickToggle.UTM_GRID)
            Toggle(QuickToggle.REGIONS, t("app_downloaded_regions_descr"))
        }
        if (def != null) for (cat in styleCategories(def)) {
            val l = styleProps(def, cat)
            if (l.isNotEmpty()) Group(t.styleCategory(cat), props(l)) { l.forEach { p -> PropertyRow(t, def, p, s.styleValues, ::setStyle) } }
        } else Text(t("app_styles_missing"), Modifier.padding(20.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        SectionDivider()
        SwitchRow(t(PageRow.ONLINE_OFFLINE.key), t("app_online_offline_descr"), checked = s.onlineOffline) { v -> onChange { it.copy(onlineOffline = v) } }
        CacheRow()
        Spacer(Modifier.height(24.dp))
    }
    if (adding) AddLayerDialog(map, onDismiss = { adding = false }) { name, url ->
        adding = false
        onChange { it.withNewLayer { id -> CustomLayer(id, name, url) } }
    }
    opening?.let { f -> OpenMapDialog(f, map, onDismiss = { opening = null }) { name, spec ->
        opening = null
        onChange { it.withNewLayer { id -> CustomLayer(id, name, "", spec) } }
    } }
}

/** «Показать все» и «Скрыть все» под переключателем слоя: меняют отметки-«глаза» в «Точках и треках». */
@Composable
private fun AllOrNone(showAll: Boolean, hideAll: Boolean, onShow: () -> Unit, onHide: () -> Unit) {
    val t = LocalStrings.current
    Row(Modifier.padding(horizontal = 8.dp)) {
        TextButton(onClick = onShow, enabled = showAll) { Text(t("app_own_show_all")) }
        TextButton(onClick = onHide, enabled = hideAll) { Text(t("app_own_hide_all")) }
    }
}

private fun AppSettings.withNewLayer(make: (String) -> CustomLayer): AppSettings {
    val id = LayerInfo.CUSTOM + (customLayers.maxOfOrNull { it.id.removePrefix(LayerInfo.CUSTOM).toLongOrNull() ?: 0 } ?: 0).coerceAtLeast(System.currentTimeMillis() / 1000).plus(1)
    return copy(customLayers = customLayers + make(id)).withLayer(id, true)
}

private fun fileLine(t: Strings, f: TileFileSpec) = if (File(f.path).isFile) f.path else t("app_layer_file_gone", f.path)

@Composable
private fun RowIcon(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: () -> Unit) = Hint(label) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(36.dp)) {
        Icon(icon, label, Modifier.size(20.dp), tint = if (enabled) tint else tint.copy(alpha = 0.3f))
    }
}

/** Разделы настроек стиля — из самого стиля, в его порядке; у маршрутов раздел свой ([MapGroup.TRAILS]). */
internal fun styleCategories(def: StyleDefinition): List<String> =
    def.properties.mapNotNull { it.category }.distinct().filter { it != ROUTES && it !in MapStyles.HIDDEN_CATEGORIES }
private const val ROUTES = "routes"

internal fun Strings.styleCategory(cat: String) = or("rendering_category_" + if (cat == "other") "others" else cat, cat)

/** Настройки стиля, у которых уже есть переключатель выше или место на другой странице. */
private val STYLE_ELSEWHERE = setOf("roadStyle", "contourLines", "hideIcons", "hidePOILabels", "hideBuildings")
private val STYLE_SURFACES = setOf("showSurfaces", "showSurfaceGrade")

internal fun styleProps(def: StyleDefinition, category: String): List<StyleProperty> =
    def.properties.filter { it.category == category && it.attr !in MapStyles.HIDDEN && it.attr !in STYLE_ELSEWHERE && it.attr !in STYLE_SURFACES }

/** Тропы и дороги: маршруты стиля и покрытие. */
internal fun styleProps(def: StyleDefinition, group: MapGroup): List<StyleProperty> =
    if (group != MapGroup.TRAILS) emptyList() else styleProps(def, ROUTES) + def.properties.filter { it.attr in STYLE_SURFACES }

internal fun StyleProperty.isSet(values: Map<String, String>) = values[attr].let { if (boolean) it == "true" else !it.isNullOrEmpty() && it != "disabled" }

/** Выбор карты: кнопками в один щелчок; пояснение выбранной — под ними. */
@Composable
private fun BaseMaps(s: AppSettings, catalog: List<LayerInfo>, onChange: ((AppSettings) -> AppSettings) -> Unit, onAdd: () -> Unit, onOpenFile: (File) -> Unit) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val base = s.baseMap()
    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(base == null, onClick = { onChange { it.withOsmandMap() } }, label = { Text(t("app_layer_osmand")) })
        for (l in catalog.filter { it.kind == LayerKind.BASE }) FilterChip(base?.id == l.id, onClick = { onChange { it.withLayer(l.id, true) } }, label = { Text(l.title(t), maxLines = 1) })
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (base == null) t("app_layer_osmand_descr") else base.descrKey?.let { t(it) } ?: (if (base.custom || base.tiles?.file != null) base.tiles?.let { l -> l.file?.let { fileLine(t, it) } ?: l.url } else base.credit).orEmpty(),
            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (base?.custom == true && !s.inMapFolder(base)) RowIcon(Icons.Filled.Delete, t("app_layer_remove", base.title(t))) { onChange { it.withoutCustomLayer(base.id) } }
    }
    FlowRow(Modifier.padding(horizontal = 8.dp)) {
        TextButton(onClick = onAdd) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_layer_add")) }
        TextButton(onClick = { scope.launch { SystemDialogs.openFile(t("app_layer_file"), osmand.app.TileMaps.EXTENSIONS.joinToString(" ") { "*.$it *.${it.uppercase()}" })?.let { onOpenFile(File(it)) } } }) {
            Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_layer_file"))
        }
        Hint(t("app_layer_folder_hint")) {
            TextButton(onClick = { osmand.app.TileMaps.own.dir.let { it.mkdirs(); openFolderInSystem(it) } }) {
                Icon(Icons.Filled.Folder, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_layer_folder"))
            }
        }
    }
    val found by osmand.app.TileMaps.own.found.collectAsState()
    for ((name, why) in found.broken) Text(name + ": " + t("app_layer_file_" + why.name.lowercase()), Modifier.padding(horizontal = 20.dp),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

/** Слой поверх карты: переключатель, у включённого — прозрачность. */
@Composable
private fun LayerSwitch(s: AppSettings, l: LayerInfo, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val on = s.layerOn(l.id)
    SwitchRow(l.title(t), l.descrKey?.let { t(it) }, checked = on) { v -> onChange { it.withLayer(l.id, v) } }
    if (on) Transparency(s.layers.first { it.id == l.id }.opacity) { v -> onChange { it.withLayerOpacity(l.id, v) } }
}

/** Горизонтали: переключатель, а у включённых — с какого масштаба, цвет, толщина, густота. */
@Composable
private fun Contours(s: AppSettings, def: StyleDefinition?, switch: @Composable () -> Unit, set: (String, String) -> Unit) {
    val t = LocalStrings.current
    val contours = def?.property("contourLines") ?: return
    switch()
    if (!QuickToggle.CONTOURS.isOn(s)) return
    ChoiceRow(t(PageRow.CONTOURS_FROM.key), contours.possibleValues.filter { it != "disabled" }.map { v -> Choice(v, t("app_from_zoom", v)) },
        s.styleValues["contourLines"].takeUnless { it.isNullOrEmpty() } ?: CONTOURS_DEFAULT, indent = 16.dp) { v -> set("contourLines", v) }
    for (attr in listOf("contourColorScheme", "contourWidth", "contourDensity")) def.property(attr)?.let { p -> StringProperty(t, p, s.styleValues, set) }
}

/** Ключ Викимапии: с ним — названия при наведении и описания по щелчку. */
@Composable
internal fun WikimapiaKey(s: AppSettings, api: osmand.app.search.Wikimapia, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val bad by api.badKey.collectAsState()
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = 56.dp, end = 12.dp, bottom = 4.dp)) {
        Text(t(if (s.wikimapiaKey.isEmpty()) "app_wikimapia_need_key" else if (bad) "app_wikimapia_key_bad" else "app_wikimapia_key_on"), style = MaterialTheme.typography.bodySmall,
            color = if (bad && s.wikimapiaKey.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        Row {
            TextButton(onClick = { open = true }) { Text(t(if (s.wikimapiaKey.isEmpty()) "app_wikimapia_key_enter" else "app_wikimapia_key_change")) }
            if (s.wikimapiaKey.isNotEmpty()) TextButton(onClick = { onChange { it.copy(wikimapiaKey = "") } }) { Text(t("shared_string_delete")) }
        }
    }
    if (!open) return
    var key by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    TrackPopup()
    AlertDialog(onDismissRequest = { open = false }, title = { Text(t("app_wikimapia_key")) }, text = {
        Column {
            Text(t("app_wikimapia_key_hint"), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { openInBrowser("https://wikimapia.org/api/") }) { Text(t("app_wikimapia_key_get")) }
            OutlinedTextField(key, { key = it; error = null }, label = { Text(t("app_wikimapia_key")) }, singleLine = true, isError = error != null,
                supportingText = { error?.let { Text(it) } }, modifier = Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(enabled = !busy && key.isNotBlank(), onClick = {
        busy = true
        scope.launch {
            val k = key.trim()
            when (withContext(Dispatchers.IO) { api.check(k) }) {
                osmand.app.search.Wikimapia.Check.OK -> { api.clear(); onChange { it.copy(wikimapiaKey = k) }; open = false }
                osmand.app.search.Wikimapia.Check.BAD_KEY -> error = t("app_wikimapia_key_bad")
                osmand.app.search.Wikimapia.Check.NO_ANSWER -> error = t("app_wikimapia_failed")
            }
            busy = false
        }
    }) { Text(t("shared_string_save")) } }, dismissButton = { TextButton(onClick = { open = false }) { Text(t("shared_string_cancel")) } })
}

/** Вторая карта поверх выбранной: например, OpenStreetMap на Генштаб. */
@Composable
private fun SecondMap(s: AppSettings, catalog: List<LayerInfo>, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val second = s.secondMap()
    val maps = catalog.filter { it.kind == LayerKind.BASE && it.id != s.baseMap()?.id }
    ChoiceRow<String?>(t(PageRow.SECOND_MAP.key), listOf(Choice<String?>(null, t("app_layers_second_none"))) + maps.map { Choice<String?>(it.id, it.title(t), it.descrKey?.let { k -> t(k) }) },
        second?.id) { id -> onChange { it.withSecondMap(id) } }
    if (second != null) Transparency(s.layers.firstOrNull { it.id == second.id }?.opacity ?: 1f) { v -> onChange { it.withLayerOpacity(second.id, v) } }
}

@Composable
private fun Transparency(opacity: Float, onOpacity: (Float) -> Unit) =
    Row(Modifier.padding(start = 56.dp, end = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val pct = ((1 - opacity) * 100).roundToInt()
        Text(tr("app_layer_transparency", pct), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(140.dp))
        // шаг 5 %; совсем прозрачным слой не делаем — для этого глазок или другая карта
        Slider(pct.toFloat(), { v -> onOpacity(1 - (v / 5).roundToInt() * 5 / 100f) }, valueRange = 0f..95f, modifier = Modifier.weight(1f).height(32.dp))
    }

/** Сколько сохранено на диске и «Очистить». */
@Composable
private fun CacheRow() {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var size by remember { mutableStateOf<Long?>(null) }
    suspend fun measure() { size = withContext(Dispatchers.IO) { OnlineTileProvider.cacheSize(AppPaths.tilesDir) } }
    LaunchedEffect(Unit) { measure() }
    val n = size ?: return
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t("app_layers_cache", t.formatSize(n)), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (n > 0) TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { AppPaths.tilesDir.deleteRecursively() }; measure() } }) { Text(t("app_layers_cache_clear")) }
    }
}

/** Свой слой: имя и адрес; перед добавлением пробуем скачать картинку для места на экране. */
@Composable
private fun AddLayerDialog(map: MapController, onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    TrackPopup()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t("app_layer_add")) }, text = {
        Column {
            OutlinedTextField(name, { name = it }, label = { Text(t("shared_string_name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(url, { url = it; error = null }, label = { Text(t("app_layer_url")) }, singleLine = true, isError = error != null,
                supportingText = { Text(error ?: t("app_layer_url_hint")) }, modifier = Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(enabled = !busy && name.isNotBlank() && url.isNotBlank(), onClick = {
        val u = url.trim()
        if (!TileSource.validUrl(u)) { error = t("app_layer_url_bad"); return@TextButton }
        busy = true
        scope.launch {
            val cam = map.camera.value
            val z = cam.zoom.toInt().coerceIn(3, 14)
            val shift = 31 - z
            val ok = withContext(Dispatchers.IO) {
                OnlineTileProvider.fetch(TileSource("test", u).urlOf(z, MercatorMath.x31(cam.lon) ushr shift, MercatorMath.y31(cam.lat) ushr shift))
                    ?.let { b -> runCatching { javax.imageio.ImageIO.read(b.inputStream()) }.getOrNull() } != null
            }
            busy = false
            if (ok) onAdd(name.trim().replace(Regex("\\s+"), " "), u) else error = t("app_layer_url_fail")
        }
    }) { Text(t("shared_string_add")) } }, dismissButton = { TextButton(onClick = onDismiss) { Text(t("shared_string_cancel")) } })
}

/** Карта из файла: что внутри, имя и проекция. Если на экране этой карты нет, переходим туда, где она есть. */
@Composable
private fun OpenMapDialog(file: File, map: MapController, onDismiss: () -> Unit, onAdd: (String, TileFileSpec) -> Unit) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(file.nameWithoutExtension) }
    var spec by remember { mutableStateOf<TileFileSpec?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(file) {
        withContext(Dispatchers.IO) { runCatching { TileFile.probe(file, AppPaths.cacheDir) { f, s -> f.title to s } } }
            .onSuccess { (title, s) -> title?.let { name = it }; spec = s }
            .onFailure { error = t("app_layer_file_" + ((it as? TileFileError)?.reason ?: TileFileError.Reason.NOT_A_MAP).name.lowercase()) }
    }
    TrackPopup()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t("app_layer_file_title")) }, text = {
        Column {
            Text(file.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val s = spec
            when {
                error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                s == null -> Text(t("app_layer_file_reading"))
                else -> {
                    OutlinedTextField(name, { name = it }, label = { Text(t("shared_string_name")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        supportingText = { Text(t("app_layer_file_zooms", s.minZoom, s.maxZoom)) })
                    SwitchRow(t("app_layer_file_yandex"), t("app_layer_file_yandex_descr"), checked = s.ellipsoid) { v -> spec = s.copy(ellipsoid = v) }
                }
            }
        }
    }, confirmButton = { TextButton(enabled = !busy && spec != null && name.isNotBlank(), onClick = {
        val s = spec!!
        busy = true
        scope.launch {
            val cam = map.camera.value
            val go = withContext(Dispatchers.IO) { runCatching { TileFile.open(file, AppPaths.cacheDir).use { f -> if (f.covers(cam.lat, cam.lon, s)) null else f.somewhere(s.ellipsoid) } }.getOrNull() }
            go?.let { (south, west, north, east) -> map.showArea(south, west, north, east) }
            onAdd(name.trim().replace(Regex("\\s+"), " "), s)
        }
    }) { Text(t("shared_string_add")) } }, dismissButton = { TextButton(onClick = onDismiss) { Text(t("shared_string_cancel")) } })
}

/** Чьи данные на карте — мелко в углу: этого требуют OpenStreetMap и серверы слоёв. */
@Composable
fun MapCredit(s: AppSettings, modifier: Modifier = Modifier) {
    val text = (listOf("© OpenStreetMap") + s.shownLayers().flatMap { (l, _) -> l.credit.split(", ") }).filter { it.isNotEmpty() }.distinct().joinToString(", ")
    Text(text, modifier.background(Color(0xA0FFFFFF)).padding(horizontal = 4.dp, vertical = 1.dp), color = Color(0xFF303030), fontSize = 9.sp, lineHeight = 11.sp)
}
