package osmand.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.bridge.style.MapStyles

/** Числа справа от пунктов меню; 0 — не показывать. */
class MenuCounts(val points: Int, val tracks: Int, val cleanup: Int, val notes: Int, val maps: Int, val unsent: Int)

/**
 * Главное меню. Сверху — поиск по всем настройкам: переключатель включается прямо из найденного.
 * Ниже — разделы по тому, зачем пришли: карта, маршруты, свои данные, настройки.
 */
@Composable
fun MainMenu(screen: ScreenState, s: AppSettings, styles: MapStyles?, n: MenuCounts, onChange: ((AppSettings) -> AppSettings) -> Unit,
             onImport: () -> Unit, onReport: () -> Unit, onAbout: () -> Unit) {
    val t = LocalStrings.current
    var query by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { screen.menuTyping = false } }
    Row(Modifier.padding(start = 28.dp, top = 8.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t("app_name"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        Hint(t(if (s.menuPinned) "app_menu_unpin" else "app_menu_pin")) {
            IconButton(onClick = { onChange { it.copy(menuPinned = !it.menuPinned) } }) {
                Icon(if (s.menuPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin, t("app_menu_pin"),
                    tint = if (s.menuPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Hint(t("app_menu_close") + " (Esc, F10)") {
            IconButton(onClick = { screen.menuOpen = false; if (s.menuPinned) onChange { it.copy(menuPinned = false) } }) { Icon(Icons.Filled.Close, t("shared_string_close")) }
        }
    }
    OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(t("app_find_setting"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = if (query.isEmpty()) null else ({ IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, t("shared_string_clear")) } }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp).onFocusChanged { screen.menuTyping = it.isFocused })
    HorizontalDivider()
    Column(Modifier.verticalScroll(rememberScrollState())) {
        fun open(e: MenuEntry) {
            if (e.placesTab != null) { screen.places.closeCard(); screen.places.tab = e.placesTab; screen.places.focus = null; screen.places.undo = null }
            if (e.page != null) { screen.openFromMenu(e.page); return }
            when (e) {
                MenuEntry.MEASURE -> { if (!s.menuPinned) screen.menuOpen = false; screen.panel = null; screen.measure.toggle() }
                MenuEntry.RECORD -> { if (!s.menuPinned) screen.menuOpen = false; screen.recordOpen = true }
                MenuEntry.IMPORT -> onImport()
                MenuEntry.REPORT -> onReport()
                MenuEntry.ABOUT -> onAbout()
                else -> error("пункт меню без действия: $e")
            }
        }
        if (query.isNotBlank()) {
            val index = remember(t, s, styles) { settingsIndex(t, s, styles) }
            val found = findSettings(index, query)
            if (found.isEmpty()) Text(t("app_find_none"), Modifier.padding(horizontal = 28.dp, vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (f in found) FoundSetting(f, onChange) { if (f.entry != null) open(f.entry) else f.panel?.let { screen.openFromMenu(it, f.anchor) } }
            return@Column
        }
        fun count(v: Int) = v.takeIf { it > 0 }?.toString()
        fun badge(e: MenuEntry): String? = when (e) {
            MenuEntry.HIGHLIGHT -> count(screen.highlight.types.size)
            MenuEntry.MAPS -> count(n.maps)
            MenuEntry.OFFLINE -> screen.offline.job?.let { "${screen.offline.progress * 100 / it.total.coerceAtLeast(1)} %" }
            MenuEntry.POINTS -> "${n.points}"
            MenuEntry.TRACKS -> "${n.tracks}"
            MenuEntry.VISITS -> count(n.cleanup)
            MenuEntry.SHARED -> count(s.sharedRepos.size)
            MenuEntry.OSM_NOTES -> count(n.notes)
            MenuEntry.SYNC -> count(n.unsent)?.let { "↑$it" } // не отправлено на сервер
            else -> null
        }
        fun selected(e: MenuEntry) = if (e == MenuEntry.MEASURE) screen.measure.active
            else e.page != null && screen.panel == e.page && (e.placesTab == null || screen.places.tab == e.placesTab)
        for ((section, items) in MenuEntry.entries.groupBy { it.section }) {
            if (section.titleKey != null) MenuTitle(t(section.titleKey)) else if (section != MenuSection.TOP) HorizontalDivider(Modifier.padding(horizontal = 24.dp, vertical = 6.dp))
            for (e in items) MenuItem(t(e.titleKey), e.icon, e.keys ?: e.hintKey?.let { t(it) + if (e.page?.perProfile == true) " · " + t(s.profile.titleKey) else "" },
                badge(e), selected(e)) { open(e) }
        }
    }
}

/** Найденная настройка: щелчок открывает её страницу на нужной строке, переключатель включает сразу. */
@Composable
private fun FoundSetting(f: Setting, onChange: ((AppSettings) -> AppSettings) -> Unit, onOpen: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 28.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(f.title, style = MaterialTheme.typography.bodyLarge)
            if (f.place.isNotEmpty()) Text(f.place, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (f.on != null && f.set != null) Switch(f.on, { v -> onChange { f.set.invoke(it, v) } }, Modifier.scale(0.8f))
    }

@Composable
private fun MenuTitle(title: String) = Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 28.dp, top = 12.dp, bottom = 2.dp))

/** Пункт главного меню; [hint] — что внутри или горячая клавиша, всплывает при наведении. */
@Composable
private fun MenuItem(title: String, icon: ImageVector, hint: String? = null, badge: String? = null, selected: Boolean = false, onClick: () -> Unit) {
    val item = @Composable {
        NavigationDrawerItem(label = { Text(title, maxLines = 1) }, icon = { Icon(icon, null) }, badge = badge?.let { { Text(it) } }, selected = selected,
            onClick = onClick, modifier = Modifier.padding(horizontal = 12.dp).height(42.dp))
    }
    if (hint == null) item() else Hint(hint) { item() }
}
