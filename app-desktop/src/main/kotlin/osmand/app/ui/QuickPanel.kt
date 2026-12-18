package osmand.app.ui

import androidx.compose.foundation.background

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
import osmand.bridge.TerrainOverlay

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
    MY_TRACKS("app_quick_my_tracks", androidx.compose.material.icons.Icons.Filled.Timeline),
    MAP_POI("app_quick_map_poi", androidx.compose.material.icons.Icons.Filled.Storefront),
    ANY_ZOOM_POI("app_quick_any_zoom_poi", androidx.compose.material.icons.Icons.Filled.TravelExplore),
    POI_LABELS("app_quick_poi_labels", androidx.compose.material.icons.Icons.AutoMirrored.Filled.Label),
    CONTOURS("app_quick_contours", androidx.compose.material.icons.Icons.Filled.Terrain),
    RELIEF("app_quick_relief", androidx.compose.material.icons.Icons.Filled.Landscape),
    HILLSHADE("shared_string_hillshade", androidx.compose.material.icons.Icons.Filled.FilterHdr),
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
            MY_TRACKS -> s.showTracks
            MAP_POI -> !style("hideIcons")
            ANY_ZOOM_POI -> s.poiLayerOn
            POI_LABELS -> !style("hidePOILabels")
            CONTOURS -> (s.styleValues["contourLines"].takeUnless { it.isNullOrEmpty() } ?: CONTOURS_DEFAULT) != "disabled"
            RELIEF -> s.terrainRelief
            HILLSHADE -> s.terrainOverlay == TerrainOverlay.HILLSHADE
            REGIONS -> s.downloadedRegions
            CENTER -> s.centerMark
            RINGS -> s.rings
            UTM_GRID -> s.utmGrid
            SATELLITE -> s.onlineSource == "esri-sat"
            WIKI -> s.wikiLayer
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
            MY_TRACKS -> s.copy(showTracks = v)
            MAP_POI -> style("hideIcons", !v)
            ANY_ZOOM_POI -> s.copy(poiLayerOn = v)
            POI_LABELS -> style("hidePOILabels", !v)
            CONTOURS -> s.copy(styleValues = s.styleValues + ("contourLines" to if (v) CONTOURS_DEFAULT else "disabled"))
            RELIEF -> s.copy(terrainRelief = v)
            HILLSHADE -> s.copy(terrainOverlay = if (v) TerrainOverlay.HILLSHADE else TerrainOverlay.NONE)
            REGIONS -> s.copy(downloadedRegions = v)
            CENTER -> s.copy(centerMark = v)
            RINGS -> s.copy(rings = v)
            UTM_GRID -> s.copy(utmGrid = v)
            SATELLITE -> s.copy(onlineSource = if (v) "esri-sat" else "", onlineOverlay = false)
            WIKI -> s.copy(wikiLayer = v)
            BUILDINGS -> style("hideBuildings", !v)
            HORSE -> style("horseRoutes", v)
            HIKING -> s.copy(styleValues = s.styleValues + ("hikingRoutesOSMC" to if (v) "walkingRoutesOSMC" else ""))
            CYCLE -> style("showCycleRoutes", v)
            MTB -> style("showMtbRoutes", v)
            SURFACES -> style("showSurfaces", v)
            SURFACE_GRADE -> style("showSurfaceGrade", v)
        }
    }

    companion object {
        val DEFAULT_PINNED = listOf(MAP_POI, ANY_ZOOM_POI, MY_POINTS, MY_TRACKS, HIKING, CONTOURS)
    }
}

/**
 * Быстрые кнопки (без захода в настройки): что видно на карте, вид, день/ночь; внизу —
 * какие из них закрепить прямо на карте (там — один щелчок). Всё меняет настройки текущего профиля.
 */
@Composable
fun QuickPanel(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, modifier: Modifier = Modifier) {
    val t = LocalStrings.current
    Surface(modifier.width(360.dp), shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t("app_quick_show"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (q in QuickToggle.entries.filter { !it.trail }) Chip(t(q.key), q.isOn(s)) { v -> onChange { q.set(it, v) } }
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
            Text(t("app_quick_pinned"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (q in QuickToggle.entries) {
                    val pinned = q in s.quickPinned
                    androidx.compose.material3.FilledIconToggleButton(checked = pinned, onCheckedChange = { v ->
                        onChange { it.copy(quickPinned = if (v) it.quickPinned + q else it.quickPinned - q) }
                    }, modifier = Modifier.size(36.dp)) {
                        androidx.compose.material3.Icon(q.icon, t(q.key), Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

/**
 * Закреплённые переключатели прямо на карте: щелчок — включить или выключить (подсвечен —
 * включён). Подсказка при наведении — что это.
 */
@Composable
fun QuickBar(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, modifier: Modifier = Modifier) {
    if (s.quickPinned.isEmpty()) return
    val t = LocalStrings.current
    Surface(modifier, shape = RoundedCornerShape(24.dp), shadowElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for (q in s.quickPinned) {
                val on = q.isOn(s)
                Hint(t(q.key)) {
                    androidx.compose.material3.FilledIconToggleButton(checked = on, onCheckedChange = { v -> onChange { q.set(it, v) } },
                        modifier = Modifier.size(40.dp)) {
                        androidx.compose.material3.Icon(q.icon, t(q.key), Modifier.size(22.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean, set: (Boolean) -> Unit) =
    FilterChip(selected = on, onClick = { set(!on) }, label = { Text(label) },
        leadingIcon = if (on) ({ androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Check, null, Modifier.size(16.dp)) }) else null)
