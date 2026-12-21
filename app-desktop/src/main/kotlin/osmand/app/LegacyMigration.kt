package osmand.app

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/**
 * Переезд из папок прежнего имени (`osmand-desktop`) в папки Rumb — один раз, при первом
 * запуске, пока новых настроек ещё нет. Переносятся: файл настроек, хранилище точек и
 * треков и карты — если они лежали в папках по умолчанию (папку, выбранную в настройках
 * самим пользователем, не трогаем). [devMapsDir] — ещё одна папка, считающаяся папкой по
 * умолчанию (так 18.12.2026 переехала `tmp/obf` запуска для разработки; больше не задаётся:
 * тестовые запуски со старыми настройками иначе уносили карты автора к себе).
 * Старые папки остаются (пустыми); старый файл настроек — как был, для отката.
 */
object LegacyMigration {
    fun run(
        devMapsDir: File? = null,
        newFile: File = AppSettings.defaultFile,
        oldFile: File = File(AppPaths.legacyConfigDir, "settings.properties"),
        legacyDataDir: File = AppPaths.legacyDataDir,
        newMapsDir: File = AppPaths.defaultMapsDir,
        newStoreDir: File = AppPaths.defaultStoreDir,
    ) {
        if (newFile.exists() || !oldFile.isFile) return
        val p = Properties().apply { oldFile.inputStream().use { load(it) } }
        log("переезд из ${AppPaths.LEGACY_NAME} в ${AppPaths.NAME}")

        val oldStore = File(legacyDataDir, "store")
        val store = p.getProperty("storeDir")?.let(::File)
        if (store == null || same(store, oldStore)) {
            if (oldStore.isDirectory) move(oldStore, newStoreDir)
            p["storeDir"] = newStoreDir.absolutePath
        }

        val maps = p.getProperty("mapsDir")?.let(::File)
        val defaults = listOfNotNull(File(legacyDataDir, "maps"), devMapsDir)
        if (maps == null || defaults.any { same(maps, it) }) {
            if (maps != null && maps.isDirectory) move(maps, newMapsDir)
            p["mapsDir"] = newMapsDir.absolutePath
        }

        newFile.parentFile.mkdirs()
        val tmp = File(newFile.parentFile, newFile.name + ".tmp")
        tmp.outputStream().use { p.store(it, "Rumb (перенесено из ${AppPaths.LEGACY_NAME})") }
        check(tmp.renameTo(newFile)) { "не удалось записать $newFile" }
        log("готово: настройки — $newFile")
    }

    private fun same(a: File, b: File) = a.absoluteFile.normalize() == b.absoluteFile.normalize()

    /**
     * Перенести содержимое [from] в [to]: папку целиком — переименованием (в пределах диска),
     * иначе по файлам (копия, затем удаление). Недокачанные `.part` и уже существующие в [to]
     * файлы пропускаются.
     */
    private fun move(from: File, to: File) {
        if (!to.exists()) {
            to.parentFile.mkdirs()
            try {
                Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
                log("$from → $to")
                return
            } catch (_: Exception) {
                // другой диск — по файлам
            }
        }
        var n = 0
        from.walkTopDown().filter { it.isFile && !it.name.endsWith(".part") }.forEach { f ->
            val target = File(to, f.relativeTo(from).path)
            if (target.exists()) return@forEach
            target.parentFile.mkdirs()
            val part = File(target.parentFile, "." + target.name + ".moving")
            Files.copy(f.toPath(), part.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
            check(part.renameTo(target)) { "не удалось переименовать $part" }
            f.delete()
            n++
        }
        log("$from → $to: файлов $n")
    }

    private fun log(s: String) = osmand.model.log.Log.i("migration", s)
}
