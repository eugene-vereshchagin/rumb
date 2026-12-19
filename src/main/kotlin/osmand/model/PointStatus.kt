package osmand.model

import kotlinx.serialization.Serializable

/**
 * Статус точки. Автор кодирует его формой значка OsmAnd (поле `background`):
 * circle — планировал, square — заметил, octagon — проверенное место.
 * «Архив» и «надо доразведать» в OsmAnd формой не выражаются.
 */
@Serializable
enum class PointStatus(val osmandBackground: String?) {
    PLANNED("circle"),
    SEEN("square"),
    VERIFIED("octagon"),
    NEEDS_SCOUTING(null),
    ARCHIVED(null);

    companion object {
        fun fromOsmandBackground(background: String?): PointStatus? =
            entries.firstOrNull { it.osmandBackground != null && it.osmandBackground == background }
    }
}

/**
 * Точка с новым статусом: форма значка — по статусу; у статуса без формы (и без статуса) форма,
 * означавшая другой статус, снимается — иначе значок врал бы о статусе.
 */
fun Point.withStatus(st: PointStatus?): Point =
    copy(status = st, background = st?.osmandBackground ?: background.takeUnless { PointStatus.fromOsmandBackground(it) != null })
