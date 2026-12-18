package osmand.bridge.style

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import javax.xml.parsers.SAXParserFactory

/** Свойство стиля карты (`<renderingProperty>`): переключатель или выбор из значений. */
data class StyleProperty(
    val attr: String,
    val boolean: Boolean,
    val possibleValues: List<String>,
    val category: String?,
    /** Английские название и описание из файла стиля — запасной вариант к переводу. */
    val name: String,
    val description: String,
)

/** Класс объектов стиля (`<renderingClass>`), например сеть маршрутов `.route.hiking.iwn`. */
data class StyleClass(
    val name: String,
    val title: String,
    val enabledByDefault: Boolean,
) {
    /** Родитель: имя без последней части (`.route.hiking.iwn` → `.route.hiking`). */
    val parentName: String? get() = name.lastIndexOf('.').takeIf { it > 0 }?.let { name.substring(0, it) }
}

/** Стиль со всеми свойствами — своими, унаследованными (`depends`) и из дополнений. */
data class StyleDefinition(
    val id: String,
    val properties: List<StyleProperty>,
    val classes: List<StyleClass>,
) {
    fun property(attr: String) = properties.firstOrNull { it.attr == attr }
    fun children(parent: String) = classes.filter { it.parentName == parent }
}

/** Стиль из списка выбора. [id] — имя стиля в ядре (имя файла без `.render.xml`). */
data class MapStyleInfo(val id: String, val osmandName: String, val file: File)

/**
 * Стили карты OsmAnd из папки `*.render.xml` (скрипт fetch-osmand-styles.sh).
 * Стиль `default` ядро держит встроенным; его файл здесь нужен только для списка свойств.
 */
class MapStyles(val dir: File) {

    private val files: Map<String, File> = dir.listFiles { f -> f.name.endsWith(".render.xml") }
        .orEmpty().associateBy { it.name.removeSuffix(".render.xml") }

    /** Файлы дополнений (`addon="yes"`): ядро добавляет их ко всем стилям. */
    val addonFiles: List<File> = files.filterKeys { it.endsWith(".addon") }.values.sortedBy { it.name }

    /** Стили для выбора, в порядке OsmAnd. */
    val styles: List<MapStyleInfo> = KNOWN.mapNotNull { (id, name) -> files[id]?.let { MapStyleInfo(id, name, it) } } +
        files.filterKeys { k -> !k.endsWith(".addon") && KNOWN.none { it.first == k } }
            .map { (k, f) -> MapStyleInfo(k, k, f) }.sortedBy { it.id }

    /** Файлы обычных стилей, кроме встроенного в ядро `default`. */
    val styleFilesForCore: List<File> get() = styles.filter { it.id != DEFAULT }.map { it.file }

    private val cache = HashMap<String, StyleDefinition>()

    @Synchronized
    fun definition(id: String): StyleDefinition = cache.getOrPut(id) {
        val props = LinkedHashMap<String, StyleProperty>()
        val classes = LinkedHashMap<String, StyleClass>()
        // Цепочка зависимостей: сначала предки, потомок может переопределить
        val chain = ArrayList<File>()
        var cur: String? = id
        while (cur != null && cur.isNotEmpty() && chain.size < 8) {
            val f = files[cur] ?: files[cur.lowercase()] ?: break
            chain.add(0, f)
            cur = parse(f).depends
        }
        for (f in chain + addonFiles) {
            val p = parse(f)
            p.properties.forEach { props[it.attr] = it }
            p.classes.forEach { c -> classes.merge(c.name, c) { old, new -> old.copy(enabledByDefault = old.enabledByDefault || new.enabledByDefault) } }
        }
        StyleDefinition(id, props.values.toList(), classes.values.toList())
    }

    private class Parsed(val depends: String?, val properties: List<StyleProperty>, val classes: List<StyleClass>)

