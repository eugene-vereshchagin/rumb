package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.routeParamsFor
import osmand.app.withRouteParam
import osmand.app.ElevationService
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.route.RouteService
import osmand.bridge.route.RouteLeg
import osmand.bridge.route.RouteParam

/** Маршрут, который сейчас строят: точки (откуда, через, куда) и посчитанные участки. */
class RoutePlanState {
    var points by mutableStateOf<List<Pair<Double, Double>>>(emptyList())
    /** Участки между соседними точками; null — ещё считается. */
    var legs by mutableStateOf<List<RouteLeg?>>(emptyList())
    var computing by mutableStateOf(false)
    /** Точка, которую тащат мышью: номер и где она сейчас. */
    var drag by mutableStateOf<Pair<Int, Pair<Double, Double>>?>(null)
    /** Открыт для правки сохранённый план (id трека) — сохранение перезапишет его. */
    var editingTrackId by mutableStateOf<String?>(null)
    var name by mutableStateOf("")

    fun add(p: Pair<Double, Double>) { points = points + p }
    fun undo() { points = points.dropLast(1) }
    fun clear() { points = emptyList(); legs = emptyList(); editingTrackId = null; name = "" }
    fun remove(i: Int) { points = points.filterIndexed { k, _ -> k != i } }
    fun move(i: Int, p: Pair<Double, Double>) { points = points.toMutableList().also { it[i] = p } }
    fun reverse() { points = points.reversed() }
    /** Вставить точку в ближайший участок (а не в конец) — «через». */
    fun insertVia(p: Pair<Double, Double>) {
        if (points.size < 2) return add(p)
        val i = (0 until points.size - 1).minBy { k -> distanceMeters(points[k], p) + distanceMeters(p, points[k + 1]) - distanceMeters(points[k], points[k + 1]) }
        points = points.toMutableList().also { it.add(i + 1, p) }
    }

    /** Линия маршрута целиком (точки участков подряд). */
    fun line(): List<Pair<Double, Double>> = legs.flatMapIndexed { i, l ->
        l?.let { leg -> leg.lats.indices.map { leg.lats[it] to leg.lons[it] } } ?: listOf(points[i], points[i + 1])
    }
}

/** Название профиля routing.xml: у OsmAnd одно имя у движка и другое у значка; нет перевода — имя из файла. */
fun Strings.routeProfileName(id: String) = if (id == STRAIGHT) this("routing_profile_straightline")
    else raw("app_mode_$id") ?: raw("app_mode_" + when (id) { "horsebackriding" -> "horse"; "ski" -> "skiing"; else -> id }) ?: id.replace('_', ' ')
const val STRAIGHT = "straight"

/** Параметры, которые показываем первыми (грунтовки, тропы, короткий путь). */
private val MAIN_PARAMS = listOf("avoid_unpaved", "driving_style_prefer_unpaved", "prefer_unpaved", "avoid_4wd_only", "prefer_hiking_routes",
    "prefer_horse_routes", "short_way", "avoid_toll", "avoid_motorway", "avoid_ferries", "avoid_ice_roads_fords", "allow_private")

fun Strings.paramName(p: RouteParam) = or("routing_attr_${p.id}_name", p.name)
fun Strings.paramDescr(p: RouteParam) = or("routing_attr_${p.id}_description", p.description)

