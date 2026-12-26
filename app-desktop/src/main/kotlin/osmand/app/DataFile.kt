package osmand.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Данные приложения — resources/data/`*.json`: списки слоёв, мест и прочее, что меняется без правки кода. */
object DataFile {
    fun read(name: String): JsonObject =
        DataFile::class.java.getResourceAsStream("/data/$name")!!.use { Json.parseToJsonElement(String(it.readBytes(), Charsets.UTF_8)) as JsonObject }
}

internal fun JsonObject.text(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.int(k: String): Int? = text(k)?.toInt()
internal fun JsonObject.flag(k: String): Boolean = text(k).toBoolean()
internal fun JsonObject.list(k: String): List<JsonObject> = (this[k] as? JsonArray).orEmpty().map { it as JsonObject }
internal fun JsonObject.texts(k: String): List<String> = (this[k] as? JsonArray).orEmpty().map { (it as JsonPrimitive).content }
