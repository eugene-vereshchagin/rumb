package osmand.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

/**
 * Статус точки. Форма значка OsmAnd (поле `background`) показывает его (решение 20.12.2026):
 * круг — всё по умолчанию (в том числе «планировал»), квадрат — был, проверено.
 * Восьмиугольник статусом не занят: это форма «для особых случаев», её ставят руками.
 * «Архив» и «надо доразведать» в OsmAnd формой не выражаются.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
enum class PointStatus(val osmandBackground: String?) {
    PLANNED("circle"),

    /** Был, проверено. Прежнее «заметил» (`SEEN`) читается как это же. */
    @JsonNames("SEEN")
    VERIFIED("square"),
    NEEDS_SCOUTING(null),
    ARCHIVED(null);

    companion object {
        /** Особая форма: не означает статуса, автоматика её не ставит и не снимает. */
        const val SPECIAL_BACKGROUND = "octagon"

        fun fromOsmandBackground(background: String?): PointStatus? =
            entries.firstOrNull { it.osmandBackground != null && it.osmandBackground == background }
    }
}

/**
 * Точка с новым статусом: форма значка — по статусу; у статуса без формы (и без статуса) форма,
 * означавшая другой статус, снимается — иначе значок врал бы о статусе. Круг — форма по
 * умолчанию, его не записываем. Особая форма (восьмиугольник) остаётся.
 */
fun Point.withStatus(st: PointStatus?): Point {
    val own = background.takeUnless { PointStatus.fromOsmandBackground(it) != null }
    val bg = if (own == PointStatus.SPECIAL_BACKGROUND) own
    else st?.osmandBackground?.takeUnless { it == "circle" } ?: own
    return copy(status = st, background = bg)
}

/** Форма значка точки для показа и выгрузки: своя, иначе по статусу, иначе круг. Группа форму не задаёт. */
val Point.shape: String get() = background ?: status?.osmandBackground ?: "circle"
