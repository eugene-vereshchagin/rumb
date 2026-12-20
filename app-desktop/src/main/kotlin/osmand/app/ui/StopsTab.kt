package osmand.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.places.MarkerIcons
import osmand.app.places.PlacesController
import osmand.app.places.PlacesData
import osmand.model.Group
import osmand.model.LogEntry
import osmand.model.Point
import osmand.model.PointStatus
import osmand.model.visits.StopFinder
import osmand.model.visits.StopPlace
import osmand.model.withStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Пороги стоянки, минуты. */
private val STOP_MINUTES = listOf(30, 60, 180, 360)

/** Места долгих стоянок на треках без своей точки рядом. */
internal fun stopPlaces(places: PlacesController, data: PlacesData, stops: List<osmand.model.visits.TrackStop>, minMinutes: Int): List<StopPlace> {
    val ignored = places.ignoredStops()
    val live = data.tracks.filter { !it.deleted }.map { it.id }.toHashSet()
    val list = stops.filter { it.duration >= minMinutes * 60_000L && it.key !in ignored && it.trackId in live }
    val pts = data.points.filter { !it.deleted }.map { it.lat to it.lon }
    return StopFinder.places(StopFinder.withoutPoints(list, pts))
}

/**
 * Стоянки без точки: долгие остановки на треках (ночёвки, привалы), где своей точки нет.
 * Точка создаётся одним нажатием группы — сразу «проверено», в журнале — стоянки с треками.
 */
@Composable
internal fun StopsTab(places: PlacesController, map: MapController, s: AppSettings, data: PlacesData, list: List<StopPlace>, sel: CleanupSelection) {
    val t = LocalStrings.current
    val st by places.stops.collectAsState()
    LaunchedEffect(Unit) { if (!st.checked) places.findStops() }
    val current = list.firstOrNull { it.stops.first().key == sel.stopKey } ?: list.getOrNull(sel.stopIndex.coerceIn(0, (list.size - 1).coerceAtLeast(0)))
    LaunchedEffect(current?.stops?.first()?.key) {
        sel.stopShown = current?.let { it.lat to it.lon }
        current ?: return@LaunchedEffect
        sel.stopKey = current.stops.first().key
        sel.stopIndex = list.indexOf(current)
        map.showPoint(current.lat, current.lon, 16f)
    }
    val groups = remember(data.revision) { data.groups.filter { !it.deleted && it.from == null && !it.name.startsWith(IMPORT_GROUP_NAME) } }
    val counts = remember(data.revision) { data.points.filter { !it.deleted }.groupingBy { it.groupId }.eachCount() }
    val shown = remember(groups, sel.recentGroups, s.visits.verifyGroups) {
        (s.visits.verifyGroups.toList() + sel.recentGroups + groups.sortedByDescending { counts[it.id] ?: 0 }.map { it.id })
            .distinct().mapNotNull { id -> groups.firstOrNull { it.id == id } }.take(9)
    }
    val trackName = remember(data.revision) { data.tracks.associate { it.id to it.name } }

    fun create(pl: StopPlace, name: String, g: Group) {
        sel.stopKey = null
        sel.recentGroups = (listOf(g.id) + sel.recentGroups).distinct().take(5)
        val p = Point(
            id = osmand.model.newId(), lat = pl.lat, lon = pl.lon, name = name.trim().ifEmpty { t("app_cleanup_stop_name") },
            groupId = g.id, time = Instant.ofEpochMilli(pl.stops.minOf { it.start }).toString(),
            log = pl.stops.sortedBy { it.start }.map { LogEntry(Instant.ofEpochMilli(it.start).toString(), t("app_cleanup_stop_log", formatDuration(t, it.duration / 1000.0)), it.trackId) },
        ).withStatus(PointStatus.VERIFIED)
        places.createPoint(p, "Чистка: точка на стоянке «${p.name}» (${g.name})")
    }
    fun ignore(pl: StopPlace) {
        sel.stopKey = null
        places.ignoreStops(pl.stops.map { it.key }, "Чистка: стоянка не нужна — ${trackName[pl.stops.first().trackId] ?: ""}")
    }

    Column(Modifier.fillMaxSize()) {
        Text(t("app_cleanup_stops_descr"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(t("app_cleanup_stops_longer"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.CenterVertically))
            for (m in STOP_MINUTES) FilterChip(sel.stopMinutes == m, onClick = { sel.stopMinutes = m; sel.stopKey = null },
                label = { Text(formatDuration(t, m * 60.0)) })
            TextButton(onClick = { places.findStops() }, enabled = !st.running) { Text(t("app_cleanup_stops_recheck")) }
        }
        if (st.running) {
            LinearProgressIndicator(progress = { if (st.total == 0) 0f else st.done.toFloat() / st.total }, modifier = Modifier.fillMaxWidth().padding(16.dp))
            return@Column
        }
        if (list.isEmpty()) {
            Text(t("app_cleanup_stops_none"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(20.dp))
            return@Column
        }
        LazyColumn(Modifier.weight(1f)) {
            items(list, key = { it.stops.first().key }) { pl ->
                val first = pl.stops.first()
                val title = (trackName[first.trackId] ?: "") + if (pl.stops.size > 1) " " + t("app_cleanup_stops_more", pl.stops.size - 1) else ""
                if (pl === current) {
                    StopCard(pl, title, shown, onCreate = { n, g -> create(pl, n, g) }, onIgnore = { ignore(pl) },
                        onNext = { list.getOrNull(list.indexOf(pl) + 1)?.let { sel.stopKey = it.stops.first().key } })
                } else {
                    Column(Modifier.fillMaxWidth().clickable { sel.stopKey = first.key }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(formatDuration(t, pl.longest / 1000.0) + " · " + stopDate(t, first.start), style = MaterialTheme.typography.bodyLarge)
                        Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun StopCard(pl: StopPlace, title: String, shown: List<Group>, onCreate: (String, Group) -> Unit, onIgnore: () -> Unit, onNext: () -> Unit) {
    val t = LocalStrings.current
    val night = pl.longest >= 6 * 3600_000L
    var name by remember(pl.stops.first().key) { mutableStateOf(t(if (night) "app_cleanup_stop_night" else "app_cleanup_stop_name")) }
    val px = (14 * LocalDensity.current.density).toInt()
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp)) {
        Text(formatDuration(t, pl.longest / 1000.0) + " · " + stopDate(t, pl.stops.first().start), style = MaterialTheme.typography.titleMedium)
        Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (pl.stops.size > 1) Text(pl.stops.joinToString(", ") { stopDate(t, it.start) + " (" + formatDuration(t, it.duration / 1000.0) + ")" },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(t("shared_string_name")) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Enter && shown.isNotEmpty()) { onCreate(name, shown.first()); true } else false
            })
        Text(t("app_cleanup_stop_create"), style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEach { g ->
                val color = MarkerIcons.parseColor(g.color) ?: MarkerIcons.DEFAULT_COLOR
                FilterChip(selected = g == shown.first(), onClick = { onCreate(name, g) }, label = { Text(g.name, maxLines = 1) },
                    leadingIcon = { Image(MarkerIcons.bitmap(g.icon, color, g.background ?: "circle", px), null) })
            }
        }
        Row {
            TextButton(onClick = onNext) { Text("↓ " + t("app_cleanup_skip")) }
            TextButton(onClick = onIgnore) { Text("× " + t("app_cleanup_stop_ignore")) }
        }
    }
}

private fun stopDate(t: Strings, ms: Long): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(t.locale).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
