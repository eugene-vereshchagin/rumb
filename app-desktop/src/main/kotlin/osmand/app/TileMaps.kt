package osmand.app

import osmand.bridge.TileFile
import osmand.bridge.TileFileError
import osmand.bridge.TileFileSpec
import java.io.File

/**
 * Папка карт-картинок ([dir]): каждый файл .sqlitedb или .mbtiles в ней (и в её подпапках) — карта в «Что на карте».
 * Положили файл — карта появилась, убрали — исчезла; в настройки ничего не вписывается.
 */
class TileMaps(val dir: File = AppPaths.tileMapsDir, private val tmp: File = AppPaths.cacheDir) {
    /** [maps] — карты по имени; [broken] — файлы, которые прочитать не удалось, и почему. */
    data class Found(val maps: List<CustomLayer> = emptyList(), val broken: Map<String, TileFileError.Reason> = emptyMap())

    private val _found = kotlinx.coroutines.flow.MutableStateFlow(Found())
    val found: kotlinx.coroutines.flow.StateFlow<Found> = _found

    private class Known(val size: Long, val time: Long, val map: CustomLayer?, val reason: TileFileError.Reason?)
    private val known = HashMap<String, Known>()

    /** Просмотреть папку; файлы заново открываются, только если изменились. [added] — уже описанные в настройках. */
    fun scan(added: List<CustomLayer> = emptyList()): Found {
        // уже смотрим — второй раз в очередь не вставать: на медленном диске такие очереди заняли бы все потоки
        if (!busy.tryLock()) return _found.value
        try { return look(added) } finally { busy.unlock() }
    }

    private val busy = java.util.concurrent.locks.ReentrantLock()

    private fun look(added: List<CustomLayer>): Found {
        val seen = HashSet<String>() // ссылка на папку, где уже были, — не вторая копия карт
        val files = dir.walkTopDown().maxDepth(DEPTH).onEnter { !it.name.startsWith(".") && seen.add(it.canonicalPath) }
            .filter { it.isFile && it.extension.lowercase() in EXTENSIONS }.sortedBy { it.path.lowercase() }.toList()
        known.keys.retainAll(files.mapTo(HashSet()) { it.path })
        val specs = added.mapNotNull { it.file }.associateBy { it.path }
        var shown = System.nanoTime()
        for (f in files) {
            val old = known[f.path]
            if (old != null && old.size == f.length() && old.time == f.lastModified()) continue
            known[f.path] = Known(f.length(), f.lastModified(), null, null).let { k ->
                runCatching { specs[f.path]?.takeIf { it.valid }?.let { f.nameWithoutExtension to it } ?: TileFile.probe(f, tmp) { m, s -> (m.title ?: f.nameWithoutExtension) to s } }
                    .fold({ (name, spec) -> Known(k.size, k.time, layer(f, name, spec.copy(stamp = k.time * 31 + k.size)), null) }, {
                        osmand.model.log.Log.w("maps", "карта не читается: ${f.name}: $it")
                        Known(k.size, k.time, null, (it as? TileFileError)?.reason ?: TileFileError.Reason.NOT_A_MAP)
                    })
            }
            // долго — показать, что уже прочитано
            if (System.nanoTime() - shown > SHOW_NS) { publish(files); shown = System.nanoTime() }
        }
        return publish(files)
    }

    private fun publish(files: List<File>): Found {
        val list = files.mapNotNull { f -> known[f.path]?.let { f to it } }
        _found.value = Found(list.mapNotNull { it.second.map }.sortedBy { it.name.lowercase() }, list.mapNotNull { (f, k) -> k.reason?.let { f.relativeTo(dir).invariantSeparatorsPath to it } }.toMap())
        return _found.value
    }

    // имя из файла — чужой текст: без табуляций и переносов, на которых держится запись настроек
    private fun layer(f: File, name: String, spec: TileFileSpec) = CustomLayer(FILE + java.net.URLEncoder.encode(f.relativeTo(dir).invariantSeparatorsPath, "UTF-8"),
        name.replace(Regex("[\\s\\p{Cntrl}]+"), " ").trim().take(80).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }.ifEmpty { f.nameWithoutExtension }, "", spec)

    companion object {
        /** Папка этого человека. */
        val own by lazy { TileMaps() }
        const val FILE = "file-"
        val EXTENSIONS = setOf("sqlitedb", "mbtiles")
        private const val DEPTH = 4
        private const val SHOW_NS = 500_000_000L
    }
}
