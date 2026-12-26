package osmand.app.ui

import osmand.app.AppSettings
import osmand.app.LayerKind
import osmand.app.OwnMark
import osmand.app.ScreenElement
import osmand.app.WidgetKind
import osmand.app.i18n.Strings
import osmand.app.layerCatalog
import osmand.app.layerOn
import osmand.app.withLayer
import osmand.bridge.style.MapStyles

/**
 * Настройка или пункт меню ([entry]) в поиске меню: [place] — где она лежит, [anchor] — к какой строке прокрутить страницу,
 * [words] — по чему ещё искать. У переключателей есть [on] и [set] — включаются прямо из найденного.
 */
class Setting(
    val title: String, val place: String, val panel: Panel?, val anchor: String? = null, val words: String = "",
    val on: Boolean? = null, val entry: MenuEntry? = null, val set: ((AppSettings, Boolean) -> AppSettings)? = null,
)

/** Всё, что можно открыть или включить, — для поиска в меню. */
fun settingsIndex(t: Strings, s: AppSettings, styles: MapStyles?): List<Setting> = buildList {
    fun words(id: String) = t.raw("app_find_$id").orEmpty()
    fun page(p: Panel) = t(p.titleKey)
    for (e in MenuEntry.entries) add(Setting(t(e.titleKey), "", e.page, words = e.hintKey?.let { t(it) }.orEmpty() + " " + words(e.name), entry = e))

    fun on(group: String) = page(Panel.LAYERS) + " · " + group
    val catalog = s.layerCatalog()
    // слои каталога — ниже, под своими названиями; тропы — строками стиля
    for (q in QuickToggle.entries) if (q.group != null && !q.trail && q != QuickToggle.HILLSHADE)
        add(Setting(t(q.key), on(t(q.group.titleKey)), Panel.LAYERS, t(q.key), words(q.name), q.isOn(s), set = q::set))
    for (l in catalog) {
        val group = t(when (l.kind) { LayerKind.BASE -> "app_layers_base"; LayerKind.LINES -> MapGroup.OVER.titleKey; LayerKind.TERRAIN -> MapGroup.TERRAIN.titleKey })
        add(Setting(l.title(t), on(group), Panel.LAYERS, if (l.kind == LayerKind.BASE) group else l.title(t), words(l.id) + " " + l.descrKey?.let { t(it) }.orEmpty(),
            s.layerOn(l.id)) { st, v -> st.withLayer(l.id, v) })
    }
    styles?.definition(s.mapStyle.takeIf { id -> styles.styles.any { it.id == id } } ?: MapStyles.DEFAULT)?.let { def ->
        for ((group, list) in listOf(t(MapGroup.TRAILS.titleKey) to styleProps(def, MapGroup.TRAILS)) + styleCategories(def).map { t.styleCategory(it) to styleProps(def, it) })
            for (p in list) add(Setting(t.attrName(p), on(group), Panel.LAYERS, t.attrName(p), words(p.attr),
                if (p.boolean) p.isSet(s.styleValues) else null, set = if (p.boolean) ({ st, v -> st.copy(styleValues = st.styleValues + (p.attr to v.toString())) }) else null))
    }
    for (r in PageRow.entries) add(Setting(t(r.key), page(r.page), r.page, t(r.key), words(r.key)))
    for (m in OwnMark.entries) add(Setting(t(m.titleKey), page(Panel.POINTS_SETTINGS), Panel.POINTS_SETTINGS, t(m.titleKey), t(m.descrKey), m in s.ownMarks) { st, v ->
        st.copy(ownMarks = if (v) st.ownMarks + m else st.ownMarks - m) })
    for (w in WidgetKind.entries) add(Setting(t(w.titleKey), page(Panel.CONFIGURE_SCREEN) + " · " + t("shared_string_widgets"), Panel.CONFIGURE_SCREEN, t("shared_string_widgets")))
    for (e in ScreenElement.BUTTONS) add(Setting(t("app_find_button", t(e.titleKey)), page(Panel.CONFIGURE_SCREEN), Panel.CONFIGURE_SCREEN, t(e.titleKey), "",
        s.shows(e)) { st, v -> st.copy(hidden = if (v) st.hidden - e else st.hidden + e) })
}

/** Начало слова без окончания: «флажки на вершинах» находит «Флажки вершин». */
private fun stem(w: String) = if (w.length <= 4) w else w.take(maxOf(4, w.length - 2))

/** Найти по словам: подходят те, где нашлось каждое слово; сначала — где слова в названии. */
fun findSettings(index: List<Setting>, query: String, limit: Int = 14): List<Setting> {
    fun norm(x: String) = x.lowercase().replace('ё', 'е')
    fun split(x: String) = norm(x).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    val all = split(query)
    val q = all.filter { it.length > 2 }.ifEmpty { all }.map(::stem)
    if (q.isEmpty()) return emptyList()
    return index.mapNotNull { e ->
        val title = split(e.title); val rest = split(e.place + " " + e.words)
        val inTitle = q.count { w -> title.any { it.startsWith(w) } }
        if (q.all { w -> title.any { it.startsWith(w) } || rest.any { it.startsWith(w) } }) e to inTitle else null
    }.sortedWith(compareByDescending<Pair<Setting, Int>> { it.second }.thenBy { it.first.place.isNotEmpty() }).map { it.first }
        .distinctBy { Triple(it.title, it.place, it.panel) }.take(limit)
}
