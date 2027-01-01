package osmand.app.ui

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.material.icons.filled.Clear
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import osmand.app.AppSettings
import osmand.app.DayNight
import osmand.app.i18n.LocalStrings
import osmand.app.i18n.Strings
import osmand.bridge.style.MapStyles
import osmand.bridge.style.StyleClass
import osmand.bridge.style.StyleDefinition
import osmand.bridge.style.StyleProperty
import java.util.Locale

/** Значения «Увеличения карты» и «Размера текста» — как в OsmAnd (ConfigureMapDialogs). */
private val MAGNIFIER = listOf(25, 33, 50, 75, 100, 125, 150, 200, 300, 400)
private val TEXT_SCALE = listOf(0.33f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)

/** Языки карты — список OsmAnd (i18n/osmand/map-languages.txt, пишет scripts/import-osmand-strings.py). */
private val MAP_LANGUAGES: List<String> by lazy {
    listOf("") + Strings::class.java.getResourceAsStream("/i18n/osmand/map-languages.txt")!!.bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("#") }
}

/** Переводы названий стилей и их описаний — ключи OsmAnd (RendererRegistry). */
private val STYLE_NAME_KEYS = mapOf(
    "road" to "app_style_road",
    "Touring-view_(more-contrast-and-details)" to "touring_view_renderer",
    "skimap" to "winter_and_ski_renderer",
    "nautical" to "nautical_renderer",
    "marine" to "marine_renderer",
)
private val STYLE_DESCR_KEYS = mapOf(
    "road" to "app_style_road_descr",
    "default" to "default_render_descr",
    "Touring-view_(more-contrast-and-details)" to "touring_view_render_descr",
    "osm-carto" to "osm_carto_render_descr",
    "topo" to "topo_render_descr",
    "LightRS" to "light_rs_render_descr",
    "UniRS" to "unirs_render_descr",
    "skimap" to "ski_map_render_descr",
    "nautical" to "nautical_render_descr",
    "marine" to "marine_render_descr",
    "offroad" to "off_road_render_descr",
    "desert" to "desert_render_descr",
    "snowmobile" to "snowmobile_render_descr",
)

fun Strings.styleName(id: String, osmandName: String) = STYLE_NAME_KEYS[id]?.let { or(it, osmandName) } ?: osmandName

fun Strings.mapLanguageName(code: String): String = when {
    code.isEmpty() -> this("local_map_names")
    else -> raw("lang_" + code.replace('-', '_')) ?: raw("lang_$code")
        ?: Locale.forLanguageTag(code).getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }
}

/**
 * Язык подписей по стране: правила «страна → язык, транслит, местные названия». Выбор —
 * кнопками, без выпадающих меню.
 */
