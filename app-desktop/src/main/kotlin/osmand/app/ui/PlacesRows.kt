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
 * глазок — видимость на карте, карандаш — правка.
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

/**
 * Заголовок папки или метки. [ids] — всё, что внутри (со вложенными), для галочки; [eye] null — видимости нет;
 * [actions] — редкие действия, показываются при наведении; [drop] — сюда сейчас бросят.
 */
@Composable
internal fun FolderHeader(
    title: String, count: String, open: Boolean, onToggle: () -> Unit, ids: Collection<String>, checked: Set<String>, onChecked: (Set<String>) -> Unit,
    depth: Int = 0, eye: Eye? = null, onEye: () -> Unit = {}, onEdit: (() -> Unit)? = null, drop: Boolean = false,
    actions: (@Composable () -> Unit)? = null, icon: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(Modifier.fillMaxWidth().background(if (drop) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
        .hoverable(interaction).clickable(onClick = onToggle).heightIn(min = 44.dp).padding(start = 4.dp + 16.dp * depth, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(if (open) Icons.Filled.ExpandMore else Icons.Filled.ChevronRight, null, Modifier.size(24.dp))
        if (ids.isEmpty()) Spacer(Modifier.width(32.dp))
        else TriStateCheckbox(checkState(ids, checked), onClick = { onChecked(toggleAll(ids, checked)) }, modifier = Modifier.size(32.dp))
        Spacer(Modifier.width(4.dp))
        icon()
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            color = if (eye == Eye.NONE) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        if (hovered) actions?.invoke()
        Text(count, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp))
        if (eye != null) EyeButton(eye, onEye)
        if (onEdit != null) RowButton(tr("app_folder_edit"), Icons.Filled.Edit, onClick = onEdit) else Spacer(Modifier.width(36.dp))
    }
}

/** Строка точки или трека; [visible] null — видимостью управляет папка; [flat] — список без папок. */
@Composable
internal fun PlaceRow(
    title: String, sub: String, checked: Boolean, onCheck: () -> Unit, focused: Boolean, onShow: () -> Unit, onEdit: () -> Unit,
    visible: Boolean? = null, onVisible: () -> Unit = {}, depth: Int = 0, flat: Boolean = false, icon: @Composable () -> Unit,
) {
    val ctrl = LocalWindowInfo.current.keyboardModifiers.let { if (osmand.app.AppPaths.isMac) it.isMetaPressed else it.isCtrlPressed }
    Row(Modifier.fillMaxWidth()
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
    }
}
