package osmand.app.ui

import osmand.app.LengthUnits
import osmand.app.i18n.tr
import java.util.Locale

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import osmand.app.RenderStats
import osmand.bridge.Camera
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** Подсказка при наведении мыши. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Hint(text: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(text) } },
        state = rememberTooltipState(),
    ) { content() }
}

@Composable
fun ZoomButtons(onZoomIn: () -> Unit, onZoomOut: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(14.dp), shadowElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Column {
            Hint(tr("app_hint_zoom_in")) {
                IconButton(onClick = onZoomIn, modifier = Modifier.size(48.dp)) { Icon(Icons.Filled.Add, tr("key_event_action_zoom_in")) }
            }
            HorizontalDivider(Modifier.width(48.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Hint(tr("key_event_action_zoom_out")) {
                IconButton(onClick = onZoomOut, modifier = Modifier.size(48.dp)) { Icon(Icons.Filled.Remove, tr("key_event_action_zoom_out")) }
            }
        }
    }
}

/** Компас: стрелка показывает на север; щелчок — север вверх, без наклона. */
@Composable
fun CompassButton(camera: Camera, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Hint(tr("app_hint_north")) {
        Surface(
            onClick = onClick,
            modifier = modifier.size(48.dp),
            shape = CircleShape,
            shadowElevation = 3.dp,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(30.dp).rotate(-camera.azimuth)) {
                    val w = size.width
                    val h = size.height
                    val north = Path().apply {
                        moveTo(w / 2, 0f); lineTo(w * 0.78f, h / 2); lineTo(w * 0.22f, h / 2); close()
                    }
                    val south = Path().apply {
                        moveTo(w / 2, h); lineTo(w * 0.78f, h / 2); lineTo(w * 0.22f, h / 2); close()
                    }
                    drawPath(north, Color(0xFFD32F2F))
                    drawPath(south, Color(0xFF9E9E9E))
                }
            }
        }
    }
}

/** Единица линейки: метров в единице и ключ подписи (строки OsmAnd). */
private class ScaleUnit(val meters: Double, val key: String)

private fun scaleUnits(u: LengthUnits): Pair<ScaleUnit, ScaleUnit> {
    val m = ScaleUnit(1.0, "m")
    val mile = ScaleUnit(1609.344, "mile")
    return when (u) {
        LengthUnits.KM_M -> ScaleUnit(1000.0, "km") to m
        LengthUnits.MI_FT -> mile to ScaleUnit(0.3048, "foot")
        LengthUnits.MI_YD -> mile to ScaleUnit(0.9144, "yard")
        LengthUnits.MI_M -> mile to m
        LengthUnits.NM_M -> ScaleUnit(1852.0, "nm") to m
    }
}

/** Линейка масштаба для центра карты: [metersPerPx] — метров в экранном пикселе. */
@Composable
fun ScaleBar(metersPerPx: Double, units: LengthUnits, night: Boolean, modifier: Modifier = Modifier) {
    if (metersPerPx <= 0 || metersPerPx.isNaN()) return
    val density = LocalDensity.current.density
    val maxMeters = metersPerPx * 110 * density
    val (big, small) = scaleUnits(units)
    val unit = if (maxMeters >= big.meters) big else small
    val maxUnits = maxMeters / unit.meters
    val pow10 = 10.0.pow(floor(log10(maxUnits)))
    val nice = listOf(5.0, 2.0, 1.0).map { it * pow10 }.first { it <= maxUnits }
    val barPx = (nice * unit.meters / metersPerPx).toFloat()
    val color = if (night) Color(0xFFE0E0E0) else Color(0xFF263238)
    val halo = if (night) Color(0xFF202020) else Color.White
    val number = if (nice >= 1) "%.0f".format(Locale.ROOT, nice) else "%s".format(Locale.ROOT, nice)
    Column(modifier) {
        Text(
            "$number ${tr(unit.key)}",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = color,
            modifier = Modifier.padding(start = 2.dp, bottom = 1.dp),
        )
        Canvas(Modifier.width((barPx / density).dp).height(8.dp)) {
            val y = size.height - 1.5.dp.toPx()
            val sw = 2.dp.toPx()
            drawLine(halo, Offset(0f, y), Offset(size.width, y), sw + 3.dp.toPx(), StrokeCap.Round)
            drawLine(color, Offset(0f, y), Offset(size.width, y), sw, StrokeCap.Round)
            drawLine(color, Offset(sw / 2, 0f), Offset(sw / 2, y), sw)
            drawLine(color, Offset(size.width - sw / 2, 0f), Offset(size.width - sw / 2, y), sw)
        }
    }
}

@Composable
fun DebugStats(stats: RenderStats, camera: Camera, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(8.dp), color = Color(0xCC1B1B1B)) {
        Text(
            "%.0f fps · frame %.1f ms · read %.1f ms · %s\nz %.2f · %.5f, %.5f · azimuth %.0f° · tilt %.0f°".format(Locale.ROOT,
                stats.fps, stats.renderMs, stats.readMs, stats.size, camera.zoom, camera.lat, camera.lon,
                camera.azimuth, 90 - camera.elevation,
            ),
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            color = Color.White,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            lineHeight = 15.sp,
        )
    }
}
