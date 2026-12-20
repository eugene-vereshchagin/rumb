package osmand.model.cleanup

import osmand.model.Group
import osmand.model.Point

/**
 * Разбор импорта: точка из импорта Google/Яндекса помнит папку источника первой строкой описания
 * («Яндекс › Еда», «Google › Сохранено › Want to go»). Папки разбираются в свои группы.
 */
object ImportSort {
    /** Разделитель частей пути источника. */
    const val SEP = " › "

    /** Папка источника точки (первая строка описания с « › ») или null. */
    fun sourceOf(p: Point): String? = p.description?.lineSequence()?.firstOrNull()?.trim()?.takeIf { SEP in it }

    /** Последняя часть пути: «Google › Сохранено › Food» → «Food». */
    fun leaf(source: String): String = source.substringAfterLast(SEP).trim()

    /**
     * Группа для папки: запомненная в [remembered], иначе — группа с похожим на последнюю часть
     * пути именем (сходство по парам букв ≥ 0,6: Shops → Shop). [groups] — живые свои группы.
     */
    fun suggest(source: String, groups: List<Group>, remembered: Map<String, String>): Group? {
        remembered[source]?.let { id -> groups.firstOrNull { it.id == id }?.let { return it } }
        val leaf = Duplicates.normalize(leaf(source))
        if (leaf.isEmpty()) return null
        return groups.map { it to Duplicates.similarity(leaf, Duplicates.normalize(it.name.substringAfterLast('/'))) }
            .filter { it.second >= 0.6 }.maxByOrNull { it.second }?.first
    }
}

/** Метки из имён: «Карелия. Волома» — префикс «Карелия» до первой «. ». */
object NamePrefixes {
    /** Префикс имени — метка-кандидат: до первой «. », с буквами, не длиннее 30. */
    fun prefixOf(name: String): String? {
        val i = name.indexOf(". ")
        if (i <= 0) return null
        val p = name.substring(0, i).trim()
        if (p.length > 30 || p.none { it.isLetter() } || p.count { it.isLetter() } < 2) return null
        // «Point 5», «Garden I» — не метки: в префиксе одна часть с цифрой или одной буквой
        if (p.split(' ').any { w -> w.any { it.isDigit() } || w.length == 1 }) return null
        return p
    }

    /** Префиксы, встреченные у [min] точек и больше, без точек, где такая метка уже есть: префикс → точки. */
    fun candidates(points: List<osmand.model.Point>, min: Int = 2): Map<String, List<osmand.model.Point>> =
        points.filter { !it.deleted }.mapNotNull { p -> prefixOf(p.name)?.let { it to p } }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size >= min }
            .mapValues { (k, v) -> v.filter { p -> p.tags.none { it.equals(k, ignoreCase = true) } } }
            .filterValues { it.isNotEmpty() }
}
