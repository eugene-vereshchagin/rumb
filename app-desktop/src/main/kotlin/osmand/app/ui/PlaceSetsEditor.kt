package osmand.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.app.places.MarkerIcons
import osmand.app.search.HighlightTypes
import osmand.app.search.PlaceSets
import osmand.app.search.PoiPreset
import osmand.app.search.SearchService
import osmand.app.search.withPlaceSets
import osmand.app.search.withStandardPlaceSets

private val ALL_TYPES: List<String> by lazy { osmand.bridge.search.PoiFinder.allTypes() }

/** Наборы мест под их кнопками: порядок, правка, удаление, новый набор, вернуть начальные. */
@Composable
internal fun PlaceSetsEditor(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    var open by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<PoiPreset?>(null) }
    var adding by remember { mutableStateOf(false) }
    fun set(f: (List<PoiPreset>) -> List<PoiPreset>) = onChange { it.withPlaceSets(f(it.placeSets)) }
    TextButton(onClick = { open = !open }, modifier = Modifier.padding(start = 8.dp)) {
        Icon(Icons.Filled.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_place_sets_edit"))
    }
    if (open) {
        val sets = s.placeSets
        sets.forEachIndexed { i, p ->
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(Color(p.color), CircleShape))
                Spacer(Modifier.width(10.dp))
                Text(p.title(t), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { set { it.moved(i, -1) } }, enabled = i > 0) { Icon(Icons.Filled.ArrowUpward, null, Modifier.size(18.dp)) }
                IconButton(onClick = { set { it.moved(i, 1) } }, enabled = i < sets.lastIndex) { Icon(Icons.Filled.ArrowDownward, null, Modifier.size(18.dp)) }
                IconButton(onClick = { editing = p }) { Icon(Icons.Filled.Edit, t("shared_string_edit"), Modifier.size(18.dp)) }
                IconButton(onClick = { set { l -> l.filter { it.name != p.name } } }) { Icon(Icons.Filled.Close, t("shared_string_delete"), Modifier.size(18.dp)) }
            }
        }
        Row(Modifier.padding(start = 8.dp)) {
            TextButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_place_sets_new")) }
            if (s.ownPlaceSets != null) Hint(t("app_place_sets_standard_descr")) {
                TextButton(onClick = { onChange { it.withStandardPlaceSets() } }) { Icon(Icons.Filled.Restore, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_place_sets_standard")) }
            }
        }
    }
    if (adding) PlaceSetDialog(null, s.placeSets, onDismiss = { adding = false }) { p -> adding = false; set { it + p } }
    editing?.let { e -> PlaceSetDialog(e, s.placeSets, onDismiss = { editing = null }) { p -> editing = null; set { l -> l.map { if (it.name == p.name) p else it } } } }
}

/** Набор: название, цвет и типы мест; типы ищутся по названию, как в «Подсветить места». */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceSetDialog(old: PoiPreset?, all: List<PoiPreset>, onDismiss: () -> Unit, onSave: (PoiPreset) -> Unit) {
    val t = LocalStrings.current
    TrackPopup()
    val palette = remember(old) { (listOfNotNull(old?.color) + MarkerIcons.PALETTE.mapNotNull(MarkerIcons::parseColor)).distinct() }
    var name by remember { mutableStateOf(old?.title(t).orEmpty()) }
    var color by remember { mutableStateOf(old?.color ?: palette.firstOrNull { c -> all.none { it.color == c } } ?: palette[0]) }
    var types by remember { mutableStateOf(old?.subtypes ?: emptySet()) }
    var q by remember { mutableStateOf("") }
    val found = remember(q, t.tag) { HighlightTypes.search(q, t.tag, ALL_TYPES).map { it.id } }
    val clean = PlaceSets.clean(name)
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t(if (old == null) "app_place_sets_new" else "app_place_sets_one")) }, text = {
        Column(Modifier.width(420.dp).heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text(t("shared_string_name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (c in palette) Swatch(c, c == color) { color = c }
            }
            Text(t("app_place_sets_types"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (k in types) InputChip(true, onClick = { types = types - k }, label = { Text(SearchService.poiName(t.tag, k)) },
                    trailingIcon = { Icon(Icons.Filled.Close, t("shared_string_delete"), Modifier.size(16.dp)) })
            }
            OutlinedTextField(q, { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), leadingIcon = { Icon(Icons.Filled.Search, null) },
                placeholder = { Text(t("app_hl_find"), maxLines = 1, overflow = TextOverflow.Ellipsis) })
            if (q.trim().length >= 2) {
                if (found.isEmpty()) Text(t("app_nothing_found"), style = MaterialTheme.typography.bodySmall)
                else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (k in found) FilterChip(k in types, onClick = { types = if (k in types) types - k else types + k }, label = { Text(SearchService.poiName(t.tag, k)) })
                }
            }
        }
    }, confirmButton = {
        TextButton(enabled = clean.isNotEmpty() && types.isNotEmpty(), onClick = {
            // название начального набора не тронули — пусть и дальше переводится
            val key = old?.titleKey?.takeIf { clean == t(it) }
            onSave(PoiPreset(old?.name ?: PlaceSets.newId(all), key, color, types, if (key == null) clean else null))
        }) { Text(t("shared_string_save")) }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(t("shared_string_cancel")) } })
}
