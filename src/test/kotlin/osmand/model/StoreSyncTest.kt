package osmand.model

import osmand.model.store.DataStore
import osmand.model.store.Prefer
import osmand.model.store.StoreSync
import osmand.model.store.SyncResult
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Два «устройства» и «сервер» — голый репозиторий в build/; всё через JGit, без системного git. */
class StoreSyncTest {
    @Test
    fun twoDevicesThroughServer() {
        val root = Files.createTempDirectory(File("build").toPath(), "sync").toFile()
        // «сервер» — голый репозиторий через JGit: системный git не нужен
        val server = File(root, "server.git").apply { mkdirs() }
        StoreSync.initBare(server)
        val a = File(root, "a"); val b = File(root, "b")
        // устройство А: точка, первая отправка в пустой репозиторий
        DataStore.open(a).use { s -> s.change("точка A") { put(Point("p1", 42.0, 44.0, "Казбек")) } }
        val sa = StoreSync(a)
        sa.setRemote(server.absolutePath)
        assertTrue(sa.status().remoteEmpty)
        val r1 = sa.sync()
        assertIs<SyncResult.Ok>(r1); assertTrue(r1.sent >= 2)
        // устройство Б — своё хранилище (другая история), подключает тот же сервер
        DataStore.open(b).use { s -> s.change("точка B") { put(Point("p2", 41.7, 44.8, "Тбилиси")) } }
        val sb = StoreSync(b)
        sb.setRemote(server.absolutePath)
        val r2 = sb.sync()
        assertIs<SyncResult.Ok>(r2, r2.toString())
        DataStore.open(b).use { s -> assertEquals(setOf("p1", "p2"), s.allPoints.map { it.id }.toSet()) }
        // обе правят одну точку — конфликт, затем «моя версия»
        assertIs<SyncResult.Ok>(sa.sync())
        DataStore.open(a).use { s -> s.change("A правит") { put(Point("p2", 41.7, 44.8, "Тбилиси (A)")) } }
        DataStore.open(b).use { s -> s.change("B правит") { put(Point("p2", 41.7, 44.8, "Тбилиси (B)")) } }
        assertIs<SyncResult.Ok>(sa.sync())
        val c = sb.sync()
        assertIs<SyncResult.Conflict>(c, c.toString())
        assertEquals(listOf("points/p2.json"), c.files)
        assertIs<SyncResult.Ok>(sb.sync(prefer = Prefer.MINE))
        DataStore.open(b).use { s -> assertEquals("Тбилиси (B)", s.point("p2")!!.name) }
        assertIs<SyncResult.Ok>(sa.sync())
        DataStore.open(a).use { s -> assertEquals("Тбилиси (B)", s.point("p2")!!.name) }
        assertEquals(0, sa.status().ahead); assertEquals(0, sa.status().behind)
        // адрес SSH — понятная ошибка, а не зависание
        sa.setRemote("git@github.com:x/y.git")
        assertIs<SyncResult.Failed>(sa.sync())
        root.deleteRecursively()
    }

    @Test
    fun cloneIntoNewStore() {
        val root = Files.createTempDirectory(File("build").toPath(), "clone").toFile()
        try {
            val server = File(root, "server.git").apply { mkdirs() }
            StoreSync.initBare(server)
            DataStore.open(File(root, "a")).use { it.change("точка") { put(Point(id = "p1", lat = 1.0, lon = 2.0, name = "A")) } }
            StoreSync(File(root, "a")).apply { setRemote(server.absolutePath); sync() }
            StoreSync.clone(server.absolutePath, File(root, "b"))
            DataStore.open(File(root, "b")).use { assertEquals("A", it.point("p1")?.name) }
            assertEquals(server.absolutePath, StoreSync(File(root, "b")).remote())
            StoreSync.clone(server.absolutePath, File(root, "c"), keepRemote = false)
            assertEquals(null, StoreSync(File(root, "c")).remote())
        } finally {
            root.deleteRecursively()
        }
    }
}