@Composable
private fun LabelRules(settings: AppSettings, country: osmand.bridge.maps.Region?, countries: () -> List<osmand.bridge.maps.Region>,
                       regionName: (String) -> String,
                       onChange: ((AppSettings) -> AppSettings) -> Unit) {
    val t = LocalStrings.current
    SwitchRow(t(PageRow.LABELS_BY_COUNTRY.key), t("app_labels_by_country_descr"), checked = settings.labelsByCountry) { v ->
        onChange { it.copy(labelsByCountry = v, labelRules = if (v && it.labelRules.isEmpty() && country != null) mapOf(country.id to it.labels) else it.labelRules) }
    }
    if (!settings.labelsByCountry) return
    fun set(id: String, l: osmand.bridge.MapLabels?) = onChange {
        it.copy(labelRules = LinkedHashMap(it.labelRules).apply { if (l == null) remove(id) else put(id, l) })
    }
    for ((id, l) in settings.labelRules) {
        androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp)) {
            androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(regionName(id) + if (country?.id == id) " · " + t("app_labels_here") else "",
                    style = MaterialTheme.typography.titleSmall, modifier = androidx.compose.ui.Modifier.weight(1f))
                androidx.compose.material3.IconButton(onClick = { set(id, null) }) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Clear, t("shared_string_delete"))
                }
            }
            val langs = (listOf("", "en", t.locale.language, settings.labels.locale) + settings.labelRules.values.map { it.locale }).distinct()
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                for (code in langs) androidx.compose.material3.FilterChip(selected = l.locale == code, onClick = { set(id, l.copy(locale = code)) },
                    label = { Text(t.mapLanguageName(code)) })
            }
            if (l.locale.isNotEmpty()) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                androidx.compose.material3.FilterChip(selected = l.transliterate, onClick = { set(id, l.copy(transliterate = !l.transliterate)) },
                    label = { Text(t("app_labels_translit")) })
                androidx.compose.material3.FilterChip(selected = l.showLocal, onClick = { set(id, l.copy(showLocal = !l.showLocal)) },
                    label = { Text(t(PageRow.LOCAL_NAMES.key)) })
            }
        }
    }
    if (country != null && country.id !in settings.labelRules) androidx.compose.material3.TextButton(
        onClick = { set(country.id, settings.labels) }, modifier = androidx.compose.ui.Modifier.padding(start = 8.dp)) {
        Text(t("app_labels_add", country.name))
    }
    var pick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.material3.TextButton(onClick = { pick = true }, modifier = androidx.compose.ui.Modifier.padding(start = 8.dp)) {
        Text(t("app_labels_add_other"))
    }
    if (pick) {
        val list = androidx.compose.runtime.remember { countries().filter { it.id !in settings.labelRules }.sortedBy { it.name.lowercase() }.map { Choice(it.id, it.name) } }
        ChoiceDialog(t("app_labels_add_other"), list, "", onDismiss = { pick = false }) { id -> set(id, settings.labels); pick = false }
    }
    Text(t("app_labels_other"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = androidx.compose.ui.Modifier.padding(start = 20.dp, end = 12.dp, bottom = 8.dp))
}

/** Для поиска: самоназвание языка, английское название и код. */
fun languageKeywords(code: String): String {
    if (code.isEmpty()) return ""
    val l = Locale.forLanguageTag(code)
    return "${l.getDisplayName(l)} ${l.getDisplayName(Locale.ENGLISH)} $code"
}

internal fun Strings.attrName(p: StyleProperty) = or("rendering_attr_${p.attr}_name", p.name)
private fun Strings.attrDescription(p: StyleProperty) = raw("rendering_attr_${p.attr}_description")
private fun Strings.valueName(v: String) = or("rendering_value_${v}_name", v.replace('_', ' '))
private fun Strings.className(c: StyleClass) = or("app_class_" + c.name.substringAfterLast('.'), c.title)

