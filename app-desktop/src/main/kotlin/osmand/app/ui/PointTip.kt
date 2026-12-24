package osmand.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import osmand.app.AppSettings
import osmand.app.ElevationService
import osmand.app.PointTipField
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.app.places.PlacesController
import osmand.model.Group
import osmand.model.Point
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/**
 * Подсказка у курсора [at] (правее и ниже, у края экрана — с другой стороны). Мышь не перехватывает.
 */
@Composable
private fun Tip(at: Offset, content: @Composable () -> Unit) {
    val gap = with(LocalDensity.current) { 16.dp.roundToPx() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    BoxWithConstraints(Modifier) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val x = at.x.roundToInt().let { if (it + gap + size.width > w) it - gap - size.width else it + gap }.coerceAtLeast(0)
        val y = at.y.roundToInt().let { if (it + gap + size.height > h) it - gap - size.height else it + gap }.coerceAtLeast(0)
        Surface(
            Modifier.offset { IntOffset(x, y) }.onSizeChanged { size = it },
            shape = RoundedCornerShape(10.dp), shadowElevation = 6.dp, tonalElevation = 2.dp,
            color = MaterialTheme.colorScheme.surfaceContainer, content = content,
        )
    }
}

/** Подсказка над своей точкой: только то, что выбрано в настройках. */
@Composable
fun PointTip(p: Point, group: Group?, at: Offset, s: AppSettings, places: PlacesController, elevation: ElevationService) {
    val fields = s.pointTipFields
    val t = LocalStrings.current
    Tip(at) {
            Column(Modifier.widthIn(min = 160.dp, max = 300.dp).padding(10.dp)) {
                if (PointTipField.PHOTO in fields && p.photos.isNotEmpty()) {
                    val img = tipPhoto(places, p.id, p.photos.first())
                    if (img != null) Image(img, null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(280.dp, 160.dp).clip(RoundedCornerShape(6.dp)))
                    else Box(Modifier.size(280.dp, 160.dp))
                    Spacer(Modifier.height(6.dp))
                }
                if (PointTipField.NAME in fields) Text(p.name.ifBlank { t("app_no_name") },
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                // короткое — одной строкой: статус · группа · год
                val brief = listOfNotNull(
                    if (PointTipField.STATUS in fields) t.statusName(p.status) else null,
                    if (PointTipField.GROUP in fields) group?.leaf else null,
                    if (PointTipField.YEAR in fields) pointYear(p)?.toString() else null,
                ).joinToString(" · ")
                if (brief.isNotEmpty()) Small(brief)
                if (PointTipField.COORDS in fields) Small(s.coordFormat.format(p.lat, p.lon))
                if (PointTipField.ELEVATION in fields) {
                    val ele by produceState(p.ele?.toFloat(), p.id, p.lat, p.lon) { if (value == null) value = elevation.height(p.lat, p.lon) }
                    ele?.let {
                        val feet = s.units == osmand.app.LengthUnits.MI_FT
                        Small(t("app_elevation_value", "%.0f %s".format(t.locale, if (feet) it / 0.3048f else it, t(if (feet) "foot" else "m"))))
                    }
                }
                if (PointTipField.ADDRESS in fields) p.address?.takeIf { it.isNotBlank() }?.let { Small(it, 2) }
                if (PointTipField.DESCRIPTION in fields) p.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it.trim(), style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp))
                }
                if (PointTipField.TAGS in fields && p.tags.isNotEmpty()) Small(p.tags.joinToString(" ") { "#$it" }, 2)
                if (PointTipField.LAST_LOG in fields) p.log.maxByOrNull { it.time }?.let { e ->
                    Small(listOfNotNull(isoDate(t, e.time), e.text).joinToString(" — "), 2)
                }
            }
    }
}

/** Название места под мышью (Викимапия) — одной строкой у курсора. */
@Composable
fun NameTip(name: String, at: Offset) = Tip(at) {
    Text(name, Modifier.widthIn(max = 300.dp).padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Small(text: String, maxLines: Int = 1) = Text(
    text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = maxLines, overflow = TextOverflow.Ellipsis,
)

/** Год точки: когда создана (из GPX), иначе — по самой ранней записи журнала. */
fun pointYear(p: Point): Int? = (p.time ?: p.log.minByOrNull { it.time }?.time)?.let { iso ->
    runCatching { Instant.parse(iso).atZone(ZoneId.systemDefault()).year }.getOrNull()
}

private fun isoDate(t: Strings, iso: String): String? = runCatching {
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(t.locale).format(Instant.parse(iso).atZone(ZoneId.systemDefault()))
}.getOrNull()

/** Превью фото для подсказки: несколько последних держим в памяти — мышь часто возвращается к той же точке. */
private object TipPhotos {
    private const val MAX = 12
    private val cache = object : LinkedHashMap<String, ImageBitmap>(MAX, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > MAX
    }
    @Synchronized fun get(k: String) = cache[k]
    @Synchronized fun put(k: String, v: ImageBitmap) { cache[k] = v }
}

@Composable
private fun tipPhoto(places: PlacesController, pointId: String, name: String): ImageBitmap? {
    val key = "$pointId/$name"
    return produceState(TipPhotos.get(key), key) {
        if (value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            places.photoFile(pointId, name)?.let { f ->
                runCatching { org.jetbrains.skia.Image.makeFromEncoded(f.readBytes()).toComposeImageBitmap() }.getOrNull()
            }
        }?.also { TipPhotos.put(key, it) }
    }.value
}
