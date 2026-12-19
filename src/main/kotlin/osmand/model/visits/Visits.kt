package osmand.model.visits

import kotlinx.serialization.Serializable
import osmand.model.Point
import osmand.model.PointStatus
import osmand.model.gpx.TrackTimeline
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Как трек прошёл мимо точки: ближайшее расстояние (до отрезка трека, не только до его
 * точек), время в радиусе (если в треке есть время) и когда впервые оказался рядом.
 */
data class VisitStats(
    val minDistance: Double,
    val radius: Double,
    /** Сколько пробыл в радиусе, мс; null — в треке нет времени. */
    val stayMillis: Long?,
    /** Когда впервые оказался в радиусе (или в ближайшей точке), мс от эпохи; null — без времени. */
    val nearTime: Long?,
)

/** Предложение для точки по треку: сменить статус [to] (null — только запись в журнал). */
data class Suggestion(
    val pointId: String,
    val trackId: String,
    val from: PointStatus,
    val to: PointStatus?,
    val stats: VisitStats,
    /** Уверенное — отмечено заранее. */
    val confident: Boolean,
) {
    val key get() = key(pointId, trackId)

    companion object {
        fun key(pointId: String, trackId: String) = "$pointId|$trackId"
    }
}

/** Решения автора по предложениям: отклонённые («точка|трек») больше не предлагаются. */
@Serializable
data class VisitDecisions(val rejected: Set<String> = emptySet())

/**
 * Настраиваемые правила «был тут» (по умолчанию — как решено в плане 18.12.2026).
 * Радиусы — для мелких объектов, обычных и протяжённых (лес, посёлок…), метры.
 */
@Serializable
data class VisitConfig(
    val smallRadius: Double = 100.0,
    val normalRadius: Double = 150.0,
    val areaRadius: Double = 400.0,
    /** Сколько минут рядом — место проверено (⯃). */
    val stayVerifiedMin: Int = 20,
    /** Сколько минут рядом — предложение «уверенное» (отмечено заранее). */
    val stayConfidentMin: Int = 40,
    /** Проезд «уверенный», если ближе этой доли радиуса. */
    val closeFraction: Double = 0.5,
    /** Повышать ли «планировал» до «заметил» при проезде мимо (иначе — только запись в журнал). */
    val promoteSeen: Boolean = true,
    /** Записывать в журнал визиты к уже проверенным и «надо доразведать». */
    val logOthers: Boolean = true,
    /** Группы (id), где любой визит — сразу «проверено» (стоянки, ночёвки…): там не проезжают мимо. */
    val verifyGroups: Set<String> = emptySet(),
)

/** Правила «был тут» (решение 18.12.2026: автоматика только предлагает). */
object VisitRules {
    /** Задержка рядом, после которой место считается проверенным (⯃). */
    const val STAY_VERIFIED_MS = 20 * 60_000L
    /** Задержка, после которой это уверенно. */
    const val STAY_CONFIDENT_MS = 40 * 60_000L

    /** Значки протяжённых мест: лес, парк, пролив, посёлок… — радиус больше. */
    private val AREA = listOf("park", "wood", "forest", "strait", "reef", "hamlet", "locality", "village", "town", "city",
        "place_", "natural_", "beach", "lake", "water", "island", "bay", "glacier", "nature_reserve", "national_park")
    /** Мелкие объекты: фонтан, магазин, памятник, мост… — радиус меньше (но с запасом на GPS). */
    private val SMALL = listOf("amenity_fountain", "shop_", "historic_memorial", "bridge", "natural_cave_entrance",
        "telescope", "craft_", "building_type_", "tourism_aquarium")

    /** Радиус «рядом» для точки по её значку ([icon] — свой или группы), метры. */
    fun radius(icon: String?, c: VisitConfig = VisitConfig()): Double {
        val i = icon.orEmpty()
        return when {
            SMALL.any { i.startsWith(it) } -> c.smallRadius
            AREA.any { i.startsWith(it) || i == it.trimEnd('_') } -> c.areaRadius
            else -> c.normalRadius
        }
    }

