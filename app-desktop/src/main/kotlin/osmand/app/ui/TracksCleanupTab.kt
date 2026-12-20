package osmand.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.places.PlanMatch
import osmand.app.places.PlacesController
import osmand.app.places.PlacesData
import osmand.model.LogEntry
import osmand.model.Track
import osmand.model.TrackKind
import osmand.model.TrackStatus
import osmand.model.cleanup.CleanupDecisions
import osmand.model.visits.TrackMatch
import java.time.Instant
import java.time.ZoneId

/** Разборы треков: что нашлось. */
internal class TrackIssues(val names: List<Track>, val dupes: List<List<Track>>, val plans: List<PlanMatch>) {
    val size get() = names.size + dupes.size + plans.size
}

/** Пороги «план пройден», %. */
private val PLAN_PERCENT = listOf(50, 80)

internal fun trackIssues(places: PlacesController, data: PlacesData, matches: List<PlanMatch>, minPlan: Int): TrackIssues {
    val own = data.tracks.filter { !it.deleted && !it.id.startsWith("s~") }
    val byId = own.associateBy { it.id }
    val distinct = places.distinctPairs()
    val names = own.filter { it.kind == TrackKind.RECORDED && !TrackMatch.STANDARD_NAME.matches(it.name) }.sortedBy { it.name.lowercase() }
    val dupes = TrackMatch.sameContent(own).map { g -> g.sortedBy { it.name } }
        .filter { g -> g.indices.any { i -> (i + 1 until g.size).any { j -> CleanupDecisions.pairKey(g[i].id, g[j].id) !in distinct } } }
    val plans = matches.filter { m ->
        val plan = byId[m.planId] ?: return@filter false
        m.trackId in byId && plan.status != TrackStatus.PLAN_DONE && m.coverage * 100 >= minPlan &&
            CleanupDecisions.pairKey(m.planId, m.trackId) !in distinct
    }.sortedByDescending { it.coverage }
    return TrackIssues(names, dupes, plans)
}

private fun startDate(t: Track): String? = t.stats.start?.let { runCatching { Instant.parse(it).atZone(ZoneId.systemDefault()).toLocalDate().toString() }.getOrNull() }
private fun now() = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString()

/**
 * Треки: имена не по стандарту «гггг-мм-дд описание», один и тот же трек под разными именами,
 * планы, по которым прошёл записанный трек.
 */
