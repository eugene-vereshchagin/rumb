package osmand.model.store

import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Правило совместимости формата: клиент, переписывающий файл, не теряет полей, которых не знает
 * (их записала программа новее). Незнакомое — то, чего нет в схеме класса [descriptor].
 *
 * Переносится из старой версии файла [old] в новую [new]: незнакомые поля объекта и, рекурсивно,
 * вложенных объектов (`source`, `stats`) и значений словарей с теми же ключами (`photoInfo`).
 * Знакомое поле, которого нет в новой версии, считается снятым и не возвращается. Элементы списков
 * (`log`) не сопоставить — список берётся из новой версии целиком.
 */
internal object KeepUnknown {
    fun merge(descriptor: SerialDescriptor, old: JsonElement, new: JsonElement): JsonElement {
        if (old !is JsonObject || new !is JsonObject) return new
        val d = unwrap(descriptor)
        return when (d.kind) {
            StructureKind.CLASS, StructureKind.OBJECT -> {
                val known = (0 until d.elementsCount).associateBy { d.getElementName(it) }
                val out = LinkedHashMap<String, JsonElement>()
                for ((k, v) in new) {
                    val i = known[k]
                    val o = old[k]
                    out[k] = if (i != null && o != null) merge(d.getElementDescriptor(i), o, v) else v
                }
                for ((k, v) in old) if (k !in known && k !in out) out[k] = v
                JsonObject(out)
            }
            StructureKind.MAP -> {
                val values = d.getElementDescriptor(1)
                JsonObject(new.mapValues { (k, v) -> old[k]?.let { merge(values, it, v) } ?: v })
            }
            else -> new
        }
    }

    private fun unwrap(d: SerialDescriptor): SerialDescriptor =
        if (d.kind is SerialKind.CONTEXTUAL || d.isInline) d.getElementDescriptor(0) else d
}
