package osmand.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.withContext
import osmand.app.AppSettings
import osmand.app.LengthUnits
import osmand.app.MapController
import osmand.app.i18n.LocalStrings
import osmand.app.places.MarkerIcons
import osmand.app.search.Peak
import osmand.app.search.PeakService
import osmand.app.search.peakLayout
import osmand.bridge.MapPointMarker
import java.io.File

/** Флажки с высотой над вершинами. Расставляются, когда карта остановилась. */
@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
fun PeaksOnMap(svc: PeakService, map: MapController, files: List<File>, s: AppSettings) {
    val t = LocalStrings.current
    val lang = s.labels.locale.ifEmpty { t.tag }
    val px = LocalDensity.current.density
    val peaks by svc.peaks.collectAsState()
    LaunchedEffect(s.peakFlags, files, lang, s.labels.transliterate) {
        if (!s.peakFlags) { svc.clear(); return@LaunchedEffect }
        map.camera.debounce(400).collect { c ->
            if (c.zoom < PeakService.MIN_ZOOM) svc.clear()
            else map.visibleArea { b -> if (b != null) svc.query(b.minLat, b.minLon, b.maxLat, b.maxLon, c.lat, c.lon, files, lang, s.labels.transliterate) }
        }
    }
    val feet = s.units == LengthUnits.MI_FT
    LaunchedEffect(peaks, px, feet) {
        // один список на весь проход: peaks — живое состояние, новый поиск может сменить его между
        // расчётом мест на экране и раскладкой
        val list = peaks
        if (list.isEmpty()) { svc.shown = emptyList(); map.setLayer("peaks", emptyList(), emptyList(), ORDER); return@LaunchedEffect }
        fun text(p: Peak) = "%.0f".format(t.locale, if (feet) p.ele / 0.3048 else p.ele)
        var last: List<MapPointMarker>? = null
        combine(map.camera, map.settled) { _, _ -> }.debounce(350).collect {
            val at = CompletableDeferred<List<Pair<Float, Float>?>>()
            map.project(list.map { it.hit.lat to it.hit.lon }) { at.complete(it) }
            val pos = at.await()
            val marks = withContext(Dispatchers.Default) {
                val lift = 16 * px
                val flags = peakLayout(list, pos, map.widthPx.toFloat(), map.heightPx.toFloat(), lift) { p, named -> MarkerIcons.flagSize(text(p), p.hit.name.takeIf { named }, px) }
                svc.shown = flags
                flags.mapIndexed { i, f -> MapPointMarker(3_000_000 + i, f.peak.hit.lat, f.peak.hit.lon, MarkerIcons.flag(text(f.peak), f.peak.hit.name.takeIf { f.named }, px, lift)) }
            }
            if (marks.map { Triple(it.lat, it.lon, it.icon.key) } != last?.map { Triple(it.lat, it.lon, it.icon.key) }) { last = marks; map.setLayer("peaks", emptyList(), marks, ORDER) }
        }
    }
}

/** Под своими точками, над местами карты. */
private const val ORDER = osmand.bridge.LayerOrder.POI - 20000
