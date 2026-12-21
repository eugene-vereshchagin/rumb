package osmand.model.visits

import osmand.model.Track
import osmand.model.gpx.TrackTimeline
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/** Сравнение треков: тот же трек под другим именем, пройден ли план. */
object TrackMatch {
    private const val M_PER_DEG = 111_320.0

    /**
     * Ключ содержимого записанного трека по сводке: число точек, начало, конец, длина (до метра).
     * Треки без времени ключа не имеют — у них совпадение сводки ничего не значит.
     */
    fun contentKey(t: Track): String? {
        val st = t.stats
        if (st.points < 2 || st.start == null || st.end == null) return null
        return "${st.points}|${st.start}|${st.end}|${Math.round(st.lengthMeters)}"
    }

    /** Группы треков с одинаковым содержимым (по [contentKey]), из двух и больше. */
    fun sameContent(tracks: List<Track>): List<List<Track>> =
        tracks.filter { !it.deleted }.groupBy { contentKey(it) }.filterKeys { it != null }.values.filter { it.size > 1 }

    /** Пересекаются ли рамки треков (с запасом [padM] метров). */
    fun bboxOverlap(a: Track, b: Track, padM: Double = 200.0): Boolean {
        val x = a.stats; val y = b.stats
        if (x.minLat == null || x.maxLat == null || x.minLon == null || x.maxLon == null) return false
        if (y.minLat == null || y.maxLat == null || y.minLon == null || y.maxLon == null) return false
        val pad = padM / M_PER_DEG
        return x.minLat - pad <= y.maxLat && y.minLat - pad <= x.maxLat &&
            x.minLon - pad * 2 <= y.maxLon && y.minLon - pad * 2 <= x.maxLon
    }

    /**
     * Доля длины [plan], пройденная по [rec]: план берётся через каждые [step] м, место считается
     * пройденным, если до записи не дальше [tol] м. 0…1.
     */
    fun coverage(plan: TrackTimeline, rec: TrackTimeline, tol: Double = 60.0, step: Double = 25.0): Double {
        if (plan.size < 2 || rec.size < 1) return 0.0
        val cellLat = tol / M_PER_DEG
        val midLat = plan.lat.average()
        val cellLon = tol / (M_PER_DEG * kotlin.math.cos(Math.toRadians(midLat)).coerceAtLeast(0.05))
        fun key(y: Int, x: Int) = (y.toLong() shl 32) or (x.toLong() and 0xffffffffL)
        // отрезки записи — в клетки, по которым проходят
        val grid = HashMap<Long, MutableList<Int>>()
        for (i in 0 until rec.size) {
            val j = if (i + 1 < rec.size) i + 1 else i
            val n = ceil(max(kotlin.math.abs(rec.lat[j] - rec.lat[i]) / cellLat, kotlin.math.abs(rec.lon[j] - rec.lon[i]) / cellLon)).toInt().coerceIn(1, 10_000)
            var last = Long.MIN_VALUE
            for (k in 0..n) {
                val f = k.toDouble() / n
                val c = key(floor((rec.lat[i] + (rec.lat[j] - rec.lat[i]) * f) / cellLat).toInt(), floor((rec.lon[i] + (rec.lon[j] - rec.lon[i]) * f) / cellLon).toInt())
                if (c != last) { grid.getOrPut(c) { ArrayList() } += i; last = c }
            }
        }
        fun near(lat: Double, lon: Double): Boolean {
            val cy = floor(lat / cellLat).toInt(); val cx = floor(lon / cellLon).toInt()
            for (dy in -1..1) for (dx in -1..1) {
                val l = grid[key(cy + dy, cx + dx)] ?: continue
                for (i in l) {
                    val j = if (i + 1 < rec.size) i + 1 else i
                    if (VisitFinder.segmentDistance(lat, lon, rec.lat[i], rec.lon[i], rec.lat[j], rec.lon[j]).first <= tol) return true
                }
            }
            return false
        }
        var total = 0.0; var covered = 0.0
        for (i in 0 until plan.size - 1) {
            val d = VisitFinder.distance(plan.lat[i], plan.lon[i], plan.lat[i + 1], plan.lon[i + 1])
            if (d == 0.0) continue
            val n = ceil(d / step).toInt().coerceIn(1, 100_000)
            val piece = d / n
            for (k in 0 until n) {
                val f = (k + 0.5) / n
                total += piece
                if (near(plan.lat[i] + (plan.lat[i + 1] - plan.lat[i]) * f, plan.lon[i] + (plan.lon[i + 1] - plan.lon[i]) * f)) covered += piece
            }
        }
        return if (total == 0.0) 0.0 else covered / total
    }

    /** Имя записанного трека по стандарту автора: «гггг-мм-дд описание». */
    val STANDARD_NAME = Regex("""^\d{4}-\d{2}-\d{2} \S.*""")

    /**
     * Имя по стандарту: дата начала трека ([startDate], «гггг-мм-дд») и описание — старое имя без
     * даты в начале и без мусора («000TEST!!!2013.08.17 Три Пруда» → «2013-08-17 Три Пруда»).
     */
    fun standardName(name: String, startDate: String?): String {
        val m = Regex("""(\d{4})[.\-_/](\d{2})[.\-_/](\d{2})""").find(name)
        val date = startDate ?: m?.let { "${it.groupValues[1]}-${it.groupValues[2]}-${it.groupValues[3]}" } ?: return name
        val rest = (if (m != null) name.removeRange(m.range) else name)
            .replace(Regex("""^[^\p{L}]*(?:test|тест)[^\p{L}]*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^[^\p{L}\d]+"""), "").trim(' ', '-', '_', '.', ',')
        return if (rest.isEmpty()) date else "$date $rest"
    }
}
