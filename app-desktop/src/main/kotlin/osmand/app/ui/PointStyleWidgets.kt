package osmand.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import osmand.app.i18n.tr
import osmand.app.places.MarkerIcons
import osmand.app.places.PlacesData
import osmand.app.places.Translit

/**
 * Цвет точки: «как у группы» (пусто), палитра OsmAnd и цвета, которые уже есть у точек.
 * [color] — «#rrggbb» или null.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorRow(title: String, color: String?, groupColor: String?, data: PlacesData, baseHint: String = "app_color_of_group", onSelect: (String?) -> Unit) {
    val current = MarkerIcons.parseColor(color)
    val palette = MarkerIcons.PALETTE.mapNotNull(MarkerIcons::parseColor)
    // свои цвета — по частоте, кроме совпадающих с палитрой
    val own = data.points.mapNotNull { MarkerIcons.parseColor(it.color)?.let { c -> c or 0xFF000000.toInt() } }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        .filter { it !in palette }.take(12)
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val groupArgb = MarkerIcons.parseColor(groupColor) ?: MarkerIcons.DEFAULT_COLOR
            Hint(tr(baseHint)) { Swatch(groupArgb, current == null, ofGroup = true) { onSelect(null) } }
            (palette + own).forEach { c ->
                Swatch(c, current != null && (current or 0xFF000000.toInt()) == c) { onSelect(MarkerIcons.formatColor(c)) }
            }
        }
    }
}

@Composable
internal fun Swatch(argb: Int, selected: Boolean, ofGroup: Boolean = false, onClick: () -> Unit) {
    val outline = MaterialTheme.colorScheme.outline
    Box(
        Modifier.size(28.dp).clip(CircleShape)
            .background(Color(argb), CircleShape)
            .then(if (ofGroup) Modifier.border(BorderStroke(3.dp, MaterialTheme.colorScheme.surface), CircleShape)
                .border(BorderStroke(1.dp, outline), CircleShape) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = if (isLight(argb)) Color.Black else Color.White)
    }
}

private fun isLight(argb: Int): Boolean {
    val r = (argb shr 16) and 255
    val g = (argb shr 8) and 255
    val b = argb and 255
    return r * 0.299 + g * 0.587 + b * 0.114 > 160
}

/** Выбор символа OsmAnd: сверху те, что уже есть у своих точек, ниже все, с поиском по имени. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun IconPickerDialog(
    current: String?, argb: Int, background: String?, data: PlacesData,
    onDismiss: () -> Unit, onSelect: (String) -> Unit,
) {
    TrackPopup()
    var query by remember { mutableStateOf("") }
    var hovered by remember { mutableStateOf<String?>(null) }
    val all = MarkerIcons.allIcons
    val used = remember(data.revision) {
        (data.points.mapNotNull { it.icon } + data.groups.mapNotNull { it.icon })
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
            .filter { it in all }.take(40)
    }
    val q = query.trim()
    val qk = Translit.key(q)
    val shown = if (q.isEmpty()) all else all.filter { Translit.matches(it.replace('_', ' '), q, qk) }
    val px = with(LocalDensity.current) { 34.dp.roundToPx() }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 640.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(tr("shared_string_icon")) },
        text = {
            Column {
                val focus = remember { FocusRequester() }
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    placeholder = { Text(tr("shared_string_search")) },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).focusRequester(focus),
                )
                LaunchedEffect(Unit) { focus.requestFocus() }
                if (all.isEmpty()) Text(tr("app_no_icons"), color = MaterialTheme.colorScheme.error)
                // постоянная высота: диалог не прыгает при поиске
                LazyVerticalGrid(GridCells.Adaptive(44.dp), Modifier.height(440.dp)) {
                    if (q.isEmpty() && used.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { GridTitle(tr("app_icons_used")) }
                        items(used, key = { "u-$it" }) { IconCell(it, it == current, argb, background, px, { hovered = it }) { onSelect(it) } }
                        item(span = { GridItemSpan(maxLineSpan) }) { GridTitle(tr("app_icons_all", all.size)) }
                    }
                    items(shown, key = { it }) { IconCell(it, it == current, argb, background, px, { hovered = it }) { onSelect(it) } }
                }
                Text(
                    (hovered ?: current ?: "").replace('_', ' '),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("shared_string_cancel")) } },
    )
}

@Composable
private fun GridTitle(text: String) = Text(
    text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
)

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun IconCell(name: String, selected: Boolean, argb: Int, background: String?, px: Int, onHover: () -> Unit, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
            .then(if (selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
            .onPointerEvent(PointerEventType.Enter) { onHover() }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(MarkerIcons.bitmap(name, argb, background, px), name)
    }
}
