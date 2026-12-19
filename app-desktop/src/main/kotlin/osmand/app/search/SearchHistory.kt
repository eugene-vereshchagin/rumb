package osmand.app.search

import osmand.bridge.search.Found
import osmand.bridge.search.FoundKind
import java.io.File

/**
 * Недавно выбранное в поиске (как история поиска OsmAnd): последние сверху, без повторов,
 * не больше [MAX]. Файл — строки «вид, широта, долгота, масштаб, название, тип, где» через табуляцию.
 */
class SearchHistory(private val file: File) {
    companion object { const val MAX = 30 }

    @Volatile var items: List<Found> = load()
        private set

    private fun load(): List<Found> = runCatching {
        if (!file.isFile) return emptyList()
        file.readLines().mapNotNull { line ->
            val v = line.split('\t')
            if (v.size < 7) return@mapNotNull null
            val kind = FoundKind.entries.firstOrNull { it.name == v[0] } ?: return@mapNotNull null
            Found(v[4], kind, v[5].ifEmpty { null }, v[6].ifEmpty { null },
                v[1].toDoubleOrNull() ?: return@mapNotNull null, v[2].toDoubleOrNull() ?: return@mapNotNull null, v[3].toIntOrNull() ?: 15)
        }.take(MAX)
    }.getOrDefault(emptyList())

    private fun same(a: Found, b: Found) = a.name == b.name && Math.abs(a.lat - b.lat) < 1e-4 && Math.abs(a.lon - b.lon) < 1e-4

    @Synchronized fun add(f: Found) {
        if (f.kind == FoundKind.POI_TYPE) return // категория — не место
        items = (listOf(f.copy(completion = null)) + items.filterNot { same(it, f) }).take(MAX)
        save()
    }

    @Synchronized fun clear() { items = emptyList(); save() }

    private fun clean(s: String?) = s.orEmpty().replace('\t', ' ').replace('\n', ' ')

    private fun save() = runCatching {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(items.joinToString("") { "${it.kind}\t${it.lat}\t${it.lon}\t${it.zoom}\t${clean(it.name)}\t${clean(it.type)}\t${clean(it.where)}\n" })
        tmp.renameTo(file) || run { file.writeText(tmp.readText()); tmp.delete() }
    }
}
