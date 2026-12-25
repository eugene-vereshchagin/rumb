package osmand.bridge.maps

import java.io.File
import java.nio.file.Files

/**
 * Карта — это папка в папке карт: файлы `.obf` и `.tif` (высоты) и, если нужен свой вид, стиль `*.render.xml`.
 * Скачанные регионы лежат так же: `Georgia_asia/` — карта, изолинии, Википедия и высоты Грузии.
 * Выключают карту целиком, по имени папки.
 */
object MapFolders {
    const val STYLE = ".render.xml"
    /** Имя «папки» для файлов, которые лежат россыпью и не разложились (см. [tidy]). */
    const val LOOSE = "."

    /** Папка для файла: «Georgia_asia_2.srtm.obf.zip», «Heightmap_Georgia_asia.tif» → «Georgia_asia». */
    fun nameFor(fileName: String): String = fileName.removeSuffix(".zip").removeSuffix(".obf").removeSuffix(".tif")
        .removeSuffix(".srtm").removeSuffix(".wiki").removeSuffix(".road").removePrefix("Heightmap_").removeSuffix("_2")

    /** Имя папки, где лежит файл карты [file], — им карту и выключают. */
    fun nameOf(file: File, mapsDir: File): String = if (file.parentFile == mapsDir) LOOSE else file.parentFile.name

    /** Папки карт, кроме выключенных ([off] — имена). Сама [mapsDir] — тоже, если в ней остались файлы россыпью. */
    fun folders(mapsDir: File, off: Set<String> = emptySet()): List<File> =
        (mapsDir.listFiles { f -> f.isDirectory && !f.name.startsWith(".") && f.name !in off }.orEmpty().sortedBy { it.name } +
            listOfNotNull(mapsDir.takeIf { LOOSE !in off })).filter { obfs(it).isNotEmpty() || heights(it).isNotEmpty() }

    fun obfs(folder: File): List<File> = files(folder, ".obf")
    fun heights(folder: File): List<File> = files(folder, ".tif")

    /** Все `.obf` включённых карт. */
    fun allObfs(mapsDir: File, off: Set<String> = emptySet()): List<File> = folders(mapsDir, off).flatMap(::obfs)

    /** Свой стиль карты или null — тогда она рисуется вместе с картой OsmAnd, её стилем. */
    fun styleOf(folder: File): File? = files(folder, STYLE).firstOrNull()

    private fun files(dir: File, ext: String) =
        dir.listFiles { f -> f.isFile && f.name.endsWith(ext) && !f.name.startsWith(".") }.orEmpty().sortedBy { it.name }

    /**
     * Разложить по папкам файлы, лежащие россыпью: скачанные прежними версиями (высоты — в `geotiff/`) и просто
     * брошенные в папку карт; стиль `Имя.render.xml` едет вместе с `Имя.obf`. Только переименование: ничего не
     * копируется и не заменяется, что не вышло — остаётся на месте и работает оттуда. Возвращает число файлов.
     */
    fun tidy(mapsDir: File): Int {
        val old = File(mapsDir, "geotiff")
        var n = 0
        for (f in obfs(mapsDir) + heights(mapsDir) + heights(old)) {
            val to = File(mapsDir, nameFor(f.name))
            if (!move(f, to)) continue
            n++
            if (f.name.endsWith(".obf")) File(f.parentFile, f.name.removeSuffix(".obf") + STYLE).takeIf { it.isFile }?.let { if (move(it, to)) n++ }
        }
        if (old.list()?.isEmpty() == true) old.delete()
        return n
    }

    private fun move(f: File, dir: File): Boolean {
        // относительная ссылка из другой папки вела бы не туда
        if (Files.isSymbolicLink(f.toPath()) && !Files.readSymbolicLink(f.toPath()).isAbsolute) return false
        val made = dir.mkdir()
        // без REPLACE_EXISTING: занятое имя — отказ
        return runCatching { Files.move(f.toPath(), File(dir, f.name).toPath()) }.isSuccess.also { if (!it && made) dir.delete() }
    }
}
