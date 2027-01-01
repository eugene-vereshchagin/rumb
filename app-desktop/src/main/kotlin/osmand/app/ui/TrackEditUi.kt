package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import osmand.app.withTracksShown
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.app.places.PlacesController
import osmand.bridge.LayerOrder
import osmand.bridge.MapPointMarker
import osmand.bridge.MapTrackLine
import osmand.bridge.MercatorMath
import osmand.model.Track
import osmand.model.gpx.TrackEdit
import osmand.model.gpx.TrackProfile

/**
 * «Правка трека» в карточке: выбрать часть ползунками (видна на карте), сохранить её новым
 * треком, разрезать, склеить с другим, привязать к дорогам (через планировщик маршрута).
 * Исходный трек не меняется.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TrackEditSection(
    tr: Track, tracks: List<Track>, places: PlacesController, map: osmand.app.MapController, s: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit, onSnap: (List<Pair<Double, Double>>, String) -> Unit,
    elevation: osmand.app.ElevationService? = null,
) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var open by remember(tr.id) { mutableStateOf(false) }
    var done by remember(tr.id) { mutableStateOf<String?>(null) }
    SectionDivider()
    SectionTitle(t("app_track_edit"))
    if (!open) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { Text(t("app_track_edit_open")) }
        done?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp)) }
        return
    }
    var p by remember(tr.id, tr.sha256) { mutableStateOf<TrackProfile?>(null) }
    LaunchedEffect(tr.id, tr.sha256) { p = places.rawProfile(tr.id) }
    val prof = p ?: run { Text(t("app_chart_loading"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp)); return }
    if (prof.size < 2) return
    val total = prof.length.toFloat().coerceAtLeast(1f)
    var range by remember(tr.id, prof) { mutableStateOf(0f..total) }
    val a = prof.indexAt(range.start.toDouble()); val b = prof.indexAt(range.endInclusive.toDouble()).coerceAtLeast(a)
    val whole = a == 0 && b == prof.size - 1
    // выбранная часть на карте
    LaunchedEffect(a, b, prof) {
        val n = b - a + 1
        val line = MapTrackLine(991000, IntArray(n) { MercatorMath.x31(prof.lon[a + it]) }, IntArray(n) { MercatorMath.y31(prof.lat[a + it]) },
            0xE0FF6D00.toInt(), 9f)
        val dot = { id: Int, i: Int -> MapPointMarker(id, prof.lat[i], prof.lon[i], osmand.app.places.MarkerIcons.measureDot(30, 0xFFFF6D00.toInt())) }
        map.setLayer("track-edit", if (whole) emptyList() else listOf(line), listOf(dot(991001, a), dot(991002, b)), LayerOrder.TARGETS)
    }
    DisposableEffect(tr.id) { onDispose { map.setLayer("track-edit", emptyList(), emptyList(), LayerOrder.TARGETS) } }

    Text(t("app_track_edit_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp))
    RangeSlider(range, { range = it }, valueRange = 0f..total, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
    Text("${formatLength(t, prof.dist[a], s.units)} – ${formatLength(t, prof.dist[b], s.units)} · ${formatLength(t, prof.dist[b] - prof.dist[a], s.units)}",
        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp))

    fun save(parts: List<Pair<String, TrackProfile>>, message: String) = scope.launch {
        val ids = places.saveEditedTracks(tr, parts, message)
        if (ids.isNotEmpty()) {
            onSettings { it.withTracksShown(ids) }
            done = t("app_track_edit_done", parts.joinToString(", ") { "«${it.first}»" })
            open = false
        }
    }
    FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { save(listOf("${tr.name} (${t("app_track_part")})" to TrackEdit.slice(prof, a, b)), "Трек «${tr.name}»: часть сохранена отдельно") },
            enabled = !whole) { Text(t("app_track_save_part")) }
        FilledTonalButton(onClick = {
            val (x, y) = TrackEdit.split(prof, a)
            save(listOf("${tr.name} 1" to x, "${tr.name} 2" to y), "Трек «${tr.name}»: разрезан на два")
        }, enabled = a in 1 until prof.size - 1) { Text(t("app_track_split")) }
        FilledTonalButton(onClick = { onSnap(TrackEdit.sample(TrackEdit.slice(prof, a, b), 300.0, 60), "${tr.name} (${t("app_track_snapped")})") }) {
            Text(t("app_track_snap"))
        }
        FilledTonalButton(onClick = {
            save(listOf("${tr.name} (${t("app_track_back")})" to TrackEdit.reverse(TrackEdit.slice(prof, a, b))), "Трек «${tr.name}»: обратный путь")
        }) { Text(t("app_track_reverse")) }
        if (elevation != null) Hint(t("app_track_relief_descr")) { FilledTonalButton(onClick = {
            scope.launch {
                val part = TrackEdit.slice(prof, a, b)
                val h = elevation.heights(part.lat.indices.map { part.lat[it] to part.lon[it] })
                if (h.all { it == null || it.isNaN() }) { done = t("app_elevation_none"); return@launch }
                save(listOf("${tr.name} (${t("app_track_relief_name")})" to TrackEdit.withHeights(part, h)), "Трек «${tr.name}»: высоты по рельефу")
            }
        }) { Text(t("app_track_relief")) } }
    }
    done?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp)) }
    // склейка с другим треком: поиск по названию, кнопки
    var joinOpen by remember(tr.id) { mutableStateOf(false) }
    if (!joinOpen) OutlinedButton(onClick = { joinOpen = true }, modifier = Modifier.padding(horizontal = 16.dp)) { Text(t("app_track_join")) }
    else {
        var q by remember { mutableStateOf("") }
        OutlinedTextField(q, { q = it }, label = { Text(t("app_track_join_find")) }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        val end = prof.lat.last() to prof.lon.last()
        val cands = remember(q, tracks) {
            tracks.filter { it.id != tr.id && !it.deleted && (q.isBlank() || it.name.contains(q, ignoreCase = true)) }
                .sortedBy { o ->
                    // сначала те, что начинаются рядом с концом этого
                    val la = o.stats.minLat; val lo = o.stats.minLon; val la2 = o.stats.maxLat; val lo2 = o.stats.maxLon
                    if (la == null || lo == null || la2 == null || lo2 == null) Double.MAX_VALUE
                    else osmand.model.gpx.GpxReader.distanceMeters(end.first, end.second, (la + la2) / 2, (lo + lo2) / 2)
                }.take(8)
        }
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (o in cands) OutlinedButton(onClick = {
                scope.launch {
                    val other = places.rawProfile(o.id) ?: return@launch
                    save(listOf("${tr.name} + ${o.name}" to TrackEdit.join(prof, other)), "Треки «${tr.name}» и «${o.name}»: склеены")
                }
            }) { Text(o.name, maxLines = 1) }
        }
    }
    OutlinedButton(onClick = { open = false }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { Text(t("shared_string_close")) }
}
