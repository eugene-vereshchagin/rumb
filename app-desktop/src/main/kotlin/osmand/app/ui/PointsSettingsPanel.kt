package osmand.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.model.PointStatus

/** «Точки и треки» в настройках: что показывать на карте, новая точка. */
@Composable
fun PointsSettingsPanel(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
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
        SwitchRow(t("app_show_tracks"), t("app_show_tracks_descr"), checked = s.showTracks) { v -> onChange { it.copy(showTracks = v) } }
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
        SectionTitle(t("app_new_point"))
        ChoiceRow(t("app_new_point_status"), PointStatus.entries.filter { it != PointStatus.ARCHIVED }.map { Choice(it, t.statusName(it)) },
            s.newPointStatus) { v -> onChange { it.copy(newPointStatus = v) } }
    }
}
