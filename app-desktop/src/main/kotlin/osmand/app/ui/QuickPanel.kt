package osmand.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.FilterHdr
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Hiking
import androidx.compose.material.icons.filled.PedalBike
import androidx.compose.material.icons.filled.AddRoad
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import osmand.app.AppSettings
import osmand.app.DayNight
import osmand.app.i18n.LocalStrings
import osmand.app.layerOn
import osmand.app.withLayer

/** Готовые виды карты: стиль и его настройки одним щелчком. */
enum class LookPreset(val key: String, val style: String, val values: Map<String, String>) {
    STANDARD("app_look_standard", "default", mapOf("roadStyle" to "")),
    LIGHT("app_look_light", "default", mapOf("roadStyle" to "pale")),
    ROAD("app_look_road", "road", emptyMap()),
    TOPO("app_look_topo", "topo", emptyMap()),
    CONTRAST("app_look_contrast", "Touring-view_(more-contrast-and-details)", emptyMap());

    fun matches(s: AppSettings) = s.mapStyle == style && values.all { (k, v) -> s.styleValues[k].orEmpty() == v }
    fun apply(s: AppSettings) = s.copy(mapStyle = style, styleValues = s.styleValues + values)
}

/** Один быстрый переключатель: подпись, значок, включён ли, как переключить. */
enum class QuickToggle(val key: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val trail: Boolean = false) {
    MY_POINTS("app_quick_my_points", androidx.compose.material.icons.Icons.Filled.Place),
    MY_NAMES("app_quick_my_names", androidx.compose.material.icons.Icons.AutoMirrored.Filled.Label),
    MY_TRACKS("app_quick_my_tracks", androidx.compose.material.icons.Icons.Filled.Timeline),
    MAP_POI("app_quick_map_poi", androidx.compose.material.icons.Icons.Filled.Storefront),
    ANY_ZOOM_POI("app_quick_any_zoom_poi", androidx.compose.material.icons.Icons.Filled.TravelExplore),
    POI_LABELS("app_quick_poi_labels", androidx.compose.material.icons.Icons.AutoMirrored.Filled.Label),
    CONTOURS("app_quick_contours", androidx.compose.material.icons.Icons.Filled.Terrain),
    RELIEF("app_quick_relief", androidx.compose.material.icons.Icons.Filled.Landscape),
    HILLSHADE("shared_string_hillshade", androidx.compose.material.icons.Icons.Filled.FilterHdr),
    PEAKS("app_quick_peaks", androidx.compose.material.icons.Icons.Filled.Flag),
    REGIONS("app_quick_regions", androidx.compose.material.icons.Icons.Filled.Map),
    CENTER("app_center_mark", androidx.compose.material.icons.Icons.Filled.CenterFocusStrong),
    RINGS("app_quick_rings", androidx.compose.material.icons.Icons.Filled.TrackChanges),
    UTM_GRID("app_quick_utm_grid", androidx.compose.material.icons.Icons.Filled.GridOn),
    SATELLITE("app_quick_satellite", androidx.compose.material.icons.Icons.Filled.SatelliteAlt),
    WIKI("app_quick_wiki", androidx.compose.material.icons.Icons.AutoMirrored.Filled.MenuBook),
    BUILDINGS("app_quick_buildings", androidx.compose.material.icons.Icons.Filled.Apartment),
    HORSE("app_quick_horse", androidx.compose.material.icons.Icons.Filled.Pets, trail = true),
    HIKING("app_quick_hiking", androidx.compose.material.icons.Icons.Filled.Hiking, trail = true),
    CYCLE("app_quick_cycle", androidx.compose.material.icons.Icons.AutoMirrored.Filled.DirectionsBike, trail = true),
    MTB("app_quick_mtb", androidx.compose.material.icons.Icons.Filled.PedalBike, trail = true),
    SURFACES("app_quick_surfaces", androidx.compose.material.icons.Icons.Filled.AddRoad, trail = true),
    SURFACE_GRADE("app_quick_surface_grade", androidx.compose.material.icons.Icons.Filled.Grain, trail = true);

