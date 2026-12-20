package osmand.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.places.PlacesController
import osmand.app.places.PlacesData
import osmand.model.Point
import osmand.model.cleanup.Duplicates
import osmand.model.newId
import osmand.model.store.Photos
import osmand.model.withStatus
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/** Фото, брошенное на карту: файл, EXIF и место на карте, куда бросили. */
class DroppedPhoto(val file: File, val exif: Photos.Exif, val dropAt: Pair<Double, Double>?) {
    /** Где точка: место из снимка, иначе — куда бросили. */
    val place get() = exif.lat?.let { la -> exif.lon?.let { lo -> la to lo } } ?: dropAt
}

/** Брошенные на карту фото, которые ещё не разобраны. */
class PhotoDropState {
    var photos by mutableStateOf<List<DroppedPhoto>>(emptyList())

    /** Расширения снимков, которые берём. */
    suspend fun accept(files: List<File>, dropAt: Pair<Double, Double>?) {
        val imgs = files.filter { it.isFile && it.extension.lowercase() in IMAGE_EXT }
        if (imgs.isEmpty()) return
        val got = withContext(Dispatchers.IO) { imgs.map { f -> DroppedPhoto(f, runCatching { Photos.exif(f.readBytes()) }.getOrDefault(Photos.Exif()), dropAt) } }
        val have = photos.map { it.file }.toSet()
        photos = photos + got.filter { it.file !in have }
    }

    companion object {
        /** Снимки, которые берём (что не прочтётся — «не картинка» при создании). */
        val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp")
    }
}

/** Файлы из перетаскивания: список файлов Java, на Linux бывает только text/uri-list. */
fun droppedFiles(t: java.awt.datatransfer.Transferable): List<File> {
    runCatching {
        if (t.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor))
            return (t.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<*>).filterIsInstance<File>()
    }
    return runCatching {
        val uriList = java.awt.datatransfer.DataFlavor("text/uri-list;class=java.lang.String")
        (t.getTransferData(uriList) as String).lines().map { it.trim() }.filter { it.startsWith("file:") }
            .mapNotNull { runCatching { File(java.net.URI(it)) }.getOrNull() }
    }.getOrDefault(emptyList())
}

/** Ближайшая своя точка к [place] не дальше [maxM] м, где есть место для фото. */
private fun nearestPoint(data: PlacesData, place: Pair<Double, Double>, maxM: Double = 300.0): Pair<Point, Double>? =
    data.points.asSequence().filter { !it.id.startsWith("s~") && it.photos.size < Photos.MAX_PER_POINT }
        .map { it to Duplicates.distance(place.first, place.second, it.lat, it.lon) }
        .filter { it.second <= maxM }.minByOrNull { it.second }

private fun shotTime(e: Photos.Exif): String? = e.time?.let { runCatching { LocalDateTime.parse(it).atZone(ZoneId.systemDefault()).toInstant().toString() }.getOrNull() }

/**
 * Окно разбора брошенных фото: у каждого — «Новая точка» (место из снимка или куда бросили, время
 * съёмки, фото в карточке) или «Добавить к ближайшей «…»». Одно фото — после создания открывается
 * карточка точки.
 */
@Composable
fun PhotoDropDialog(places: PlacesController, data: PlacesData, s: AppSettings, state: PhotoDropState, newStatus: osmand.model.PointStatus,
                    groupId: String?, onOpenPoint: (String) -> Unit) {
    val t = LocalStrings.current
    val list = state.photos
    if (list.isEmpty()) return
    val scope = rememberCoroutineScope()
    var error by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    val single = list.size == 1
    fun done(p: DroppedPhoto) { state.photos = state.photos - p }
    fun create(p: DroppedPhoto) {
        val (la, lo) = p.place ?: return
        val time = shotTime(p.exif)
        val pt = Point(id = newId(), lat = la, lon = lo, ele = p.exif.ele, name = photoName(t, p), groupId = groupId,
            time = time ?: java.time.Instant.now().toString()).withStatus(newStatus)
        scope.launch {
            val err = places.createPointWithPhotos(pt, listOf(p.file))
            if (err != null) error = "${p.file.name}: $err" else { done(p); if (single) onOpenPoint(pt.id) }
        }
    }
    fun attach(p: DroppedPhoto, to: Point) {
        scope.launch {
            val err = places.addPhoto(to.id, p.file)
            if (err != null) error = "${p.file.name}: $err" else done(p)
        }
    }
    AlertDialog(
        onDismissRequest = { state.photos = emptyList() },
        title = { Text(if (single) t("app_photo_drop_title_one") else t("app_photo_drop_title", list.size)) },
        text = {
            Column {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                LazyColumn(Modifier.heightIn(max = 520.dp)) {
                    items(list, key = { it.file.path }) { p ->
                        val near = p.place?.let { nearestPoint(data, it) }
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                            Thumb(p.file)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOfNotNull(p.exif.time?.replace('T', ' '), p.exif.camera).joinToString(" · ").ifEmpty { t("app_photo_no_exif") },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(when {
                                    p.exif.lat != null && p.exif.lon != null -> t("app_photo_place_exif", formatLatLon(p.exif.lat!!, p.exif.lon!!))
                                    p.dropAt != null -> t("app_photo_place_drop")
                                    else -> t("app_photo_place_none")
                                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Button(onClick = { create(p) }, enabled = p.place != null) { Text(t("app_photo_new_point")) }
                                    if (near != null) FilledTonalButton(onClick = { attach(p, near.first) }) {
                                        Text(t("app_photo_add_to", near.first.name.ifBlank { t("app_no_name") }, formatLength(t, near.second, s.units)),
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    TextButton(onClick = { done(p) }) { Text(t("app_cleanup_skip")) }
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { state.photos = emptyList() }) { Text(t("shared_string_close")) } },
    )
}

private fun formatLatLon(lat: Double, lon: Double) = "%.5f, %.5f".format(java.util.Locale.ROOT, lat, lon)

/** Имя новой точки из фото: «Фото 21.06.2025» (дата съёмки), без даты — «Фото». */
private fun photoName(t: Strings, p: DroppedPhoto): String {
    val d = p.exif.time?.let { runCatching { LocalDateTime.parse(it).toLocalDate() }.getOrNull() }
    return if (d == null) t("app_photo_point") else t("app_photo_point") + " " +
        java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(t.locale).format(d)
}

@Composable
private fun Thumb(f: File) {
    val img by produceState<ImageBitmap?>(null, f) {
        value = withContext(Dispatchers.IO) {
            runCatching { Photos.prepare(f)?.let { org.jetbrains.skia.Image.makeFromEncoded(it).toComposeImageBitmap() } }.getOrNull()
        }
    }
    Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
        img?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.size(96.dp)) }
    }
}
