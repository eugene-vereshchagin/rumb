package osmand.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import osmand.app.AppSettings
import osmand.app.LengthUnits
import osmand.app.TrackColoring
import osmand.app.i18n.LocalStrings
import osmand.app.places.PlacesController
import osmand.model.gpx.TrackProfile

/** Что на графике. */
private enum class ChartKind(val key: String) { ELE("app_chart_ele"), SLOPE("app_chart_slope"), SPEED("app_chart_speed") }

/**
 * Анализ трека в карточке: сводка (набор, сброс, высоты, уклон, время), график высоты, уклона
 * или скорости (наведение показывает место на карте), раскраска трека на карте.
 */
@Composable
fun TrackAnalysis(
    trackId: String, places: PlacesController, map: osmand.app.MapController, s: AppSettings,
    onSettings: ((AppSettings) -> AppSettings) -> Unit,
) {
    val t = LocalStrings.current
    var profile by remember(trackId) { mutableStateOf<TrackProfile?>(null) }
    var loading by remember(trackId) { mutableStateOf(true) }
    LaunchedEffect(trackId) { profile = places.profile(trackId); loading = false }
    val p = profile ?: run {
        if (loading) Text(t("app_chart_loading"), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        return
    }
    val stats = remember(p) {
        val (up, down) = p.climbDescent()
        val slope = p.slope().filter { !it.isNaN() }
        Triple(up to down, p.eleRange(), p98(slope.map { kotlin.math.abs(it) }))
    }
    SectionDivider()
    SectionTitle(t("app_track_analysis"))
    if (p.hasEle) {
        InfoLine(t("app_climb_descent"), "↗ %.0f %s  ↘ %.0f %s".format(stats.first.first, t("m"), stats.first.second, t("m")))
        stats.second?.let { (lo, hi) -> InfoLine(t("app_ele_range"), "%.0f – %.0f %s".format(lo, hi, t("m"))) }
        stats.third?.let { InfoLine(t("app_max_slope"), "%.0f %%".format(it)) }
    }
    if (p.hasTime) {
        val moving = p.movingMs()
        if (moving > 0) {
            InfoLine(t("app_moving_time"), formatClock(moving))
            InfoLine(t("app_avg_speed"), speedText(p.length / (moving / 1000.0), s.units, t))
        }
        p98(p.speed().filter { !it.isNaN() })?.let { InfoLine(t("app_max_speed"), speedText(it, s.units, t)) }
    }
    Intervals(trackId, p, s)
    val kinds = ChartKind.entries.filter { (it != ChartKind.SPEED || p.hasTime) && (it == ChartKind.SPEED || p.hasEle) }
    if (kinds.isEmpty()) return
    var kind by remember(trackId) { mutableStateOf(kinds.first()) }
    if (kind !in kinds) kind = kinds.first()
    ChoiceRow(t("app_chart"), kinds.map { Choice(it, t(it.key)) }, kind) { kind = it }
    val values = remember(p, kind) {
        when (kind) {
            ChartKind.ELE -> p.smoothEle(20.0)
            ChartKind.SLOPE -> p.slope()
            ChartKind.SPEED -> p.speed().map { if (it.isNaN()) it else it * 3.6 }.toDoubleArray()
        }
    }
    val unit = when (kind) { ChartKind.ELE -> t("m"); ChartKind.SLOPE -> "%"; ChartKind.SPEED -> t("km_h") }
    var cursor by remember(trackId, kind) { mutableStateOf<Int?>(null) }
    LaunchedEffect(cursor) {
        val i = cursor
        val dot = i?.let { osmand.bridge.MapPointMarker(990001, p.lat[it], p.lon[it], osmand.app.places.MarkerIcons.measureDot(28, 0xFFE53935.toInt())) }
        map.setLayer("track-cursor", emptyList(), listOfNotNull(dot), osmand.bridge.LayerOrder.TARGETS)
    }
    androidx.compose.runtime.DisposableEffect(trackId) { onDispose { map.setLayer("track-cursor", emptyList(), emptyList(), osmand.bridge.LayerOrder.TARGETS) } }
    Chart(p, values, unit, s.units, cursor, onCursor = { cursor = it },
        modifier = Modifier.fillMaxWidth().height(160.dp).padding(horizontal = 16.dp, vertical = 6.dp))
    cursor?.let { i ->
        val v = values[i]
        Text("${formatLength(t, p.dist[i], s.units)} · ${if (v.isNaN()) "—" else "%.0f %s".format(v, unit)}" +
            (if (kind != ChartKind.ELE && !p.ele[i].isNaN()) " · %.0f %s".format(p.ele[i], t("m")) else ""),
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp))
    }
    ChoiceRow(t("app_track_coloring"), TrackColoring.entries.filter { it != TrackColoring.SPEED || p.hasTime }.filter { it == TrackColoring.NONE || it == TrackColoring.SPEED || p.hasEle }
        .map { Choice(it, t(it.key)) }, s.trackColoring) { v -> onSettings { it.copy(trackColoring = v) } }
}

