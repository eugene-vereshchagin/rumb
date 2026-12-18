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
