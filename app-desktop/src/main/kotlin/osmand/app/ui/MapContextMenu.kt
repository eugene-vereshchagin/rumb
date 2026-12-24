package osmand.app.ui

import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.EditNote

import androidx.compose.material.icons.filled.Directions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import osmand.app.i18n.LocalStrings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import osmand.app.i18n.tr
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenWith
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import kotlin.math.roundToInt

/** Место на карте, по которому щёлкнули; у объекта карты — название и подробности (тег → значение). */
data class MapPick(val pos: Offset, val lat: Double, val lon: Double, val title: String? = null,
                   val info: List<Pair<String, String>> = emptyList(),
                   /** Своя точка: меню точки (как в OsmAnd), а не места на карте. */
                   val point: osmand.model.Point? = null,
                   /** Свой трек под мышью: id и имя. */
                   val track: Pair<String, String>? = null)

/** Действия со своей точкой из меню на карте. */
class PointMenuActions(
    val onEdit: (osmand.model.Point) -> Unit,
    val onMove: (osmand.model.Point) -> Unit,
    val onStatus: (osmand.model.Point, osmand.model.PointStatus?) -> Unit,
    val onAddPhoto: (osmand.model.Point) -> Unit,
    val onDelete: (osmand.model.Point) -> Unit,
    val data: osmand.app.places.PlacesData? = null,
)

