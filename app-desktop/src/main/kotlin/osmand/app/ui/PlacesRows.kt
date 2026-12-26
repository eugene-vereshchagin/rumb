package osmand.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.i18n.tr

/*
 * Строки списков точек и треков — одни и те же части на одних местах:
 * галочка — отметить для общих действий, щелчок по строке — показать на карте,
 * глазок — видимость на карте, карандаш — правка, «⋮» и правая кнопка — остальные действия словами.
 */

/** Сколько из строк папки видно на карте. */
internal enum class Eye { ALL, SOME, NONE;
    companion object { fun of(shown: Int, all: Int) = when (shown) { 0 -> NONE; all -> ALL; else -> SOME } }
}

/** Галочка папки: отмечены все, часть или ни одной из [ids]. */
internal fun checkState(ids: Collection<String>, checked: Set<String>): ToggleableState {
    val n = ids.count { it in checked }
    return when { n == 0 -> ToggleableState.Off; n == ids.size -> ToggleableState.On; else -> ToggleableState.Indeterminate }
}

/** Отметить все [ids], а если отмечены все — снять. */
internal fun toggleAll(ids: Collection<String>, checked: Set<String>): Set<String> =
    if (checkState(ids, checked) == ToggleableState.On) checked - ids.toSet() else checked + ids

@Composable
private fun RowButton(label: String, icon: ImageVector, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: () -> Unit) = Hint(label) {
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) { Icon(icon, label, Modifier.size(20.dp), tint = tint) }
}

@Composable
private fun EyeButton(eye: Eye, onClick: () -> Unit) = RowButton(
    tr(if (eye == Eye.ALL) "app_eye_hide" else "shared_string_show_on_map"),
    if (eye == Eye.NONE) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
    if (eye == Eye.ALL) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, onClick)

/** Значок папки, куда ложатся новые планы или записи; [label] — подсказка. */
@Composable
internal fun TargetIcon(icon: ImageVector, label: String) = Hint(label) { Icon(icon, label, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary) }

/** Пункт меню строки. */
internal class RowAction(val label: String, val icon: ImageVector, val danger: Boolean = false, val run: () -> Unit)

/** Строка с меню: правая кнопка — у мыши, «⋮» при наведении ([content] получает «наведено» и саму кнопку). */
@Composable
private fun WithMenu(menu: (() -> List<RowAction>)?, content: @Composable (Modifier, @Composable () -> Unit) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var at by remember { mutableStateOf<Offset?>(null) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val has by rememberUpdatedState(menu != null)
    Box(Modifier.onSizeChanged { size = it }.pointerInput(Unit) {
        awaitPointerEventScope { while (true) {
            val e = awaitPointerEvent()
            if (has && e.type == PointerEventType.Press && e.buttons.isSecondaryPressed) { at = e.changes.first().position; e.changes.forEach { it.consume() } }
        } }
    }) {
        content(Modifier.hoverable(interaction)) {
            if (menu != null && (hovered || at != null)) RowButton(tr("app_more_actions"), Icons.Filled.MoreVert) { at = Offset(size.width.toFloat(), size.height.toFloat()) }
            else Spacer(Modifier.width(36.dp))
        }
        val p = at
        if (p != null && menu != null) Box(Modifier.offset { IntOffset(p.x.toInt(), p.y.toInt() - size.height) }.align(Alignment.BottomStart)) {
            DropdownMenu(true, onDismissRequest = { at = null }) {
                TrackPopup()
                for (a in menu()) {
                    val color = if (a.danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    DropdownMenuItem(text = { Text(a.label, color = color) }, leadingIcon = { Icon(a.icon, null, tint = color) }, onClick = { at = null; a.run() })
                }
            }
        }
    }
}

/**
 * Заголовок папки или метки. [ids] — всё, что внутри (со вложенными), для галочки; [eye] null — видимости нет;
 * [menu] — остальные действия, словами; [drop] — сюда сейчас бросят.
 */
@Composable
internal fun FolderHeader(
    title: String, count: String, open: Boolean, onToggle: () -> Unit, ids: Collection<String>, checked: Set<String>, onChecked: (Set<String>) -> Unit,
    depth: Int = 0, eye: Eye? = null, onEye: () -> Unit = {}, onEdit: (() -> Unit)? = null, drop: Boolean = false,
    menu: (() -> List<RowAction>)? = null, icon: @Composable () -> Unit,
) = WithMenu(menu) { hover, more ->
    Row(hover.fillMaxWidth().background(if (drop) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
        .clickable(onClick = onToggle).heightIn(min = 44.dp).padding(start = 4.dp + 16.dp * depth, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(if (open) Icons.Filled.ExpandMore else Icons.Filled.ChevronRight, null, Modifier.size(24.dp))
        if (ids.isEmpty()) Spacer(Modifier.width(32.dp))
        else TriStateCheckbox(checkState(ids, checked), onClick = { onChecked(toggleAll(ids, checked)) }, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(4.dp))
        icon()
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            color = if (eye == Eye.NONE) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        Text(count, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp))
        if (eye != null) EyeButton(eye, onEye)
        if (onEdit != null) RowButton(tr("app_folder_edit"), Icons.Filled.Edit, onClick = onEdit) else Spacer(Modifier.width(36.dp))
        more()
    }
}

/** Строка точки или трека; [visible] null — видимостью управляет папка; [flat] — список без папок. */
@Composable
internal fun PlaceRow(
    title: String, sub: String, checked: Boolean, onCheck: () -> Unit, focused: Boolean, onShow: () -> Unit, onEdit: () -> Unit,
    visible: Boolean? = null, onVisible: () -> Unit = {}, depth: Int = 0, flat: Boolean = false,
    menu: (() -> List<RowAction>)? = null, icon: @Composable () -> Unit,
) = WithMenu(menu) { hover, more ->
    val ctrl = LocalWindowInfo.current.keyboardModifiers.let { if (osmand.app.AppPaths.isMac) it.isMetaPressed else it.isCtrlPressed }
    Row(hover.fillMaxWidth()
        .background(when { checked -> MaterialTheme.colorScheme.secondaryContainer; focused -> MaterialTheme.colorScheme.surfaceContainerHighest; else -> Color.Transparent })
        .clickable { if (ctrl) onCheck() else onShow() }
        .heightIn(min = 44.dp).padding(start = if (flat) 4.dp else 28.dp + 16.dp * depth, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = { onCheck() }, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(4.dp))
        Box(Modifier.width(26.dp), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            if (sub.isNotEmpty()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (visible != null) EyeButton(if (visible) Eye.ALL else Eye.NONE, onVisible)
        RowButton(tr("shared_string_edit"), Icons.Filled.Edit, onClick = onEdit)
        more()
    }
}
