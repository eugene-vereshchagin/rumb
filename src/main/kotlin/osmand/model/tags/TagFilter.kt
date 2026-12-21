package osmand.model.tags

/** Фильтр по нескольким меткам. */
object TagFilter {
    /** Подходит ли набор меток [tags] под выбранные [wanted]: все сразу ([all]) или хотя бы одна. Регистр не важен. */
    fun matches(tags: List<String>, wanted: Set<String>, all: Boolean): Boolean {
        if (wanted.isEmpty()) return true
        val have = tags.mapTo(HashSet()) { it.lowercase() }
        return if (all) wanted.all { it.lowercase() in have } else wanted.any { it.lowercase() in have }
    }
}
