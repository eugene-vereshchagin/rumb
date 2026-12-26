package osmand.model

import osmand.model.bridge.TracksBridge
import osmand.model.store.DataStore
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Особые папки — по отметке в данных, а не по имени. */
class RootsTest {
    private val root = Files.createTempDirectory("roots").toFile()
    private val store = DataStore.open(File(root, "store"))
    @AfterTest fun close() { store.close(); root.deleteRecursively() }

    private fun track(folder: String): Track {
        val f = File(root, "in.gpx").apply { writeText("<gpx><trk><name>т</name></trk></gpx>") }
        val t = Track(id = newId(), name = "т", folder = folder, sha256 = TracksBridge.sha256(f))
        store.change("+") { put(t, gpx = f) }; return t
    }

    @Test fun oldStoreIsMarkedOnceAndNamesAreFree() {
        store.change("0.4.0") {
            put(Group("a", "Импорт")); put(Group("b", "Импорт/Точки из треков")); put(Group("c", "Игнор/Чужое")); put(Point("p", 1.0, 2.0, "П", groupId = "c"))
        }
        val t = track("Игнор/Чужое")
        Roots.upgrade(store)
        assertEquals("import", store.group("a")!!.role); assertEquals("trackPoints", store.group("b")!!.role)
        assertTrue(Roots.of(store).ignored(store.point("p")!!)); assertTrue(Roots.of(store).ignored(t))
        assertTrue(Roots.of(store).importTracks.paths.isEmpty())   // импорта треков не было — и не выдумываем
        val n = store.history().size; Roots.upgrade(store); assertEquals(n, store.history().size)
        // переименовали: всё так же «Игнор»; новая папка «Игнор» — обычная
        val (g, p) = Ignored.moveGroups(store, "Игнор", "Чулан")
        store.change("имя") {
            Ignored.moveTracks(store, "Игнор", "Чулан").also { l -> TrackFolders.move(store, "Игнор", "Чулан").forEach { put(it) }; l.forEach { put(it) } }
            g.forEach { put(it) }; p.forEach { put(it) }; put(Group("n", "Игнор")); put(Point("q", 1.0, 2.0, "Q", groupId = "n"))
        }
        store.reload(); Roots.upgrade(store)
        val r = Roots.of(store)
        assertEquals("Чулан", r.ignoredGroups.main); assertEquals(listOf("Чулан"), r.ignoredTracks.paths)
        assertTrue(r.ignored(store.point("p")!!)); assertTrue(r.ignored(store.track(t.id)!!)); assertFalse(r.ignored(store.point("q")!!))
    }

    /** «Импорт», убранный в «Игнор»: новый импорт туда не идёт, а вернувшийся сливается с новым. */
    @Test fun importInsideIgnoredIsNotUsed() {
        store.change("г") { groupRoot(store, FolderRole.IGNORED); groupRoot(store, FolderRole.IMPORT) }
        store.change("в игнор") { Ignored.moveGroups(store, "Импорт", "Игнор/Импорт").first.forEach { put(it) } }
        assertTrue(Roots.of(store).importGroups.paths.isEmpty())
        store.change("новый") { assertEquals("Импорт", groupRoot(store, FolderRole.IMPORT).name) }
        assertEquals(listOf("Импорт"), Roots.of(store).importGroups.paths)
        store.change("обратно") { Ignored.moveGroups(store, "Игнор/Импорт", "Импорт").first.forEach { put(it) } }
        assertEquals(1, store.allGroups.count { !it.deleted && it.name == "Импорт" })
    }

    /** Папки новых планов и записей: старые имена — подсказка, пока отметки нет, дальше — только отметка. */
    @Test fun targetsForNewTracks() {
        track("plans/Сванети"); track("rec")
        val n = store.history().size; Roots.upgrade(store); assertEquals(n, store.history().size)   // сама ничего не пишет
        fun plans() = Roots.of(store).planTracks.paths
        assertEquals(listOf("plans"), plans()); assertEquals(listOf("rec"), Roots.of(store).recordingTracks.paths)
        store.change("имя") { TrackFolders.move(store, "plans", "Мечты/Лето").forEach { put(it) } }
        store.reload(); Roots.upgrade(store)
        store.change("план") { assertEquals("Мечты/Лето", trackRoot(store, FolderRole.PLANS).name) }
        // другая папка: прежняя становится обычной; занятая другой отметкой и «Игнор» не годятся
        store.change("+") { put(TrackFolders.record("Походы")); trackRoot(store, FolderRole.IGNORED) }
        store.change("сюда") { targetTracks(store, "Походы", FolderRole.PLANS) }
        assertEquals(listOf("Походы"), plans())
        val r = Roots.of(store)
        assertFalse(r.canTarget("Походы", FolderRole.PLANS)); assertFalse(r.canTarget("rec", FolderRole.PLANS))
        assertFalse(r.canTarget("Игнор/Х", FolderRole.PLANS)); assertTrue(r.canTarget("Мечты/Лето", FolderRole.RECORDINGS))
        // убрали в «Игнор» — новое туда не ложится
        store.change("в игнор") { TrackFolders.move(store, "Походы", "Игнор/Походы").forEach { put(it) } }
        Roots.upgrade(store)
        store.change("план") { assertEquals("Планы", trackRoot(store, FolderRole.PLANS).name) }
        // вернули — спора нет
        store.change("обратно") { TrackFolders.move(store, "Игнор/Походы", "Походы").forEach { put(it) } }
        assertEquals(listOf("Планы"), plans())
        // отметили порознь на двух устройствах: старое имя уступает, лишнюю отметку можно заменить
        store.change("с другого") { put(TrackFolders.record("plans").copy(role = FolderRole.PLANS)) }
        assertEquals(listOf("Планы", "plans"), plans()); assertTrue(Roots.of(store).canTarget("plans", FolderRole.RECORDINGS))
        store.change("з") { targetTracks(store, "plans", FolderRole.RECORDINGS) }
        assertEquals(listOf("Планы"), plans()); assertEquals(listOf("plans"), Roots.of(store).recordingTracks.paths)
    }

    /** Папку планов переименовали в «Игнор»: «Игнор» остаётся «Игнором». */
    @Test fun moveOntoMarkedFolderKeepsItsMark() {
        val t = track("Игнор/Чужое"); Roots.upgrade(store); track("plans")
        store.change("имя") { TrackFolders.move(store, "plans", "Игнор").forEach { put(it) } }
        assertEquals(listOf("Игнор"), Roots.of(store).ignoredTracks.paths); assertTrue(Roots.of(store).ignored(t))
    }

    /** Папка с обычным именем занята другой отметкой — её отметка цела, новая встаёт рядом. */
    @Test fun takenNameKeepsItsMark() {
        store.change("г") { put(TrackFolders.record("Записи").copy(role = FolderRole.PLANS)) }
        store.change("з") { assertEquals("Записи 2", trackRoot(store, FolderRole.RECORDINGS).name) }
        assertEquals(listOf("Записи"), Roots.of(store).planTracks.paths)
    }

    @Test fun plainStoreGetsNoMarks() {
        store.change("г") { put(Group("a", "Еда")) }
        assertNull(Roots.upgrade(store).let { store.allGroups.firstOrNull { it.role != null } })
    }
}
