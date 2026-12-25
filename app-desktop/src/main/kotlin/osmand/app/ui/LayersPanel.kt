package osmand.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import osmand.app.AppPaths
import osmand.app.AppSettings
import osmand.app.CustomLayer
import osmand.app.LayerInfo
import osmand.app.LayerKind
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.i18n.tr
import osmand.app.baseMap
import osmand.app.layerCatalog
import osmand.app.layerOn
import osmand.app.secondMap
import osmand.app.shownLayers
import osmand.app.withLayer
import osmand.app.withOsmandMap
import osmand.app.withSecondMap
import osmand.app.toggleMap
import osmand.app.withLayerOpacity
import osmand.app.withoutCustomLayer
import osmand.bridge.MercatorMath
import osmand.bridge.OnlineTileProvider
import osmand.bridge.TileFile
import osmand.bridge.TileFileError
import osmand.bridge.TileFileSpec
import osmand.bridge.TileSource
import java.io.File
import kotlin.math.roundToInt

internal fun LayerInfo.title(t: Strings) = name ?: t(nameKey!!)

/**
 * «Слои карты»: сверху карта — одна на выбор, ниже — что положить поверх неё. Строки не переезжают:
 * у выбранного и включённого под именем появляется прозрачность.
 */
@Composable
fun LayersPanel(s: AppSettings, map: MapController, wikimapia: osmand.app.search.Wikimapia, own: List<osmand.app.InstalledMap>,
                onChange: ((AppSettings) -> AppSettings) -> Unit, onMaps: () -> Unit) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf<File?>(null) }
    val catalog = s.layerCatalog()
    val base = s.baseMap()
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        for (kind in LayerKind.entries) {
            if (kind != LayerKind.BASE) SectionDivider()
            SectionTitle(t(kind.titleKey))
            if (kind == LayerKind.BASE) LayerRow(t("app_layer_osmand"), t("app_layer_osmand_descr"), on = base == null, choice = true) { onChange { it.withOsmandMap() } }
            if (kind == LayerKind.LINES) SecondMap(s, catalog, onChange)
            for (l in catalog.filter { it.kind == kind }) {
                val choice = kind == LayerKind.BASE
                val on = if (choice) base?.id == l.id else s.layerOn(l.id)
                LayerRow(l.title(t), l.descrKey?.let { t(it) } ?: if (l.custom) l.tiles!!.let { s -> s.file?.let { fileLine(t, it) } ?: s.url } else null, on, choice,
                    onDelete = if (l.custom) ({ onChange { it.withoutCustomLayer(l.id) } }) else null) { onChange { it.withLayer(l.id, choice || !on) } }
                // выбранная карта непрозрачна, прозрачность — у того, что лежит поверх
                if (on && !choice) Transparency(s.layers.first { it.id == l.id }.opacity) { v -> onChange { it.withLayerOpacity(l.id, v) } }
                if (on && l.id == "wikimapia") WikimapiaKey(s, wikimapia, onChange)
            }
            if (kind == LayerKind.BASE) TextButton(onClick = { adding = true }, modifier = Modifier.padding(start = 8.dp)) {
                Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_layer_add"))
            }
            if (kind == LayerKind.BASE) TextButton(onClick = { scope.launch { SystemDialogs.openFile(t("app_layer_file"), "*.sqlitedb *.mbtiles *.SQLITEDB *.MBTILES")?.let { opening = File(it) } } },
                modifier = Modifier.padding(start = 8.dp)) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_layer_file")) }
            if (kind == LayerKind.TERRAIN) LayerRow(t("app_quick_peaks"), t("app_peaks_descr"), s.peakFlags, choice = false) { onChange { it.copy(peakFlags = !it.peakFlags) } }
            if (kind == LayerKind.TERRAIN) TextButton(onClick = onMaps, modifier = Modifier.padding(start = 8.dp)) { Text(t("app_layers_terrain_get")) }
        }
        if (own.isNotEmpty()) {
            SectionDivider()
            SectionTitle(t("app_layers_own"))
            for (m in own.distinctBy { it.folder }) LayerRow(m.title, t(if (osmand.bridge.maps.MapFolders.styleOf(m.file.parentFile) != null) "app_layers_own_styled" else "app_layers_own_plain"),
                on = m.folder !in s.mapsOff, choice = false) { onChange { it.toggleMap(m.folder) } }
        }
        SectionDivider()
        SwitchRow(t("app_online_offline"), t("app_online_offline_descr"), checked = s.onlineOffline) { v -> onChange { it.copy(onlineOffline = v) } }
        CacheRow()
        Spacer(Modifier.height(24.dp))
    }
    if (adding) AddLayerDialog(map, onDismiss = { adding = false }) { name, url ->
        adding = false
        onChange { it.withNewLayer { id -> CustomLayer(id, name, url) } }
    }
    opening?.let { f -> OpenMapDialog(f, map, onDismiss = { opening = null }) { name, spec ->
        opening = null
        onChange { it.withNewLayer { id -> CustomLayer(id, name, "", spec) } }
    } }
}