/** Пересчёт участков при смене точек, профиля или параметров. */
@Composable
fun RouteComputer(plan: RoutePlanState, service: RouteService, s: AppSettings, mapsRevision: Any?) {
    val params = s.routeParamsFor(s.routeProfile)
    val avoid = s.avoidRoads.map { it.id }.toSet()
    LaunchedEffect(plan.points, s.routeProfile, params, avoid, mapsRevision) {
        val pts = plan.points
        if (pts.size < 2) { plan.legs = emptyList(); return@LaunchedEffect }
        val out = MutableList<RouteLeg?>(pts.size - 1) { null }
        // уже посчитанное при прежних точках — сразу (кэш отдаёт мгновенно)
        plan.computing = true
        plan.legs = out.toList()
        for (i in 0 until pts.size - 1) {
            out[i] = if (s.routeProfile == STRAIGHT) RouteLeg.straight(net.osmand.data.LatLon(pts[i].first, pts[i].second), net.osmand.data.LatLon(pts[i + 1].first, pts[i + 1].second))
            else service.leg(pts[i], pts[i + 1], s.routeProfile, params, avoid)
                ?: RouteLeg.straight(net.osmand.data.LatLon(pts[i].first, pts[i].second), net.osmand.data.LatLon(pts[i + 1].first, pts[i + 1].second)).let {
                    RouteLeg(it.lats, it.lons, it.distance, 0.0, null, emptyMap(), emptyMap(), straight = true)
                }
            plan.legs = out.toList()
        }
        plan.computing = false
    }
}

/** Боковая панель «Маршрут»: профиль, параметры, точки, итоги, сохранение. */
@Composable
fun RoutePanel(plan: RoutePlanState, service: RouteService, s: AppSettings, elevation: ElevationService,
               onChange: ((AppSettings) -> AppSettings) -> Unit, onSave: (String) -> Unit, onShowPoint: (Pair<Double, Double>) -> Unit,
               extra: @Composable () -> Unit = {}) {
    val t = LocalStrings.current
    val profiles by produceState(listOf(s.routeProfile) - STRAIGHT) { value = service.profiles() }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text(t("app_route_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (id in profiles + STRAIGHT) FilterChip(selected = s.routeProfile == id, onClick = { onChange { it.copy(routeProfile = id) } },
                label = { Text(t.routeProfileName(id)) })
        }
        // параметры профиля
        if (s.routeProfile != STRAIGHT) {
            val all by produceState<List<RouteParam>>(emptyList(), s.routeProfile) { value = service.params(s.routeProfile) }
            var more by remember { mutableStateOf(false) }
            val chosen = s.routeParamsFor(s.routeProfile)
            val main = all.filter { it.id in MAIN_PARAMS }.sortedBy { MAIN_PARAMS.indexOf(it.id) }
            val rest = all - main.toSet()
            for (p in if (more) main + rest else main.ifEmpty { rest.take(4) }) {
                SwitchRow(t.paramName(p), t.paramDescr(p).takeIf { it.isNotBlank() && it != t.paramName(p) }, checked = p.id in chosen) { v ->
                    onChange { it.withRouteParam(it.routeProfile, p.id, v) }
                }
            }
            if (rest.isNotEmpty()) TextButton(onClick = { more = !more }, modifier = Modifier.padding(start = 8.dp)) {
                Text(t(if (more) "app_route_less" else "app_route_more"))
            }
        }
        // объезды («Объехать эту дорогу» в меню карты)
        if (s.avoidRoads.isNotEmpty()) {
            SectionDivider()
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t("app_avoid_title") + " · ${s.avoidRoads.size}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { onChange { it.copy(avoidRoads = emptyList()) } }) { Text(t("shared_string_clear")) }
            }
            for (r in s.avoidRoads) Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onShowPoint(r.lat to r.lon) }, modifier = Modifier.weight(1f)) {
                    Text(r.name.ifBlank { t("app_avoid_unnamed") }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth())
                }
                IconButton(onClick = { onChange { it.copy(avoidRoads = it.avoidRoads - r) } }) { Icon(Icons.Filled.Close, t("shared_string_delete"), Modifier.size(18.dp)) }
            }
        }
        SectionDivider()
        // точки
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t("route_points") + " · ${plan.points.size}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (plan.computing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Hint(t("reverse_route")) { IconButton(onClick = plan::reverse, enabled = plan.points.size >= 2) { Icon(Icons.Filled.SwapVert, null) } }
            Hint(t("shared_string_undo") + " (Backspace)") { IconButton(onClick = plan::undo, enabled = plan.points.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, null) } }
            Hint(t("shared_string_clear")) { IconButton(onClick = plan::clear, enabled = plan.points.isNotEmpty()) { Icon(Icons.Filled.DeleteSweep, null) } }
        }
        plan.points.forEachIndexed { i, p ->
            val label = when (i) { 0 -> t("route_from"); plan.points.size - 1 -> t("route_to"); else -> t("intermediate_point", i) }
            val leg = plan.legs.getOrNull(i - 1)
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = androidx.compose.foundation.shape.CircleShape, color = Color(routePointColor(i, plan.points.size)), modifier = Modifier.size(12.dp)) {}
                Spacer(Modifier.width(10.dp))
                TextButton(onClick = { onShowPoint(p) }, modifier = Modifier.weight(1f)) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        if (i > 0) Text(when {
                            leg == null -> "…"
                            leg.straight && s.routeProfile != STRAIGHT -> t("app_route_no_road") + " · " + formatLength(t, leg.distance, s.units)
                            else -> formatLength(t, leg.distance, s.units)
                        }, style = MaterialTheme.typography.bodySmall,
                            color = if (leg?.straight == true && s.routeProfile != STRAIGHT) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = { plan.remove(i) }) { Icon(Icons.Filled.Close, t("shared_string_delete"), Modifier.size(18.dp)) }
            }
        }
        // итоги
        if (plan.points.size >= 2 && plan.legs.isNotEmpty() && plan.legs.none { it == null }) {
            SectionDivider()
            RouteSummary(plan, s, elevation)
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(plan.name, { plan.name = it }, label = { Text(t("shared_string_name")) }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onSave(plan.name.ifBlank { t("plan_route") }) }) { Text(t("shared_string_save")) }
            }
            if (plan.editingTrackId != null) Text(t("app_route_overwrite"), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
        }
        extra()
    }
}

