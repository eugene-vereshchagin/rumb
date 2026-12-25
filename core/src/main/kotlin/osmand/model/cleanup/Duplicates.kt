package osmand.model.cleanup

import kotlinx.serialization.Serializable
import osmand.model.LogEntry
import osmand.model.Point
import osmand.model.PointSource
import osmand.model.PointStatus
import osmand.model.visits.VisitRules
import osmand.model.withStatus
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Решения «Разбора данных» (`state/cleanup.json`): пары точек «это разные» больше не предлагаются;
 * [importGroups] — папка источника импорта («Яндекс › Еда») → id группы, куда автор её разбирает;
 * [ignoredStops] — стоянки без точки, которые не нужны; [notTags] — префиксы имён «не метка».
 */
@Serializable
data class CleanupDecisions(
    val distinct: Set<String> = emptySet(),
    val importGroups: Map<String, String> = emptyMap(),
    /** Стоянки на треках «не предлагать» (`TrackStop.key`: «трек@начало»). */
    val ignoredStops: Set<String> = emptySet(),
    /** Префиксы имён, которые не метки. */
    val notTags: Set<String> = emptySet(),
) {
    companion object {
        /** Ключ пары: id через «|», по возрастанию — порядок точек не важен. */
        fun pairKey(a: String, b: String): String = if (a <= b) "$a|$b" else "$b|$a"
    }
}

/** Возможный дубль: две точки рядом или с похожими именами. */
data class DuplicatePair(val a: Point, val b: Point, val distance: Double, val similarity: Double) {
    val key get() = CleanupDecisions.pairKey(a.id, b.id)
}

/** Поиск дублей и слияние точек. */
object Duplicates {
    private const val M_PER_DEG = 111_320.0

    /**
     * Пары возможных дублей: ближе [near] метров — всегда; до [similarNear] — если имена похожи
     * не меньше [minSimilarity]. Удалённые точки и пары из [distinct] не берутся. Ближние — первыми.
     */
    fun find(
        points: List<Point>,
        near: Double = 50.0,
        similarNear: Double = 300.0,
        minSimilarity: Double = 0.7,
        distinct: Set<String> = emptySet(),
    ): List<DuplicatePair> {
        val live = points.filter { !it.deleted }
        if (live.size < 2) return emptyList()
        val reach = maxOf(near, similarNear)
        val cellLat = reach / M_PER_DEG
        val grid = HashMap<Long, MutableList<Int>>()
        fun cellOf(lat: Double, lon: Double): Pair<Int, Int> {
            val cy = floor(lat / cellLat).toInt()
            val cellLon = reach / (M_PER_DEG * cos(Math.toRadians(cy * cellLat)).coerceAtLeast(0.01))
            return cy to floor(lon / cellLon).toInt()
        }
        fun key(y: Int, x: Int) = (y.toLong() shl 32) or (x.toLong() and 0xffffffffL)
        live.forEachIndexed { i, p -> val (y, x) = cellOf(p.lat, p.lon); grid.getOrPut(key(y, x)) { ArrayList() } += i }
        val names = live.map { normalize(it.name) }
        val out = ArrayList<DuplicatePair>()
        live.forEachIndexed { i, p ->
            val (y, x) = cellOf(p.lat, p.lon)
            for (dy in -1..1) for (dx in -2..2) {
                val list = grid[key(y + dy, x + dx)] ?: continue
                for (j in list) {
                    if (j <= i) continue
                    val q = live[j]
                    val d = distance(p.lat, p.lon, q.lat, q.lon)
                    if (d > reach) continue
                    val sim = similarity(names[i], names[j])
                    if (d <= near || (d <= similarNear && sim >= minSimilarity)) {
                        if (CleanupDecisions.pairKey(p.id, q.id) !in distinct) out += DuplicatePair(p, q, d, sim)
                    }
                }
            }
        }
        return out.sortedWith(compareBy<DuplicatePair> { it.distance }.thenByDescending { it.similarity })
    }

    /** Имя для сравнения: строчные буквы и цифры, остальное — пробел. */
    fun normalize(s: String): String = s.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
        .split(' ').filter { it.isNotEmpty() }.joinToString(" ")

    /** Похожесть имён 0…1: коэффициент Дайса по парам букв (порядок слов не важен). */
    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        fun grams(s: String): List<String> = s.split(' ').flatMap { w -> if (w.length < 2) listOf(w) else (0 until w.length - 1).map { w.substring(it, it + 2) } }
        val ga = grams(a); val gb = grams(b).toMutableList()
        var common = 0
        for (g in ga) { val k = gb.indexOf(g); if (k >= 0) { common++; gb.removeAt(k) } }
        return 2.0 * common / (ga.size + grams(b).size)
    }

    private fun rank(s: PointStatus) = when (s) {
        PointStatus.PLANNED -> 0
        PointStatus.VERIFIED -> 2
        else -> -1
    }

    /**
     * Слить [drop] в [keep]: имя, значок и цвет — у [keep] (пустые берутся у [drop]); описания —
     * оба без повторов; адрес, высота — первый непустой; время — раннее; метки и расширения —
     * вместе; журналы — вместе по времени плюс запись о слиянии; статус — больший из
     * «планировал / заметил / проверено» (особые статусы [keep] не трогаются). Фото переносит
     * вызывающий (это файлы хранилища). [dropGroup] — имя группы [drop], для журнала.
     */
    fun merge(keep: Point, drop: Point, dropGroup: String?, now: String): Point {
        val desc = listOfNotNull(keep.description, drop.description).map { it.trim() }.filter { it.isNotEmpty() }
            .fold(listOf<String>()) { acc, d -> if (acc.any { d in it }) acc else acc.filterNot { it in d } + d }
            .joinToString("\n\n").ifEmpty { null }
        val note = "Слита с «${drop.name}»" + (dropGroup?.let { " ($it)" } ?: "")
        val merged = keep.copy(
            name = keep.name.ifBlank { drop.name },
            description = desc,
            address = keep.address?.takeIf { it.isNotBlank() } ?: drop.address,
            ele = keep.ele ?: drop.ele,
            time = listOfNotNull(keep.time, drop.time).minOrNull(),
            icon = keep.icon ?: drop.icon,
            color = keep.color ?: drop.color,
            background = keep.background ?: drop.background,
            tags = (keep.tags + drop.tags).distinct(),
            source = keep.source?.let { k -> drop.source?.let { d -> PointSource(k.trackId ?: d.trackId, k.url ?: d.url, k.from ?: d.from) } ?: k } ?: drop.source,
            extensions = drop.extensions + keep.extensions,
            log = ((keep.log + drop.log).distinct().sortedBy { it.time }) + LogEntry(now, note),
        )
        val ks = VisitRules.statusOf(keep); val ds = VisitRules.statusOf(drop)
        return if (rank(ks) >= 0 && rank(ds) > rank(ks)) merged.withStatus(ds) else merged
    }

    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val x = (lon2 - lon1) * cos(Math.toRadians((lat1 + lat2) / 2))
        val y = lat2 - lat1
        return sqrt(x * x + y * y) * M_PER_DEG
    }
}
