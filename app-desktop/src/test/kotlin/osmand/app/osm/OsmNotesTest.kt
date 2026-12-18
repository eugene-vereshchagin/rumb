package osmand.app.osm

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Очередь заметок OSM: хранение и отправка — на локальный поддельный сервер (не в настоящий OSM). */
class OsmNotesTest {
    @Test
    fun queueAndSend() {
        val dir = kotlin.io.path.createTempDirectory("notes").toFile()
        val f = File(dir, "osm-notes.tsv")
        val n = OsmNotes(f)
        n.add(41.7, 44.8, "Мост закрыт\tс 2026\nобъезд по \\ тропе")
        n.add(42.0, 43.5, "Родник пересох")
        val again = OsmNotes(f)
        assertEquals(2, again.notes.value.size)
        assertEquals("Мост закрыт\tс 2026\nобъезд по \\ тропе", again.notes.value[0].text)

        val bodies = ArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var next = 100
        server.createContext("/api/0.6/notes.json") { ex ->
            bodies += ex.requestBody.readBytes().decodeToString()
            val out = "{\"type\":\"Feature\",\"properties\":{\"id\":${next++},\"status\":\"open\"}}".toByteArray()
            ex.sendResponseHeaders(200, out.size.toLong()); ex.responseBody.use { it.write(out) }
        }
        server.start()
        try {
            val (sent, err) = runBlocking { again.sendPending("http://127.0.0.1:${server.address.port}") }
            assertNull(err); assertEquals(2, sent)
            assertTrue(bodies[0].startsWith("lat=41.7&lon=44.8&text="), bodies[0])
            assertEquals(listOf(100L, 101L), OsmNotes(f).notes.value.map { it.sentId })
            // повторно ничего не уходит
            assertEquals(0, runBlocking { again.sendPending("http://127.0.0.1:${server.address.port}") }.first)
        } finally { server.stop(0); dir.deleteRecursively() }
    }
}
