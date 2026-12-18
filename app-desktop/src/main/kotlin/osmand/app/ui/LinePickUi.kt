package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import osmand.app.i18n.LocalStrings
import osmand.app.search.LineService
import osmand.bridge.MercatorMath
import osmand.bridge.search.PickedLine

/** Цвет подсветки выбранной линии. */
const val PICKED_LINE_COLOR = 0xFFFFC400.toInt()

/**
 * Название линии для показа — как подписи карты: на языке [locale] (пусто — местное), иначе
 * местное (латиницей, если [translit]); нет названия — маршрут, номер или вид.
 */
fun lineTitle(l: PickedLine, t: osmand.app.i18n.Strings, locale: String = "", translit: Boolean = false): String {
    val local = l.name?.let { if (translit && it.any { c -> c.code > 0x24F && !Character.UnicodeScript.of(c.code).let { sc -> sc == Character.UnicodeScript.CYRILLIC } })
        net.sf.junidecode.Junidecode.unidecode(it) else it }
    val named = locale.takeIf { it.isNotEmpty() }?.let { l.names[it] } ?: local ?: l.names["en"]
    return named ?: l.route ?: l.ref ?: t(LineService.kindKey(l))
}

/** Карточка выбранной линии: что это, длина, покрытие; «Показать целиком», «Сохранить как план». */
@Composable
fun LinePickCard(
    l: PickedLine, units: osmand.app.LengthUnits, locale: String, translit: Boolean, onFit: () -> Unit, onSave: (String) -> Unit, onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = LocalStrings.current
    var name by remember(l) { mutableStateOf(lineTitle(l, t, locale, translit)) }
    var saved by remember(l) { mutableStateOf(false) }
    Surface(modifier.widthIn(max = 520.dp), shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(lineTitle(l, t, locale, translit), style = MaterialTheme.typography.titleMedium)
            val sub = listOfNotNull(
                t(LineService.kindKey(l)),
                l.route?.takeIf { it != lineTitle(l, t, locale, translit) }?.let { t("app_line_route", it) },
                l.ref?.takeIf { it != lineTitle(l, t, locale, translit) },
                formatLength(t, l.lengthM, units),
                if (!l.complete) t("app_line_partial") else null,
            )
            Text(sub.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (l.info.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for ((k, v) in l.info) Text("${t.or("app_line_tag_" + k.replace(":", "_"), k)}: ${tagValue(t, k, v)}",
                    style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it; saved = false }, singleLine = true, label = { Text(t("app_line_plan_name")) }, modifier = Modifier.weight(1f))
                FilledTonalButton(onClick = { onSave(name.trim()); saved = true }, enabled = name.isNotBlank() && !saved) {
                    Text(if (saved) t("app_line_saved") else t("app_line_save_plan"))
                }
            }
            Row {
                TextButton(onClick = onFit) { Text(t("app_line_fit")) }
                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                TextButton(onClick = onClose) { Text(t("shared_string_close")) }
            }
        }
    }
}

/** Охват линии: minLat, minLon, maxLat, maxLon. */
fun lineBounds(l: PickedLine): DoubleArray {
    var minX = Int.MAX_VALUE; var minY = Int.MAX_VALUE; var maxX = Int.MIN_VALUE; var maxY = Int.MIN_VALUE
    for ((xs, ys) in l.chains) for (i in xs.indices) {
        minX = minOf(minX, xs[i]); maxX = maxOf(maxX, xs[i]); minY = minOf(minY, ys[i]); maxY = maxOf(maxY, ys[i])
    }
    return doubleArrayOf(MercatorMath.lat(maxY), MercatorMath.lon(minX), MercatorMath.lat(minY), MercatorMath.lon(maxX))
}

/** Сохранить линию треком-планом в «Мои места»; id трека. */
suspend fun saveLinePlan(l: PickedLine, name: String, places: osmand.app.places.PlacesController): String {
    val id = osmand.model.newId()
    val gpx = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val f = java.io.File(osmand.app.AppPaths.cacheDir, "line-$id.gpx")
        val profile = when (l.tag) { "highway" -> if (l.value in setOf("path", "footway", "track", "bridleway", "steps")) "pedestrian" else "car"; else -> "pedestrian" }
        osmand.model.gpx.GpxWriter.writeLines(name, profile, l.chains.map { (xs, ys) ->
            DoubleArray(xs.size) { MercatorMath.lat(ys[it]) } to DoubleArray(xs.size) { MercatorMath.lon(xs[it]) }
        }, f)
        f
    }
    places.savePlanTrack(id, name, gpx)
    return id
}


/**
 * Значение тега по-человечески: своя строка `app_val_<тег>_<значение>` (шкала SAC, tracktype…),
 * иначе фраза OsmAnd `poi_<тег>_<значение>` («Поверхность: гравий» → «гравий»), иначе как есть.
 */
fun tagValue(t: osmand.app.i18n.Strings, k: String, v: String): String {
    val key = k.replace(":", "_") + "_" + v
    t.or("app_val_$key", "").takeIf { it.isNotEmpty() }?.let { return it }
    osmand.app.search.SearchService.phrases(t.tag)["poi_$key"]?.let { return it.substringBefore(';').substringAfter(": ") }
    return v.replace('_', ' ')
}
