package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.app.search.AlongHit
import osmand.app.search.PoiPreset
import osmand.app.search.PoiService
import osmand.bridge.LayerOrder
import osmand.bridge.MapPointMarker

/** Полоса поиска вокруг маршрута, м. */
private val ALONG_WIDTH = listOf(200.0, 500.0, 1000.0, 3000.0)

/**
 * «Вдоль маршрута»: места выбранных наборов (вода, ночлег, заправки…) не дальше полосы от линии
 * маршрута — списком по километражу и значками на карте.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouteAlongSection(plan: RoutePlanState, poi: PoiService, files: List<java.io.File>, map: osmand.app.MapController, s: AppSettings) {
    val t = LocalStrings.current
    val legsReady = plan.points.size >= 2 && plan.legs.isNotEmpty() && plan.legs.none { it == null }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    val presets = remember(chosen, s.placeSets) { s.placeSets.filterTo(LinkedHashSet<PoiPreset>()) { it.name in chosen } }
    var width by remember { mutableStateOf(500.0) }
    var hits by remember { mutableStateOf<List<AlongHit>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    val line = remember(plan.legs, legsReady) { if (legsReady) plan.line() else emptyList() }
    val lang = s.labels.locale.ifEmpty { t.tag }
    LaunchedEffect(line, presets, width, files, lang, s.labels.transliterate) {
        if (line.size < 2 || presets.isEmpty()) { hits = emptyList(); busy = false; return@LaunchedEffect }
        busy = true
        poi.along(DoubleArray(line.size) { line[it].first }, DoubleArray(line.size) { line[it].second }, presets, width, files, lang, s.labels.transliterate) { r ->
            hits = r; busy = false
        }
    }
    val dens = androidx.compose.ui.platform.LocalDensity.current.density
    LaunchedEffect(hits) {
        val size = (24 * dens).toInt()
        map.setLayer("route-along", emptyList(), hits.take(500).mapIndexed { i, h ->
            val icon = osmand.app.places.MarkerIcons.poiIcon(h.hit.icon, h.hit.category?.let { "${it}_${h.hit.subtype}" }, h.hit.subtype)
            MapPointMarker(993000 + i, h.hit.lat, h.hit.lon, osmand.app.places.MarkerIcons.marker(icon, h.preset.color, "circle", size))
        }, LayerOrder.POI)
    }
    DisposableEffect(Unit) { onDispose { map.setLayer("route-along", emptyList(), emptyList(), LayerOrder.POI) } }
    if (!legsReady) return

    SectionDivider()
    SectionTitle(t("app_along_title"))
    FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (p in s.placeSets) FilterChip(selected = p in presets, onClick = { chosen = if (p.name in chosen) chosen - p.name else chosen + p.name },
            label = { Text(p.title(t)) })
    }
    if (presets.isEmpty()) return
    ChoiceRow(t("app_along_width"), ALONG_WIDTH.map { Choice(it, formatLength(t, it, s.units)) }, width) { width = it }
    if (busy) CircularProgressIndicator(Modifier.padding(16.dp).padding(start = 8.dp))
    else if (hits.isEmpty()) Text(t("nothing_found"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
    else {
        Text(t("app_along_found", hits.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        for (h in hits.take(200)) TextButton(onClick = { map.showPoint(h.hit.lat, h.hit.lon, minZoom = 15f) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Column(Modifier.fillMaxWidth()) {
                Text(h.hit.name.ifBlank { h.hit.typeName.orEmpty() }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Text("${formatLength(t, h.atM, s.units)} · ${h.hit.typeName.orEmpty()} · ${t("app_along_off", formatLength(t, h.offM, s.units))}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
