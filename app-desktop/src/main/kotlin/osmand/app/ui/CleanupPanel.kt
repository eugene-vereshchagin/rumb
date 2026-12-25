package osmand.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.places.MarkerIcons
import osmand.app.places.PlacesController
import osmand.app.places.PlacesData
import osmand.model.shape
import osmand.model.Point
import osmand.model.cleanup.DuplicatePair
import osmand.model.cleanup.Duplicates
import osmand.model.visits.VisitRules
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Что выбрано в «Разборе данных»: вкладка и настройки разборов. */
class CleanupSelection {
    var tab by mutableStateOf(0)
    var dupRadius by mutableStateOf(50.0)
    var dupOnlyImport by mutableStateOf(false)
    /** Выбранная пара дублей (ключ) и её место в списке — после разбора берётся следующая. */
    var dupKey by mutableStateOf<String?>(null)
    var dupIndex = 0
    /** Пара на карте: обе точки рисуются поверх всего (даже из скрытых групп); [dupFocus] — обведена кольцом. */
    var dupShown by mutableStateOf<Pair<Point, Point>?>(null)
    var dupFocus by mutableStateOf<String?>(null)
    /** Итог разбора пары: группа (null — не менять) и метки через запятую — точке, что останется. */
    var dupGroup by mutableStateOf<String?>(null)
    var dupTags by mutableStateOf("")
    var dupTyping = false
    /** Разбор импорта: открытая папка, выбранная точка и её место; недавние группы. */
    var impSource by mutableStateOf<String?>(null)
    var impPointId by mutableStateOf<String?>(null)
    var impIndex = 0
    var recentGroups by mutableStateOf<List<String>>(emptyList())
    /** Стоянки: порог, минуты; выбранная (ключ первой стоянки места) и её место в списке. */
    var stopMinutes by mutableStateOf(180)
    var stopKey by mutableStateOf<String?>(null)
    var stopIndex = 0
    /** Место выбранной стоянки — булавкой на карте. */
    var stopShown by mutableStateOf<Pair<Double, Double>?>(null)
    /** Треки: подвкладка (имена, дубли, планы), порог «план пройден» %, треки на карте. */
    var trackSub by mutableStateOf(0)
    var planMin by mutableStateOf(80)
    var tracksShown by mutableStateOf<List<String>>(emptyList())
}

/**
 * «Разбор данных» (этап 12): разборы моих данных с действиями в одно нажатие — разобранное
 * уходит из списка, карта переходит к следующему, последнее действие можно отменить.
 */
@Composable
fun CleanupPanel(places: PlacesController, map: MapController, s: AppSettings, visits: VisitsSelection, sel: CleanupSelection, onSettings: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val data by places.data.collectAsState()
    val vst by places.visits.collectAsState()
    val undo by places.cleanupUndo.collectAsState()
    val pairs = remember(data.revision, sel.dupRadius, sel.dupOnlyImport) { duplicatePairs(places, data, sel) }
    val folders = remember(data.revision) { importFolders(data) }
    val stopsState by places.stops.collectAsState()
    val stops = remember(data.revision, stopsState.stops, sel.stopMinutes) { stopPlaces(places, data, stopsState.stops, sel.stopMinutes) }
    val tags = remember(data.revision) { tagCandidates(places, data) }
    val plansState by places.plans.collectAsState()
    val trackIssues = remember(data.revision, plansState.matches, sel.planMin) { trackIssues(places, data, plansState.matches, sel.planMin) }

    Column(Modifier.fillMaxSize()) {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(sel.tab == 0, onClick = { sel.tab = 0 },
                label = { Text(t("app_cleanup_visits") + if (vst.checked) " · ${vst.suggestions.size}" else "") })
            FilterChip(sel.tab == 1, onClick = { sel.tab = 1 }, label = { Text(t("app_cleanup_dupes") + " · ${pairs.size}") })
            FilterChip(sel.tab == 3, onClick = { sel.tab = 3 },
                label = { Text(t("app_cleanup_stops") + if (stopsState.checked) " · ${stops.size}" else "") })
            FilterChip(sel.tab == 4, onClick = { sel.tab = 4 }, label = { Text(t("app_cleanup_tracks") + " · ${trackIssues.size}") })
            FilterChip(sel.tab == 5, onClick = { sel.tab = 5 }, label = { Text(t("app_cleanup_tags") + " · ${tags.size}") })
            FilterChip(sel.tab == 2, onClick = { sel.tab = 2 }, label = { Text(t("app_cleanup_import") + " · ${folders.sumOf { it.points.size }}") })
        }
        undo?.let { u ->
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                shape = MaterialTheme.shapes.small) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(u.label.removePrefix("Чистка: "), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { places.undoCleanup() }) { Text(t("shared_string_undo")) }
                }
            }
        }
        HorizontalDivider()
        when (sel.tab) {
            0 -> VisitsPanel(places, map, s, visits, onSettings)
            1 -> DuplicatesTab(places, map, s, data, pairs, sel)
            2 -> ImportSortTab(places, map, data, folders, sel)
            3 -> StopsTab(places, map, s, data, stops, sel)
            4 -> TracksCleanupTab(places, map, s, data, trackIssues, sel)
            else -> TagsTab(places, map, tags)
        }
    }
}