@Composable
fun ConfigureMapPanel(settings: AppSettings, styles: MapStyles?, onChange: ((AppSettings) -> AppSettings) -> Unit,
                      country: osmand.bridge.maps.Region? = null, countries: () -> List<osmand.bridge.maps.Region> = { emptyList() },
                      regionName: (String) -> String = { it }) {
    val t = LocalStrings.current
    val def = styles?.definition(settings.mapStyle.takeIf { id -> styles.styles.any { it.id == id } } ?: MapStyles.DEFAULT)
    fun setValue(key: String, v: String) = onChange { it.copy(styleValues = it.styleValues + (key to v)) }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        // язык — первым: ниже его не находили (автор, 22.12.2026)
        SectionTitle(t(PageRow.MAP_LANGUAGE.key))
        val labels = settings.labels
        ChoiceRow(
            t(PageRow.MAP_LANGUAGE.key),
            MAP_LANGUAGES.map { Choice(it, t.mapLanguageName(it), keywords = languageKeywords(it)) }.let { l -> l.take(2) + l.drop(2).sortedBy { it.label.lowercase() } },
            labels.locale,
        ) { v -> onChange { it.copy(labels = it.labels.copy(locale = v)) } }
        if (labels.locale.isNotEmpty()) {
            SwitchRow(t("use_latin_name_if_missing", t.mapLanguageName(labels.locale)), checked = labels.transliterate) { v ->
                onChange { it.copy(labels = it.labels.copy(transliterate = v)) }
            }
            SwitchRow(t(PageRow.LOCAL_NAMES.key), checked = labels.showLocal) { v ->
                onChange { it.copy(labels = it.labels.copy(showLocal = v)) }
            }
        }
        LabelRules(settings, country, countries, regionName, onChange)
        SectionDivider()
        SectionTitle(t("map_rendering"))
        ChoiceRow<LookPreset?>(t(PageRow.LOOK.key), LookPreset.entries.map { Choice(it, t(it.key)) }, LookPreset.entries.firstOrNull { it.matches(settings) }) { v -> onChange { v!!.apply(it) } }
        if (styles != null) {
            ChoiceRow(
                t(PageRow.MAP_STYLE.key),
                styles.styles.map { Choice(it.id, t.styleName(it.id, it.osmandName), STYLE_DESCR_KEYS[it.id]?.let(t::raw)) },
                selected = def?.id ?: MapStyles.DEFAULT,
            ) { id -> onChange { it.copy(mapStyle = id) } }
        }
        ChoiceRow(
            t(PageRow.DAY_NIGHT.key),
            DayNight.entries.map { Choice(it, t(it.titleKey), it.descrKey?.let { k -> t(k) }) },
            settings.dayNight,
        ) { v -> onChange { it.copy(dayNight = v) } }
        ChoiceRow(
            t(PageRow.MAGNIFIER.key),
            MAGNIFIER.map { Choice(it, "$it %") },
            selected = MAGNIFIER.minBy { kotlin.math.abs(it - settings.magnifier * 100) },
        ) { v -> onChange { it.copy(magnifier = v / 100f) } }
        ChoiceRow(
            t(PageRow.TEXT_SIZE.key),
            TEXT_SCALE.map { Choice(it, "${(it * 100).toInt()} %") },
            selected = TEXT_SCALE.minBy { kotlin.math.abs(it - settings.textScale) },
        ) { v -> onChange { it.copy(textScale = v) } }
        def?.property("roadStyle")?.let { p -> StringProperty(t, p, settings.styleValues, ::setValue) }
        if (def == null) {
            Text(
                t("app_styles_missing"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(20.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
internal fun PropertyRow(
    t: Strings, def: StyleDefinition, p: StyleProperty, values: Map<String, String>, set: (String, String) -> Unit,
) {
    val enabled = if (p.boolean) {
        val v = values[p.attr] == "true"
        SwitchRow(t.attrName(p), t.attrDescription(p), v) { set(p.attr, it.toString()) }
        v
    } else {
        StringProperty(t, p, values, set)
        !values[p.attr].isNullOrEmpty()
    }
    // Подклассы маршрута (сети, раскраска) — как карточка классов в OsmAnd
    val cls = MapStyles.ROUTE_CLASSES[p.attr]
    if (enabled && cls != null) ClassTree(t, def, cls, values, set, 24.dp, depth = 0)
}

@Composable
private fun ClassTree(
    t: Strings, def: StyleDefinition, parent: String, values: Map<String, String>, set: (String, String) -> Unit, indent: Dp, depth: Int,
) {
    if (depth > 3) return
    for (c in def.children(parent)) {
        val on = values[c.name]?.toBoolean() ?: c.enabledByDefault
        CheckRow(t.className(c), on, indent = indent) { set(c.name, it.toString()) }
        if (on) ClassTree(t, def, c.name, values, set, indent + 24.dp, depth + 1)
    }
}

@Composable
internal fun StringProperty(t: Strings, p: StyleProperty, values: Map<String, String>, set: (String, String) -> Unit) {
    // Пустое значение — «по умолчанию» (для маршрутов — «выкл.»)
    val emptyLabel = if (p.category == "routes") t("shared_string_off") else t("shared_string_default")
    val choices = listOf(Choice("", emptyLabel)) + p.possibleValues.map { Choice(it, t.valueName(it)) }
    ChoiceRow(t.attrName(p), choices, values[p.attr].orEmpty()) { set(p.attr, it) }
}


/** Горизонтали по умолчанию — с масштаба 13, как в OsmAnd. */
const val CONTOURS_DEFAULT = "13"

internal val EXAGGERATION = listOf(0.5f, 1f, 1.5f, 2f, 3f, 4f, 5f)

/** Высота гор в процентах от настоящей. */
internal fun heightPercent(v: Float) = "${Math.round(v * 100)} %"
