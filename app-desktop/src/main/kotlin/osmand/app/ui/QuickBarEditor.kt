package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings

/** Переставить элемент списка на [d] позиций (−1 вверх, +1 вниз). */
internal fun <T> List<T>.moved(i: Int, d: Int): List<T> {
    val j = i + d
    if (j !in indices) return this
    return toMutableList().also { val x = it.removeAt(i); it.add(j, x) }
}

/**
 * Редактор панели кнопок на карте: порядок, удаление; кнопку можно убрать в группу, у группы —
 * название, значок, свои кнопки. Внизу — добавить кнопку или группу.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickBarEditor(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val items = s.quickBar
    fun set(f: (List<QuickItem>) -> List<QuickItem>) = onChange { it.copy(quickBar = f(it.quickBar)) }
    fun setGroup(i: Int, f: (QuickGroup) -> QuickGroup) = set { l -> l.mapIndexed { k, x -> if (k == i && x is QuickGroup) f(x) else x } }

    Text(t("app_qb_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
    val groups = items.withIndex().filter { it.value is QuickGroup }
    items.forEachIndexed { i, item ->
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                when (item) {
                    is QuickButton -> QuickActionIcon(item.action, 20.dp)
                    is QuickGroup -> Icon(groupIcon(item.icon), null, Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(when (item) { is QuickButton -> item.action.label(t); is QuickGroup -> item.title(t) + " · " + t("app_qb_group_n", item.actions.size) },
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            // кнопку — в группу (если группы есть)
            if (item is QuickButton && groups.isNotEmpty()) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    Hint(t("app_qb_to_group")) { IconButton(onClick = { menu = true }) { Icon(Icons.Filled.DriveFileMove, null, Modifier.size(18.dp)) } }
                    androidx.compose.material3.DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        for ((gi, g) in groups) androidx.compose.material3.DropdownMenuItem(text = { Text((g as QuickGroup).title(t)) }, onClick = {
                            menu = false
                            set { l -> l.mapIndexed { k, x -> if (k == gi && x is QuickGroup && item.action !in x.actions) x.copy(actions = x.actions + item.action) else x }
                                .filterIndexed { k, _ -> k != i } }
                        })
                    }
                }
            }
            IconButton(onClick = { set { it.moved(i, -1) } }, enabled = i > 0) { Icon(Icons.Filled.ArrowUpward, null, Modifier.size(18.dp)) }
            IconButton(onClick = { set { it.moved(i, 1) } }, enabled = i < items.lastIndex) { Icon(Icons.Filled.ArrowDownward, null, Modifier.size(18.dp)) }
            IconButton(onClick = { set { l -> l.filterIndexed { k, _ -> k != i } } }) { Icon(Icons.Filled.Close, t("shared_string_delete"), Modifier.size(18.dp)) }
        }
        if (item is QuickGroup) GroupEditor(item, s.placeSets, onChange = { f -> setGroup(i, f) })
    }
    if (items.isEmpty()) Text(t("app_qb_empty"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))

    // добавить кнопку первого уровня
    var adding by remember { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { adding = !adding }) {
            Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_qb_add_button"))
        }
        OutlinedButton(onClick = { set { it + QuickGroup(t("app_qb_group") + " ${it.count { x -> x is QuickGroup } + 1}", "folder", emptyList()) } }) {
            Icon(Icons.Filled.CreateNewFolder, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_qb_add_group"))
        }
    }
    if (adding) {
        val onBar = items.filterIsInstance<QuickButton>().map { it.action }.toSet()
        ActionChips(QuickAction.all(s.placeSets).filter { it !in onBar }) { a -> set { it + QuickButton(a) } }
    }
    TextButton(onClick = { set { QuickBarCodec.DEFAULT } }, modifier = Modifier.padding(start = 8.dp)) {
        Icon(Icons.Filled.Restore, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_qb_reset"))
    }
}

/** Группа в редакторе: название, значок, её кнопки (порядок, удаление), добавить кнопку. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupEditor(g: QuickGroup, sets: List<osmand.app.search.PoiPreset>, onChange: ((QuickGroup) -> QuickGroup) -> Unit) {
    val t = LocalStrings.current
    Surface(Modifier.fillMaxWidth().padding(start = 40.dp, end = 12.dp, bottom = 6.dp), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            var name by remember(g.name) { mutableStateOf(g.title(t)) }
            OutlinedTextField(name, { name = it; onChange { x -> x.copy(name = it) } }, singleLine = true,
                label = { Text(t("shared_string_name")) }, modifier = Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for ((id, icon) in GROUP_ICONS) FilledIconToggleButton(checked = g.icon == id, onCheckedChange = { onChange { x -> x.copy(icon = id) } },
                    modifier = Modifier.size(36.dp)) { Icon(icon, id, Modifier.size(20.dp)) }
            }
            g.actions.forEachIndexed { k, a ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { QuickActionIcon(a, 18.dp) }
                    Spacer(Modifier.width(8.dp))
                    Text(a.label(t), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = { onChange { x -> x.copy(actions = x.actions.moved(k, -1)) } }, enabled = k > 0, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.ArrowUpward, null, Modifier.size(16.dp))
                    }
                    IconButton(onClick = { onChange { x -> x.copy(actions = x.actions.moved(k, 1)) } }, enabled = k < g.actions.lastIndex, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.ArrowDownward, null, Modifier.size(16.dp))
                    }
                    IconButton(onClick = { onChange { x -> x.copy(actions = x.actions - a) } }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Close, t("shared_string_delete"), Modifier.size(16.dp))
                    }
                }
            }
            var adding by remember { mutableStateOf(false) }
            TextButton(onClick = { adding = !adding }) { Icon(Icons.Filled.Add, null, Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(t("app_qb_add_to_group")) }
            if (adding) ActionChips(QuickAction.all(sets).filter { it !in g.actions }) { a -> onChange { x -> x.copy(actions = x.actions + a) } }
        }
    }
}

/** Все действия кнопками-чипами, по разделам. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionChips(list: List<QuickAction>, onPick: (QuickAction) -> Unit) {
    val t = LocalStrings.current
    val sections = listOf(
        "app_quick_show" to list.filter { it is QuickAction.Toggle && !it.q.trail },
        "app_quick_trails" to list.filter { it is QuickAction.Toggle && it.q.trail },
        "app_poi_layer_title" to list.filterIsInstance<QuickAction.Poi>(),
        "app_quick_look" to list.filter { it is QuickAction.Look || it is QuickAction.Day },
    )
    Column(Modifier.padding(horizontal = 16.dp)) {
        for ((key, acts) in sections) if (acts.isNotEmpty()) {
            Text(t(key), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (a in acts) AssistChip(onClick = { onPick(a) }, label = { Text(a.label(t)) }, leadingIcon = { QuickActionIcon(a, 16.dp) })
            }
        }
    }
}