    fun isOn(s: AppSettings): Boolean {
        fun style(k: String) = s.styleValues[k] == "true"
        return when (this) {
            MY_POINTS -> s.showPoints
            MY_NAMES -> s.showPoints && s.pointNames
            MY_TRACKS -> s.showTracks
            MAP_POI -> !style("hideIcons")
            ANY_ZOOM_POI -> s.anyZoom
            POI_LABELS -> !style("hidePOILabels")
            CONTOURS -> (s.styleValues["contourLines"].takeUnless { it.isNullOrEmpty() } ?: CONTOURS_DEFAULT) != "disabled"
            RELIEF -> s.terrainRelief
            HILLSHADE -> s.layerOn("hillshade")
            REGIONS -> s.downloadedRegions
            CENTER -> s.centerMark
            RINGS -> s.rings
            UTM_GRID -> s.utmGrid
            SATELLITE -> s.layerOn("esri-sat")
            WIKI -> s.wikiLayer
            PEAKS -> s.peakFlags
            BUILDINGS -> !style("hideBuildings")
            HORSE -> style("horseRoutes")
            HIKING -> !s.styleValues["hikingRoutesOSMC"].isNullOrEmpty() && s.styleValues["hikingRoutesOSMC"] != "disabled"
            CYCLE -> style("showCycleRoutes")
            MTB -> style("showMtbRoutes")
            SURFACES -> style("showSurfaces")
            SURFACE_GRADE -> style("showSurfaceGrade")
        }
    }

    fun set(s: AppSettings, v: Boolean): AppSettings {
        fun style(k: String, on: Boolean) = s.copy(styleValues = s.styleValues + (k to on.toString()))
        return when (this) {
            MY_POINTS -> s.copy(showPoints = v)
            MY_NAMES -> if (v) s.copy(pointNames = true, showPoints = true) else s.copy(pointNames = false)
            MY_TRACKS -> s.copy(showTracks = v)
            MAP_POI -> style("hideIcons", !v)
            ANY_ZOOM_POI -> s.copy(anyZoom = v)
            POI_LABELS -> style("hidePOILabels", !v)
            CONTOURS -> s.copy(styleValues = s.styleValues + ("contourLines" to if (v) CONTOURS_DEFAULT else "disabled"))
            RELIEF -> s.copy(terrainRelief = v)
            HILLSHADE -> s.withLayer("hillshade", v)
            REGIONS -> s.copy(downloadedRegions = v)
            CENTER -> s.copy(centerMark = v)
            RINGS -> s.copy(rings = v)
            UTM_GRID -> s.copy(utmGrid = v)
            SATELLITE -> s.withLayer("esri-sat", v)
            WIKI -> s.copy(wikiLayer = v)
            PEAKS -> s.copy(peakFlags = v)
            BUILDINGS -> style("hideBuildings", !v)
            HORSE -> style("horseRoutes", v)
            HIKING -> s.copy(styleValues = s.styleValues + ("hikingRoutesOSMC" to if (v) "walkingRoutesOSMC" else ""))
            CYCLE -> style("showCycleRoutes", v)
            MTB -> style("showMtbRoutes", v)
            SURFACES -> style("showSurfaces", v)
            SURFACE_GRADE -> style("showSurfaceGrade", v)
        }
    }

}

/**
 * Быстрые кнопки (без захода в настройки): что видно на карте, вид, день/ночь; внизу —
 * какие из них закрепить прямо на карте (там — один щелчок). Всё меняет настройки текущего профиля.
 */
