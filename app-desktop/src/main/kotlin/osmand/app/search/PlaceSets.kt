package osmand.app.search

import osmand.app.AppSettings
import osmand.app.places.MarkerIcons
import osmand.app.ui.QuickAction
import osmand.app.ui.QuickButton
import osmand.app.ui.QuickGroup

/** Наборы мест в настройках: строка на набор — id, название (или `@ключ` начального), цвет, типы; между ними табуляция. */
object PlaceSets {
    /** Так начинаются id своих наборов. */
    const val OWN = "my-"
    private val ID = Regex("[A-Za-z0-9_-]+")
    private val TYPE = Regex("[^\\s,]+")

    fun encode(l: List<PoiPreset>): String = l.joinToString("\n") { p ->
        listOf(p.name, p.title?.let(::clean) ?: "@${p.titleKey}", MarkerIcons.formatColor(p.color), p.subtypes.joinToString(",")).joinToString("\t")
    }

    /** Испорченные строки пропускаются; пустая строка — наборов нет. */
    fun decode(s: String): List<PoiPreset> = s.split('\n').mapNotNull { e ->
        val v = e.split('\t')
        if (v.size != 4 || !ID.matches(v[0])) return@mapNotNull null
        val color = MarkerIcons.parseColor(v[2]) ?: return@mapNotNull null
        val types = v[3].split(',').filterTo(LinkedHashSet()) { TYPE.matches(it) }
        // «@…» — строка интерфейса, только если это название начального набора; иначе человек так и написал
        val key = PoiPreset.entries.firstOrNull { "@${it.titleKey}" == v[1] }?.titleKey
        if (types.isEmpty() || key == null && v[1].isBlank()) null else PoiPreset(v[0], key, color, types, if (key == null) v[1] else null)
    }.distinctBy { it.name }

    fun clean(title: String) = title.replace(Regex("[\\s\\p{Cntrl}]+"), " ").trim()

    fun newId(l: List<PoiPreset>): String {
        val used = l.mapTo(HashSet()) { it.name }
        return generateSequence(System.currentTimeMillis()) { it + 1 }.map { "$OWN$it" }.first { it !in used }
    }
}

/**
 * Заменить наборы мест; null — начальные. Включённые наборы и кнопки на карте держат набор целиком, поэтому
 * обновляются здесь же, а удалённые уходят и оттуда. В остальных профилях — при переходе: там только id.
 */
fun AppSettings.withPlaceSets(l: List<PoiPreset>?): AppSettings {
    val by = (l ?: PoiPreset.entries).associateBy { it.name }
    fun fresh(a: QuickAction) = if (a is QuickAction.Poi) by[a.p.name]?.let { QuickAction.Poi(it) } else a
    val on = poiLayer.mapNotNullTo(LinkedHashSet()) { by[it.name] }
    return copy(ownPlaceSets = l, poiLayer = on, poiLayerOn = poiLayerOn && on.isNotEmpty(), quickBar = quickBar.mapNotNull { i ->
        when (i) {
            is QuickButton -> fresh(i.action)?.let { QuickButton(it) }
            is QuickGroup -> i.copy(actions = i.actions.mapNotNull(::fresh))
        }
    })
}

/** Начальные наборы — как были, на своих местах; свои остаются после них. */
fun AppSettings.withStandardPlaceSets(): AppSettings {
    val std = PoiPreset.entries
    val own = placeSets.filter { p -> std.none { it.name == p.name } }
    return withPlaceSets(if (own.isEmpty()) null else std + own)
}