/** Пары дублей своих точек: «старая» слева (не из импорта, раньше создана). */
private fun duplicatePairs(places: PlacesController, data: PlacesData, sel: CleanupSelection): List<DuplicatePair> {
    val own = data.points.filter { !it.deleted && data.group(it)?.from == null && !it.id.startsWith("s~") }
    fun isImport(p: Point) = data.roots.importGroups.has(data.group(p)?.name)
    return Duplicates.find(own, near = sel.dupRadius, distinct = places.distinctPairs())
        .map { pr ->
            val swap = (isImport(pr.a) && !isImport(pr.b)) ||
                (isImport(pr.a) == isImport(pr.b) && (pr.a.time ?: "9") > (pr.b.time ?: "9"))
            if (swap) pr.copy(a = pr.b, b = pr.a) else pr
        }
        .filter { !sel.dupOnlyImport || isImport(it.a) || isImport(it.b) }
}

@Composable
private fun DuplicatesTab(places: PlacesController, map: MapController, s: AppSettings, data: PlacesData, pairs: List<DuplicatePair>, sel: CleanupSelection) {
    val t = LocalStrings.current
    val focus = remember { FocusRequester() }
    val current = pairs.firstOrNull { it.key == sel.dupKey } ?: pairs.getOrNull(sel.dupIndex.coerceAtMost(pairs.size - 1).coerceAtLeast(0))
    LaunchedEffect(current?.key) {
        sel.dupShown = current?.let { it.a to it.b }
        sel.dupFocus = null
        current ?: return@LaunchedEffect
        sel.dupKey = current.key
        sel.dupIndex = pairs.indexOf(current)
        val (a, b) = current.a to current.b
        if (current.distance < 150) map.showPoint((a.lat + b.lat) / 2, (a.lon + b.lon) / 2, 17f)
        else map.showArea(minOf(a.lat, b.lat), minOf(a.lon, b.lon), maxOf(a.lat, b.lat), maxOf(a.lon, b.lon))
        runCatching { focus.requestFocus() }
    }
    fun done() { sel.dupKey = null; sel.dupGroup = null; sel.dupTags = "" }
    fun resultTags() = sel.dupTags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    fun mergeLeft(p: DuplicatePair) { val g = sel.dupGroup; val tg = resultTags(); done(); places.mergePoints(p.a.id, p.b.id, g, tg) }
    fun mergeRight(p: DuplicatePair) { val g = sel.dupGroup; val tg = resultTags(); done(); places.mergePoints(p.b.id, p.a.id, g, tg) }
    fun deleteOne(drop: Point, keep: Point) { val g = sel.dupGroup; val tg = resultTags(); done(); places.deletePointUndoable(drop.id, keep.id, g, tg) }
    fun distinct(p: DuplicatePair) { done(); places.markDistinct(p.a.id, p.b.id, "«${p.a.name}» и «${p.b.name}»") }

    Column(Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
        val p = current
        // в поле меток цифры — текст, а не «слить»
        if (e.type != KeyEventType.KeyDown || p == null || sel.dupTyping) return@onPreviewKeyEvent false
        when (e.key) {
            Key.One, Key.NumPad1 -> { mergeLeft(p); true }
            Key.Two, Key.NumPad2 -> { mergeRight(p); true }
            Key.Three, Key.NumPad3 -> { distinct(p); true }
            Key.DirectionDown -> { sel.dupKey = pairs.getOrNull(pairs.indexOf(p) + 1)?.key ?: p.key; true }
            Key.DirectionUp -> { sel.dupKey = pairs.getOrNull(pairs.indexOf(p) - 1)?.key ?: p.key; true }
            else -> false
        }
    }) {
        Text(t("app_cleanup_dupes_descr"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.Center) {
            Text(t("app_cleanup_radius"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.CenterVertically))
            for (r in listOf(25.0, 50.0, 100.0, 200.0)) {
                FilterChip(sel.dupRadius == r, onClick = { sel.dupRadius = r }, label = { Text(formatLength(t, r, s.units)) })
            }
            FilterChip(sel.dupOnlyImport, onClick = { sel.dupOnlyImport = !sel.dupOnlyImport }, label = { Text(t("app_cleanup_only_import")) })
        }
        if (pairs.isEmpty()) {
            Text(t("app_cleanup_dupes_none"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(20.dp))
            return@Column
        }
        LazyColumn(Modifier.weight(1f)) {
            items(pairs, key = { it.key }) { pr ->
                if (pr.key == current?.key) {
                    PairCard(pr, data, s, onShow = { p -> sel.dupFocus = p.id; map.showPoint(p.lat, p.lon, 17f); runCatching { focus.requestFocus() } }, onMergeLeft = { mergeLeft(pr) }, onMergeRight = { mergeRight(pr) }, onDistinct = { distinct(pr) },
                        onDeleteLeft = { deleteOne(pr.a, pr.b) }, onDeleteRight = { deleteOne(pr.b, pr.a) },
                        result = { DupResult(places, data, sel) })
                } else {
                    Row(Modifier.fillMaxWidth().clickable { sel.dupKey = pr.key }.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${pr.a.name.ifBlank { t("app_no_name") }}  ↔  ${pr.b.name.ifBlank { t("app_no_name") }}",
                                style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(t("app_cleanup_dist", formatLength(t, pr.distance, s.units), (pr.similarity * 100).toInt()),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

/** Выбранная пара: поля рядом и действия. */
@Composable
private fun PairCard(
    pr: DuplicatePair, data: PlacesData, s: AppSettings, onShow: (Point) -> Unit,
    onMergeLeft: () -> Unit, onMergeRight: () -> Unit, onDistinct: () -> Unit, onDeleteLeft: () -> Unit, onDeleteRight: () -> Unit,
    result: @Composable () -> Unit = {},
) {
    val t = LocalStrings.current
    val (a, b) = pr.a to pr.b
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp)) {
        Text(t("app_cleanup_dist", formatLength(t, pr.distance, s.units), (pr.similarity * 100).toInt()),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.padding(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PointTitle(a, data, Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            PointTitle(b, data, Modifier.weight(1f))
        }
        // по описанию не всегда понятно, о какой точке речь: подвести карту к каждой отдельно
        Row {
            TextButton(onClick = { onShow(a) }, modifier = Modifier.weight(1f)) { Text("⌖ " + t("app_cleanup_show_on_map")) }
            Spacer(Modifier.width(12.dp))
            TextButton(onClick = { onShow(b) }, modifier = Modifier.weight(1f)) { Text("⌖ " + t("app_cleanup_show_on_map")) }
        }
        fun rowOf(key: String, f: (Point) -> String?): Triple<String, String?, String?>? {
            val l = f(a)?.takeIf { it.isNotBlank() }; val r = f(b)?.takeIf { it.isNotBlank() }
            return if (l == null && r == null) null else Triple(t(key), l, r)
        }
        listOfNotNull(
            rowOf("app_cleanup_field_group") { data.group(it)?.name },
            rowOf("app_cleanup_field_status") { t.statusName(VisitRules.statusOf(it)) },
            rowOf("app_cleanup_field_descr") { it.description },
            rowOf("app_cleanup_field_address") { it.address },
            rowOf("app_cleanup_field_tags") { it.tags.joinToString(", ") },
            rowOf("app_cleanup_field_log") { p -> p.log.size.takeIf { it > 0 }?.toString() },
            rowOf("app_cleanup_field_photos") { p -> p.photos.size.takeIf { it > 0 }?.toString() },
            rowOf("app_cleanup_field_time") { p -> p.time?.let { dateOnly(t, it) } },
        ).forEach { (label, l, r) ->
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            Row {
                Text(l ?: "—", style = MaterialTheme.typography.bodySmall, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Text(r ?: "—", style = MaterialTheme.typography.bodySmall, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.padding(4.dp))
        result()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onMergeLeft) { Text("1 · " + t("app_cleanup_merge_left")) }
            FilledTonalButton(onClick = onMergeRight) { Text("2 · " + t("app_cleanup_merge_right")) }
            OutlinedButton(onClick = onDistinct) { Text("3 · " + t("app_cleanup_distinct")) }
        }
        Row {
            TextButton(onClick = onDeleteLeft, modifier = Modifier.weight(1f)) { Text("← " + t("app_cleanup_delete")) }
            TextButton(onClick = onDeleteRight, modifier = Modifier.weight(1f)) { Text(t("app_cleanup_delete") + " →") }
        }
    }
}

@Composable
private fun PointTitle(p: Point, data: PlacesData, modifier: Modifier) {
    val t = LocalStrings.current
    val g = data.group(p)
    val px = (22 * LocalDensity.current.density).toInt()
    val color = MarkerIcons.parseColor(p.color) ?: MarkerIcons.parseColor(g?.color) ?: MarkerIcons.DEFAULT_COLOR
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Image(MarkerIcons.bitmap(p.icon ?: g?.icon, color, p.shape, px), null)
        Spacer(Modifier.width(6.dp))
        Text(p.name.ifBlank { t("app_no_name") }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private fun dateOnly(t: Strings, iso: String): String = runCatching {
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(t.locale).format(Instant.parse(iso).atZone(ZoneId.systemDefault()))
}.getOrDefault(iso)

/** Итог разбора пары: в какую группу положить оставшуюся точку и какие метки ей добавить. */
@Composable
private fun DupResult(places: PlacesController, data: PlacesData, sel: CleanupSelection) {
    val t = LocalStrings.current
    var pick by remember { mutableStateOf(false) }
    var create by remember { mutableStateOf(false) }
    val live = data.groups.filter { !it.deleted && it.from == null }
    Text(t("app_cleanup_result"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(sel.dupGroup != null, onClick = { pick = true },
            label = { Text(t("app_cleanup_result_group", sel.dupGroup?.let { data.groupById[it]?.name }?.let { "«$it»" } ?: t("app_cleanup_result_keep_group")), maxLines = 1) })
        androidx.compose.material3.AssistChip(onClick = { create = true }, label = { Text(t("app_folder_new"), maxLines = 1) })
        if (sel.dupGroup != null) TextButton(onClick = { sel.dupGroup = null }) { Text(t("app_cleanup_result_keep_group").replaceFirstChar { it.uppercase() }) }
    }
    androidx.compose.material3.OutlinedTextField(sel.dupTags, { sel.dupTags = it }, singleLine = true,
        label = { Text(t("app_cleanup_result_tags")) }, supportingText = { Text(t("app_tags_hint")) },
        modifier = Modifier.fillMaxWidth().onFocusChanged { sel.dupTyping = it.isFocused })
    if (pick) ChoiceDialog(t("shared_string_group"), live.sortedBy { it.name.lowercase() }.map { Choice<String?>(it.id, it.name) }, sel.dupGroup,
        onDismiss = { pick = false }) { pick = false; sel.dupGroup = it }
    if (create) GroupDialog(null, "", data, places, onDismiss = { create = false }) { g -> create = false; sel.dupGroup = g.id }
}
