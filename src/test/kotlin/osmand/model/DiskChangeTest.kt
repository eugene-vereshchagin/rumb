package osmand.model

import osmand.model.store.DataStore
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DiskChangeTest {
    @Test fun ownWritesAreQuiet_foreignEditsAreSeen() {
        val dir = Files.createTempDirectory("disk-change").toFile()
        try {
            DataStore.open(dir).use { s ->
                assertFalse(s.changedOnDisk())
                val p = Point(id = newId(), lat = 1.0, lon = 2.0, name = "Родник")
                s.change("+") { put(p) }
                assertFalse(s.changedOnDisk(), "своя запись — не чужая правка")
                // правка руками
                val f = File(dir, "points/${p.id}.json")
                f.writeText(f.readText().replace("Родник", "Родничок"))
                f.setLastModified(f.lastModified() + 2000)
                assertTrue(s.changedOnDisk())
                s.reload()
                assertFalse(s.changedOnDisk())
                assertEquals("Родничок", s.point(p.id)?.name)
                // подложили новый файл
                val q = Point(id = newId(), lat = 3.0, lon = 4.0, name = "Новая")
                File(dir, "points/${q.id}.json").writeText(DataStore.json.encodeToString(Point.serializer(), q))
                assertTrue(s.changedOnDisk())
                s.reload()
                assertEquals("Новая", s.point(q.id)?.name)
            }
        } finally { dir.deleteRecursively() }
    }
}
