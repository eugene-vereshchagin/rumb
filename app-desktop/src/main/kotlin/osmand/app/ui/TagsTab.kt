package osmand.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.places.PlacesController
import osmand.app.places.PlacesData
import osmand.model.Point
import osmand.model.cleanup.NamePrefixes

/** Префиксы имён своих точек — кандидаты в метки, самые частые первыми. */
internal fun tagCandidates(places: PlacesController, data: PlacesData): List<Pair<String, List<Point>>> {
    val not = places.notTags()
    return NamePrefixes.candidates(data.points.filter { !it.id.startsWith("s~") && data.group(it)?.from == null })
        .filterKeys { it !in not }.toList().sortedByDescending { it.second.size }
}

/**
 * Метки из имён: «Карелия. Волома» → метка «Карелия» всем точкам с этим префиксом, одним
 * нажатием. Имя не меняется: в OsmAnd меток нет, там префикс и есть метка.
 */
@Composable
internal fun TagsTab(places: PlacesController, map: MapController, list: List<Pair<String, List<Point>>>) {
    val t = LocalStrings.current
    Column(Modifier.fillMaxSize()) {
        Text(t("app_cleanup_tags_descr"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        if (list.isEmpty()) {
            Text(t("app_cleanup_tr_none"), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(20.dp))
            return@Column
        }
        LazyColumn(Modifier.weight(1f)) {
            items(list, key = { it.first }) { (prefix, pts) ->
                Column(Modifier.fillMaxWidth().clickable {
                    map.showArea(pts.minOf { it.lat }, pts.minOf { it.lon }, pts.maxOf { it.lat }, pts.maxOf { it.lon })
                }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$prefix · ${pts.size}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        FilledTonalButton(onClick = {
                            places.savePointsUndoable(pts.map { it.copy(tags = it.tags + prefix) }, "Чистка: метка «$prefix» — ${pts.size} точкам")
                        }) { Text(t("app_cleanup_tags_add", prefix)) }
                        TextButton(onClick = { places.markNotTag(prefix) }) { Text(t("app_cleanup_tags_not")) }
                    }
                    Text(pts.take(5).joinToString(" · ") { it.name.removePrefix("$prefix. ") } + if (pts.size > 5) " …" else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider()
            }
        }
    }
}
