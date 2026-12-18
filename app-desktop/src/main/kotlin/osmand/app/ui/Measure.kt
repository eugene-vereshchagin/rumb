package osmand.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.ElevationService
import osmand.app.LengthUnits
import osmand.app.i18n.LocalStrings
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Линейка: точки измерения (null — выключена). */
class MeasureState {
    var points by mutableStateOf<List<Pair<Double, Double>>?>(null)
        private set
    val active: Boolean get() = points != null

    fun start(first: Pair<Double, Double>? = null) { points = listOfNotNull(first) }
    fun add(lat: Double, lon: Double) { points = (points ?: emptyList()) + (lat to lon) }
    fun undo() { points = points?.dropLast(1) }
    fun clear() { points = points?.let { emptyList() } }
    fun close() { points = null }
    fun toggle() { if (active) close() else start() }
}

/** Расстояние по большому кругу, метры. */
fun distanceMeters(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
    val r = 6_371_008.8
    val la1 = Math.toRadians(a.first); val la2 = Math.toRadians(b.first)
    val dLa = la2 - la1; val dLo = Math.toRadians(b.second - a.second)
    val h = sin(dLa / 2).let { it * it } + cos(la1) * cos(la2) * sin(dLo / 2).let { it * it }
    return 2 * r * asin(sqrt(h.coerceIn(0.0, 1.0)))
}

fun pathLength(points: List<Pair<Double, Double>>): Double = points.zipWithNext { a, b -> distanceMeters(a, b) }.sum()

/** Точки вдоль пути через ~[step] м (не больше [max]) — для профиля высот. */
fun samplePath(points: List<Pair<Double, Double>>, step: Double = 30.0, max: Int = 3000): List<Pair<Double, Double>> {
    if (points.size < 2) return points
    val total = pathLength(points)
    val st = maxOf(step, total / max)
    val out = ArrayList<Pair<Double, Double>>()
    for ((a, b) in points.zipWithNext()) {
        val d = distanceMeters(a, b)
        val n = maxOf(1, (d / st).toInt())
        for (i in 0 until n) {
            val f = i.toDouble() / n
            out += (a.first + (b.first - a.first) * f) to (a.second + (b.second - a.second) * f)
        }
    }
    out += points.last()
    return out
}

/** Подъём и спуск, метры (по высотам вдоль пути); null — нет данных высот. */
data class Climb(val ascent: Double, val descent: Double)

fun climbOf(heights: List<Float?>): Climb? {
    val h = heights.filterNotNull()
    if (h.size < 2 || h.size < heights.size / 2) return null
    var up = 0.0; var down = 0.0
    for ((a, b) in h.zipWithNext()) { val d = (b - a).toDouble(); if (d > 0) up += d else down -= d }
    return Climb(up, down)
}

/** Плашка линейки: общая длина, последний отрезок, подъём/спуск; отмена, очистка, закрыть. */
@Composable
fun MeasureBar(m: MeasureState, s: AppSettings, elevation: ElevationService, modifier: Modifier = Modifier) {
    val t = LocalStrings.current
    val pts = m.points ?: return
    val climb by produceState<Climb?>(null, pts) {
        value = null
        if (pts.size >= 2) value = climbOf(elevation.heights(samplePath(pts)))
    }
    Surface(modifier.widthIn(min = 360.dp), shape = RoundedCornerShape(14.dp), shadowElevation = 4.dp,
        color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Straighten, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(horizontal = 12.dp).weight(1f, fill = false)) {
                if (pts.size < 2) {
                    Text(t("app_measure_hint"), style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(t("distance") + ": " + formatLength(t, pathLength(pts), s.units),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    val last = distanceMeters(pts[pts.size - 2], pts.last())
                    val feet = s.units == LengthUnits.MI_FT
                    fun h(v: Double) = "%.0f %s".format(t.locale, if (feet) v / 0.3048 else v, t(if (feet) "foot" else "m"))
                    Text(listOfNotNull(
                        t("shared_string_gpx_points") + ": ${pts.size}",
                        t("app_measure_last", formatLength(t, last, s.units)),
                        climb?.let { "↑ " + h(it.ascent) + "  ↓ " + h(it.descent) },
                    ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Hint(t("shared_string_undo") + " (Backspace)") {
                IconButton(onClick = m::undo, enabled = pts.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, t("shared_string_undo")) }
            }
            Hint(t("shared_string_clear")) {
                IconButton(onClick = m::clear, enabled = pts.isNotEmpty()) { Icon(Icons.Filled.DeleteSweep, t("shared_string_clear")) }
            }
            Hint(t("shared_string_close") + " (Esc)") {
                IconButton(onClick = m::close) { Icon(Icons.Filled.Close, t("shared_string_close")) }
            }
        }
    }
}
