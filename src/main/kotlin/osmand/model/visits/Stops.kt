package osmand.model.visits

import osmand.model.gpx.TrackTimeline

/** Долгая стоянка на треке: место (среднее точек стоянки), начало и конец, мс. */
data class TrackStop(val trackId: String, val lat: Double, val lon: Double, val start: Long, val end: Long) {
    val duration get() = end - start
    /** Постоянный ключ стоянки — для «не предлагать». */
    val key get() = "$trackId@$start"
}

/** Стоянки одного места с разных треков (ночёвка, куда возвращался). */
data class StopPlace(val lat: Double, val lon: Double, val stops: List<TrackStop>) {
    val longest get() = stops.maxOf { it.duration }
}

/** Поиск долгих стоянок на треках — мест, где стоял, а своей точки нет. */
object StopFinder {
    /**
     * Стоянки трека: подряд идущие точки не дальше [radius] м от первой из них, от первой до
     * последней — не меньше [minMillis]. Разрыв записи на месте (выключил на ночь) — тоже стоянка.
     * Трек без времени — без стоянок.
     */
    fun find(trackId: String, t: TrackTimeline, minMillis: Long = 30 * 60_000L, radius: Double = 150.0): List<TrackStop> {
        val n = t.size
        val out = ArrayList<TrackStop>()
        var i = 0
        while (i < n) {
            if (t.time[i] == TrackTimeline.NO_TIME) { i++; continue }
            var j = i
            var sLat = t.lat[i]; var sLon = t.lon[i]; var cnt = 1
            while (j + 1 < n && t.time[j + 1] != TrackTimeline.NO_TIME &&
                VisitFinder.distance(t.lat[i], t.lon[i], t.lat[j + 1], t.lon[j + 1]) <= radius) {
                j++; sLat += t.lat[j]; sLon += t.lon[j]; cnt++
            }
            if (j > i && t.time[j] - t.time[i] >= minMillis) {
                out += TrackStop(trackId, sLat / cnt, sLon / cnt, t.time[i], t.time[j])
                i = j + 1
            } else i++
        }
        return out
    }

    /** Стоянки, рядом с которыми (ближе [near] м) нет ни одной из [points] (lat, lon парами). */
    fun withoutPoints(stops: List<TrackStop>, points: List<Pair<Double, Double>>, near: Double = 200.0): List<TrackStop> {
        val cell = near / 111_320.0
        val grid = HashMap<Long, MutableList<Pair<Double, Double>>>()
        fun key(a: Int, b: Int) = (a.toLong() shl 32) or (b.toLong() and 0xffffffffL)
        fun c(v: Double) = kotlin.math.floor(v / cell).toInt()
        for (p in points) grid.getOrPut(key(c(p.first), c(p.second))) { ArrayList() } += p
        return stops.filter { s ->
            val cy = c(s.lat); val cx = c(s.lon)
            // по долготе клетка уже в cos(широты) раз: смотрим шире
            val spanX = (1 / kotlin.math.cos(Math.toRadians(s.lat)).coerceAtLeast(0.05)).toInt() + 1
            (-1..1).none { dy -> (-spanX..spanX).any { dx -> grid[key(cy + dy, cx + dx)]?.any { VisitFinder.distance(s.lat, s.lon, it.first, it.second) <= near } == true } }
        }
    }

    /** Стоянки в одном месте (ближе [near] м к первой) — одним местом; самые долгие — первыми. */
    fun places(stops: List<TrackStop>, near: Double = 200.0): List<StopPlace> {
        val left = stops.sortedByDescending { it.duration }.toMutableList()
        val out = ArrayList<StopPlace>()
        while (left.isNotEmpty()) {
            val first = left.removeAt(0)
            val same = left.filter { VisitFinder.distance(first.lat, first.lon, it.lat, it.lon) <= near }
            left.removeAll(same.toSet())
            out += StopPlace(first.lat, first.lon, listOf(first) + same.sortedBy { it.start })
        }
        return out
    }
}
