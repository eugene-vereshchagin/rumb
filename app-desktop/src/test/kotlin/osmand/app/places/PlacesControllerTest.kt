package osmand.app.places

import kotlinx.coroutines.runBlocking
import osmand.app.sync.GitAccounts
import osmand.app.sync.GitHub
import osmand.model.Point
import osmand.model.PointStatus
import osmand.model.store.DataStore
import osmand.model.store.GitAuth
import osmand.model.store.StoreSync
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Контроллер данных: всё, что меняет хранилище, — на временной папке (без окна). */
class PlacesControllerTest {
    private val dir = kotlin.io.path.createTempDirectory("places").toFile()
    private val accounts = GitAccounts(File(dir, "accounts.properties"))
    private val c = PlacesController(File(dir, "store"), accounts = accounts)

    @AfterTest fun cleanup() { dir.deleteRecursively() }

    private fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!cond()) { check(System.currentTimeMillis() < until) { "не дождались: $what" }; Thread.sleep(20) }
    }
    private fun history() = DataStore.open(File(dir, "store")).use { s -> s.history(50).map { it.message.trim() } }
    private fun point(id: String, name: String = id) = Point(id = id, lat = 42.0, lon = 44.0, name = name)

    @Test
    fun saveBulkAndDelete() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        c.savePoint(point("a", "A"), "новая A").join()
        c.savePoint(point("b", "B"), "новая B").join()
        waitFor("две точки") { c.data.value.points.size == 2 }
        // пачка — одним коммитом
        c.savePoints(c.data.value.points.map { it.copy(status = PointStatus.VERIFIED) }, "Точки (2): статус").join()
        waitFor("статус") { c.data.value.points.all { it.status == PointStatus.VERIFIED } }
        assertEquals(1, history().count { it == "Точки (2): статус" })
        // удаление — пометкой: из списка пропадает, файл остаётся
        c.savePoint(c.data.value.points.first { it.id == "a" }.copy(deleted = true), "удалена").join()
        waitFor("удалена") { c.data.value.points.none { it.id == "a" } }
        assertTrue(File(dir, "store/points/a.json").readText().contains("\"deleted\": true"))
    }

    /** «Игнор»: папка со вложенными уходит из данных целиком и возвращается на место. */
    @Test
    fun ignoreFolderAndBack() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        c.saveGroups(listOf(osmand.model.Group("i", "Импорт"), osmand.model.Group("l", "Импорт/Чужое/Ладога", from = "Друг"), osmand.model.Group("y", "Импорт/Яндекс")), "папки").join()
        c.savePoints(listOf(point("a").copy(groupId = "l"), point("b").copy(groupId = "y")), "точки").join()
        c.ignoreFolder("Импорт/Чужое", on = true).join()   // промежуточная папка: самой группы нет
        val d = c.data.value
        assertEquals(listOf("b"), d.points.map { it.id }); assertEquals(setOf("i", "y"), d.groups.map { it.id }.toSet())
        assertEquals(listOf("a"), d.ignored!!.points.map { it.id }); assertEquals("Игнор/Импорт/Чужое/Ладога", d.ignored!!.groups.single { it.role == null }.name)
        assertEquals("Игнор/Импорт/Чужое/Ладога", d.groupById["l"]!!.name)
        assertEquals(listOf("b"), c.markers(d, emptySet(), 20).map { c.shownPoints[it.id].id })
        assertTrue("Папка «Импорт/Чужое» — в «Игнор»" in history())
        c.ignoreFolder("Игнор/Импорт/Чужое", on = false).join()
        assertNull(c.data.value.ignored); assertEquals(2, c.data.value.points.size)
        assertEquals("Импорт/Чужое/Ладога", c.data.value.groupById["l"]!!.name)
    }

    /** Новый план и новая запись — в отмеченные папки; у изменённого плана папка прежняя. */
    @Test
    fun newTracksGoToMarkedFolders() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        fun gpx(n: String) = File(dir, n).apply { writeText("<gpx version=\"1.1\"><trk><trkseg><trkpt lat=\"1\" lon=\"1\"/><trkpt lat=\"1\" lon=\"2\"/></trkseg></trk></gpx>") }
        fun folder(id: String) = c.data.value.tracks.single { it.id == id }.folder
        c.savePlanTrack("p1", "П1", gpx("a.gpx")).join(); assertEquals("Планы", folder("p1"))
        val r1 = c.saveRecordedTrack(gpx("b.gpx"), "З1")!!; assertEquals("Записи", folder(r1))
        c.newTrackFolder("Лето/Планы").join(); c.targetTrackFolder("Лето/Планы", osmand.model.FolderRole.PLANS).join()
        c.savePlanTrack("p2", "П2", gpx("c.gpx")).join(); assertEquals("Лето/Планы", folder("p2"))
        c.savePlanTrack("p1", "П1", gpx("d.gpx")).join(); assertEquals("Планы", folder("p1"))
        c.renameTrackFolder("Записи", "GPS").join()
        assertEquals("GPS", folder(c.saveRecordedTrack(gpx("e.gpx"), "З2")!!))
    }

    /** Удалённая папка со старым именем не возвращается со следующим планом, хотя вложенная жива. */
    @Test
    fun deletedOldPlansFolderStaysDeleted() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        c.newTrackFolder("plans").join(); c.newTrackFolder("plans/Сванети").join()
        assertEquals("plans", c.data.value.roots.planTracks.main)
        c.deleteTrackFolder("plans").join()
        val gpx = File(dir, "a.gpx").apply { writeText("<gpx version=\"1.1\"><trk><trkseg><trkpt lat=\"1\" lon=\"1\"/><trkpt lat=\"1\" lon=\"2\"/></trkseg></trk></gpx>") }
        c.savePlanTrack("p", "П", gpx).join()
        assertEquals("Планы", c.data.value.tracks.single().folder); assertTrue("plans" !in c.data.value.trackFolders)
    }

    /** Пачка треков: цвет и папка, отмена возвращает только своё, опустевшая папка остаётся. */
    @Test
    fun bulkTracksColorMoveUndo() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        val gpx = File(dir, "t.gpx").apply { writeText("<gpx version=\"1.1\"><trk><trkseg><trkpt lat=\"1\" lon=\"1\"/><trkpt lat=\"1\" lon=\"2\"/></trkseg></trk></gpx>") }
        val id = c.saveRecordedTrack(gpx, "Т")!!
        val t = osmand.app.i18n.Strings.load("ru")
        fun now() = c.data.value.tracks.single { it.id == id }
        val home = now().folder
        val sel = osmand.app.ui.PlacesSelection()
        with(osmand.app.ui.PlacesBulkForTest) { color(sel, c, listOf(now()), "#a71de1") }
        waitFor("цвет") { now().color == "#a71de1" }
        assertEquals(0xFFA71DE1.toInt(), PlacesController.trackColor(now()))
        val undoColor = sel.undo!!
        with(osmand.app.ui.PlacesBulkForTest) { move(sel, c, listOf(now()), "Походы", t) }
        waitFor("папка") { now().folder == "Походы" }
        assertTrue(home in c.data.value.trackFolders)
        undoColor.undo!!()
        waitFor("отмена цвета") { now().color == null }
        assertEquals("Походы", now().folder)
        sel.undo!!.undo!!()
        waitFor("отмена папки") { now().folder == home }
    }

    @Test
    fun importSortMoveRememberUndo() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        c.saveGroup(osmand.model.Group("imp", "Импорт"), "группа").join()
        c.savePoints(listOf(point("a").copy(groupId = "imp", description = "Яндекс › Еда"),
            point("b").copy(groupId = "imp", description = "Яндекс › Еда")), "точки").join()
        waitFor("точки") { c.data.value.points.size == 2 }
        // новая группа и одна точка — запомнено «Яндекс › Еда» → новая группа
        val food = osmand.model.Group("food", "Еда")
        c.moveToGroup(listOf("a"), "food", "Яндекс › Еда", "Чистка: a → Еда", food).join()
        waitFor("перенос") { c.data.value.points.first { it.id == "a" }.groupId == "food" }
        assertEquals("food", c.importGroups()["Яндекс › Еда"])
        assertTrue(c.data.value.groups.any { it.id == "food" })
        // отмена: точка обратно, группа удалена, папка забыта
        c.undoCleanup().join()
        waitFor("отмена") { c.data.value.points.first { it.id == "a" }.groupId == "imp" }
        assertTrue(c.data.value.groups.none { it.id == "food" })
        assertNull(c.importGroups()["Яндекс › Еда"])
        // вся папка одним коммитом
        c.moveToGroup(listOf("a", "b"), "imp2", "Яндекс › Еда", "Чистка: папка", osmand.model.Group("imp2", "Food")).join()
        waitFor("папка") { c.data.value.points.all { it.groupId == "imp2" } }
        assertEquals(1, history().count { it == "Чистка: папка" })
    }

    @Test
    fun stopPointAndIgnore() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        c.createPoint(point("n", "Ночёвка"), "Чистка: точка").join()
        waitFor("точка") { c.data.value.points.any { it.id == "n" } }
        c.undoCleanup().join()
        waitFor("отмена") { c.data.value.points.none { it.id == "n" } }
        c.ignoreStops(listOf("t@1", "t@2"), "Чистка: не нужна").join()
        waitFor("не нужна") { c.ignoredStops() == setOf("t@1", "t@2") }
        c.undoCleanup().join()
        waitFor("отмена 2") { c.ignoredStops().isEmpty() }
    }

    /** Папки треков — данные: пустая видна, переименование уносит треки, с треками не удалить. */
    @Test
    fun trackFoldersAreData() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        assertTrue(c.data.value.trackFolders.isEmpty())
        c.newTrackFolder(" Импорт / ").join(); assertEquals(listOf("Импорт"), c.data.value.trackFolders)
        File(dir, "store/tracks/t.gpx").apply { parentFile.mkdirs() }.writeText("<gpx/>")
        c.saveTrack(osmand.model.Track(id = "t", name = "т", folder = "Импорт", sha256 = "h"), "трек").join()
        c.renameTrackFolder("Импорт", "Архив/Импорт").join()
        assertEquals(listOf("Архив/Импорт"), c.data.value.trackFolders); assertEquals("Архив/Импорт", c.data.value.tracks.single().folder)
        c.deleteTrackFolder("Архив/Импорт").join(); assertEquals(listOf("Архив/Импорт"), c.data.value.trackFolders)
        c.saveTrack(c.data.value.tracks.single().copy(folder = ""), "в корень").join()
        assertEquals(listOf("Архив/Импорт"), c.data.value.trackFolders)
        c.ignoreTrackFolder("Архив/Импорт", on = true).join()
        assertTrue(c.data.value.trackFolders.isEmpty()); assertEquals(listOf("Игнор", "Игнор/Архив/Импорт"), c.data.value.ignored!!.trackFolders)
        c.deleteTrackFolder("Игнор").join(); assertTrue(c.data.value.trackFolders.isEmpty())   // не пуст — нельзя
        // переименованный «Игнор» остаётся «Игнором»
        c.renameTrackFolder("Игнор", "Чулан").join(); assertTrue(c.data.value.trackFolders.isEmpty())
        assertEquals(listOf("Чулан", "Чулан/Архив/Импорт"), c.data.value.ignored!!.trackFolders)
        c.renameTrackFolder("Чулан", "Игнор").join()
        c.ignoreTrackFolder("Игнор/Архив/Импорт", on = false).join()
        c.deleteTrackFolder("Архив/Импорт").join(); assertTrue(c.data.value.trackFolders.isEmpty())
    }

    @Test
    fun tracksUndoable() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        val a = osmand.model.Track(id = "ta", name = "000TEST 2013.08.17 Пруды", sha256 = "h")
        val b = osmand.model.Track(id = "tb", name = "2013-08-17 Пруды", sha256 = "h")
        for (id in listOf("ta", "tb")) File(dir, "store/tracks/$id.gpx").apply { parentFile.mkdirs() }.writeText("<gpx/>")
        c.saveTrack(a, "трек a").join(); c.saveTrack(b, "трек b").join()
        waitFor("треки") { c.data.value.tracks.size == 2 }
        // оставить b, удалить a — одним коммитом; отмена возвращает a
        c.saveTracksUndoable(listOf(b.copy(tags = listOf("x")), a.copy(deleted = true)), "Чистка: оставлен b").join()
        waitFor("удалён") { c.data.value.tracks.none { it.id == "ta" } }
        assertEquals(1, history().count { it == "Чистка: оставлен b" })
        c.undoCleanup().join()
        waitFor("отмена") { c.data.value.tracks.any { it.id == "ta" } && c.data.value.tracks.first { it.id == "tb" }.tags.isEmpty() }
        // «разные» — только решение
        c.saveTracksUndoable(emptyList(), "Чистка: разные", "ta" to "tb").join()
        waitFor("разные") { "ta|tb" in c.distinctPairs() }
    }

    @Test
    fun pointFromPhoto() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        val png = File(dir, "shot.png").also { ImageIO.write(BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB), "png", it) }
        assertEquals("not an image", c.createPointWithPhotos(point("bad"), listOf(File(dir, "t.txt").also { it.writeText("x") })))
        assertNull(c.createPointWithPhotos(point("ph", "Фото"), listOf(png)))
        waitFor("точка с фото") { c.data.value.points.any { it.id == "ph" && it.photos.size == 1 } }
        assertNotNull(c.photoFile("ph", c.data.value.points.first { it.id == "ph" }.photos.first()))
        assertEquals(1, history().count { it == "Точка «Фото» из фото" })
        // перетаскивание с Linux: только text/uri-list
        val uriList = java.awt.datatransfer.DataFlavor("text/uri-list;class=java.lang.String")
        val tr = object : java.awt.datatransfer.Transferable {
            override fun getTransferDataFlavors() = arrayOf(uriList)
            override fun isDataFlavorSupported(f: java.awt.datatransfer.DataFlavor) = f == uriList
            override fun getTransferData(f: java.awt.datatransfer.DataFlavor): Any = png.toURI().toString() + "\r\n"
        }
        assertEquals(listOf(png.absoluteFile), osmand.app.ui.droppedFiles(tr).map { it.absoluteFile })
    }

    @Test
    fun tagsFromPrefixes() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        c.savePoints(listOf(point("a", "Карелия. A"), point("b", "Карелия. B")), "точки").join()
        waitFor("точки") { c.data.value.points.size == 2 }
        c.savePointsUndoable(c.data.value.points.map { it.copy(tags = it.tags + "Карелия") }, "Чистка: метка").join()
        waitFor("метки") { c.data.value.points.all { it.tags == listOf("Карелия") } }
        c.undoCleanup().join()
        waitFor("отмена") { c.data.value.points.all { it.tags.isEmpty() } }
        c.markNotTag("Карелия").join()
        waitFor("не метка") { "Карелия" in c.notTags() }
    }

    @Test
    fun photos() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        c.savePoint(point("p"), "новая").join()
        waitFor("точка") { c.data.value.points.isNotEmpty() }
        val png = File(dir, "x.png").also { ImageIO.write(BufferedImage(2000, 1000, BufferedImage.TYPE_INT_RGB), "png", it) }
        assertNull(c.addPhoto("p", png))
        assertNull(c.addPhoto("p", png))
        assertEquals("limit", c.addPhoto("p", png))               // больше двух — нельзя
        c.savePoint(point("p2"), "новая").join()
        waitFor("вторая точка") { c.data.value.points.size == 2 }
        assertEquals("not an image", c.addPhoto("p2", File(dir, "text.txt").also { it.writeText("x") }))
        fun p() = c.data.value.points.first { it.id == "p" }
        waitFor("два фото") { p().photos.size == 2 }
        val name = p().photos.first()
        val f = assertNotNull(c.photoFile("p", name))
        assertEquals(1280, ImageIO.read(f).width)
        c.removePhoto("p", name).join()
        waitFor("фото убрано") { p().photos.size == 1 }
        assertFalse(f.exists())
        // брошенные на карточку: не снимки отсеиваются, лишнее сверх двух — «limit»
        val txt = File(dir, "notes.txt").also { it.writeText("x") }
        assertEquals("not an image", c.addPhotos("p2", listOf(txt)))
        assertNull(c.addPhotos("p2", listOf(txt, png)))
        waitFor("фото брошено") { c.data.value.points.first { it.id == "p2" }.photos.size == 1 }
        assertEquals("limit", c.addPhotos("p2", listOf(png, png)))
        waitFor("до двух") { c.data.value.points.first { it.id == "p2" }.photos.size == 2 }
    }

    @Test
    fun connectRepository() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        val gh = GitHub("", "http://127.0.0.1:9") // в сеть не ходим
        // плохие адреса — понятная ошибка, ничего не подключается
        assertNotNull(c.connectRemote("git@github.com:me/x.git", gh))
        assertNotNull(c.connectRemote(File(dir, "nope").path, gh))
        val needLogin = assertNotNull(c.connectRemote("me/rumb-data", gh))
        assertTrue(needLogin.auth)                                  // GitHub без входа
        assertNull(StoreSync(File(dir, "store")).remote())
        // папка с голым репозиторием — подключается и синхронизируется
        val bare = File(dir, "srv.git").also { StoreSync.initBare(it) }
        assertNull(c.connectRemote(bare.path, gh))
        assertEquals(bare.absolutePath, StoreSync(File(dir, "store")).remote())
        c.savePoint(point("s"), "новая").join()
        c.syncNow()
        waitFor("синхронизация") { c.sync.value.result != null && !c.sync.value.running }
        assertTrue(c.sync.value.result is osmand.model.store.SyncResult.Ok, "${c.sync.value.result}")
        c.disconnectRemote().join()
        assertNull(StoreSync(File(dir, "store")).remote())
        // свой сервер: вход запоминается, только если подошёл
        assertNull(accounts.get("example.org"))
        assertNotNull(c.connectRemote("https://example.org/x.git", gh, GitAuth("u", "p")).also { })
        assertNull(accounts.get("example.org"))
    }

    /** Правка сама доходит до второго устройства и обратно; при выходе уходит то, что ещё ждёт. */
    @Test
    fun autoSyncBothWaysAndOnExit() = runBlocking {
        val gh = GitHub("", "http://127.0.0.1:9")
        val bare = File(dir, "srv.git").also { StoreSync.initBare(it) }
        val a = PlacesController(File(dir, "a"), autoSync = true, accounts = accounts, syncDelayMs = 200, syncEveryMs = 500)
        waitFor("хранилище a") { File(dir, "a/.git").isDirectory }
        assertNull(a.connectRemote(bare.path, gh))
        a.savePoint(point("x"), "новая").join()
        waitFor("отправлено само") { a.sync.value.status?.let { it.ahead == 0 && !it.remoteEmpty } == true }
        // второе устройство: правка ждёт долго — уходит при выходе
        StoreSync.clone(bare.path, File(dir, "b"))
        val b = PlacesController(File(dir, "b"), autoSync = true, accounts = accounts, syncDelayMs = 600_000)
        waitFor("точка у b") { b.data.value.points.any { it.id == "x" } }
        b.savePoint(point("y"), "новая").join()
        assertEquals(1, StoreSync(File(dir, "b")).status().ahead)
        b.syncOnExit()
        assertEquals(0, StoreSync(File(dir, "b")).status().ahead)
        waitFor("получено само") { a.data.value.points.any { it.id == "y" } }
        // выключено — при выходе ничего не уходит
        a.autoSync = false
        a.savePoint(point("z"), "новая").join()
        a.syncOnExit()
        assertEquals(1, StoreSync(File(dir, "a")).status().ahead)
    }

    /** Удалено на другом устройстве, хоть и много, — удаляется и здесь, без вопросов. */
    @Test
    fun autoSyncTakesMassDelete() = runBlocking {
        val bare = File(dir, "srv.git").also { StoreSync.initBare(it) }
        val far = File(dir, "far")
        DataStore.open(far).use { s -> s.change("точки") { (1..30).forEach { put(point("p$it")) } } }
        StoreSync(far).apply { setRemote(bare.path); sync() }
        StoreSync.clone(bare.path, File(dir, "a"))
        DataStore.open(far).use { s -> s.change("удалить") { (1..25).forEach { put(s.point("p$it")!!.copy(deleted = true)) } } }
        StoreSync(far).sync()
        val a = PlacesController(File(dir, "a"), autoSync = true, accounts = accounts, syncEveryMs = 300)
        waitFor("принято") { a.data.value.points.size == 5 }
    }

    @Test
    fun publishSharedCopiesPhotos() = runBlocking {
        waitFor("хранилище") { File(dir, "store/.git").isDirectory }
        c.savePoint(point("q", "Q"), "новая").join()
        waitFor("точка") { c.data.value.points.isNotEmpty() }
        val png = File(dir, "y.png").also { ImageIO.write(BufferedImage(100, 50, BufferedImage.TYPE_INT_RGB), "png", it) }
        assertNull(c.addPhoto("q", png))
        val repo = SharedRepo("t1", "Друг", "")
        c.setSharedRepos(listOf(repo)).join()
        c.publishShared("t1", listOf("q"), emptyList()).join()
        val sharedDir = SharedRepo.dir("t1")
        waitFor("точка в общем") { File(sharedDir, "points/q.json").isFile }
        val photo = c.data.value.points.first { it.id == "q" }.photos.single()
        assertTrue(File(sharedDir, "photos/q/$photo").isFile)
        // тестовая папка общих — внутри build/test-xdg, не у автора
        assertTrue(sharedDir.absolutePath.contains("test-xdg"), sharedDir.absolutePath)
        sharedDir.deleteRecursively()
    }
}