@Composable
internal fun TracksCleanupTab(places: PlacesController, map: MapController, s: AppSettings, data: PlacesData, issues: TrackIssues, sel: CleanupSelection) {
    val t = LocalStrings.current
    val pst by places.plans.collectAsState()
    LaunchedEffect(Unit) { if (!pst.checked) places.checkPlans() }
    val byId = remember(data.revision) { data.tracks.associateBy { it.id } }
    fun focus(vararg ids: String) {
        sel.tracksShown = ids.toList()
        val st = ids.mapNotNull { byId[it]?.stats }.filter { it.minLat != null }
        if (st.isNotEmpty()) map.showArea(st.minOf { it.minLat!! }, st.minOf { it.minLon!! }, st.maxOf { it.maxLat!! }, st.maxOf { it.maxLon!! })
    }

    Column(Modifier.fillMaxSize()) {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(sel.trackSub == 0, onClick = { sel.trackSub = 0 }, label = { Text(t("app_cleanup_tr_names") + " · ${issues.names.size}") })
            FilterChip(sel.trackSub == 1, onClick = { sel.trackSub = 1 }, label = { Text(t("app_cleanup_tr_dupes") + " · ${issues.dupes.size}") })
            FilterChip(sel.trackSub == 2, onClick = { sel.trackSub = 2 },
                label = { Text(t("app_cleanup_tr_plans") + if (pst.checked) " · ${issues.plans.size}" else "") })
        }
        HorizontalDivider()
        when (sel.trackSub) {
            0 -> {
                Hint(t("app_cleanup_tr_names_descr"))
                if (issues.names.isEmpty()) { Empty(t("app_cleanup_tr_none")); return@Column }
                LazyColumn(Modifier.weight(1f)) {
                    items(issues.names, key = { it.id }) { tr ->
                        var name by remember(tr.id, tr.name) { mutableStateOf(TrackMatch.standardName(tr.name, startDate(tr))) }
                        fun rename() {
                            if (name.isNotBlank() && name != tr.name) places.saveTracksUndoable(listOf(tr.copy(name = name.trim())), "Чистка: трек «${tr.name}» → «${name.trim()}»")
                        }
                        Column(Modifier.fillMaxWidth().clickable { focus(tr.id) }.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            Text(tr.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.weight(1f).onPreviewKeyEvent { e ->
                                    if (e.type == KeyEventType.KeyDown && e.key == Key.Enter) { rename(); true } else false
                                })
                                TextButton(onClick = { rename() }) { Text(t("app_cleanup_tr_rename")) }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
            1 -> {
                Hint(t("app_cleanup_tr_dupes_descr"))
                if (issues.dupes.isEmpty()) { Empty(t("app_cleanup_tr_none")); return@Column }
                LazyColumn(Modifier.weight(1f)) {
                    items(issues.dupes, key = { g -> g.joinToString { it.id } }) { g ->
                        Column(Modifier.fillMaxWidth().clickable { focus(g.first().id) }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(t("app_cleanup_tr_same", g.first().stats.points, formatLength(t, g.first().stats.lengthMeters, s.units)),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            for (keep in g) Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(keep.name + if (keep.folder.isNotEmpty()) "  ·  ${keep.folder}" else "", style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                TextButton(onClick = {
                                    val drop = g - keep
                                    val kept = keep.copy(
                                        tags = (keep.tags + drop.flatMap { it.tags }).distinct(),
                                        log = (keep.log + drop.flatMap { it.log }).distinct().sortedBy { it.time } +
                                            drop.map { LogEntry(now(), "Слит с «${it.name}»") },
                                    )
                                    places.saveTracksUndoable(listOf(kept) + drop.map { it.copy(deleted = true) },
                                        "Чистка: оставлен трек «${keep.name}», удалены ${drop.joinToString { "«${it.name}»" }}")
                                }) { Text(t("app_cleanup_tr_keep")) }
                            }
                            if (g.size == 2) TextButton(onClick = {
                                places.saveTracksUndoable(emptyList(), "Чистка: разные треки «${g[0].name}» и «${g[1].name}»", g[0].id to g[1].id)
                            }) { Text(t("app_cleanup_distinct")) }
                        }
                        HorizontalDivider()
                    }
                }
            }
            else -> {
                Hint(t("app_cleanup_tr_plans_descr"))
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(t("app_cleanup_tr_plans_min"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.CenterVertically))
                    for (pc in PLAN_PERCENT) FilterChip(sel.planMin == pc, onClick = { sel.planMin = pc }, label = { Text("$pc %") })
                    TextButton(onClick = { places.checkPlans() }, enabled = !pst.running) { Text(t("app_cleanup_stops_recheck")) }
                }
                if (pst.running) {
                    LinearProgressIndicator(progress = { if (pst.total == 0) 0f else pst.done.toFloat() / pst.total }, modifier = Modifier.fillMaxWidth().padding(16.dp))
                    return@Column
                }
                if (issues.plans.isEmpty()) { Empty(t("app_cleanup_tr_none")); return@Column }
                LazyColumn(Modifier.weight(1f)) {
                    items(issues.plans, key = { it.planId }) { m ->
                        val plan = byId.getValue(m.planId); val rec = byId.getValue(m.trackId)
                        val open = sel.tracksShown == listOf(m.planId, m.trackId)
                        Column(Modifier.fillMaxWidth().background(if (open) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surface)
                            .clickable { focus(m.planId, m.trackId) }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(plan.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(t("app_cleanup_tr_plan_by", (m.coverage * 100).toInt(), rec.name), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    places.saveTracksUndoable(listOf(plan.copy(status = TrackStatus.PLAN_DONE, doneByTrackId = rec.id,
                                        log = plan.log + LogEntry(rec.stats.start ?: now(), t("app_cleanup_tr_plan_log", rec.name, (m.coverage * 100).toInt()), rec.id))),
                                        "Чистка: план «${plan.name}» пройден — «${rec.name}»")
                                }) { Text(t("app_cleanup_tr_plan_done")) }
                                OutlinedButton(onClick = {
                                    places.saveTracksUndoable(emptyList(), "Чистка: план «${plan.name}» не пройден треком «${rec.name}»", plan.id to rec.id)
                                }) { Text(t("app_cleanup_tr_plan_not")) }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))

@Composable
private fun Empty(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(20.dp))
