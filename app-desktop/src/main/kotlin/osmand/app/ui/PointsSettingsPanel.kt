package osmand.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.model.PointStatus
import osmand.model.visits.VisitConfig

/** «Мои точки»: что показывать на карте, новая точка, правила «Был тут?». */
@Composable
fun PointsSettingsPanel(s: AppSettings, groups: List<osmand.model.Group>, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    fun visits(f: (VisitConfig) -> VisitConfig) = onChange { it.copy(visits = f(it.visits)) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        SectionTitle(t("app_points_on_map"))
        SwitchRow(t("app_show_points"), checked = s.showPoints) { v -> onChange { it.copy(showPoints = v) } }
        if (s.showPoints) {
            SwitchRow(t("app_quick_my_names"), t("app_point_names_descr"), checked = s.pointNames) { v -> onChange { it.copy(pointNames = v) } }
            Text(t("app_show_statuses"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
            for (st in PointStatus.entries) SwitchRow(t.statusName(st), checked = st in s.pointStatuses, indent = 16.dp) { v ->
                onChange { it.copy(pointStatuses = if (v) it.pointStatuses + st else it.pointStatuses - st) }
            }
            ChoiceRow(t("app_point_size"), listOf(20, 26, 32, 40).map { Choice(it, "$it") }, s.pointSize) { v -> onChange { it.copy(pointSize = v) } }
            ChoiceRow(t("app_points_min_zoom"), listOf(0, 6, 8, 10, 12, 14).map { Choice(it, if (it == 0) t("app_always") else t("app_from_zoom", it)) },
                s.pointsMinZoom) { v -> onChange { it.copy(pointsMinZoom = v) } }
        }
        SectionDivider()
        SectionTitle(t("app_own_marks"))
        for (m in osmand.app.OwnMark.entries) SwitchRow(t(m.titleKey), t(m.descrKey), checked = m in s.ownMarks) { v ->
            onChange { it.copy(ownMarks = if (v) it.ownMarks + m else it.ownMarks - m) }
        }
        SectionDivider()
        SectionTitle(t("app_tip_title"))
        SwitchRow(t("app_tip_on"), t("app_tip_on_descr"), checked = s.pointTip) { v -> onChange { it.copy(pointTip = v) } }
        if (s.pointTip) {
            Text(t("app_tip_fields"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 20.dp, top = 8.dp))
            for (f in osmand.app.PointTipField.entries) CheckRow(t(f.titleKey), checked = f in s.pointTipFields, indent = 16.dp) { v ->
                onChange { it.copy(pointTipFields = if (v) it.pointTipFields + f else it.pointTipFields - f) }
            }
        }
        SectionDivider()
        SwitchRow(t("app_show_tracks"), t("app_show_tracks_descr"), checked = s.showTracks) { v -> onChange { it.copy(showTracks = v) } }

        SectionDivider()
        SectionTitle(t("app_new_point"))
        ChoiceRow(t("app_new_point_status"), PointStatus.entries.filter { it != PointStatus.ARCHIVED }.map { Choice(it, t.statusName(it)) },
            s.newPointStatus) { v -> onChange { it.copy(newPointStatus = v) } }

        SectionDivider()
        SectionTitle(t("app_visits"))
        Text(t("app_visits_rules_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp))
        val c = s.visits
        ChoiceRow(t("app_radius_small"), listOf(50.0, 75.0, 100.0, 150.0, 200.0).map { Choice(it, "%.0f %s".format(it, t("m"))) }, c.smallRadius) { v -> visits { it.copy(smallRadius = v) } }
        ChoiceRow(t("app_radius_normal"), listOf(75.0, 100.0, 150.0, 200.0, 300.0).map { Choice(it, "%.0f %s".format(it, t("m"))) }, c.normalRadius) { v -> visits { it.copy(normalRadius = v) } }
        ChoiceRow(t("app_radius_area"), listOf(200.0, 300.0, 400.0, 600.0, 1000.0).map { Choice(it, "%.0f %s".format(it, t("m"))) }, c.areaRadius) { v -> visits { it.copy(areaRadius = v) } }
        SwitchRow(t("app_promote_seen"), t("app_promote_seen_descr"), checked = c.promoteSeen) { v -> visits { it.copy(promoteSeen = v) } }
        ChoiceRow(t("app_stay_verified"), listOf(5, 10, 20, 30, 60).map { Choice(it, t("app_minutes", it)) }, c.stayVerifiedMin) { v -> visits { it.copy(stayVerifiedMin = v) } }
        ChoiceRow(t("app_stay_confident"), listOf(20, 30, 40, 60, 120).map { Choice(it, t("app_minutes", it)) }, c.stayConfidentMin) { v -> visits { it.copy(stayConfidentMin = v) } }
        ChoiceRow(t("app_close_fraction"), listOf(0.25, 0.5, 0.75, 1.0).map { Choice(it, "%.0f %%".format(it * 100)) }, c.closeFraction) { v -> visits { it.copy(closeFraction = v) } }
        SwitchRow(t("app_log_others"), t("app_log_others_descr"), checked = c.logOthers) { v -> visits { it.copy(logOthers = v) } }
        // группы, где визит — сразу «проверено» (стоянки, ночёвки: мимо них не проезжают)
        Text(t("app_verify_groups"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp))
        Text(t("app_verify_groups_descr"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp))
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
            groups.sortedBy { it.name.lowercase() }.forEach { g ->
                val on = g.id in c.verifyGroups
                androidx.compose.material3.FilterChip(on, onClick = { visits { it.copy(verifyGroups = if (on) it.verifyGroups - g.id else it.verifyGroups + g.id) } },
                    label = { Text(g.name) })
            }
        }
        if (c.copy(verifyGroups = emptySet()) != VisitConfig()) TextButton(onClick = { visits { VisitConfig(verifyGroups = it.verifyGroups) } }, modifier = Modifier.padding(start = 12.dp)) {
            Text(t("reset_to_default"))
        }
        Text(t("app_visits_rules_recheck"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
    }
}