private fun AppSettings.withNewLayer(make: (String) -> CustomLayer): AppSettings {
    val id = LayerInfo.CUSTOM + (customLayers.maxOfOrNull { it.id.removePrefix(LayerInfo.CUSTOM).toLongOrNull() ?: 0 } ?: 0).coerceAtLeast(System.currentTimeMillis() / 1000).plus(1)
    return copy(customLayers = customLayers + make(id)).withLayer(id, true)
}

private fun fileLine(t: Strings, f: TileFileSpec) = if (File(f.path).isFile) f.path else t("app_layer_file_gone", f.path)

@Composable
private fun RowIcon(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: () -> Unit) = Hint(label) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(36.dp)) {
        Icon(icon, label, Modifier.size(20.dp), tint = if (enabled) tint else tint.copy(alpha = 0.3f))
    }
}

/** Строка слоя: карта выбирается кружком ([choice]), остальное включается глазком; щелчок — по всей строке. */
@Composable
private fun LayerRow(title: String, descr: String?, on: Boolean, choice: Boolean, onDelete: (() -> Unit)? = null, onClick: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        val color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        when {
            choice -> RadioButton(on, onClick, Modifier.size(36.dp))
            on -> RowIcon(Icons.Filled.Visibility, tr("app_eye_hide"), tint = color, onClick = onClick)
            else -> RowIcon(Icons.Filled.VisibilityOff, tr("shared_string_show_on_map"), onClick = onClick)
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) color else Color.Unspecified)
            descr?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        if (onDelete != null) RowIcon(Icons.Filled.Delete, tr("shared_string_delete"), onClick = onDelete)
    }

/** Ключ Викимапии: с ним — названия при наведении и описания по щелчку. */
@Composable
internal fun WikimapiaKey(s: AppSettings, api: osmand.app.search.Wikimapia, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    val bad by api.badKey.collectAsState()
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = 56.dp, end = 12.dp, bottom = 4.dp)) {
        Text(t(if (s.wikimapiaKey.isEmpty()) "app_wikimapia_need_key" else if (bad) "app_wikimapia_key_bad" else "app_wikimapia_key_on"), style = MaterialTheme.typography.bodySmall,
            color = if (bad && s.wikimapiaKey.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        Row {
            TextButton(onClick = { open = true }) { Text(t(if (s.wikimapiaKey.isEmpty()) "app_wikimapia_key_enter" else "app_wikimapia_key_change")) }
            if (s.wikimapiaKey.isNotEmpty()) TextButton(onClick = { onChange { it.copy(wikimapiaKey = "") } }) { Text(t("shared_string_delete")) }
        }
    }
    if (!open) return
    var key by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    TrackPopup()
    AlertDialog(onDismissRequest = { open = false }, title = { Text(t("app_wikimapia_key")) }, text = {
        Column {
            Text(t("app_wikimapia_key_hint"), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { openInBrowser("https://wikimapia.org/api/") }) { Text(t("app_wikimapia_key_get")) }
            OutlinedTextField(key, { key = it; error = null }, label = { Text(t("app_wikimapia_key")) }, singleLine = true, isError = error != null,
                supportingText = { error?.let { Text(it) } }, modifier = Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(enabled = !busy && key.isNotBlank(), onClick = {
        busy = true
        scope.launch {
            val k = key.trim()
            when (withContext(Dispatchers.IO) { api.check(k) }) {
                osmand.app.search.Wikimapia.Check.OK -> { api.clear(); onChange { it.copy(wikimapiaKey = k) }; open = false }
                osmand.app.search.Wikimapia.Check.BAD_KEY -> error = t("app_wikimapia_key_bad")
                osmand.app.search.Wikimapia.Check.NO_ANSWER -> error = t("app_wikimapia_failed")
            }
            busy = false
        }
    }) { Text(t("shared_string_save")) } }, dismissButton = { TextButton(onClick = { open = false }) { Text(t("shared_string_cancel")) } })
}

/** Вторая карта поверх выбранной: например, OpenStreetMap на Генштаб. */
@Composable
private fun SecondMap(s: AppSettings, catalog: List<LayerInfo>, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    val second = s.secondMap()
    val maps = catalog.filter { it.kind == LayerKind.BASE && it.id != s.baseMap()?.id }
    ChoiceRow<String?>(t("app_layers_second"), listOf(Choice<String?>(null, t("app_layers_second_none"))) + maps.map { Choice<String?>(it.id, it.title(t), it.descrKey?.let { k -> t(k) }) },
        second?.id) { id -> onChange { it.withSecondMap(id) } }
    if (second != null) Transparency(s.layers.firstOrNull { it.id == second.id }?.opacity ?: 1f) { v -> onChange { it.withLayerOpacity(second.id, v) } }
}

@Composable
private fun Transparency(opacity: Float, onOpacity: (Float) -> Unit) =
    Row(Modifier.padding(start = 56.dp, end = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        val pct = ((1 - opacity) * 100).roundToInt()
        Text(tr("app_layer_transparency", pct), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(140.dp))
        // шаг 5 %; совсем прозрачным слой не делаем — для этого глазок или другая карта
        Slider(pct.toFloat(), { v -> onOpacity(1 - (v / 5).roundToInt() * 5 / 100f) }, valueRange = 0f..95f, modifier = Modifier.weight(1f).height(32.dp))
    }

/** Сколько сохранено на диске и «Очистить». */
@Composable
private fun CacheRow() {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var size by remember { mutableStateOf<Long?>(null) }
    suspend fun measure() { size = withContext(Dispatchers.IO) { OnlineTileProvider.cacheSize(AppPaths.tilesDir) } }
    LaunchedEffect(Unit) { measure() }
    val n = size ?: return
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t("app_layers_cache", t.formatSize(n)), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (n > 0) TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { AppPaths.tilesDir.deleteRecursively() }; measure() } }) { Text(t("app_layers_cache_clear")) }
    }
}