@Composable
fun QuickPanel(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, modifier: Modifier = Modifier,
               onLanguage: () -> Unit = {}, onLayers: () -> Unit = {}, onConfigure: () -> Unit = {}) {
    val t = LocalStrings.current
    Surface(modifier.width(360.dp), shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t("app_quick_show"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (q in QuickToggle.entries.filter { !it.trail }) Chip(t(q.key), q.isOn(s)) { v -> onChange { q.set(it, v) } }
            }
            androidx.compose.material3.OutlinedButton(onClick = onLayers) {
                val n = s.layers.count { it.on }
                Text(t("app_layers") + if (n > 0) " · $n" else "")
            }
            androidx.compose.material3.OutlinedButton(onClick = onLanguage) {
                Text(t("map_locale") + ": " + if (s.labelsByCountry) t("app_labels_by_country_short") else t.mapLanguageName(s.labels.locale))
            }
            // места выбранных типов на любом масштабе (свой слой, не стиль карты)
            Text(t("app_poi_layer_title"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in osmand.app.search.PoiPreset.entries) {
                    val on = s.poiLayerOn && p in s.poiLayer
                    FilterChip(selected = on, onClick = {
                        onChange { st ->
                            val set = if (on) st.poiLayer - p else (if (st.poiLayerOn) st.poiLayer else emptySet()) + p
                            st.copy(poiLayer = set, poiLayerOn = set.isNotEmpty())
                        }
                    }, label = { Text(t(p.titleKey)) }, leadingIcon = {
                        androidx.compose.foundation.layout.Box(Modifier.size(10.dp).background(androidx.compose.ui.graphics.Color(p.color), androidx.compose.foundation.shape.CircleShape))
                    })
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text(t("app_quick_trails"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (q in QuickToggle.entries.filter { it.trail }) Chip(t(q.key), q.isOn(s)) { v -> onChange { q.set(it, v) } }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text(t("app_quick_look"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in LookPreset.entries) FilterChip(selected = p.matches(s), onClick = { onChange { p.apply(it) } }, label = { Text(t(p.key)) })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((d, key) in listOf(DayNight.DAY to "daynight_mode_day", DayNight.NIGHT to "daynight_mode_night", DayNight.AUTO to "daynight_mode_auto"))
                    FilterChip(selected = s.dayNight == d, onClick = { onChange { it.copy(dayNight = d) } }, label = { Text(t(key)) })
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            androidx.compose.material3.TextButton(onClick = onConfigure) { Text(t("app_qb_configure")) }
        }
    }
}

/**
 * Панель кнопок на карте (настраивается в «Настройке экрана»): кнопка — один щелчок (подсвечена —
 * включено), группа — всплывающее меню со своими кнопками (подсвечена, если включено хоть что-то).
 */
@Composable
fun QuickBar(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, modifier: Modifier = Modifier) {
    if (s.quickBar.isEmpty()) return
    val t = LocalStrings.current
    var openGroup by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
    Surface(modifier, shape = RoundedCornerShape(24.dp), shadowElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            s.quickBar.forEachIndexed { i, item ->
                when (item) {
                    is QuickButton -> {
                        val a = item.action
                        Hint(a.label(t)) {
                            androidx.compose.material3.FilledIconToggleButton(checked = a.isOn(s), onCheckedChange = { onChange { a.click(it) } },
                                modifier = Modifier.size(40.dp)) { QuickActionIcon(a, 22.dp, a.label(t)) }
                        }
                    }
                    is QuickGroup -> androidx.compose.foundation.layout.Box {
                        val on = item.actions.count { it.isOn(s) }
                        Hint(item.title(t)) {
                            androidx.compose.material3.FilledIconToggleButton(checked = on > 0 || openGroup == i,
                                onCheckedChange = { openGroup = if (openGroup == i) null else i }, modifier = Modifier.size(40.dp)) {
                                androidx.compose.material3.BadgedBox(badge = {
                                    if (on > 0) androidx.compose.material3.Badge { Text("$on") }
                                }) { androidx.compose.material3.Icon(groupIcon(item.icon), item.title(t), Modifier.size(22.dp)) }
                            }
                        }
                        if (openGroup == i) androidx.compose.ui.window.Popup(
                            alignment = androidx.compose.ui.Alignment.TopStart,
                            offset = androidx.compose.ui.unit.IntOffset((48 * androidx.compose.ui.platform.LocalDensity.current.density).toInt(), 0),
                            onDismissRequest = { openGroup = null },
                            properties = androidx.compose.ui.window.PopupProperties(focusable = true),
                        ) {
                            TrackPopup()
                            QuickGroupMenu(item, s, onChange)
                        }
                    }
                }
            }
        }
    }
}

/** Меню группы: её кнопки с подписями; щелчок переключает, меню не закрывается. */
@Composable
private fun QuickGroupMenu(g: QuickGroup, s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    Surface(Modifier.width(260.dp), shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text(g.title(t), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            if (g.actions.isEmpty()) Text(t("app_qb_group_empty"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp))
            for (a in g.actions) {
                val on = a.isOn(s)
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth().clickable { onChange { a.click(it) } }
                        .background(if (on) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    androidx.compose.foundation.layout.Box(Modifier.size(24.dp), contentAlignment = androidx.compose.ui.Alignment.Center) { QuickActionIcon(a, 20.dp) }
                    androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
                    Text(a.label(t), modifier = Modifier.weight(1f))
                    if (on) androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Check, null, Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean, set: (Boolean) -> Unit) =
    FilterChip(selected = on, onClick = { set(!on) }, label = { Text(label) },
        leadingIcon = if (on) ({ androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Check, null, Modifier.size(16.dp)) }) else null)
