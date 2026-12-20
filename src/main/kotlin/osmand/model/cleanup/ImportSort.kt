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
