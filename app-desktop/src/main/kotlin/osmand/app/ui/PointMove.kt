package osmand.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.i18n.LocalStrings
import osmand.model.Point

/**
 * Перенос своей точки, как в OsmAnd: карта двигается под крестиком в центре, «Применить» ставит
 * точку под крестик. Панель на это время убрана и возвращается после.
 */
class PointMoveState {
    var point by mutableStateOf<Point?>(null)
        private set
    /** Панель, которая была открыта до переноса. */
    private var panelBefore: Panel? = null
    val active: Boolean get() = point != null

    fun start(p: Point, panel: Panel?) { if (!active) panelBefore = panel; point = p }

    /** Закончить; возвращает панель, которую надо открыть снова. */
    fun finish(): Panel? { point = null; return panelBefore.also { panelBefore = null } }

    companion object {
        /** Ближе — точку не двигали (карта ставит центр с точностью до сантиметров). */
        const val MIN_METERS = 0.1

        /** Дальше — высота и адрес старого места уже не годятся. */
        const val SAME_PLACE_METERS = 50.0

        /** Точка на новом месте; null — её не сдвинули. */
        fun movedTo(p: Point, lat: Double, lon: Double): Point? =
            distanceMeters(p.lat to p.lon, lat to lon).let { d ->
                when {
                    d < MIN_METERS -> null
                    d <= SAME_PLACE_METERS -> p.copy(lat = lat, lon = lon)
                    else -> p.copy(lat = lat, lon = lon, ele = null, address = null)
                }
            }
    }
}

/** Плашка переноса: имя точки, на сколько сдвинута и куда; «Отмена» и «Применить». */
@Composable
fun PointMoveBar(p: Point, lat: Double, lon: Double, s: AppSettings, onCancel: () -> Unit, onApply: () -> Unit, modifier: Modifier = Modifier) {
    val t = LocalStrings.current
    val d = distanceMeters(p.lat to p.lon, lat to lon)
    Surface(modifier.widthIn(min = 360.dp, max = 640.dp), shape = RoundedCornerShape(14.dp), shadowElevation = 4.dp,
        color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Row(Modifier.padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.OpenWith, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(horizontal = 12.dp).weight(1f, fill = false)) {
                Text(p.name.ifBlank { t("app_no_name") }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (d < PointMoveState.MIN_METERS) t("app_point_move_hint")
                    else t("app_point_moved", formatLength(t, d, s.units)) + " · " + s.coordFormat.format(lat, lon),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Hint("Esc") { TextButton(onClick = onCancel) { Text(t("shared_string_cancel")) } }
            Hint("Enter") { Button(onClick = onApply) { Text(t("shared_string_apply")) } }
        }
    }
}
