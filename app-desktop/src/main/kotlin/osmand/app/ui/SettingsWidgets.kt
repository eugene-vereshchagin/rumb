package osmand.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import osmand.app.i18n.tr

/** Сколько открыто меню и диалогов: пока они есть, Escape окна не закрывает панель. */
object OpenPopups {
    var count by mutableIntStateOf(0)
}

/** Вызывать внутри меню или диалога. */
@Composable
fun TrackPopup() {
    val name = androidx.compose.runtime.remember { osmand.app.diag.UiLog.caller() }
    DisposableEffect(Unit) {
        OpenPopups.count++
        osmand.app.diag.UiLog.popup(true, name)
        onDispose { OpenPopups.count--; osmand.app.diag.UiLog.popup(false, name) }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.anchored(text).padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
fun SectionDivider() = HorizontalDivider(Modifier.padding(top = 12.dp))

@Composable
private fun RowTexts(title: String, subtitle: String?, modifier: Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Строка с переключателем. */
@Composable
fun SwitchRow(title: String, subtitle: String? = null, checked: Boolean, indent: Dp = 0.dp, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().anchored(title).clickable { onChange(!checked) }.padding(start = 20.dp + indent, end = 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowTexts(title, subtitle, Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Строка с галочкой (для вложенных пунктов). */
@Composable
fun CheckRow(title: String, checked: Boolean, enabled: Boolean = true, indent: Dp = 0.dp, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }
            .padding(start = 12.dp + indent, end = 20.dp, top = 0.dp, bottom = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange, enabled = enabled)
        Text(
            title, style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Вариант выбора: значение, название, пояснение. */
data class Choice<T>(val value: T, val label: String, val description: String? = null, val keywords: String = "")

/**
 * Выбор одного значения. Вид — по числу и длине вариантов, чтобы не гонять по диалогам:
 * 2–3 коротких — сегменты в строке; до 16 — кнопки-чипы (пояснение выбранного под ними);
 * длинные списки — диалог (с поиском и в несколько колонок). Выпадающих меню нет.
 */
@Composable
fun <T> ChoiceRow(title: String, choices: List<Choice<T>>, selected: T, indent: Dp = 0.dp, onSelect: (T) -> Unit) {
    // сегменты в строке — только если подписи влезают целиком (панель ~420 dp)
    val short = when (choices.size) {
        2 -> choices.all { it.label.length <= 20 }
        3 -> choices.all { it.label.length <= 12 }
        else -> false
    }
    if (short) {
        SegmentedChoice(title, choices, selected, indent, onSelect)
        return
    }
    // до 16 вариантов — кнопками сразу, без меню (просьба автора: меньше щелчков и всплывающих
    // меню); пояснение выбранного — строкой под кнопками
    if (choices.size <= 16 && choices.all { it.label.length <= 28 }) {
        Column(Modifier.fillMaxWidth().anchored(title).padding(start = 20.dp + indent, end = 12.dp, top = 8.dp, bottom = 4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                choices.forEach { c ->
                    androidx.compose.material3.FilterChip(selected = c.value == selected, onClick = { onSelect(c.value) },
                        label = { Text(c.label, maxLines = 1) })
                }
            }
            choices.firstOrNull { it.value == selected }?.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    // длинный список — диалог (с поиском и в несколько колонок)
    var open by remember { mutableStateOf(false) }
    val current = choices.firstOrNull { it.value == selected }
    Row(
        Modifier.fillMaxWidth().anchored(title).clickable { open = true }.padding(start = 20.dp + indent, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                current?.label ?: selected.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) {
        ChoiceDialog(title, choices, selected, onDismiss = { open = false }) {
            open = false
            onSelect(it)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> SegmentedChoice(title: String, choices: List<Choice<T>>, selected: T, indent: Dp, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().anchored(title).padding(start = 20.dp + indent, end = 20.dp, top = 8.dp, bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            choices.forEachIndexed { i, c ->
                SegmentedButton(
                    selected = c.value == selected,
                    onClick = { onSelect(c.value) },
                    shape = SegmentedButtonDefaults.itemShape(i, choices.size),
                    label = { Text(c.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
        choices.firstOrNull { it.value == selected }?.description?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
fun <T> ChoiceDialog(title: String, choices: List<Choice<T>>, selected: T, onDismiss: () -> Unit, onSelect: (T) -> Unit) {
    TrackPopup()
    var query by remember { mutableStateOf("") }
    val withDescr = choices.any { !it.description.isNullOrBlank() }
    // Много коротких вариантов — в несколько колонок; длинный список — с поиском
    val columns = if (withDescr) 1 else if (choices.size > 24) 3 else if (choices.size > 10) 2 else 1
    val searchable = choices.size > 15
    val shown = if (query.isBlank()) choices else choices.filter { c ->
        val q = query.trim().lowercase()
        c.label.lowercase().contains(q) || c.description?.lowercase()?.contains(q) == true || c.keywords.lowercase().contains(q) || c.value.toString().lowercase() == q
    }
    val gridState = rememberLazyGridState()
    LaunchedEffect(Unit) {
        val i = choices.indexOfFirst { it.value == selected }
        if (i > columns * 3) gridState.scrollToItem(i - columns * 2)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = if (columns > 1) 820.dp else 600.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(title) },
        text = {
            Column {
                if (searchable) {
                    val focus = remember { FocusRequester() }
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        placeholder = { Text(tr("shared_string_search")) },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).focusRequester(focus),
                    )
                    LaunchedEffect(Unit) { focus.requestFocus() }
                }
                LazyVerticalGrid(GridCells.Fixed(columns), Modifier.heightIn(max = 560.dp), state = gridState) {
                    items(shown) { c ->
                        Row(
                            Modifier.fillMaxWidth()
                                .selectable(selected = c.value == selected, role = Role.RadioButton) { onSelect(c.value) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = c.value == selected, onClick = null, modifier = Modifier.padding(8.dp))
                            RowTexts(c.label, c.description, Modifier.padding(start = 4.dp, end = 8.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("shared_string_cancel")) } },
    )
}

/** Какие группы раскрыты: помнится, пока программа открыта. */
private val openGroups = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()

/** Раскрывающаяся группа настроек; [names] — названия строк внутри: если ищут одну из них, группа раскрыта. */
@Composable
fun ExpandableGroup(title: String, summary: String? = null, initiallyOpen: Boolean = false, names: List<String> = emptyList(), content: @Composable () -> Unit) {
    val anchor = LocalAnchor.current
    LaunchedEffect(anchor) { if (anchor != null && anchor in names) openGroups[title] = true }
    val open = openGroups[title] ?: initiallyOpen
    Row(
        Modifier.fillMaxWidth().anchored(title).clickable { openGroups[title] = !open }.padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            if (!summary.isNullOrBlank()) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
    }
    AnimatedVisibility(open) {
        Column { content() }
    }
}

/** Строка-ссылка на страницу, где это настраивается; [value] — что выбрано сейчас. */
@Composable
fun LinkRow(title: String, value: String? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 20.dp, end = 16.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RowTexts(title, value, Modifier.weight(1f))
        Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
