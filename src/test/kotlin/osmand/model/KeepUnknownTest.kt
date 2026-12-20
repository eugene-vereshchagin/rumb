package osmand.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import osmand.model.store.DataStore
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Правило совместимости: переписывая файл, клиент не теряет полей, которых не знает. */
class KeepUnknownTest {
    private fun obj(f: File) = Json.parseToJsonElement(f.readText()).jsonObject

    @Test
    fun pointKeepsFieldsOfNewerClient() {
        val dir = Files.createTempDirectory("keep").toFile()
        try {
            DataStore.open(dir).use { s -> s.change("new") { put(Point(id = "p1", lat = 1.0, lon = 2.0, name = "A", description = "d")) } }
            // программа новее дописала свои поля: в точку, в source, в photoInfo и группе
            val pf = File(dir, "points/p1.json")
            pf.writeText("""
                {"id":"p1","lat":1.0,"lon":2.0,"name":"A","description":"d",
                 "rating":5,"future":{"a":[1,2]},
                 "source":{"url":"https://x","via":"телефон"},
                 "photoInfo":{"a.jpg":{"lat":1.0,"lens":"wide"},"b.jpg":{"camera":"X"}},
                 "photos":["a.jpg","b.jpg"]}
            """.trimIndent())
            File(dir, "groups").mkdirs()
            File(dir, "groups/g1.json").writeText("""{"id":"g1","name":"Еда","sort":"name"}""")
            DataStore.open(dir).use { s ->
                val p = s.point("p1")!!
                s.change("edit") {
                    // имя меняем, описание снимаем, фото b убираем
                    put(p.copy(name = "B", description = null, photos = listOf("a.jpg"), photoInfo = p.photoInfo - "b.jpg"))
                    put(s.group("g1")!!.copy(name = "Еда/Кафе"))
                }
            }
            val o = obj(pf)
            assertEquals("B", o["name"]!!.jsonPrimitive.content)
            assertNull(o["description"], "снятое знакомое поле не возвращается")
            assertEquals("5", o["rating"]!!.jsonPrimitive.content)
            assertEquals(Json.parseToJsonElement("""{"a":[1,2]}"""), o["future"])
            assertEquals("телефон", o["source"]!!.jsonObject["via"]!!.jsonPrimitive.content)
            assertEquals("https://x", o["source"]!!.jsonObject["url"]!!.jsonPrimitive.content)
            val info = o["photoInfo"] as JsonObject
            assertEquals("wide", info["a.jpg"]!!.jsonObject["lens"]!!.jsonPrimitive.content)
            assertFalse("b.jpg" in info, "убранное значение словаря не возвращается")
            val g = obj(File(dir, "groups/g1.json"))
            assertEquals("Еда/Кафе", g["name"]!!.jsonPrimitive.content)
            assertEquals("name", g["sort"]!!.jsonPrimitive.content)
            // и читается обратно как обычно
            DataStore.open(dir).use { s -> assertEquals("B", s.point("p1")!!.name) }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun newFileIsPlain() {
        val dir = Files.createTempDirectory("keep").toFile()
        try {
            DataStore.open(dir).use { s -> s.change("new") { put(Point(id = "p1", lat = 1.0, lon = 2.0, name = "A")) } }
            assertEquals(setOf("id", "lat", "lon", "name"), obj(File(dir, "points/p1.json")).keys)
        } finally {
            dir.deleteRecursively()
        }
    }
}
