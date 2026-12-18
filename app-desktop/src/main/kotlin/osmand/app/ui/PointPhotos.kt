package osmand.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import osmand.app.i18n.LocalStrings
import osmand.app.places.PlacesController
import osmand.model.Point
import osmand.model.store.Photos

/** Фото точки (до двух): миниатюры, щелчок — крупно, ✕ — убрать; «Добавить фото» — из файла. */
@Composable
fun PointPhotos(
    p: Point, places: PlacesController, isNew: Boolean, coords: osmand.app.CoordFormat,
    onShow: (Double, Double) -> Unit, onMoveHere: (Double, Double) -> Unit,
) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    var error by remember(p.id) { mutableStateOf<String?>(null) }
    var busy by remember(p.id) { mutableStateOf(false) }
    var big by remember(p.id) { mutableStateOf<String?>(null) }
    var confirmRemove by remember(p.id) { mutableStateOf<String?>(null) }
    if (isNew) return
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        for (name in p.photos) {
            val img = photoBitmap(places, p.id, name)
            Box {
                if (img != null) Image(img, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(120.dp, 90.dp).clip(RoundedCornerShape(8.dp)).clickable { big = name })
                else Box(Modifier.size(120.dp, 90.dp))
                FilledTonalIconButton(onClick = { confirmRemove = name }, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp)) {
                    Icon(Icons.Filled.Close, t("shared_string_delete"), Modifier.size(16.dp))
                }
            }
        }
        if (p.photos.size < Photos.MAX_PER_POINT) OutlinedButton(onClick = {
            scope.launch {
                val f = SystemDialogs.openFile(t("app_photo_add"), "*.jpg *.jpeg *.png *.JPG *.JPEG *.PNG *.webp") ?: return@launch
                busy = true; error = null
                error = places.addPhoto(p.id, java.io.File(f))?.let { t("app_photo_error") }
                busy = false
            }
        }, enabled = !busy) {
            Icon(Icons.Filled.AddAPhoto, null, Modifier.size(18.dp)); androidx.compose.foundation.layout.Spacer(Modifier.size(6.dp))
            Text(if (busy) "…" else t("app_photo_add"))
        }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp)) }
    // где снято (из EXIF): строка под миниатюрами
    p.photos.mapNotNull { p.photoInfo[it] }.firstOrNull { it.lat != null }?.let { info ->
        Text(photoWhere(t, info, p, coords), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp))
    }
    big?.let { name ->
        val info = p.photoInfo[name]
        TrackPopup()
        AlertDialog(onDismissRequest = { big = null },
            confirmButton = { TextButton(onClick = { big = null }) { Text(t("shared_string_close")) } },
            dismissButton = if (info?.lat != null && info.lon != null) { {
                Row {
                    TextButton(onClick = { onShow(info.lat!!, info.lon!!); big = null }) { Text(t("app_photo_show_place")) }
                    TextButton(onClick = { onMoveHere(info.lat!!, info.lon!!); big = null }) { Text(t("app_photo_move_point")) }
                }
            } } else null,
            text = {
                androidx.compose.foundation.layout.Column {
                    photoBitmap(places, p.id, name)?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.widthIn(max = 900.dp).heightIn(max = 640.dp)) }
                    info?.let { i ->
                        val line = listOfNotNull(i.time?.replace('T', ' '), i.camera, i.lat?.let { photoWhere(t, i, p, coords) }).joinToString(" · ")
                        if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            })
    }
    confirmRemove?.let { name ->
        TrackPopup()
        AlertDialog(onDismissRequest = { confirmRemove = null }, title = { Text(t("app_photo_remove_title")) },
            confirmButton = { TextButton(onClick = { places.removePhoto(p.id, name); confirmRemove = null }) { Text(t("shared_string_delete")) } },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text(t("shared_string_cancel")) } })
    }
}

@Composable
private fun photoBitmap(places: PlacesController, pointId: String, name: String): ImageBitmap? =
    produceState<ImageBitmap?>(null, pointId, name) {
        value = withContext(Dispatchers.IO) {
            places.photoFile(pointId, name)?.let { f -> runCatching { org.jetbrains.skia.Image.makeFromEncoded(f.readBytes()).toComposeImageBitmap() }.getOrNull() }
        }
    }.value

/** «Снято: координаты, N м от точки». */
private fun photoWhere(t: osmand.app.i18n.Strings, i: osmand.model.PhotoInfo, p: Point, coords: osmand.app.CoordFormat): String {
    val d = osmand.model.gpx.GpxReader.distanceMeters(p.lat, p.lon, i.lat!!, i.lon!!)
    return t("app_photo_taken_at", coords.format(i.lat!!, i.lon!!), formatLength(t, d, osmand.app.LengthUnits.KM_M))
}
