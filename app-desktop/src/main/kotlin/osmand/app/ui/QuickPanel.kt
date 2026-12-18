package osmand.app.ui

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
import androidx.compose.material.icons.filled.Check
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

/**
 * Быстрые кнопки (без захода в настройки): что видно на карте, вид, день/ночь.
 * Всё меняет настройки текущего профиля.
 */
@Composable
fun QuickPanel(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, modifier: Modifier = Modifier) {
    val t = LocalStrings.current
    fun style(k: String) = s.styleValues[k] == "true"
    fun setStyle(k: String, v: Boolean) = onChange { it.copy(styleValues = it.styleValues + (k to v.toString())) }
    val contoursOn = (s.styleValues["contourLines"].takeUnless { it.isNullOrEmpty() } ?: CONTOURS_DEFAULT) != "disabled"
    Surface(modifier.width(340.dp), shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t("app_quick_show"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(t("app_quick_my_points"), s.showPoints) { v -> onChange { it.copy(showPoints = v) } }
                Chip(t("app_quick_my_tracks"), s.showTracks) { v -> onChange { it.copy(showTracks = v) } }
                Chip(t("app_quick_map_poi"), !style("hideIcons")) { v -> setStyle("hideIcons", !v) }
                Chip(t("app_quick_poi_labels"), !style("hidePOILabels")) { v -> setStyle("hidePOILabels", !v) }
                Chip(t("app_quick_contours"), contoursOn) { v ->
                    onChange { it.copy(styleValues = it.styleValues + ("contourLines" to if (v) CONTOURS_DEFAULT else "disabled")) }
                }
                Chip(t("app_quick_relief"), s.terrainRelief) { v -> onChange { it.copy(terrainRelief = v) } }
                Chip(t("shared_string_hillshade"), s.terrainOverlay == TerrainOverlay.HILLSHADE) { v ->
                    onChange { it.copy(terrainOverlay = if (v) TerrainOverlay.HILLSHADE else TerrainOverlay.NONE) }
                }
                Chip(t("app_quick_regions"), s.downloadedRegions) { v -> onChange { it.copy(downloadedRegions = v) } }
                Chip(t("app_center_mark"), s.centerMark) { v -> onChange { it.copy(centerMark = v) } }
                Chip(t("app_quick_buildings"), !style("hideBuildings")) { v -> setStyle("hideBuildings", !v) }
            }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Text(t("app_quick_trails"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(t("app_quick_horse"), style("horseRoutes")) { v -> setStyle("horseRoutes", v) }
                Chip(t("app_quick_hiking"), !s.styleValues["hikingRoutesOSMC"].isNullOrEmpty() && s.styleValues["hikingRoutesOSMC"] != "disabled") { v ->
                    onChange { it.copy(styleValues = it.styleValues + ("hikingRoutesOSMC" to if (v) "walkingRoutesOSMC" else "")) }
                }
                Chip(t("app_quick_cycle"), style("showCycleRoutes")) { v -> setStyle("showCycleRoutes", v) }
                Chip(t("app_quick_mtb"), style("showMtbRoutes")) { v -> setStyle("showMtbRoutes", v) }
                Chip(t("app_quick_surfaces"), style("showSurfaces")) { v -> setStyle("showSurfaces", v) }
                Chip(t("app_quick_surface_grade"), style("showSurfaceGrade")) { v -> setStyle("showSurfaceGrade", v) }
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
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean, set: (Boolean) -> Unit) =
    FilterChip(selected = on, onClick = { set(!on) }, label = { Text(label) },
        leadingIcon = if (on) ({ androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Check, null, Modifier.size(16.dp)) }) else null)