@Composable
private fun RouteSummary(plan: RoutePlanState, s: AppSettings, elevation: ElevationService) {
    val t = LocalStrings.current
    val legs = plan.legs.filterNotNull()
    val dist = legs.sumOf { it.distance }
    val time = legs.sumOf { it.timeSec }
    val line = remember(legs) { plan.line() }
    val climb by produceState<Climb?>(null, line) { value = null; if (line.size >= 2) value = climbOf(elevation.heights(samplePath(line))) }
    val feet = s.units == osmand.app.LengthUnits.MI_FT
    fun h(v: Double) = "%.0f %s".format(t.locale, if (feet) v / 0.3048 else v, t(if (feet) "foot" else "m"))
    val unpaved = legs.sumOf { it.surfaces["unpaved"] ?: 0.0 }
    val paved = legs.sumOf { it.surfaces["paved"] ?: 0.0 }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(formatLength(t, dist, s.units) + (if (time > 0) "  ·  " + formatDuration(t, time) else ""),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
        climb?.let { Text("↑ " + h(it.ascent) + "   ↓ " + h(it.descent), style = MaterialTheme.typography.bodyMedium) }
        if (paved + unpaved > 0) Text(t("app_route_surface", formatLength(t, paved, s.units), formatLength(t, unpaved, s.units)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val straight = legs.filter { it.straight }.sumOf { it.distance }
        if (straight > 0 && s.routeProfile != STRAIGHT) Text(t("app_route_straight_part", formatLength(t, straight, s.units)),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

fun formatDuration(t: Strings, sec: Double): String {
    val m = (sec / 60).toLong()
    return if (m < 60) t("app_minutes", m) else t("app_hours_minutes", m / 60, m % 60)
}

/** Цвет точки маршрута: старт зелёный, финиш красный, промежуточные синие. */
fun routePointColor(i: Int, n: Int): Long = when (i) { 0 -> 0xFF2E9E4F; n - 1 -> 0xFFD63A2F; else -> 0xFF2F6FD6 }

const val ROUTE_COLOR = 0xFF7B3FE4.toInt()
