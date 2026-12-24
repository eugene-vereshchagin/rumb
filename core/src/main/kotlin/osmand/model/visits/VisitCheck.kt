package osmand.model.visits

import osmand.model.Roots
import osmand.model.LogEntry
import osmand.model.Point
import osmand.model.PointStatus
import osmand.model.TrackKind
import osmand.model.gpx.GpxReader
import osmand.model.store.DataStore
import osmand.model.withStatus
import java.time.Instant

/**
 * «Был тут?» над хранилищем: визиты треков к точкам, предложения при текущих статусах,
 * применение (статус не ниже стоящего + запись в журнал) и отклонение — по правилам [VisitRules].
 * Автоматика только предлагает (решение 18.12.2026); точки друзей не трогаются.
 */
object VisitCheck {
    /** Визиты треков [trackIds] (только пройденные): трек → точка → как прошёл. */
    fun stats(store: DataStore, trackIds: Collection<String>, config: VisitConfig = VisitConfig(),
              progress: (Int) -> Unit = {}): Map<String, Map<String, VisitStats>> {
        val groups = store.allGroups.associateBy { it.id }
        val roots = Roots.of(store)
        val points = store.allPoints.filter { !it.deleted && it.groupId?.let { g -> groups[g]?.from } == null && !roots.ignored(it) }
        val out = HashMap<String, Map<String, VisitStats>>()
        trackIds.forEachIndexed { i, id ->
            val t = store.track(id)?.takeIf { !it.deleted && !roots.ignored(it) && it.kind == TrackKind.RECORDED } ?: return@forEachIndexed
            runCatching {
                val tl = store.trackFile(t.id).inputStream().buffered().use { GpxReader.readTimeline(it) }
                val v = VisitFinder.find(points, tl) { VisitRules.radius(it.icon ?: it.groupId?.let { g -> groups[g]?.icon }, config) }
                if (v.isNotEmpty()) out[t.id] = v
            }
            progress(i + 1)
        }
        return out
    }

    /** Предложения из посчитанных визитов: без отклонённых и уже записанных в журнал. */
    fun suggestions(store: DataStore, stats: Map<String, Map<String, VisitStats>>, config: VisitConfig = VisitConfig()): List<Suggestion> {
        val rejected = store.visitDecisions.rejected
        val groups = store.allGroups.associateBy { it.id }
        val roots = Roots.of(store)
        return stats.flatMap { (trackId, byPoint) ->
            if (store.track(trackId)?.takeUnless { it.deleted || roots.ignored(it) } == null) return@flatMap emptyList()
            byPoint.mapNotNull { (pid, v) ->
                val p = store.point(pid)?.takeIf { !it.deleted && it.groupId?.let { g -> groups[g]?.from } == null && !roots.ignored(it) } ?: return@mapNotNull null
                if (Suggestion.key(pid, trackId) in rejected) return@mapNotNull null
                if (p.log.any { it.trackId == trackId }) return@mapNotNull null
                VisitRules.suggest(p, trackId, v, config)
            }
        }.sortedWith(compareBy({ !it.confident }, { it.stats.nearTime ?: Long.MAX_VALUE }))
    }

    /**
     * Применить одним коммитом: по времени визита — журнал по порядку, статус только растёт.
     * [choose] — какой статус ставить (null — только журнал). Возвращает точки как были (для отмены).
     */
    fun apply(store: DataStore, list: List<Suggestion>, message: String, logText: (Suggestion) -> String,
              choose: (Suggestion) -> PointStatus? = { it.to }): List<Point> {
        if (list.isEmpty()) return emptyList()
        val before = LinkedHashMap<String, Point>()
        store.change(message) {
            for (sg in list.sortedBy { it.stats.nearTime ?: Long.MAX_VALUE }) {
                val p = store.point(sg.pointId) ?: continue
                before.putIfAbsent(p.id, p)
                val to = choose(sg)?.takeIf { rank(it) > rank(VisitRules.statusOf(p)) }
                val time = Instant.ofEpochMilli(sg.stats.nearTime ?: System.currentTimeMillis()).toString()
                put((if (to != null) p.withStatus(to) else p).copy(log = p.log + LogEntry(time, logText(sg), sg.trackId)))
            }
        }
        return before.values.toList()
    }

    /** Отклонить: по тем же трекам больше не предлагать. */
    fun reject(store: DataStore, list: List<Suggestion>, message: String) {
        if (list.isEmpty()) return
        store.change(message) { put(store.visitDecisions.copy(rejected = store.visitDecisions.rejected + list.map { it.key })) }
    }

    private fun rank(st: PointStatus) = when (st) {
        PointStatus.PLANNED -> 0
        PointStatus.VERIFIED -> 2
        else -> -1
    }
}
