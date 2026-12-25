package osmand.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.places.MarkerIcons
import osmand.app.places.PlacesController
import osmand.model.PointStatus
import osmand.model.visits.Suggestion
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Что выбрано в «Был тут?»: галочки (ключ «точка|трек») и показанное на карте. */
class VisitsSelection {
    /** Явно поставленные или снятые галочки; без записи — как предложено (уверенные отмечены). */
    val marks = mutableStateMapOf<String, Boolean>()
    var shown by mutableStateOf<Suggestion?>(null)
    /** Показывать: null — всё, true — только смену статуса, false — только журнал. */
    var statusOnly by mutableStateOf<Boolean?>(null)
    /** Вместо предложений — правила. */
    var rulesOpen by mutableStateOf(false)

    fun checked(s: Suggestion) = marks[s.key] ?: s.confident
}

/**
 * Предложения «был тут» (этап 6): трек прошёл рядом с точкой — повысить статус и записать
 * визит в журнал. Само ничего не меняется: галочки, «Применить», «Отклонить», отмена.
 */
@Composable
fun VisitsPanel(places: PlacesController, map: MapController, s: AppSettings, sel: VisitsSelection, onSettings: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val st by places.visits.collectAsState()
    val data by places.data.collectAsState()
    val tracks = remember(data.revision) { data.tracks.associateBy { it.id } }
    val points = remember(data.revision) { data.points.associateBy { it.id } }

    Column(Modifier.fillMaxSize()) {
        Text(t("app_visits_descr"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp))
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { sel.rulesOpen = false; places.checkVisits() }, enabled = !st.running) {
                Text(t(if (st.checked) "app_visits_recheck" else "app_visits_check"))
            }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = { sel.rulesOpen = !sel.rulesOpen }) { Text(t(if (sel.rulesOpen) "app_visits_rules_close" else "app_visits_rules")) }
            Spacer(Modifier.width(12.dp))
            if (st.running) Text(t("app_visits_progress", st.done, st.total), style = MaterialTheme.typography.bodySmall)
        }
        if (st.running) LinearProgressIndicator(progress = { if (st.total == 0) 0f else st.done / st.total.toFloat() },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))

        if (sel.rulesOpen) {
            VisitRules(s, data.groups.filter { !it.deleted && it.from == null }, onSettings)
            return@Column
        }

        st.undo?.let { u ->
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                shape = MaterialTheme.shapes.small) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(t("app_visits_applied", u.count), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { places.undoVisits("Был тут: отмена (${u.count})") }) { Text(t("shared_string_undo")) }
                }
            }
        }

        if (!st.checked || st.running) return@Column
        val all = st.suggestions
        if (all.isEmpty()) {
            Text(t("app_visits_none"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(20.dp))
            return@Column
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(sel.statusOnly == true, onClick = { sel.statusOnly = if (sel.statusOnly == true) null else true },
                label = { Text(t("app_visits_status_changes") + " · " + all.count { it.to != null }) })
            FilterChip(sel.statusOnly == false, onClick = { sel.statusOnly = if (sel.statusOnly == false) null else false },
                label = { Text(t("app_visits_journal_only") + " · " + all.count { it.to == null }) })
        }
        val shown = all.filter { sel.statusOnly == null || (it.to != null) == sel.statusOnly }
        // по трекам, новые сверху
        val byTrack = shown.groupBy { it.trackId }.toList()
            .sortedByDescending { (id, _) -> tracks[id]?.stats?.start ?: "" }
        val checkedList = shown.filter { sel.checked(it) }
        // порядок строк на экране: после кнопки в строке карта переходит к следующей неразобранной
        val order = byTrack.flatMap { it.second }
        fun showNext(done: List<Suggestion>) {
            val keys = done.map { it.key }.toSet()
            val cur = sel.shown
            if (cur != null && cur.key !in keys) return
            val from = cur?.let { c -> order.indexOfFirst { it.key == c.key } } ?: order.indexOfFirst { it.key in keys }
            val next = (order.drop(from + 1) + order.take(from.coerceAtLeast(0))).firstOrNull { it.key !in keys }
            sel.shown = next
            next?.let { n -> points[n.pointId]?.let { p -> map.showPoint(p.lat, p.lon, 14f) } }
        }
        fun accept(list: List<Suggestion>, message: String, choose: (Suggestion) -> PointStatus? = { it.to }) {
            showNext(list)
            places.applyVisits(list, message, { sg -> logText(t, sg, s) }, choose)
            list.forEach { sel.marks.remove(it.key) }
        }
        fun reject(list: List<Suggestion>, message: String) {
            showNext(list)
            places.rejectVisits(list, message)
            list.forEach { sel.marks.remove(it.key) }
        }

        LazyColumn(Modifier.weight(1f)) {
            byTrack.forEach { (trackId, list) ->
                item(key = "t:$trackId") {
                    val tr = tracks[trackId]
                    val n = list.count { sel.checked(it) }
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(start = 4.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        TriStateCheckbox(
                            when (n) { 0 -> ToggleableState.Off; list.size -> ToggleableState.On; else -> ToggleableState.Indeterminate },
                            onClick = { val v = n != list.size; list.forEach { sel.marks[it.key] = v } },
                        )
                        Icon(Icons.Filled.Route, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            Text(tr?.name ?: trackId, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            tr?.stats?.start?.let { d -> Text(dateOf(t, d), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                        Hint(t("app_visits_accept_track")) {
                            IconButton(onClick = { accept(list, "Был тут: всё по треку «${tr?.name}» (${list.size})") }) {
                                Icon(Icons.Filled.DoneAll, t("app_visits_accept_track"), tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Hint(t("app_visits_reject_track")) {
                            IconButton(onClick = { reject(list, "Был тут: отклонено по треку «${tr?.name}» (${list.size})") }) {
                                Icon(Icons.Filled.Close, t("app_visits_reject_track"))
                            }
                        }
                    }
                }
                items(list, key = { it.key }) { sg ->
                    val p = points[sg.pointId] ?: return@items
                    SuggestionRow(sg, p, data.group(p), s, selected = sel.shown == sg, checked = sel.checked(sg),
                        onCheck = { sel.marks[sg.key] = it },
                        onShow = { sel.shown = sg; map.showPoint(p.lat, p.lon, 14f) },
                        onChoose = { st -> accept(listOf(sg), "Был тут: «${p.name}»" + (st?.let { " → ${it.name}" } ?: ", журнал")) { st } },
                        onReject = { reject(listOf(sg), "Был тут: отклонено «${p.name}»") })
                }
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {
                val list = checkedList
                accept(list, "Был тут: ${list.size} по ${list.map { it.trackId }.distinct().size} трекам")
            }, enabled = checkedList.isNotEmpty()) { Text(t("app_visits_apply", checkedList.size)) }
            OutlinedButton(onClick = {
                val list = checkedList
                reject(list, "Был тут: отклонено ${list.size}")
            }, enabled = checkedList.isNotEmpty()) { Text(t("app_visits_reject")) }
        }
    }
}

@Composable
private fun SuggestionRow(
    sg: Suggestion, p: osmand.model.Point, g: osmand.model.Group?, s: AppSettings, selected: Boolean, checked: Boolean,
    onCheck: (Boolean) -> Unit, onShow: () -> Unit, onChoose: (PointStatus?) -> Unit, onReject: () -> Unit,
) {
    val t = LocalStrings.current
    val px = (22 * LocalDensity.current.density).toInt()
    val color = MarkerIcons.parseColor(p.color) ?: MarkerIcons.parseColor(g?.color) ?: MarkerIcons.DEFAULT_COLOR
    val icon = p.icon ?: g?.icon
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest
    Row(Modifier.fillMaxWidth().background(bg).clickable(onClick = onShow).padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = onCheck)
        // было → станет: значок точки с формой статуса, как на карте
        Image(MarkerIcons.bitmap(icon, color, sg.from.osmandBackground ?: "circle", px), t.statusName(sg.from))
        sg.to?.let { to ->
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Image(MarkerIcons.bitmap(icon, color, to.osmandBackground ?: "circle", px), t.statusName(to))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(p.name.ifBlank { t("app_no_name") }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (sg.to != null) FontWeight.Medium else null)
            Text(basis(t, sg, s), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        // выбор одним нажатием: «был» (выше нынешнего) или только журнал; предложенное — подсвечено
        val rankFrom = rankOf(sg.from)
        if (rankFrom >= 0) for (st in listOf(PointStatus.VERIFIED)) {
            if (rankOf(st) <= rankFrom) continue
            val suggested = sg.to == st
            Hint(t.statusName(st)) {
                IconButton(onClick = { onChoose(st) }, modifier = Modifier.size(36.dp)
                    .then(if (suggested) Modifier.background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small) else Modifier)) {
                    Image(MarkerIcons.bitmap(icon, color, st.osmandBackground ?: "circle", (18 * LocalDensity.current.density).toInt()), t.statusName(st))
                }
            }
        }
        Hint(t("app_visits_log_only_btn")) {
            IconButton(onClick = { onChoose(null) }, modifier = Modifier.size(36.dp)
                .then(if (sg.to == null) Modifier.background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small) else Modifier)) {
                Icon(Icons.Filled.Check, t("app_visits_log_only_btn"), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        Hint(t("app_visits_reject")) {
            IconButton(onClick = onReject) { Icon(Icons.Filled.Close, t("app_visits_reject"), Modifier.size(18.dp)) }
        }
    }
}

/** На основании чего: расстояние, сколько пробыл, когда. */
private fun basis(t: Strings, sg: Suggestion, s: AppSettings): String = listOfNotNull(
    sg.to?.let { t.statusName(sg.from) + " → " + t.statusName(it) } ?: t("app_visits_log_only"),
    t("app_visits_near", formatLength(t, sg.stats.minDistance, s.units)),
    sg.stats.stayMillis?.takeIf { it >= 60_000 }?.let { t("app_visits_stay", stayOf(t, it)) },
    sg.stats.nearTime?.let { timeStamp(t, it) },
).joinToString(" · ")

/** Текст записи в журнал точки. */
fun logText(t: Strings, sg: Suggestion, s: AppSettings): String {
    val near = formatLength(t, sg.stats.minDistance, s.units)
    val stay = sg.stats.stayMillis?.takeIf { it >= 60_000 }
    return if (stay != null) t("app_visits_log_stay", near, stayOf(t, stay)) else t("app_visits_log", near)
}

private fun stayOf(t: Strings, ms: Long): String {
    val min = ms / 60_000
    return if (min >= 60) t("app_dur_h_min", min / 60, min % 60) else t("app_dur_min", min)
}

private fun timeStamp(t: Strings, ms: Long): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(t.locale)
        .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

private fun dateOf(t: Strings, iso: String): String = runCatching {
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(t.locale).format(Instant.parse(iso).atZone(ZoneId.systemDefault()))
}.getOrDefault(iso)

private fun rankOf(st: PointStatus) = when (st) {
    PointStatus.PLANNED -> 0
    PointStatus.VERIFIED -> 2
    else -> -1
}