    /** Статус точки для правил: без статуса — как «планировал» (круг OsmAnd по умолчанию). */
    fun statusOf(p: Point): PointStatus = p.status ?: PointStatus.fromOsmandBackground(p.background) ?: PointStatus.PLANNED

    /**
     * Предложение по визиту или null. ● → ■ при проезде; ■ (и ●) → ⯃ при задержке;
     * у проверенных и «надо доразведать» — запись в журнал. Архивные не трогаем.
     * Точки из [VisitConfig.verifyGroups] — сразу ⯃ при любом визите.
     */
    fun suggest(p: Point, trackId: String, v: VisitStats, c: VisitConfig = VisitConfig()): Suggestion? {
        if (v.minDistance > v.radius) return null
        val from = statusOf(p)
        if (from == PointStatus.ARCHIVED) return null
        if (!c.logOthers && (from == PointStatus.VERIFIED || from == PointStatus.NEEDS_SCOUTING)) return null
        val verifyOnVisit = p.groupId != null && p.groupId in c.verifyGroups
        val stayed = verifyOnVisit || (v.stayMillis ?: 0) >= c.stayVerifiedMin * 60_000L
        val close = v.minDistance <= v.radius * c.closeFraction
        val longStay = (v.stayMillis ?: 0) >= c.stayConfidentMin * 60_000L
        val to = when (from) {
            PointStatus.PLANNED -> if (stayed) PointStatus.VERIFIED else if (c.promoteSeen) PointStatus.SEEN else null
            PointStatus.SEEN -> if (stayed) PointStatus.VERIFIED else null
            else -> null
        }
        val confident = when (to) {
            PointStatus.VERIFIED -> longStay || (verifyOnVisit && (close || (v.stayMillis ?: 0) >= c.stayVerifiedMin * 60_000L))
            PointStatus.SEEN -> close
            else -> close || stayed
        }
        return Suggestion(p.id, trackId, from, to, v, confident)
    }
}

/** Поиск визитов: для трека — по всем точкам сразу, через сетку точек. */
object VisitFinder {
    private const val M_PER_DEG = 111_320.0

