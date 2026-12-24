package osmand.model

import kotlinx.serialization.Serializable
import java.util.UUID

/** Постоянный идентификатор: не зависит от имени и файла, не меняется при переименовании. */
fun newId(): String = UUID.randomUUID().toString()

/** Запись журнала точки или трека: что случилось и когда (ISO-8601, UTC). */
@Serializable
data class LogEntry(
    val time: String,
    val text: String,
    /** Ссылка на трек, если запись о нём («был рядом …»). */
    val trackId: String? = null,
)

/**
 * Точка (избранное OsmAnd). Хранится в `points/<id>.json`.
 *
 * Иконка и цвет — от группы (или свои), форма значка — от [status] (см. [PointStatus]).
 * Всё, чего модель не понимает (адреса, amenity_*, osm_tag_* …), лежит в [extensions]
 * без изменений и возвращается при выгрузке в GPX.
 */
@Serializable
data class Point(
    val id: String,
    val lat: Double,
    val lon: Double,
    val name: String,
    val groupId: String? = null,
    val ele: Double? = null,
    val description: String? = null,
    /** Время создания из GPX (`<time>`), ISO-8601. */
    val time: String? = null,
    val icon: String? = null,
    val color: String? = null,
    /** Форма значка OsmAnd: circle, square, octagon … */
    val background: String? = null,
    val status: PointStatus? = null,
    val address: String? = null,
    val tags: List<String> = emptyList(),
    /** Откуда точка: трек, ссылка Google или Яндекса, папка импорта. */
    val source: PointSource? = null,
    /** Прочие расширения OsmAnd (`osmand:<имя>` → значение) — как были. */
    val extensions: Map<String, String> = emptyMap(),
    val log: List<LogEntry> = emptyList(),
    /** Фото (до двух): имена файлов в `photos/<id точки>/` хранилища. */
    val photos: List<String> = emptyList(),
    /** Где, когда и чем снято (из EXIF): имя файла фото → сведения. */
    val photoInfo: Map<String, PhotoInfo> = emptyMap(),
    /** Удаление — пометка, а не стирание. */
    val deleted: Boolean = false,
)

/**
 * Откуда точка. Связь с треком ([trackId]) — точка из этого трека (его `<wpt>`): с треком она не
 * рисуется второй раз. [url] — место в Google или Яндекс Картах. [from] — папка источника
 * импорта, части через « › » («Яндекс › Travel: Georgia», «Трек › Рыбалка Кострома»).
 */
@Serializable
data class PointSource(
    val trackId: String? = null,
    val url: String? = null,
    val from: String? = null,
)

/** Сведения о фото из EXIF: место съёмки (для навигации), время, камера. */
@Serializable
data class PhotoInfo(
    val lat: Double? = null,
    val lon: Double? = null,
    val ele: Double? = null,
    /** Местное время съёмки, ISO без пояса. */
    val time: String? = null,
    val camera: String? = null,
)

/**
 * Группа (в интерфейсе — папка) точек (`groups/<id>.json`): у точки ровно одна, задаёт значок и
 * цвет. Вложенность — как в OsmAnd, через «/» в имени («Plans/Сванети»). Форму значка группа не
 * задаёт (её задаёт статус точки); [background] — только для выгрузки в OsmAnd.
 */
@Serializable
data class Group(
    val id: String,
    val name: String,
    val color: String? = null,
    val icon: String? = null,
    val background: String? = null,
    val pinned: Boolean = false,
    val hidden: Boolean = false,
    /** Показывать архивные точки в списке этой папки (иначе — только их число). На карту не влияет. */
    val showArchived: Boolean = false,
    val deleted: Boolean = false,
    /** Данные друга: от кого (такие точки «Был тут?» не трогает). */
    val from: String? = null,
    /** Особая папка ([FolderRole]); имя у неё любое. */
    val role: String? = null,
)

/**
 * Папка треков (`folders/<id>.json`): есть, даже если пуста. Какая папка у трека, говорит сам
 * трек ([Track.folder]) — путь тот же, что [name] («/» между уровнями). См. [TrackFolders].
 */
@Serializable
data class TrackFolder(
    val id: String,
    val name: String,
    val deleted: Boolean = false,
    /** Особая папка ([FolderRole]); имя у неё любое. */
    val role: String? = null,
)

/** Вид трека: пройденный (запись) или план. */
@Serializable
enum class TrackKind { RECORDED, PLAN }

/** Статус трека сверх вида. */
@Serializable
enum class TrackStatus {
    /** План выполнен: связан с реальным треком ([Track.doneByTrackId]). */
    PLAN_DONE,
    NEEDS_SCOUTING,
}

/** Сводка по содержимому трека — для списков и карты без чтения GPX. */
@Serializable
data class TrackStats(
    val points: Int = 0,
    val segments: Int = 0,
    val waypoints: Int = 0,
    val routePoints: Int = 0,
    val lengthMeters: Double = 0.0,
    val start: String? = null,
    val end: String? = null,
    val minLat: Double? = null,
    val minLon: Double? = null,
    val maxLat: Double? = null,
    val maxLon: Double? = null,
    /** Файл читается не до конца (битая разметка); содержимое хранится как есть. */
    val damaged: Boolean = false,
)

/**
 * Трек: `tracks/<id>.gpx` (содержимое как есть) и `tracks/<id>.json` (это).
 * У пройденных меняются только имя, папка, оформление, описание, метки и статус; у планов — и содержимое.
 */
@Serializable
data class Track(
    val id: String,
    /** Имя как в OsmAnd — имя файла без «.gpx», пробелы и всё прочее как есть. */
    val name: String,
    /** Папка, «/» между уровнями; пусто — корень. */
    val folder: String = "",
    val kind: TrackKind = TrackKind.RECORDED,
    val status: TrackStatus? = null,
    val doneByTrackId: String? = null,
    /** Цвет линии «#RRGGBB»; null — обычный цвет вида (пройденный или план). */
    val color: String? = null,
    /** Толщина линии, как в OsmAnd: `thin`, `bold`; null — обычная. */
    val width: String? = null,
    val description: String? = null,
    val tags: List<String> = emptyList(),
    /** SHA-256 содержимого GPX: узнавать тот же трек при повторном импорте. */
    val sha256: String,
    val sizeBytes: Long = 0,
    val stats: TrackStats = TrackStats(),
    val log: List<LogEntry> = emptyList(),
    val deleted: Boolean = false,
)
