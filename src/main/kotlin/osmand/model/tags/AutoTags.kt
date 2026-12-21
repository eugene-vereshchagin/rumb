package osmand.model.tags

import osmand.model.cleanup.ImportSort

/**
 * Метки, которые у точки и трека есть без записи в файл: части пути папки («Рыбалка/Карелия» →
 * «Рыбалка», «Карелия») и страна по координатам. Вычисляются заново при каждом показе, поэтому
 * после переноса в другую папку или переименования папки всегда верны. Папки «Импорт/…» меток
 * не дают: импорт ещё не разобран.
 */
object AutoTags {
    /** Метки из пути папки или группы. */
    fun ofFolder(path: String?): List<String> {
        val p = path?.trim()?.trim('/').orEmpty()
        if (p.isEmpty() || p == ImportSort.GROUP_NAME || p.startsWith(ImportSort.GROUP_NAME + "/")) return emptyList()
        return p.split('/').map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** Свои метки, затем из папки, затем страна; без повторов (регистр не важен). */
    fun merge(own: List<String>, folder: List<String>, country: String?): List<String> {
        val seen = HashSet<String>()
        return (own + folder + listOfNotNull(country)).filter { it.isNotBlank() && seen.add(it.lowercase()) }
    }

    /** Подходит ли набор меток [tags] под выбранные [wanted]: все сразу ([all]) или хотя бы одна. */
    fun matches(tags: List<String>, wanted: Set<String>, all: Boolean): Boolean {
        if (wanted.isEmpty()) return true
        val have = tags.mapTo(HashSet()) { it.lowercase() }
        return if (all) wanted.all { it.lowercase() in have } else wanted.any { it.lowercase() in have }
    }
}
