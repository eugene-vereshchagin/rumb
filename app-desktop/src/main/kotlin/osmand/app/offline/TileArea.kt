package osmand.app.offline

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.tan

/**
 * Область для скачивания: какие тайлы её задевают. Линия — в долях мира (меркатор, 0…1);
 * [radiusM] — полоса в обе стороны от линии, null — внутренность замкнутого контура.
 */
class TileArea private constructor(private val xs: DoubleArray, private val ys: DoubleArray, private val radiusM: Double?) {
    /** Отрезков; у контура последний замыкает его. */
    private val n = if (radiusM == null) xs.size else xs.size - 1
    private val radius = DoubleArray(n) { i -> if (radiusM == null) 0.0 else maxOf(worldPerMeter(ys[i]), worldPerMeter(ys[next(i)])) * radiusM }
    private fun next(i: Int) = if (i + 1 == xs.size) 0 else i + 1

    /** Все тайлы уровней [zooms], задевающие область; [sink] вернул false — хватит. */
    fun forEach(zooms: IntRange, sink: (z: Int, x: Int, y: Int) -> Boolean) { visit(0, 0, 0, IntArray(n) { it }, zooms, sink) }

    /** Сколько тайлов; больше [limit] не считаем. */
    fun count(zooms: IntRange, limit: Int): Int { var c = 0; forEach(zooms) { _, _, _ -> ++c <= limit }; return c }

    /** От крупного тайла к мелким: дальше передаём только отрезки, которые его задевают; пусто у контура — тайл целиком внутри. */
    private fun visit(z: Int, x: Int, y: Int, segs: IntArray, zooms: IntRange, sink: (Int, Int, Int) -> Boolean): Boolean {
        val s = 1.0 / (1 shl z)
        val x0 = x * s; val y0 = y * s
        val near = if (segs.isEmpty()) segs else segs.filter { near(it, x0, y0, s) }.toIntArray()
        if (near.isEmpty() && (radiusM != null || !inside(x0 + s / 2, y0 + s / 2))) return true
        if (z in zooms && !sink(z, x, y)) return false
        if (z >= zooms.last) return true
        for (dy in 0..1) for (dx in 0..1) if (!visit(z + 1, x * 2 + dx, y * 2 + dy, near, zooms, sink)) return false
        return true
    }

    private fun near(i: Int, x0: Double, y0: Double, s: Double): Boolean {
        val j = next(i); val r = radius[i]
        val ax = xs[i]; val ay = ys[i]; val bx = xs[j]; val by = ys[j]
        val x1 = x0 + s; val y1 = y0 + s
        if (maxOf(ax, bx) < x0 - r || minOf(ax, bx) > x1 + r || maxOf(ay, by) < y0 - r || minOf(ay, by) > y1 + r) return false
        if (crosses(ax, ay, bx, by, x0, y0, x1, y1)) return true
        if (r == 0.0) return false
        fun toRect(px: Double, py: Double) = hypot(maxOf(x0 - px, 0.0, px - x1), maxOf(y0 - py, 0.0, py - y1))
        fun toSeg(px: Double, py: Double): Double {
            val dx = bx - ax; val dy = by - ay; val l = dx * dx + dy * dy
            val t = if (l == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / l).coerceIn(0.0, 1.0)
            return hypot(px - ax - t * dx, py - ay - t * dy)
        }
        return minOf(toRect(ax, ay), toRect(bx, by)) <= r || minOf(minOf(toSeg(x0, y0), toSeg(x1, y0)), minOf(toSeg(x0, y1), toSeg(x1, y1))) <= r
    }

    private fun inside(px: Double, py: Double): Boolean {
        var r = false
        for (i in 0 until n) {
            val j = next(i)
            if ((ys[i] > py) != (ys[j] > py) && px < (xs[j] - xs[i]) * (py - ys[i]) / (ys[j] - ys[i]) + xs[i]) r = !r
        }
        return r
    }

    /** Граница скачиваемого (по самым мелким тайлам, пока их не слишком много): отрезки x31/y31. */
    fun border(maxZoom: Int): List<Pair<IntArray, IntArray>> {
        val z = (maxZoom downTo 1).firstOrNull { count(it..it, 1500) <= 1500 } ?: return emptyList()
        val set = HashSet<Long>()
        forEach(z..z) { _, x, y -> set.add(x.toLong() shl 32 or y.toLong()) }
        operator fun Set<Long>.get(x: Int, y: Int) = x >= 0 && y >= 0 && contains(x.toLong() shl 32 or y.toLong())
        fun c(v: Int) = (v.toLong() shl (31 - z)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val out = ArrayList<Pair<IntArray, IntArray>>()
        // соседние стороны одной прямой — одним отрезком: начинаем там, где у предыдущего тайла такой стороны нет
        for (k in set) {
            val x = (k shr 32).toInt(); val y = k.toInt()
            for (d in intArrayOf(0, 1)) {
                fun top(i: Int) = set[i, y] && !set[i, y - 1 + 2 * d]
                if (top(x) && !top(x - 1)) { var e = x; while (top(e + 1)) e++; out += intArrayOf(c(x), c(e + 1)) to intArrayOf(c(y + d), c(y + d)) }
                fun side(j: Int) = set[x, j] && !set[x - 1 + 2 * d, j]
                if (side(y) && !side(y - 1)) { var e = y; while (side(e + 1)) e++; out += intArrayOf(c(x + d), c(x + d)) to intArrayOf(c(y), c(e + 1)) }
            }
        }
        return out
    }

    companion object {
        private const val EQUATOR = 40_075_016.686
        private fun wx(lon: Double) = ((lon + 180) / 360).coerceIn(0.0, 1.0)
        private fun wy(lat: Double) = Math.toRadians(lat.coerceIn(-85.0, 85.0)).let { (1 - ln(tan(it) + 1 / cos(it)) / PI) / 2 }
        private fun worldPerMeter(y: Double) = kotlin.math.cosh(PI * (1 - 2 * y)) / EQUATOR

        /** Метров в точке картинки 256×256. */
        fun metersPerPixel(lat: Double, z: Int) = EQUATOR * cos(Math.toRadians(lat)) / 256 / (1 shl z)

        fun polygon(points: List<Pair<Double, Double>>): TileArea? = if (points.size < 3) null else make(points, null)
        fun corridor(points: List<Pair<Double, Double>>, radiusM: Double): TileArea? = if (points.size < 2) null else make(points, radiusM)
        fun rect(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double) =
            polygon(listOf(minLat to minLon, maxLat to minLon, maxLat to maxLon, minLat to maxLon))!!

        private fun make(p: List<Pair<Double, Double>>, r: Double?) = TileArea(DoubleArray(p.size) { wx(p[it].second) }, DoubleArray(p.size) { wy(p[it].first) }, r)

        /** Отрезок задевает прямоугольник (Лян — Барски). */
        private fun crosses(ax: Double, ay: Double, bx: Double, by: Double, x0: Double, y0: Double, x1: Double, y1: Double): Boolean {
            var t0 = 0.0; var t1 = 1.0
            val dx = bx - ax; val dy = by - ay
            fun clip(p: Double, q: Double): Boolean {
                if (p == 0.0) return q >= 0
                val t = q / p
                if (p < 0) { if (t > t1) return false; if (t > t0) t0 = t } else { if (t < t0) return false; if (t < t1) t1 = t }
                return true
            }
            return clip(-dx, ax - x0) && clip(dx, x1 - ax) && clip(-dy, ay - y0) && clip(dy, y1 - ay)
        }
    }
}
