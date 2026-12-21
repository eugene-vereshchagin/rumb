package osmand.model.settings

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Настройки устройства в хранилище — `settings/<устройство>/`: то, что OsmAnd пишет в `.osf`
 * (zip из `items.json` и файлов по пунктам), распакованным, JSON — с отступами и ключами по
 * алфавиту (видно, что поменялось). Пароли, токены, логины и id устройства в git не кладём
 * (README): такие ключи вырезаются на любой глубине — при восстановлении они просто остаются,
 * какими были на устройстве.
 */
object SettingsFolder {
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

    /** Слова ключа, которые всегда значат секрет. */
    private val SECRET_PARTS = setOf("password", "passwd", "pwd", "token", "tokens", "secret", "oauth", "auth", "cookie",
        "session", "email", "login", "username", "userkey", "apikey")
    /** Целые разделы учётных записей (облако OsmAnd, покупки). */
    private val SECRET_PREFIXES = listOf("backup_", "billing_")
    /** Личные id и имена: OSM, устройство, Mapillary. */
    private val SECRET_KEYS = setOf("user_name", "user_display_name", "user_osm_bug_name", "user_profile_name", "user_id",
        "user_android_id", "user_android_id_expired_time", "mapillary_filter_user_key", "mapillary_filter_username")

    /** Ключ настроек — секрет (пароль, токен, логин, личный id)? */
    fun isSecretKey(key: String): Boolean {
        val k = key.lowercase()
        if (k in SECRET_KEYS || SECRET_PREFIXES.any { k.startsWith(it) }) return true
        if ("device_id" in k || "android_id" in k) return true
        val parts = key.split('_', '-', '.', ' ').flatMap { it.split(Regex("(?<=[a-z])(?=[A-Z])")) }.map { it.lowercase() }
        return parts.any { it in SECRET_PARTS }
    }

    /** JSON без секретов: ключи по алфавиту на всех уровнях. */
    fun clean(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.filterKeys { !isSecretKey(it) }.toSortedMap().mapValues { clean(it.value) })
        is JsonArray -> JsonArray(e.map { clean(it) })
        else -> e
    }

    /**
     * Содержимое `.osf` → файлы папки (путь → байты). JSON — без секретов и с отступами;
     * остальное (стили, маршрутизация…) — как есть.
     */
    fun fromOsf(input: InputStream): Map<String, ByteArray> {
        val out = sortedMapOf<String, ByteArray>()
        ZipInputStream(input).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory) continue
                val name = e.name.replace('\\', '/').trimStart('/')
                require(name.split('/').none { it == ".." || it.isEmpty() }) { "непонятное имя в архиве настроек: ${e.name}" }
                val bytes = z.readBytes()
                out[name] = if (name.endsWith(".json", ignoreCase = true)) {
                    runCatching { (pretty.encodeToString(JsonElement.serializer(), clean(Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)))) + "\n").toByteArray() }
                        .getOrDefault(bytes)
                } else bytes
            }
        }
        return out
    }

    /** Файлы папки → `.osf` для импорта средствами OsmAnd. */
    fun toOsf(files: Map<String, ByteArray>, out: OutputStream) {
        ZipOutputStream(out).use { z ->
            // items.json — первым, как у OsmAnd
            for ((name, bytes) in files.entries.sortedBy { if (it.key == "items.json") "" else it.key }) {
                z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry()
            }
        }
    }

    fun toOsf(files: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { toOsf(files, it) }.toByteArray()

    /** Имя устройства для папки: «Redmi Note 12» → «redmi-note-12». */
    fun deviceSlug(name: String): String =
        name.trim().lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').ifEmpty { "устройство" }
}
