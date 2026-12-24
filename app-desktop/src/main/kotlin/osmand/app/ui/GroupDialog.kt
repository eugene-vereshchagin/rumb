package osmand.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import osmand.app.i18n.LocalStrings
import osmand.app.places.MarkerIcons
import osmand.app.places.PlacesController
import osmand.app.places.PlacesData
import osmand.model.Group
import osmand.model.newId

/**
 * Новая папка (группа точек) или правка: имя, родительская папка (вложенность — «/» в имени,
 * как в OsmAnd), значок и цвет. Переименование папки переносит и вложенные (одним коммитом).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupDialog(group: Group?, parent: String?, data: PlacesData, places: PlacesController, onDismiss: () -> Unit, onSaved: (Group) -> Unit = {}) {
    val t = LocalStrings.current
    TrackPopup()
    val own = remember(data.revision) { data.allGroups.filter { !it.deleted && it.from == null } }
    var name by remember { mutableStateOf(group?.name?.substringAfterLast('/') ?: "") }
    var path by remember { mutableStateOf(group?.name?.substringBeforeLast('/', "") ?: parent.orEmpty()) }
    var icon by remember { mutableStateOf(group?.icon ?: "special_star") }
    var color by remember { mutableStateOf(group?.color ?: MarkerIcons.PALETTE.first()) }
    var showArchived by remember { mutableStateOf(group?.showArchived ?: false) }
    var pickIcon by remember { mutableStateOf(false) }
    var pickParent by remember { mutableStateOf(false) }
    val full = listOf(path, name.trim().replace("/", "-")).filter { it.isNotEmpty() }.joinToString("/")
    val taken = own.any { it.id != group?.id && it.name.equals(full, ignoreCase = true) }
    val argb = MarkerIcons.parseColor(color) ?: MarkerIcons.DEFAULT_COLOR
    val px = with(LocalDensity.current) { 36.dp.roundToPx() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t(if (group == null) "app_folder_new" else "app_folder_edit")) },
        text = {
            Column(Modifier.widthIn(min = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Hint(t("shared_string_icon")) {
                        androidx.compose.material3.IconButton(onClick = { pickIcon = true }) {
                            Image(MarkerIcons.bitmap(icon, argb, "circle", px), t("shared_string_icon"))
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(name, { name = it }, label = { Text(t("shared_string_name")) }, singleLine = true,
                        isError = taken, supportingText = if (taken) ({ Text(t("app_folder_exists")) }) else null,
                        modifier = Modifier.weight(1f))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("app_folder_parent"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { pickParent = true }) { Text(path.ifEmpty { t("app_root_folder") }, maxLines = 1) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    MarkerIcons.PALETTE.mapNotNull(MarkerIcons::parseColor).forEach { c ->
                        Swatch(c, (argb or 0xFF000000.toInt()) == c) { color = MarkerIcons.formatColor(c) }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t("app_folder_show_archived"), style = MaterialTheme.typography.bodyMedium)
                        Text(t("app_folder_show_archived_descr"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    androidx.compose.material3.Switch(showArchived, { showArchived = it })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && !taken, onClick = {
                val g = (group ?: Group(id = newId(), name = full)).copy(name = full, icon = icon, color = color, background = "circle", showArchived = showArchived)
                if (group == null) places.saveGroup(g, "Папка «$full»: новая")
                else {
                    // вложенные переезжают вместе с папкой
                    val old = group.name
                    val moved = if (old == full) emptyList()
                    else own.filter { it.name.startsWith("$old/") }.map { it.copy(name = full + it.name.removePrefix(old)) }
                    places.saveGroups(listOf(g) + moved, if (old == full) "Папка «$full»: правка" else "Папка «$old» → «$full»")
                }
                onSaved(g)
                onDismiss()
            }) { Text(t("shared_string_save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("shared_string_cancel")) } },
    )
    if (pickIcon) IconPickerDialog(icon, argb, "circle", data, onDismiss = { pickIcon = false }) { icon = it; pickIcon = false }
    if (pickParent) {
        // в саму себя и во вложенные — нельзя
        val paths = own.map { it.name }.flatMap { n -> n.split('/').runningReduce { a, b -> "$a/$b" } }.distinct()
            .filter { group == null || (it != group.name && !it.startsWith(group.name + "/")) }.sortedBy { it.lowercase() }
        ChoiceDialog(t("app_folder_parent"), listOf(Choice("", t("app_root_folder"))) + paths.map { Choice(it, it) }, path,
            onDismiss = { pickParent = false }) { path = it; pickParent = false }
    }
}
