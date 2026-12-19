package osmand.app.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Signpost
import androidx.compose.material.icons.filled.MarkunreadMailbox
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import osmand.app.AppSettings
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.search.SearchService
import osmand.bridge.search.Found
import osmand.bridge.search.FoundKind
import osmand.model.gpx.GpxReader
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/** Что выбрано в поиске: строка запроса и найденное место, показанное на карте. */
class SearchSelection {
    var text by mutableStateOf(TextFieldValue(""))
    var selected by mutableStateOf<Found?>(null)

    fun setQuery(q: String) {
        text = TextFieldValue(q, TextRange(q.length))
        selected = null
    }
}

/** Частые категории для пустого запроса (ключи типов мест OsmAnd). */
private val POPULAR = listOf(
    "cafe", "restaurant", "fast_food", "supermarket", "fuel", "pharmacy", "atm", "hotel",
    "parking", "toilets", "drinking_water", "viewpoint", "camp_site", "hospital",
)

/** Поиск по картам, как в OsmAnd: адрес, место, категория, координаты. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchPanel(
    service: SearchService,
    sel: SearchSelection,
    map: MapController,
    s: AppSettings,
    maps: List<java.io.File>,
    onAddPoint: (Found) -> Unit,
) {
    val t = LocalStrings.current
    val res by service.results.collectAsState()
    val camera by map.camera.collectAsState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val query = sel.text.text
    // язык названий — как у подписей карты (пусто — местные), категории — на языке интерфейса
    val lang = s.labels.locale.ifEmpty { t.tag }
    LaunchedEffect(query, maps, lang, s.labels.transliterate) {
        if (query.isBlank()) { service.query("", 0.0, 0.0, maps, lang, false); return@LaunchedEffect }
        delay(250)
        val c = map.camera.value
        service.query(query, c.lat, c.lon, maps, lang, s.labels.transliterate, t.tag)
    }
    val list = rememberLazyListState()
    LaunchedEffect(res.items) { list.scrollToItem(0) }
    var history by remember { mutableStateOf(service.history.items) }

    fun choose(f: Found) {
        if (f.kind == FoundKind.POI_TYPE) {
            sel.setQuery(f.completion ?: f.name)
            return
        }
        sel.selected = f
        service.history.add(f); history = service.history.items
        map.showPoint(f.lat, f.lon, minZoom = f.zoom.toFloat().coerceIn(10f, 17f))
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = sel.text,
            onValueChange = { if (it.text != sel.text.text) sel.selected = null; sel.text = it },
            singleLine = true,
            placeholder = { Text(t("search_hint")) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { sel.setQuery("") }) { Icon(Icons.Filled.Clear, t("shared_string_clear")) }
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus)
                .onPreviewKeyEvent { e ->
                    // Enter — первое найденное
                    if (e.type == KeyEventType.KeyDown && e.key == Key.Enter) {
                        res.items.firstOrNull()?.let { choose(it) }; true
                    } else false
                },
        )
        Box(Modifier.fillMaxWidth().height(3.dp).padding(horizontal = 16.dp)) {
            if (res.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        when {
            maps.isEmpty() -> Hint2(t("app_no_maps"))
            query.isBlank() -> LazyColumn(Modifier.fillMaxSize()) {
                item {
                    SectionTitle(t("search_categories"))
                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        POPULAR.forEach { k ->
                            val name = SearchService.poiName(t.tag, k)
                            AssistChip(onClick = { sel.setQuery("$name ") }, label = { Text(name) })
                        }
                    }
                }
                // недавно выбранное — щелчок сразу показывает место, без повторного поиска
                if (history.isNotEmpty()) item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionTitle(t("app_search_history")) }
                        TextButton(onClick = { service.history.clear(); history = emptyList() }, modifier = Modifier.padding(end = 8.dp)) {
                            Text(t("shared_string_clear"))
                        }
                    }
                }
                itemsIndexed(history, key = { i, _ -> "h$i" }) { _, f ->
                    FoundRow(f, selected = f == sel.selected,
                        distance = formatLength(t, GpxReader.distanceMeters(camera.lat, camera.lon, f.lat, f.lon), s.units)) { choose(f) }
                    if (f == sel.selected) FoundActions(f, s, onAddPoint)
                }
            }
            !res.busy && res.query == query && res.items.isEmpty() -> Hint2(t("nothing_found"))
            else -> LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                itemsIndexed(res.items, key = { i, _ -> i }) { _, f ->
                    FoundRow(f, selected = f == sel.selected, distance = if (f.kind == FoundKind.POI_TYPE) null
                        else formatLength(t, GpxReader.distanceMeters(camera.lat, camera.lon, f.lat, f.lon), s.units)) { choose(f) }
                    if (f == sel.selected) FoundActions(f, s, onAddPoint)
                }
            }
        }
    }
}

@Composable
private fun Hint2(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp))
}

private fun iconOf(k: FoundKind): ImageVector = when (k) {
    FoundKind.CITY -> Icons.Filled.LocationCity
    FoundKind.VILLAGE -> Icons.Filled.Apartment
    FoundKind.STREET -> Icons.Filled.Signpost
    FoundKind.HOUSE -> Icons.Filled.Home
    FoundKind.POSTCODE -> Icons.Filled.MarkunreadMailbox
    FoundKind.POI -> Icons.Filled.Place
    FoundKind.POI_TYPE -> Icons.Filled.Category
    FoundKind.LOCATION -> Icons.Filled.MyLocation
    FoundKind.REGION -> Icons.Filled.Public
    FoundKind.OTHER -> Icons.Filled.Place
}

@Composable
private fun FoundRow(f: Found, selected: Boolean, distance: String?, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest
    Row(
        Modifier.fillMaxWidth().background(bg).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape), contentAlignment = Alignment.Center) {
            Icon(iconOf(f.kind), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, style = MaterialTheme.typography.bodyLarge, fontWeight = if (f.kind == FoundKind.POI_TYPE) FontWeight.Medium else null,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(f.type, f.where).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        distance?.let {
            Spacer(Modifier.width(8.dp))
            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FoundActions(f: Found, s: AppSettings, onAddPoint: (Found) -> Unit) {
    val t = LocalStrings.current
    val coords = s.coordFormat.format(f.lat, f.lon)
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(start = 64.dp, end = 8.dp, bottom = 6.dp)) {
        Text(coords, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
        Row {
            TextButton(onClick = { onAddPoint(f) }) {
                Icon(Icons.Filled.StarOutline, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("favourites_context_menu_add"))
            }
            TextButton(onClick = { runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(coords), null) } }) {
                Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("shared_string_copy"))
            }
        }
    }
    HorizontalDivider()
}
