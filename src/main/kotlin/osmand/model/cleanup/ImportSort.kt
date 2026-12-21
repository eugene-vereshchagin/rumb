package osmand.model.cleanup

import osmand.model.Group
import osmand.model.Point
import osmand.model.PointSource

/**
 * Разбор импорта: точка из импорта помнит папку источника в `source.from` («Яндекс › Еда»,
 * «Google › Сохранено › Want to go», «Трек › Рыбалка Кострома»). Папки разбираются в свои группы.
 */
object ImportSort {
    /** Разделитель частей пути источника. */
    const val SEP = " › "

    /** Группа, куда попадает импорт до разбора (и её подгруппы). */
    const val GROUP_NAME = "Импорт"

    /** Путевые точки, добавленные в OsmAnd к готовым трекам. */
    const val TRACK_POINTS = "$GROUP_NAME/Точки из треков"

    /** Папка импорта: «Импорт/<sub>», пустая [sub] — сам «Импорт». */
    fun folder(sub: String?): String =
        sub?.trim()?.trim('/')?.takeIf { it.isNotEmpty() }?.let { "$GROUP_NAME/$it" } ?: GROUP_NAME

    /** Подпапка импорта, которую предложить: имя папки или файла источника («Ladoga2004», «favorites»). */
    fun suggestSub(src: java.io.File): String =
        (if (src.isDirectory) src.name else src.nameWithoutExtension).trim().replace('/', ' ')

    /** Папка источника точки: `source.from`, у старых записей — первая строка описания с « › ». */
    fun sourceOf(p: Point): String? = p.source?.from
        ?: p.description?.lineSequence()?.firstOrNull()?.trim()?.takeIf { SEP in it }

    /** Путь источника из первой строки описания (старая запись) → `source.from`, строка из описания убирается. */
    fun moveSourceLine(p: Point): Point {
        if (p.source?.from != null) return p
        val first = p.description?.lineSequence()?.firstOrNull()?.trim()?.takeIf { SEP in it } ?: return p
        val rest = p.description.substringAfter('\n', "").trim().takeIf { it.isNotEmpty() }
        return p.copy(description = rest, source = (p.source ?: PointSource()).copy(from = first))
    }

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
