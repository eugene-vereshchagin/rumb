package osmand.model

import osmand.model.gpx.GpxReader
import osmand.model.store.DataStore
import osmand.model.visits.Suggestion
import osmand.model.visits.VisitFinder
import osmand.model.visits.VisitRules
import java.io.File
import kotlin.test.Test

/** Прогон «был тут» по настоящему хранилищу (-Dosmand.visitsStore=<папка>); печатает только счётчики. */
class RefVisitsTest {
    @Test
    fun wholeArchive() {
        val dir = System.getProperty("osmand.visitsStore")?.let(::File) ?: return
        DataStore.open(dir).use { store ->
            val groups = store.allGroups.associateBy { it.id }
            val points = store.allPoints.filter { !it.deleted }
            val t0 = System.nanoTime()
            val all = ArrayList<Suggestion>()
            var tracks = 0; var trkpts = 0L
            for (tr in store.allTracks.filter { !it.deleted && it.kind == TrackKind.RECORDED }) {
                val tl = store.trackFile(tr.id).inputStream().buffered().use { GpxReader.readTimeline(it) }
                tracks++; trkpts += tl.size
                VisitFinder.find(points, tl) { VisitRules.radius(it.icon ?: it.groupId?.let { g -> groups[g]?.icon }) }
                    .forEach { (pid, v) -> VisitRules.suggest(points.first { it.id == pid }, tr.id, v)?.let(all::add) }
            }
            val ms = (System.nanoTime() - t0) / 1_000_000
            println("треков: $tracks, точек записи: $trkpts, точек: ${points.size}, за $ms мс")
            println("предложений: ${all.size}, точек затронуто: ${all.map { it.pointId }.distinct().size}, уверенных: ${all.count { it.confident }}")
            println("по переходам: " + all.groupingBy { "${it.from}→${it.to ?: "журнал"}" }.eachCount())
            println("с временем: ${all.count { it.stats.stayMillis != null }}, задержка ≥20 мин: ${all.count { (it.stats.stayMillis ?: 0) >= VisitRules.STAY_VERIFIED_MS }}")
        }
    }
}