    private fun parse(f: File): Parsed {
        val props = ArrayList<StyleProperty>()
        val classes = ArrayList<StyleClass>()
        var depends: String? = null
        val classStack = ArrayDeque<String>()
        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) {
                when (qName) {
                    "renderingStyle" -> depends = a.getValue("depends")?.takeIf { it.isNotBlank() }
                    "renderingProperty" -> props += StyleProperty(
                        attr = a.getValue("attr") ?: return,
                        boolean = a.getValue("type") == "boolean",
                        possibleValues = a.getValue("possibleValues")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                        category = a.getValue("category")?.takeIf { it.isNotBlank() },
                        name = a.getValue("name") ?: a.getValue("attr"),
                        description = a.getValue("description").orEmpty(),
                    )
                    "renderingClass" -> {
                        val full = classStack.joinToString("") + (a.getValue("name") ?: "")
                        classStack.addLast(a.getValue("name") ?: "")
                        classes += StyleClass(full, a.getValue("title") ?: full, a.getValue("enable")?.toBoolean() ?: false)
                    }
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                if (qName == "renderingClass") classStack.removeLastOrNull()
            }
        }
        SAXParserFactory.newInstance().newSAXParser().parse(f, handler)
        return Parsed(depends, props, classes)
    }

    companion object {
        const val DEFAULT = "default"
        /** Свой стиль «Трасса»: стандартный без мелочи, в режиме «авто». */
        const val ROAD = "road"

        /** Порядок и внутренние имена стилей OsmAnd (RendererRegistry) — по ним ищутся переводы. */
        val KNOWN = listOf(
            "default" to "OsmAnd",
            // свой: desktop/styles/road.render.xml (scripts/make-road-style.py)
            "road" to "Road trip",
            "Touring-view_(more-contrast-and-details)" to "Touring view (contrast and details)",
            "topo" to "Topo",
            "offroad" to "Offroad",
            "skimap" to "Winter and ski",
            "osm-carto" to "OSM-carto",
            "UniRS" to "UniRS",
            "LightRS" to "LightRS",
            "nautical" to "Nautical",
            "marine" to "Marine",
            "desert" to "Desert",
            "snowmobile" to "Snowmobile",
            "Topo-map-assimilation" to "Topo map assimilation",
        )

        /** Свойства, которые OsmAnd не показывает в «Настройке карты» (служебные или из других экранов). */
        val HIDDEN = setOf(
            "appMode", "baseAppMode", "engine_v1", "currentTrackColor", "currentTrackWidth", "levelNumber",
            "showRoadMaps", "contourColorScheme", "contourWidth", "contourDensity", "contourLabelDirection",
            "depthContourWidth", "depthContourColorScheme", "nightMode", "show3DbuildingParts", "useDefaultBuildingColor",
        )
        val HIDDEN_CATEGORIES = setOf("ui_hidden", "osm_assistant", "3D Buildings")

        /** Переключатель маршрута → его класс (OsmAnd RenderingPropertyAttr). */
        val ROUTE_CLASSES = mapOf(
            "hikingRoutesOSMC" to ".route.hiking",
            "showCycleRoutes" to ".route.bicycle",
            "showMtbRoutes" to ".route.mtb",
            "alpineHiking" to ".road.alpinehiking",
            "horseRoutes" to ".route.horse",
            "showRunningRoutes" to ".route.running",
            "showFitnessTrails" to ".route.fitness_trail",
            "showDirtbikeTrails" to ".route.dirtbike",
        )
    }
}

/**
 * Значения настроек стиля для ядра (как MapRendererContext.collectStyleProperties в OsmAnd):
 * все переключатели (по умолчанию false), выбранные значения, классы (выключен родитель —
 * выключены и дети), ночной режим.
 */
fun styleSettingsFor(def: StyleDefinition, values: Map<String, String>, night: Boolean): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    for (p in def.properties) {
        val v = values[p.attr]
        if (p.boolean) out[p.attr] = (v ?: "false")
        else if (!v.isNullOrEmpty()) out[p.attr] = v
    }
    val states = HashMap<String, Boolean>()
    for (c in def.classes) {
        var on = values[c.name]?.toBoolean() ?: c.enabledByDefault
        val parent = c.parentName
        if (parent != null && states[parent] == false) on = false
        out[c.name] = on.toString()
        states[c.name] = on
    }
    if (night) out["nightMode"] = "true"
    return out
}
