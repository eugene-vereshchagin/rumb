package osmand.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import osmand.app.i18n.tr
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.util.Locale
import kotlin.math.roundToInt

/** Место на карте, по которому щёлкнули правой кнопкой. */
data class MapPick(val pos: Offset, val lat: Double, val lon: Double) {
    val coords: String get() = "%.6f, %.6f".format(Locale.ROOT, lat, lon)
}

/** Меню точки карты: координаты (копировать) и новая точка в «Моих местах». */
@Composable
fun MapContextMenu(pick: MapPick, onDismiss: () -> Unit, onAddPoint: (MapPick) -> Unit) {
    Box(Modifier.offset { IntOffset(pick.pos.x.roundToInt(), pick.pos.y.roundToInt()) }) {
        DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
            TrackPopup()
            DropdownMenuItem(
                text = { Text(pick.coords) },
                leadingIcon = { Icon(Icons.Filled.ContentCopy, tr("shared_string_copy")) },
                onClick = {
                    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(pick.coords), null) }
                    onDismiss()
                },
            )
            DropdownMenuItem(
                text = { Text(tr("favourites_context_menu_add")) },
                leadingIcon = { Icon(Icons.Filled.StarOutline, null) },
                onClick = { onDismiss(); onAddPoint(pick) },
            )
        }
    }
}
