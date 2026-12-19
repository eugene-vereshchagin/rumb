package osmand.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.CompassMode
import osmand.app.WidgetKind
import osmand.app.WidgetPanel
import osmand.app.ScreenElement
import androidx.compose.material3.Switch
import androidx.compose.ui.draw.scale
import osmand.app.WidgetSlot
import osmand.app.i18n.LocalStrings

/** «Настроить экран», как в OsmAnd: виджеты по панелям, прозрачность, кнопки и линейка. */
@Composable
fun ConfigureScreenPanel(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    fun setWidgets(f: (List<WidgetSlot>) -> List<WidgetSlot>) = onChange { it.copy(widgets = f(it.widgets)) }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        fun toggle(e: ScreenElement, on: Boolean) = onChange { it.copy(hidden = if (on) it.hidden - e else it.hidden + e) }
        SectionTitle(t("shared_string_widgets"))
        for (panel in listOf(WidgetPanel.TOP, WidgetPanel.LEFT, WidgetPanel.RIGHT, WidgetPanel.BOTTOM)) {
            val inPanel = s.widgets.filter { it.panel == panel }
            val el = ScreenElement.panel(panel)
            // панель отключается целиком, её виджеты остаются на месте до включения
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t(panel.titleKey) + if (inPanel.isEmpty()) "" else " · ${inPanel.size}", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Switch(checked = s.shows(el), onCheckedChange = { toggle(el, it) }, modifier = Modifier.scale(0.8f))
            }
            if (!s.shows(el)) continue
            inPanel.forEachIndexed { i, slot ->
                EnabledWidgetRow(
                    slot, first = i == 0, last = i == inPanel.lastIndex,
                    onMove = { d -> setWidgets { moveWithinPanel(it, slot, d) } },
                    onSwapPanel = { p -> setWidgets { list -> list.map { if (it.kind == slot.kind) it.copy(panel = p) else it } } },
                    onRemove = { setWidgets { list -> list.filter { it.kind != slot.kind } } },
                )
            }
        }
        val off = WidgetKind.entries.filter { k -> s.widgets.none { it.kind == k } }
        if (off.any { !it.developer }) {
            Text(tr0("app_add_widget"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 2.dp))
            off.filter { !it.developer }.forEach { k -> AddWidgetRow(k) { setWidgets { it + WidgetSlot(k, k.panels.first()) } } }
        }
        if (off.any { it.developer }) {
            ExpandableGroup(t("developer_widgets")) {
                off.filter { it.developer }.forEach { k -> AddWidgetRow(k) { setWidgets { it + WidgetSlot(k, k.panels.first()) } } }
            }
        }
        SwitchRow(t("map_widget_transparent"), checked = s.transparentWidgets) { v -> onChange { it.copy(transparentWidgets = v) } }

        SectionDivider()
        SectionTitle(t("app_qb_title"))
        QuickBarEditor(s, onChange)

        SectionDivider()
        SectionTitle(t("help_article_widgets_map_buttons_name"))
        ChoiceRow(
            t("map_widget_compass"),
            listOf(
                Choice(CompassMode.ALWAYS, t("compass_always_visible")),
                Choice(CompassMode.ROTATED, t("compass_visible_if_map_rotated"), t("compass_visible_if_map_rotated_desc")),
                Choice(CompassMode.HIDDEN, t("compass_always_hidden")),
            ),
            s.compass,
        ) { v -> onChange { it.copy(compass = v) } }
        SwitchRow(t("show_zoom_buttons_navigation"), checked = s.zoomButtons) { v -> onChange { it.copy(zoomButtons = v) } }
        SwitchRow(t("app_scale_bar"), checked = s.scaleBar) { v -> onChange { it.copy(scaleBar = v) } }
        SwitchRow(t("app_center_mark"), t("app_center_mark_descr"), checked = s.centerMark) { v -> onChange { it.copy(centerMark = v) } }
        for (e in listOf(ScreenElement.MENU, ScreenElement.PROFILE, ScreenElement.SEARCH, ScreenElement.QUICK, ScreenElement.QUICK_BAR, ScreenElement.ROUTE, ScreenElement.MEASURE, ScreenElement.RECORD, ScreenElement.MODE_3D, ScreenElement.MY_LOCATION)) {
            SwitchRow(t(e.titleKey), e.descrKey?.let { t(it) }, checked = s.shows(e)) { v -> toggle(e, v) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun tr0(key: String) = LocalStrings.current(key)

/** Сдвинуть виджет на [d] позиций среди виджетов той же панели (в общем списке порядок сохраняется). */
private fun moveWithinPanel(list: List<WidgetSlot>, slot: WidgetSlot, d: Int): List<WidgetSlot> {
    val same = list.filter { it.panel == slot.panel }
    val i = same.indexOf(slot)
    val j = i + d
    if (i < 0 || j !in same.indices) return list
    val other = same[j]
    return list.map { if (it == slot) other else if (it == other) slot else it }
}

@Composable
private fun EnabledWidgetRow(
    slot: WidgetSlot, first: Boolean, last: Boolean,
    onMove: (Int) -> Unit, onSwapPanel: (WidgetPanel) -> Unit, onRemove: () -> Unit,
) {
    val t = LocalStrings.current
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t(slot.kind.titleKey), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        IconButton(onClick = { onMove(-1) }, enabled = !first) { Icon(Icons.Filled.ArrowUpward, null) }
        IconButton(onClick = { onMove(1) }, enabled = !last) { Icon(Icons.Filled.ArrowDownward, null) }
        val other = slot.kind.panels.firstOrNull { it != slot.panel }
        if (other != null) {
            Hint(t(other.titleKey)) {
                IconButton(onClick = { onSwapPanel(other) }) {
                    Icon(if (other == WidgetPanel.LEFT || other == WidgetPanel.RIGHT) Icons.Filled.SwapHoriz else Icons.Filled.SwapVert, t(other.titleKey))
                }
            }
        }
        Hint(t("shared_string_hide")) { IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, t("shared_string_hide")) } }
    }
}

@Composable
private fun AddWidgetRow(k: WidgetKind, onAdd: () -> Unit) {
    val t = LocalStrings.current
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(t(k.titleKey), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            k.descrKey?.let {
                Text(t(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = onAdd) { Icon(Icons.Filled.Add, t("shared_string_add"), tint = MaterialTheme.colorScheme.primary) }
    }
}
