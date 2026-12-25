package osmand.app

import kotlin.math.hypot

/** Точка экрана на местности и её вес: дальний план наклонённой карты весит меньше ближнего. */
data class ScreenSample(val lat: Double, val lon: Double, val weight: Double)

/** Сетка точек экрана (строки сверху вниз, null — небо) → точки с весами: чем мельче масштаб в строке, тем меньше вес. */
fun weighSamples(rows: List<List<Pair<Double, Double>?>>): List<ScreenSample> {
    // ширина шага сетки на местности: у ближнего края она наименьшая
    val steps = rows.map { r ->
        r.zipWithNext().mapNotNull { (a, b) ->
            if (a == null || b == null) null
            else hypot(b.first - a.first, (b.second - a.second) * Math.cos(Math.toRadians(a.first))).takeIf { it > 0 }
        }.sorted().let { l -> l.getOrNull(l.size / 2) }
    }
    val near = steps.filterNotNull().minOrNull() ?: return rows.flatten().filterNotNull().map { ScreenSample(it.first, it.second, 1.0) }
    return rows.flatMapIndexed { i, r -> val w = (near / (steps[i] ?: return@flatMapIndexed emptyList())).let { it * it * it }; r.filterNotNull().map { ScreenSample(it.first, it.second, w) } }
}

/**
 * Страна, которой на экране больше всего; [current] уступает только при перевесе — у границы язык не прыгает.
 * [weights] — вес каждой страны (id) на экране.
 */
fun pickLabelCountry(weights: Map<String, Double>, current: String?): String? {
    val best = weights.maxByOrNull { it.value } ?: return null
    val now = weights[current] ?: return best.key
    return if (best.value > now * 1.08) best.key else current
}