/** Разбор по отрезкам пути (как «Анализ по интервалам» в OsmAnd): время, набор, сброс, скорость. */
@Composable
private fun Intervals(trackId: String, p: TrackProfile, s: AppSettings) {
    val t = LocalStrings.current
    val unit = if (s.units == LengthUnits.KM_M) 1000.0 else 1609.344
    val steps = listOf(1, 2, 5, 10, 25, 50, 100).filter { p.length / (it * unit) in 1.0..100.0 }
    if (steps.isEmpty()) return
    var step by remember(trackId) { mutableStateOf(0) }
    ChoiceRow(t("app_intervals"), listOf(Choice(0, t("app_intervals_off"))) + steps.map { Choice(it, "$it " + t(if (s.units == LengthUnits.KM_M) "km" else "mile")) }, step) { step = it }
    if (step == 0) return
    for (i in remember(p, step) { osmand.model.gpx.TrackEdit.intervals(p, step * unit) }) InfoLine(
        "${(i.from / unit).toInt()} – ${formatLength(t, i.to, s.units)}",
        listOfNotNull(i.timeMs?.let { formatClock(it) }, i.timeMs?.let { speedText((i.to - i.from) / (it / 1000.0), s.units, t) },
            if (p.hasEle) "↗ %.0f  ↘ %.0f %s".format(i.up, i.down, t("m")) else null).joinToString(" · "))
}

/** «Наибольшее» без выбросов GPS: 98-й процентиль. */
private fun p98(v: List<Double>): Double? = if (v.isEmpty()) null else v.sorted()[((v.size - 1) * 0.98).toInt()]

private fun speedText(ms: Double, units: LengthUnits, t: osmand.app.i18n.Strings): String =
    if (units == LengthUnits.KM_M) "%.1f %s".format(ms * 3.6, t("km_h")) else "%.1f %s".format(ms * 2.23694, t("mile_per_hour"))

@Composable
private fun Chart(p: TrackProfile, v: DoubleArray, unit: String, units: LengthUnits, cursor: Int?, onCursor: (Int?) -> Unit, modifier: Modifier) {
    val t = LocalStrings.current
    val measurer = rememberTextMeasurer()
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val label = MaterialTheme.colorScheme.onSurfaceVariant
    val finite = v.filter { !it.isNaN() }
    if (finite.isEmpty() || p.length <= 0) return
    var lo = finite.min(); var hi = finite.max()
    if (hi - lo < 1) { hi += 0.5; lo -= 0.5 }
    val pad = (hi - lo) * 0.08; lo -= pad; hi += pad
    val left = 44f
    Canvas(modifier.pointerInput(p, v) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                val pos = e.changes.first().position
                if (e.type == PointerEventType.Exit) { onCursor(null); continue }
                val w = size.width - left
                if (w <= 0 || pos.x < left) continue
                onCursor(p.indexAt((pos.x - left) / w * p.length))
            }
        }
    }) {
        val w = size.width - left; val h = size.height - 16f
        fun x(i: Int) = left + (p.dist[i] / p.length * w).toFloat()
        fun y(d: Double) = ((hi - d) / (hi - lo) * h).toFloat()
        // сетка и подписи значений
        for (k in 0..2) {
            val d = lo + pad + (hi - lo - 2 * pad) * k / 2
            val yy = y(d)
            drawLine(grid, Offset(left, yy), Offset(size.width, yy), 1f)
            drawText(measurer, "%.0f".format(d), Offset(0f, yy - 8f), TextStyle(fontSize = 10.sp, color = label))
        }
        if (lo < 0 && hi > 0) drawLine(label, Offset(left, y(0.0)), Offset(size.width, y(0.0)), 1f)
        drawText(measurer, unit, Offset(0f, h + 2f), TextStyle(fontSize = 10.sp, color = label))
        drawText(measurer, formatLength(t, p.length, units), Offset(size.width - 60f, h + 2f), TextStyle(fontSize = 10.sp, color = label))
        // линия (с пропусками, где значения нет); не больше ~1 точки на пиксель
        val step = maxOf(1, p.size / (w.toInt() * 2).coerceAtLeast(1))
        val path = Path()
        var open = false
        var i = 0
        while (i < p.size) {
            val d = v[i]
            if (d.isNaN()) open = false
            else if (!open) { path.moveTo(x(i), y(d)); open = true } else path.lineTo(x(i), y(d))
            i += step
        }
        drawPath(path, line, style = Stroke(2f))
        cursor?.let { c ->
            drawLine(Color(0xFFE53935), Offset(x(c), 0f), Offset(x(c), h), 1.5f)
            if (!v[c].isNaN()) drawCircle(Color(0xFFE53935), 4f, Offset(x(c), y(v[c])))
        }
    }
}
