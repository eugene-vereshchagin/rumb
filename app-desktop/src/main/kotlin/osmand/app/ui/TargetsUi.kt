package osmand.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.TargetPoint
import osmand.app.i18n.LocalStrings
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Цвета целей по порядку. */
val TARGET_COLORS = intArrayOf(0xFFE53935.toInt(), 0xFF1E88E5.toInt(), 0xFF43A047.toInt(), 0xFFFB8C00.toInt(), 0xFF8E24AA.toInt())

/** Направление с ([lat1],[lon1]) на ([lat2],[lon2]), градусы от севера по часовой. */
fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val f1 = Math.toRadians(lat1); val f2 = Math.toRadians(lat2); val dl = Math.toRadians(lon2 - lon1)
    val y = sin(dl) * cos(f2)
    val x = cos(f1) * sin(f2) - sin(f1) * cos(f2) * cos(dl)
    return (Math.toDegrees(atan2(y, x)) + 360) % 360
}

/** «С», «СВ»… по направлению. */
fun compassPoint(t: osmand.app.i18n.Strings, deg: Double): String {
    val keys = listOf("app_n", "app_ne", "app_e", "app_se", "app_s", "app_sw", "app_w", "app_nw")
    return t(keys[(((deg + 22.5) % 360) / 45).toInt()])
}

/**
 * Плашка целей сверху: до каждой — расстояние и направление от своего места (нет места — от
 * центра карты). Щелчок — показать цель, крестик — убрать.
 */
@Composable
fun TargetsBar(s: AppSettings, from: Pair<Double, Double>, fromMe: Boolean, onShow: (TargetPoint) -> Unit,
               onRemove: (TargetPoint) -> Unit, modifier: Modifier = Modifier) {
    if (s.targets.isEmpty()) return
    val t = LocalStrings.current
    Surface(modifier, shape = RoundedCornerShape(14.dp), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
            Text(t(if (fromMe) "app_target_from_me" else "app_target_from_center"), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 2.dp))
            for ((i, tg) in s.targets.withIndex()) Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.clickable { onShow(tg) }) {
                Icon(Icons.Filled.Flag, null, tint = Color(TARGET_COLORS[i % TARGET_COLORS.size]), modifier = Modifier.size(18.dp))
                val d = osmand.model.gpx.GpxReader.distanceMeters(from.first, from.second, tg.lat, tg.lon)
                val b = bearing(from.first, from.second, tg.lat, tg.lon)
                Text(tg.name.ifBlank { t("app_target_n", i + 1) }, style = MaterialTheme.typography.bodyMedium)
                Text("${formatLength(t, d, s.units)} · %.0f° %s".format(b, compassPoint(t, b)), style = MaterialTheme.typography.titleSmall)
                Box(Modifier.size(28.dp)) {
                    IconButton(onClick = { onRemove(tg) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Filled.Clear, t("shared_string_remove"), Modifier.size(16.dp)) }
                }
            }
        }
    }
}

/** Шаг кругов-радиусов: «круглое» расстояние ≈ [approxM]. */
fun niceStep(approxM: Double): Double {
    val steps = doubleArrayOf(10.0, 20.0, 50.0, 100.0, 200.0, 250.0, 500.0, 1000.0, 2000.0, 2500.0, 5000.0, 10_000.0, 20_000.0, 25_000.0, 50_000.0, 100_000.0, 200_000.0, 500_000.0)
    return steps.firstOrNull { it >= approxM } ?: steps.last()
}

/** Круг радиусом [r] м вокруг места — точками в сетке 31 (для слоя линий). */
fun circle31(lat: Double, lon: Double, r: Double, n: Int = 96): Pair<IntArray, IntArray> {
    val xs = IntArray(n + 1); val ys = IntArray(n + 1)
    for (k in 0..n) {
        val a = 2 * Math.PI * k / n
        val dLat = r * cos(a) / 111_195.0
        val dLon = r * sin(a) / (111_195.0 * cos(Math.toRadians(lat)))
        xs[k] = osmand.bridge.MercatorMath.x31(lon + dLon); ys[k] = osmand.bridge.MercatorMath.y31(lat + dLat)
    }
    return xs to ys
}
