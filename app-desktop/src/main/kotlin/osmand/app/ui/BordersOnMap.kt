package osmand.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.debounce
import osmand.app.AppSettings
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.search.BorderService
import osmand.bridge.LayerOrder
import osmand.bridge.MapTrackLine
import osmand.bridge.search.BorderKind
import java.io.File

/** Как рисуется граница: цвет и толщина (в dp). Таких ярких цветов у дорог и рек на карте нет. */
private class BorderLook(val argb: Int, val width: Float)

private val BorderKind.look get() = when (this) {
    BorderKind.COUNTRY -> BorderLook(0xFFD5006D.toInt(), 6f)
    BorderKind.REGION -> BorderLook(0xFF7B1FA2.toInt(), 3.5f)
}

val BorderKind.titleKey get() = when (this) { BorderKind.COUNTRY -> "app_borders_countries"; BorderKind.REGION -> "app_borders_regions" }

/** Подсвеченные границы стран и регионов — линиями по рельефу. */
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
fun BordersOnMap(svc: BorderService, map: MapController, files: List<File>, s: AppSettings) {
    val px = LocalDensity.current.density
    LaunchedEffect(s.borders, s.borderKinds, files) {
        if (!s.borders) { svc.clear(); return@LaunchedEffect }
        map.camera.debounce(300).collect { c ->
            map.visibleArea { b -> if (b != null) svc.query(b.minLat, b.minLon, b.maxLat, b.maxLon, c.lat, c.lon, c.zoom.toInt(), s.borderKinds, files) }
        }
    }
    val lines by svc.lines.collectAsState()
    val camera by map.camera.collectAsState()
    val wide = tiltWidth(camera.elevation)
    LaunchedEffect(lines, px, wide) {
        // слой у каждого вида свой: граница страны — поверх границ регионов
        for (k in BorderKind.entries) map.setLayer("borders-${k.name}", lines.withIndex().filter { it.value.kind == k }.map { (i, l) ->
            MapTrackLine(4_000_000 + i, l.x31, l.y31, k.look.argb, k.look.width * wide * px, outlineArgb = 0xD0FFFFFF.toInt())
        }, emptyList(), LayerOrder.BORDERS + k.ordinal * 1000)
    }
}

/** Во сколько раз толще на наклонённой карте: в перспективе линии сужаются. Ступенями — чтобы не перестраивать при каждом кадре. */
internal fun tiltWidth(elevation: Float): Float = 1f + Math.round((90f - elevation.coerceIn(10f, 90f)) / 20f) * 0.25f

/** Какие границы подсвечивать; хоть одни остаются — выключает всё переключатель. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BorderKinds(s: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (k in BorderKind.entries) FilterChip(k in s.borderKinds, onClick = {
            onChange { val v = if (k in it.borderKinds) it.borderKinds - k else it.borderKinds + k; if (v.isEmpty()) it else it.copy(borderKinds = v) }
        }, label = { Text(t(k.titleKey)) })
    }
}
