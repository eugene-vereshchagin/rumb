package osmand.app.search

import osmand.app.DataFile
import osmand.app.flag
import osmand.app.list
import osmand.app.text
import osmand.app.texts

/** Наборы мест и их соответствия в Викиданных и Викимапии — data/places.json, одни на всё приложение. */
object PlaceTypes {
    private val data by lazy { DataFile.read("places.json") }

    /** Набор и включён ли он сначала. */
    val presets: List<Pair<PoiPreset, Boolean>> by lazy {
        data.list("presets").map { p ->
            PoiPreset(p.text("name")!!, p.text("titleKey")!!, 0xFF000000.toInt() or p.text("color")!!.removePrefix("#").toInt(16), p.texts("types").toSet()) to p.flag("default")
        }
    }
    val highlight: List<HighlightType> by lazy { data.list("highlight").map { HighlightType(it.text("id")!!, it.texts("types").toSet(), it.text("titleKey")) } }
    val popular: List<String> by lazy { data.texts("popular") }

    private val outer by lazy { data.list("outer").associateBy { it.text("type")!! } }
    /** Понятия Викиданных для типов [t]: где тег OSM ведёт там к слишком узкому понятию или его нет. */
    fun wikidata(t: HighlightType): List<String> = t.keys.flatMap { outer[it]?.texts("wikidata").orEmpty() }.distinct()
    /** Категории Викимапии: названия там свои. Пусто — неизвестны. */
    fun wikimapia(t: HighlightType): List<Int> = t.keys.flatMap { outer[it]?.texts("wikimapia").orEmpty() }.map { it.toInt() }.distinct()
}
