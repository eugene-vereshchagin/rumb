package osmand.model

import osmand.model.store.DataStore
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DataStoreTest {
    private fun tmp(): File = Files.createTempDirectory("store").toFile()

    private val gpx = """<?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg>
        <trkpt lat="41.0" lon="44.0"><time>2024-01-01T10:00:00Z</time></trkpt>
        <trkpt lat="41.01" lon="44.0"><time>2024-01-01T10:10:00Z</time></trkpt>
        </trkseg></trk></gpx>"""

    @Test
    fun pointLifecycleIsCommitted() {
        val dir = tmp()
        DataStore.open(dir).use { s ->
            val g = Group(newId(), "Caves", color = "#000001")
            val p = Point(newId(), 41.7, 44.8, "Пещера", groupId = g.id, status = PointStatus.PLANNED)
            s.change("Новая точка") { put(g); put(p) }
            s.change("Правка") { put(p.copy(name = "Пещера Сатаплия", status = PointStatus.VERIFIED)) }
            s.change("Удаление") { put(s.point(p.id)!!.copy(deleted = true)) }
            // Ничего не поменялось — коммита нет
            assertNull(s.change("Пусто") { put(s.point(p.id)!!) })
            assertEquals(listOf("Удаление", "Правка", "Новая точка", "Новое хранилище"), s.history().map { it.message })
            assertTrue(File(dir, "points/${p.id}.json").isFile, "удаление — пометка, файл остаётся")
        }
        // Перечитываем с диска
        DataStore.open(dir).use { s ->
            val p = s.allPoints.single()
            assertEquals("Пещера Сатаплия", p.name)
            assertEquals(PointStatus.VERIFIED, p.status)
            assertTrue(p.deleted)
            assertEquals("Caves", s.group(p.groupId!!)!!.name)
        }
    }

    @Test
    fun trackRenameAndMoveKeepId() {
        val dir = tmp()
        val src = File(tmp(), "a.gpx").apply { writeText(gpx) }
        DataStore.open(dir).use { s ->
            val t = Track(newId(), "2024-01-01 Прогулка", folder = "Покатушки", sha256 = "x")
            s.change("Импорт") { put(t, gpx = src) }
            s.change("Переименование") { put(t.copy(name = "Прогулка у моря", folder = "Путешествия/Асхи")) }
        }
        DataStore.open(dir).use { s ->
            val t = s.allTracks.single()
            assertEquals("Прогулка у моря", t.name)
            assertEquals("Путешествия/Асхи", t.folder)
            assertEquals(gpx, s.trackFile(t.id).readText())
            assertNotNull(s.history().firstOrNull { it.message == "Переименование" })
        }
    }
}