/** Меню точки карты: координаты и высота (копировать), новая точка в «Моих местах». */
@Composable
fun MapContextMenu(
    pick: MapPick, format: osmand.app.CoordFormat, units: osmand.app.LengthUnits, elevation: osmand.app.ElevationService,
    onDismiss: () -> Unit, onOpenMaps: () -> Unit, onMeasure: (MapPick) -> Unit, onAddPoint: (MapPick) -> Unit,
    /** Маршрут: 0 — отсюда, 1 — сюда, 2 — через. */
    onRoute: (Int) -> Unit = {},
    onTarget: (MapPick) -> Unit = {},
    onAvoid: ((MapPick) -> Unit)? = null,
    /** Заметка OSM: (место, это правка места с карты). */
    onNote: ((MapPick, Boolean) -> Unit)? = null,
    /** Крестик в центре включён — пункт «Убрать крестик». */
    onHideCenter: (() -> Unit)? = null,
    /** Действия со своей точкой ([MapPick.point]). */
    pointActions: PointMenuActions? = null,
    /** Открыть карточку трека [MapPick.track]. */
    onTrack: (String) -> Unit = {},
) {
    val point = pick.point?.takeIf { pointActions != null }
    val coords = format.format(pick.lat, pick.lon)
    // высота: null — ещё считается, NaN — нет файла высот для этого места
    val height by produceState<Float?>(null, pick) { value = elevation.height(pick.lat, pick.lon) ?: Float.NaN }
    val feet = units == osmand.app.LengthUnits.MI_FT
    val t = LocalStrings.current
    val heightText = height?.takeIf { !it.isNaN() }?.let {
        "%.0f %s".format(t.locale, if (feet) it / 0.3048f else it, t(if (feet) "foot" else "m"))
    }
    fun copy(text: String) = runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
    Box(Modifier.offset { IntOffset(pick.pos.x.roundToInt(), pick.pos.y.roundToInt()) }) {
        DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
            TrackPopup()
            // объект карты: название, тип, подробности
            if (pick.title != null || pick.info.isNotEmpty()) {
                androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).widthIn(max = 360.dp)) {
                    pick.title?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                    for ((k, v) in pick.info) {
                        val label = when (k) {
                            "type" -> null
                            "ele" -> tr("altitude")
                            "opening_hours" -> tr("opening_hours")
                            "phone", "contact:phone" -> tr("phone")
                            "website", "contact:website" -> tr("website")
                            "description" -> tr("shared_string_description")
                            else -> k.substringAfter(':').replace('_', ' ')
                        }
                        Text(if (label == null) v else "$label: $v", style = if (label == null) MaterialTheme.typography.bodyMedium
                            else MaterialTheme.typography.bodySmall, color = if (label == null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                androidx.compose.material3.HorizontalDivider()
            }
            pick.track?.let { (id, name) ->
                DropdownMenuItem(text = { Text(tr("app_track_card", name)) }, leadingIcon = { Icon(Icons.Filled.Timeline, null) }, onClick = { onDismiss(); onTrack(id) })
                androidx.compose.material3.HorizontalDivider()
            }
            // частое — кнопками в один ряд (один щелчок после правой кнопки), редкое — списком ниже
            androidx.compose.foundation.layout.Row(Modifier.padding(horizontal = 8.dp)) {
                @Composable fun Act(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
                    Hint(label) {
                        androidx.compose.material3.FilledTonalIconButton(onClick = { onDismiss(); onClick() }, modifier = Modifier.padding(2.dp)) {
                            Icon(icon, label)
                        }
                    }
                }
                if (point != null) Act(tr("shared_string_edit"), Icons.Filled.Edit) { pointActions!!.onEdit(point) }
                else Act(tr("favourites_context_menu_add"), Icons.Filled.StarOutline) { onAddPoint(pick) }
                Act(tr("app_route_to_here"), androidx.compose.material.icons.Icons.Filled.Directions) { onRoute(1) }
                Act(tr("app_target_set"), Icons.Filled.Flag) { onTarget(pick) }
                Act(tr("app_measure_from_here"), Icons.Filled.Straighten) { onMeasure(pick) }
                if (point != null) ShareButton(point.lat, point.lon, point.name, coords, point, pointActions!!.data)
                else Act(tr("shared_string_copy") + ": " + coords, Icons.Filled.ContentCopy) { copy(coords) }
            }
            if (point != null) {
                val a = pointActions!!
                // статус — одним щелчком, как значок формы в OsmAnd
                androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 12.dp).widthIn(max = 420.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
                    for (st in listOf<osmand.model.PointStatus?>(null) + osmand.model.PointStatus.entries) {
                        androidx.compose.material3.FilterChip(point.status == st, onClick = { onDismiss(); a.onStatus(point, st) },
                            label = { Text(t.statusName(st), style = MaterialTheme.typography.bodySmall) })
                    }
                }
                DropdownMenuItem(text = { Text(tr("app_point_move")) }, leadingIcon = { Icon(Icons.Filled.OpenWith, null) },
                    onClick = { onDismiss(); a.onMove(point) })
                DropdownMenuItem(text = { Text(tr("app_photo_add")) }, leadingIcon = { Icon(Icons.Filled.AddAPhoto, null) },
                    onClick = { onDismiss(); a.onAddPhoto(point) })
                androidx.compose.material3.HorizontalDivider()
            }
            DropdownMenuItem(
                text = { Text(coords) },
                leadingIcon = { Icon(Icons.Filled.ContentCopy, tr("shared_string_copy")) },
                onClick = { copy(coords); onDismiss() },
            )
            when {
                heightText != null -> DropdownMenuItem(
                    text = { Text(tr("app_elevation_value", heightText)) },
                    leadingIcon = { Icon(Icons.Filled.Terrain, tr("altitude")) },
                    onClick = { copy(heightText.substringBefore(' ')); onDismiss() },
                )
                height == null -> DropdownMenuItem(text = { Text(tr("altitude") + ": …") }, leadingIcon = { Icon(Icons.Filled.Terrain, null) },
                    onClick = {}, enabled = false)
                // нет файла высот — подсказка, где взять
                else -> DropdownMenuItem(
                    text = { Text(tr("app_elevation_none"), style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Filled.Terrain, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = { onDismiss(); onOpenMaps() },
                )
            }
            for ((n, key) in listOf("app_route_from_here", "app_route_to_here", "app_route_via").withIndex()) if (n != 1) DropdownMenuItem(
                text = { Text(tr(key)) },
                leadingIcon = { Icon(androidx.compose.material.icons.Icons.Filled.Directions, null) },
                onClick = { onDismiss(); onRoute(n) },
            )
            if (onAvoid != null) DropdownMenuItem(
                text = { Text(tr("app_avoid_road")) },
                leadingIcon = { Icon(Icons.Filled.Block, null) },
                onClick = { onDismiss(); onAvoid(pick) },
            )
            if (onNote != null) {
                if (point == null && (pick.title != null || pick.info.isNotEmpty())) DropdownMenuItem(
                    text = { Text(tr("app_osm_poi_edit")) },
                    leadingIcon = { Icon(Icons.Filled.EditNote, null) },
                    onClick = { onDismiss(); onNote(pick, true) },
                )
                DropdownMenuItem(
                    text = { Text(tr("app_osm_note_here")) },
                    leadingIcon = { Icon(Icons.Filled.EditNote, null) },
                    onClick = { onDismiss(); onNote(pick, false) },
                )
            }
            if (point != null) {
                androidx.compose.material3.HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(tr("shared_string_delete"), color = MaterialTheme.colorScheme.error) },
                    leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                    onClick = { onDismiss(); pointActions!!.onDelete(point) },
                )
            }
            if (onHideCenter != null) DropdownMenuItem(
                text = { Text(tr("app_center_mark_hide")) },
                leadingIcon = { Icon(Icons.Filled.Add, null) },
                onClick = { onDismiss(); onHideCenter() },
            )
        }
    }
}
