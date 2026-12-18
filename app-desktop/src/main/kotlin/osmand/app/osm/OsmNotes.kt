package osmand.app.osm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** Заметка для OpenStreetMap: где, текст, когда записана; [sentId] — номер заметки в OSM после отправки. */
data class OsmNote(val id: String, val lat: Double, val lon: Double, val text: String, val created: Long, val sentId: Long? = null)

/**
 * Заметки OSM без сети: копятся в файле `<data>/osm-notes.tsv` и уходят в OSM только по кнопке
 * «Отправить» (анонимно, через API заметок). Отправленные остаются в списке со ссылкой.
 */
class OsmNotes(private val file: File) {
    private val _notes = MutableStateFlow(load())
    val notes: StateFlow<List<OsmNote>> = _notes

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")
    private fun unesc(s: String): String {
        val b = StringBuilder(); var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) { b.append(when (s[i + 1]) { 'n' -> '\n'; 't' -> '\t'; else -> s[i + 1] }); i += 2 } else { b.append(c); i++ }
        }
        return b.toString()
    }

    private fun load(): List<OsmNote> = if (!file.isFile) emptyList() else file.readLines().mapNotNull { l ->
        val v = l.split('\t'); if (v.size < 6) null else runCatching {
            OsmNote(v[0], v[1].toDouble(), v[2].toDouble(), unesc(v[5]), v[3].toLong(), v[4].toLongOrNull())
        }.getOrNull()
    }

    private fun save(list: List<OsmNote>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(list.joinToString("") { "${it.id}\t${it.lat}\t${it.lon}\t${it.created}\t${it.sentId ?: ""}\t${esc(it.text)}\n" })
        tmp.renameTo(file)
        _notes.value = list
    }

    @Synchronized fun add(lat: Double, lon: Double, text: String) =
        save(_notes.value + OsmNote(osmand.model.newId(), lat, lon, text.trim(), System.currentTimeMillis()))

    @Synchronized fun remove(id: String) = save(_notes.value.filter { it.id != id })

    @Synchronized fun edit(id: String, text: String) = save(_notes.value.map { if (it.id == id) it.copy(text = text.trim()) else it })

    /**
     * Отправить неотправленные заметки в OSM (POST /api/0.6/notes, без входа). Возвращает
     * (отправлено, ошибка или null). Вызывать только по явному действию пользователя.
     */
    suspend fun sendPending(api: String = API): Pair<Int, String?> = withContext(Dispatchers.IO) {
        var sent = 0
        for (n in _notes.value.filter { it.sentId == null }) {
            val body = "lat=${n.lat}&lon=${n.lon}&text=" + URLEncoder.encode(n.text + "\n\n#Rumb", "UTF-8")
            val r = runCatching {
                http.send(HttpRequest.newBuilder(URI("$api/api/0.6/notes.json")).timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/x-www-form-urlencoded").header("User-Agent", "Rumb/0.1 (desktop map app)")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString())
            }.getOrElse { return@withContext sent to (it.message ?: it.toString()) }
            if (r.statusCode() != 200) return@withContext sent to "HTTP ${r.statusCode()}: ${r.body().take(200)}"
            val noteId = Regex("\"id\"\\s*:\\s*(\\d+)").find(r.body())?.groupValues?.get(1)?.toLongOrNull() ?: -1L
            synchronized(this@OsmNotes) { save(_notes.value.map { if (it.id == n.id) it.copy(sentId = noteId) else it }) }
            sent++
        }
        sent to null
    }

    companion object {
        const val API = "https://api.openstreetmap.org"
        private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()

        fun noteUrl(id: Long) = "https://www.openstreetmap.org/note/$id"
        fun mapUrl(lat: Double, lon: Double) = "https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=19/$lat/$lon"
        fun editUrl(lat: Double, lon: Double) = "https://www.openstreetmap.org/edit?editor=id#map=20/$lat/$lon"
    }
}