/** Свой слой: имя и адрес; перед добавлением пробуем скачать картинку для места на экране. */
@Composable
private fun AddLayerDialog(map: MapController, onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    TrackPopup()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t("app_layer_add")) }, text = {
        Column {
            OutlinedTextField(name, { name = it }, label = { Text(t("shared_string_name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(url, { url = it; error = null }, label = { Text(t("app_layer_url")) }, singleLine = true, isError = error != null,
                supportingText = { Text(error ?: t("app_layer_url_hint")) }, modifier = Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(enabled = !busy && name.isNotBlank() && url.isNotBlank(), onClick = {
        val u = url.trim()
        if (!TileSource.validUrl(u)) { error = t("app_layer_url_bad"); return@TextButton }
        busy = true
        scope.launch {
            val cam = map.camera.value
            val z = cam.zoom.toInt().coerceIn(3, 14)
            val shift = 31 - z
            val ok = withContext(Dispatchers.IO) {
                OnlineTileProvider.fetch(TileSource("test", u).urlOf(z, MercatorMath.x31(cam.lon) ushr shift, MercatorMath.y31(cam.lat) ushr shift))
                    ?.let { b -> runCatching { javax.imageio.ImageIO.read(b.inputStream()) }.getOrNull() } != null
            }
            busy = false
            if (ok) onAdd(name.trim().replace(Regex("\\s+"), " "), u) else error = t("app_layer_url_fail")
        }
    }) { Text(t("shared_string_add")) } }, dismissButton = { TextButton(onClick = onDismiss) { Text(t("shared_string_cancel")) } })
}

/** Карта из файла: что внутри, имя и проекция. Если на экране этой карты нет, переходим туда, где она есть. */
@Composable
private fun OpenMapDialog(file: File, map: MapController, onDismiss: () -> Unit, onAdd: (String, TileFileSpec) -> Unit) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(file.nameWithoutExtension) }
    var spec by remember { mutableStateOf<TileFileSpec?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(file) {
        withContext(Dispatchers.IO) { runCatching { TileFile.probe(file, AppPaths.cacheDir) { f, s -> f.title to s } } }
            .onSuccess { (title, s) -> title?.let { name = it }; spec = s }
            .onFailure { error = t("app_layer_file_" + ((it as? TileFileError)?.reason ?: TileFileError.Reason.NOT_A_MAP).name.lowercase()) }
    }
    TrackPopup()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(t("app_layer_file_title")) }, text = {
        Column {
            Text(file.path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val s = spec
            when {
                error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                s == null -> Text(t("app_layer_file_reading"))
                else -> {
                    OutlinedTextField(name, { name = it }, label = { Text(t("shared_string_name")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        supportingText = { Text(t("app_layer_file_zooms", s.minZoom, s.maxZoom)) })
                    SwitchRow(t("app_layer_file_yandex"), t("app_layer_file_yandex_descr"), checked = s.ellipsoid) { v -> spec = s.copy(ellipsoid = v) }
                }
            }
        }
    }, confirmButton = { TextButton(enabled = !busy && spec != null && name.isNotBlank(), onClick = {
        val s = spec!!
        busy = true
        scope.launch {
            val cam = map.camera.value
            val go = withContext(Dispatchers.IO) { runCatching { TileFile.open(file, AppPaths.cacheDir).use { f -> if (f.covers(cam.lat, cam.lon, s)) null else f.somewhere(s.ellipsoid) } }.getOrNull() }
            go?.let { (south, west, north, east) -> map.showArea(south, west, north, east) }
            onAdd(name.trim().replace(Regex("\\s+"), " "), s)
        }
    }) { Text(t("shared_string_add")) } }, dismissButton = { TextButton(onClick = onDismiss) { Text(t("shared_string_cancel")) } })
}

/** Чьи данные на карте — мелко в углу: этого требуют OpenStreetMap и серверы слоёв. */
@Composable
fun MapCredit(s: AppSettings, modifier: Modifier = Modifier) {
    val text = (listOf("© OpenStreetMap") + s.shownLayers().flatMap { (l, _) -> l.credit.split(", ") }).filter { it.isNotEmpty() }.distinct().joinToString(", ")
    Text(text, modifier.background(Color(0xA0FFFFFF)).padding(horizontal = 4.dp, vertical = 1.dp), color = Color(0xFF303030), fontSize = 9.sp, lineHeight = 11.sp)
}
