package osmand.model

import osmand.model.bridge.TracksBridge
import osmand.model.store.DataStore
import osmand.model.store.StoreSync
import osmand.model.store.SyncResult
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TrackFoldersTest {
    private val root = Files.createTempDirectory("track-folders").toFile()
    private val store = DataStore.open(File(root, "store"))
    private val osm = File(root, "osmand/tracks")
    private fun bridge() = TracksBridge(store, osm, File(root, "base.json"))
    @AfterTest fun close() { store.close(); root.deleteRecursively() }

    private fun folder(path: String, deleted: Boolean = false) = store.change("папка") { put(TrackFolders.record(path, deleted)) }
    private fun track(name: String, folder: String): Track {
        val f = File(root, "in.gpx").apply { writeText("<gpx><trk><name>$name</name></trk></gpx>") }
        val t = Track(id = newId(), name = name, folder = folder, sha256 = TracksBridge.sha256(f), sizeBytes = f.length())
        store.change("+") { put(t, gpx = f) }; return t
    }
    private fun live() = store.allTrackFolders.filter { !it.deleted }.map { it.name }.toSet()

    @Test fun emptyFolderIsDataAndMoves() {
        folder("Импорт"); track("a", "Походы/Лето")
        assertEquals(setOf("Импорт", "Походы/Лето"), TrackFolders.all(store))
        store.change("перенос") {
            TrackFolders.move(store, "Походы", "Прогулки").also { l -> Ignored.moveTracks(store, "Походы", "Прогулки").forEach { put(it) }; l.forEach { put(it) } }
        }
        assertEquals(setOf("Импорт", "Прогулки/Лето"), TrackFolders.all(store))
        store.reload()
        assertEquals(setOf("Импорт", "Прогулки/Лето"), TrackFolders.all(store))
        // правка файлов мимо программы замечается
        File(store.dir, "folders/x.json").writeText("""{"id":"x","name":"Руками"}""")
        assertTrue(store.changedOnDisk()); store.reload(); assertTrue("Руками" in TrackFolders.all(store))
    }

    @Test fun sameFolderOnTwoDevicesMerges() {
        val bare = File(root, "server.git"); StoreSync.initBare(bare)
        StoreSync(store.dir).apply { setRemote(bare.path); assertTrue(sync() is SyncResult.Ok) }
        val other = File(root, "other"); StoreSync.clone(bare.path, other)
        DataStore.open(other).use { b -> b.change("b") { put(TrackFolders.record("Импорт")) } }
        assertTrue(StoreSync(other).sync() is SyncResult.Ok)
        folder("Импорт")
        assertTrue(StoreSync(store.dir).sync() is SyncResult.Ok)
        store.reload(); assertEquals(setOf("Импорт"), live())
    }

    @Test fun phoneGetsAndReturnsEmptyFolders() {
        // первая сверка: старые пустые папки телефона — не данные, их убирает; travel не трогает
        File(osm, "Старое имя").mkdirs(); File(osm, "travel/x").mkdirs(); File(osm, "Чужое").apply { mkdirs() }.resolve("заметка.txt").writeText("x")
        folder("Импорт"); store.change("и") { trackRoot(store, FolderRole.IGNORED) }; folder("Игнор/Хлам")
        assertFalse(bridge().sync().isEmpty)
        assertTrue(File(osm, "Импорт").isDirectory); assertFalse(File(osm, "Игнор").exists())
        assertFalse(File(osm, "Старое имя").exists()); assertTrue(File(osm, "travel/x").isDirectory); assertTrue(File(osm, "Чужое/заметка.txt").isFile)
        assertEquals(setOf("Импорт", "Игнор", "Игнор/Хлам"), live()); assertTrue(bridge().sync().isEmpty)
        // на телефоне: новая пустая — в хранилище, удалённая — удалена
        File(osm, "Планы/2027").mkdirs(); File(osm, "Импорт").delete()
        bridge().sync()
        assertEquals(setOf("Планы/2027", "Игнор", "Игнор/Хлам"), live()); assertTrue(bridge().sync().isEmpty)
        // удалена в хранилище — убрана с телефона; папка с треком — никогда
        track("a", "Планы/2027"); bridge().sync(); folder("Планы/2027", deleted = true); bridge().sync()
        assertTrue(File(osm, "Планы/2027/a.gpx").isFile)
        folder("Пусто"); bridge().sync(); folder("Пусто", deleted = true); bridge().sync()
        assertFalse(File(osm, "Пусто").exists())
    }

    @Test fun folderRenamedOnPhoneMovesRecord() {
        folder("Походы"); track("a", "Походы"); bridge().sync()
        assertTrue(File(osm, "Походы").renameTo(File(osm, "Прогулки")))
        bridge().sync(); bridge().sync()
        assertEquals(setOf("Прогулки"), TrackFolders.all(store)); assertFalse(File(osm, "Походы").exists())
    }

    /** id из пути — часть формата: не менять. */
    @Test fun idIsStable() = assertEquals("c0ded272-7603-3987-b5a2-8b748bf4f50d", TrackFolders.record("Импорт").id)

    /** Пропала вся папка треков (сменили хранилище OsmAnd) — данные не трогать. */
    @Test fun lostTracksDirKeepsFolders() {
        folder("А"); folder("Б"); bridge().sync(); osm.deleteRecursively(); bridge().sync()
        assertEquals(setOf("А", "Б"), live()); assertTrue(File(osm, "А").isDirectory)
        (1..6).forEach { folder("П$it") }; bridge().sync(); (1..6).forEach { File(osm, "П$it").delete() }; bridge().sync()
        assertEquals(8, live().size); assertTrue(File(osm, "П1").isDirectory)
    }
}
