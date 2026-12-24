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
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import osmand.app.layerCatalog
import osmand.app.layerOn
import osmand.app.moveLayer
import osmand.app.shownLayers
import osmand.app.withLayer
import osmand.app.withLayerOpacity
import osmand.app.withoutCustomLayer
import osmand.bridge.MercatorMath
import osmand.bridge.OnlineTileProvider
import osmand.bridge.TileSource
import kotlin.math.roundToInt

internal fun LayerInfo.title(t: Strings) = name ?: t(nameKey!!)

/**
 * «Слои карты»: всё, что можно положить на карту, — одним списком. Сверху — включённые в порядке
 * наложения, с прозрачностью; ниже — остальные, щелчок включает.
 */
@Composable
fun LayersPanel(s: AppSettings, map: MapController, onChange: ((AppSettings) -> AppSettings) -> Unit, onMaps: () -> Unit) {
    val t = LocalStrings.current
    var adding by remember { mutableStateOf(false) }
    val shown = s.shownLayers()
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        SectionTitle(t("app_layers_shown"))
        shown.forEachIndexed { i, (l, st) ->
            ShownLayer(l.title(t), st.opacity, first = i == 0, last = i == shown.lastIndex,
                onHide = { onChange { it.withLayer(l.id, false) } }, onOpacity = { v -> onChange { it.withLayerOpacity(l.id, v) } },
                onMove = { up -> onChange { it.moveLayer(l.id, up) } })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (s.mainMap) RowIcon(Icons.Filled.Visibility, t("app_eye_hide"), tint = MaterialTheme.colorScheme.primary) { onChange { it.copy(mainMap = false) } }
            else RowIcon(Icons.Filled.VisibilityOff, t("shared_string_show_on_map")) { onChange { it.copy(mainMap = true) } }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(t("app_layers_main"))
                Text(t(if (s.mainMap) "app_layers_main_descr" else "app_layers_main_off"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val off = s.layerCatalog().filter { !s.layerOn(it.id) }
        for (kind in LayerKind.entries) {
            val list = off.filter { it.kind == kind }
            if (list.isEmpty() && kind != LayerKind.BASE) continue
            SectionDivider()
            SectionTitle(t(kind.titleKey))
            for (l in list) HiddenLayer(l.title(t), l.descrKey?.let { t(it) } ?: if (l.custom) l.tiles!!.url else null,
                onDelete = if (l.custom) ({ onChange { it.withoutCustomLayer(l.id) } }) else null) { onChange { it.withLayer(l.id, true) } }
            if (kind == LayerKind.BASE) TextButton(onClick = { adding = true }, modifier = Modifier.padding(start = 8.dp)) {
                Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(t("app_layer_add"))
            }
            if (kind == LayerKind.TERRAIN) TextButton(onClick = onMaps, modifier = Modifier.padding(start = 8.dp)) { Text(t("app_layers_terrain_get")) }
        }
        SectionDivider()
        SwitchRow(t("app_online_offline"), t("app_online_offline_descr"), checked = s.onlineOffline) { v -> onChange { it.copy(onlineOffline = v) } }
        CacheRow()
        Spacer(Modifier.height(24.dp))
    }
    if (adding) AddLayerDialog(map, onDismiss = { adding = false }) { name, url ->
        adding = false
        onChange { st ->
            val id = LayerInfo.CUSTOM + (st.customLayers.maxOfOrNull { it.id.removePrefix(LayerInfo.CUSTOM).toLongOrNull() ?: 0 } ?: 0).coerceAtLeast(System.currentTimeMillis() / 1000).plus(1)
            st.copy(customLayers = st.customLayers + CustomLayer(id, name, url)).withLayer(id, true)
        }
    }
}

@Composable
private fun RowIcon(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: () -> Unit) = Hint(label) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(36.dp)) {
        Icon(icon, label, Modifier.size(20.dp), tint = if (enabled) tint else tint.copy(alpha = 0.3f))
    }
}

/** Включённый слой: глазок, имя, место в стопке, прозрачность. */
@Composable
internal fun ShownLayer(title: String, opacity: Float, first: Boolean, last: Boolean, onHide: () -> Unit, onOpacity: (Float) -> Unit, onMove: (Boolean) -> Unit) {
    val t = LocalStrings.current
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowIcon(Icons.Filled.Visibility, t("app_eye_hide"), tint = MaterialTheme.colorScheme.primary, onClick = onHide)
            Spacer(Modifier.width(8.dp))
            Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!first || !last) {
                RowIcon(Icons.Filled.KeyboardArrowUp, t("app_layer_up"), enabled = !first) { onMove(true) }
                RowIcon(Icons.Filled.KeyboardArrowDown, t("app_layer_down"), enabled = !last) { onMove(false) }
            }
        }
        Row(Modifier.padding(start = 44.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val pct = ((1 - opacity) * 100).roundToInt()
            Text(t("app_layer_transparency", pct), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(140.dp))
            // шаг 5 %; совсем прозрачным слой не делаем — для этого глазок
            Slider(pct.toFloat(), { v -> onOpacity(1 - (v / 5).roundToInt() * 5 / 100f) }, valueRange = 0f..95f, modifier = Modifier.weight(1f).height(32.dp))
        }
    }
}

@Composable
private fun HiddenLayer(title: String, descr: String?, onDelete: (() -> Unit)?, onShow: () -> Unit) =
    Row(Modifier.fillMaxWidth().clickable(onClick = onShow).padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        RowIcon(Icons.Filled.VisibilityOff, tr("shared_string_show_on_map"), onClick = onShow)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            descr?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        if (onDelete != null) RowIcon(Icons.Filled.Delete, tr("shared_string_delete"), onClick = onDelete)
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

/** Чьи данные на карте — мелко в углу: этого требуют OpenStreetMap и серверы слоёв. */
@Composable
fun MapCredit(s: AppSettings, modifier: Modifier = Modifier) {
    val text = (listOf("© OpenStreetMap") + s.shownLayers().flatMap { (l, _) -> l.credit.split(", ") }).filter { it.isNotEmpty() }.distinct().joinToString(", ")
    Text(text, modifier.background(Color(0xA0FFFFFF)).padding(horizontal = 4.dp, vertical = 1.dp), color = Color(0xFF303030), fontSize = 9.sp, lineHeight = 11.sp)
}