    /**
     * Визиты трека [t] к точкам [points]; радиус точки — [radiusOf]. Возвращает только
     * точки, к которым трек подходил ближе радиуса.
     */
    fun find(points: List<Point>, t: TrackTimeline, radiusOf: (Point) -> Double): Map<String, VisitStats> {
        if (t.size == 0 || points.isEmpty()) return emptyMap()
        // рамка трека с запасом на наибольший радиус — отсеять далёкие точки
        var minLat = 90.0; var maxLat = -90.0; var minLon = 180.0; var maxLon = -180.0
        for (i in 0 until t.size) {
            minLat = min(minLat, t.lat[i]); maxLat = max(maxLat, t.lat[i])
            minLon = min(minLon, t.lon[i]); maxLon = max(maxLon, t.lon[i])
        }
        val radii = points.associate { it.id to radiusOf(it) }
        val maxR = radii.values.maxOrNull() ?: return emptyMap()
        val padLat = maxR / M_PER_DEG
        val padLon = maxR / (M_PER_DEG * cos(Math.toRadians(max(abs(minLat), abs(maxLat)).coerceAtMost(85.0))))
        val near = points.filter { it.lat in (minLat - padLat)..(maxLat + padLat) && it.lon in (minLon - padLon)..(maxLon + padLon) }
        if (near.isEmpty()) return emptyMap()

        // сетка ячеек ~ maxR: отрезок трека проверяет точки соседних ячеек
        val cellLat = maxR / M_PER_DEG
        val cellLon = maxR / (M_PER_DEG * cos(Math.toRadians((minLat + maxLat) / 2)))
        val grid = HashMap<Long, MutableList<Point>>()
        fun cell(lat: Double, lon: Double): Long =
            (kotlin.math.floor(lat / cellLat).toLong() shl 32) xor (kotlin.math.floor(lon / cellLon).toLong() and 0xffffffffL)
        for (p in near) grid.getOrPut(cell(p.lat, p.lon)) { ArrayList() }.add(p)

        class Acc(val r: Double) {
            var minD = Double.MAX_VALUE
            var stay = 0L
            var nearTime: Long? = null
            var closestTime: Long? = null
        }
        val acc = HashMap<String, Acc>()
        val hasTime = t.time.any { it != TrackTimeline.NO_TIME }

        for (i in 0 until t.size) {
            val la = t.lat[i]; val lo = t.lon[i]
            // скачок дальше 10 км — разрыв записи (самолёт, выключенный GPS), а не путь мимо точек
            val j = if (i + 1 < t.size && distance(t.lat[i], t.lon[i], t.lat[i + 1], t.lon[i + 1]) <= MAX_SEGMENT_M) i + 1 else i
            val lb = t.lat[j]; val lob = t.lon[j]
            // ячейки вдоль отрезка с соседними (отрезок бывает длиннее ячейки: запись раз в минуту на трассе)
            val cells = HashSet<Long>()
            val steps = kotlin.math.ceil(max(abs(lb - la) / cellLat, abs(lob - lo) / cellLon)).toInt().coerceAtLeast(1)
            for (k in 0..steps) {
                val f = k.toDouble() / steps
                val cla = la + (lb - la) * f; val clo = lo + (lob - lo) * f
                for (dy in -1..1) for (dx in -1..1) cells += cell(cla + dy * cellLat, clo + dx * cellLon)
            }
            for (c in cells) for (p in grid[c] ?: continue) {
                val r = radii.getValue(p.id)
                val (d, frac) = segmentDistance(p.lat, p.lon, la, lo, lb, lob)
                if (d > r) continue
                val a = acc.getOrPut(p.id) { Acc(r) }
                val ta = t.time[i]; val tb = t.time[j]
                val tAt = if (ta != TrackTimeline.NO_TIME && tb != TrackTimeline.NO_TIME) ta + ((tb - ta) * frac).toLong()
                    else if (ta != TrackTimeline.NO_TIME) ta else null
                if (d < a.minD) { a.minD = d; a.closestTime = tAt }
                if (a.nearTime == null && tAt != null) a.nearTime = tAt
                // время в радиусе — между соседними точками, обе внутри
                if (j != i && ta != TrackTimeline.NO_TIME && tb != TrackTimeline.NO_TIME && tb > ta) {
                    val da = distance(p.lat, p.lon, la, lo)
                    val db = distance(p.lat, p.lon, lb, lob)
                    if (da <= r && db <= r) { a.stay += min(tb - ta, MAX_GAP_MS) }
                }
            }
        }
        return acc.mapValues { (_, a) ->
            VisitStats(a.minD, a.r, if (hasTime) a.stay else null, a.nearTime ?: a.closestTime)
        }
    }

    /** Разрыв записи внутри радиуса (ночёвка с выключенной записью) — не больше 14 часов. */
    private const val MAX_GAP_MS = 14 * 3600_000L
    private const val MAX_SEGMENT_M = 10_000.0

    private fun abs(v: Double) = kotlin.math.abs(v)

    /** Расстояние, м (равнопромежуточная проекция — на сотнях метров точнее не надо). */
    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val k = cos(Math.toRadians((lat1 + lat2) / 2))
        val dx = (lon2 - lon1) * k * M_PER_DEG
        val dy = (lat2 - lat1) * M_PER_DEG
        return sqrt(dx * dx + dy * dy)
    }

    /** Расстояние от точки до отрезка AB, м, и доля пути от A до ближайшего места. */
    fun segmentDistance(lat: Double, lon: Double, la: Double, lo: Double, lb: Double, lob: Double): Pair<Double, Double> {
        val k = cos(Math.toRadians(lat)) * M_PER_DEG
        val ax = (lo - lon) * k; val ay = (la - lat) * M_PER_DEG
        val bx = (lob - lon) * k; val by = (lb - lat) * M_PER_DEG
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        val f = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
        val x = ax + f * dx; val y = ay + f * dy
        return sqrt(x * x + y * y) to f
    }
}
