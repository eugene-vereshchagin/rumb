package osmand.model.store

import osmand.model.Group
import osmand.model.Point
import osmand.model.PointSource
import osmand.model.PointStatus
import osmand.model.cleanup.Duplicates
import osmand.model.cleanup.ImportSort
import osmand.model.gpx.GpxReader
import osmand.model.importer.OsmAndImporter
import osmand.model.newId
import osmand.model.withStatus

/** Что сделал перевод хранилища на формат 20.12.2026. */
data class UpgradeReport(
    val shapes: Int = 0,
    val sources: Int = 0,
    val urls: Int = 0,
    val trackPoints: Int = 0,
    val linkedExisting: Int = 0,
)

/**
 * Перевод хранилища на формат 20.12.2026 (одним коммитом; повторный запуск ничего не меняет):
 * - форма значка по статусу: круг — по умолчанию (не записывается), квадрат — «был»;
 *   восьмиугольник у «проверено» становится квадратом, у точки без статуса остаётся (особая);
 * - папка источника импорта из первой строки описания → `source.from`;
 * - ссылки на места ([urls]: id точки → адрес) → `source.url`;
 * - путевые точки треков → точки со ссылкой на трек в группе «Импорт»; если такая точка уже
 *   есть в избранном (ближе [near] м с похожим именем), ссылка на трек ставится ей.
 */
object FormatUpgrade {
    fun run(store: DataStore, urls: Map<String, String> = emptyMap(), near: Double = 30.0): UpgradeReport {
        var shapes = 0; var sources = 0; var urlN = 0; var tp = 0; var linked = 0
        store.change("Формат 20.12.2026: форма по статусу, источник точек, точки треков") {
            val live = store.allPoints.filter { !it.deleted }.associateBy { it.id }.toMutableMap()
            for (p0 in live.values.toList()) {
                var p = p0
                val st = p.status
                val bg = if (st == PointStatus.VERIFIED && p.background == PointStatus.SPECIAL_BACKGROUND) null else p.background
                p = p.copy(background = bg).withStatus(st)
                if (p.background != p0.background) shapes++
                val moved = ImportSort.moveSourceLine(p)
                if (moved !== p) sources++
                p = moved
                urls[p.id]?.let { u ->
                    if (p.source?.url == null) { p = p.copy(source = (p.source ?: PointSource()).copy(url = u)); urlN++ }
                }
                // «SEEN» в файле читается как VERIFIED — переписать и такие
                if (p != p0 || p.status == PointStatus.VERIFIED) { put(p); live[p.id] = p }
            }
            // точки треков
            val hasTrackPoints = live.values.mapNotNull { it.source?.trackId }.toSet()
            var importGroup: Group? = store.allGroups.firstOrNull { !it.deleted && it.name == ImportSort.GROUP_NAME }
            for (t in store.allTracks.filter { !it.deleted && it.stats.waypoints > 0 && it.id !in hasTrackPoints }) {
                val f = store.trackFile(t.id).takeIf { it.isFile } ?: continue
                val wpts = f.inputStream().buffered().use { GpxReader.readFavorites(it) }.waypoints
                for (w in wpts) {
                    val same = live.values.firstOrNull {
                        it.source?.trackId == null &&
                            Duplicates.distance(it.lat, it.lon, w.lat, w.lon) <= near &&
                            (w.name.isBlank() || Duplicates.similarity(Duplicates.normalize(it.name), Duplicates.normalize(w.name)) >= 0.6)
                    }
                    if (same != null) {
                        val p = same.copy(source = (same.source ?: PointSource()).copy(trackId = t.id))
                        put(p); live[p.id] = p; linked++
                        continue
                    }
                    val g = importGroup ?: Group(newId(), ImportSort.GROUP_NAME, "#9e9e9e", "special_star").also { put(it); importGroup = it }
                    val p = OsmAndImporter.trackPoints(t, listOf(w), g.id).single()
                    put(p); live[p.id] = p; tp++
                }
            }
        }
        return UpgradeReport(shapes, sources, urlN, tp, linked)
    }
}
