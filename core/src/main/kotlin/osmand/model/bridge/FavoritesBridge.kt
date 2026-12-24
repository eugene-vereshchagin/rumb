package osmand.model.bridge

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import osmand.model.Group
import osmand.model.Roots
import osmand.model.Point
import osmand.model.PointStatus
import osmand.model.newId
import osmand.model.store.DataStore
import osmand.model.withStatus
import java.io.File
import java.time.Instant
import java.util.Locale

/**
 * Точка так, как её видит избранное OsmAnd (поля `FavouritePoint`). Сравнение — после
 * нормализации: координаты до 1e-7°, высота до 0,1 м, время — секунды.
 */
@Serializable
data class Fav(
    val rumbId: String? = null,
    val lat: Double,
    val lon: Double,
    val name: String,
    /** Категория (группа) OsmAnd, вложенные — через «/»; "" — без группы. */
    val category: String = "",
    val description: String? = null,
    val address: String? = null,
    val icon: String? = null,
    /** Цвет точки ARGB; null — цвет группы. */
    val color: Int? = null,
    val background: String? = null,
    val hidden: Boolean = false,
    val ele: Double? = null,
    /** Время, секунды от эпохи. */
    val time: Long? = null,
) {
    /** Нормализованная копия: её и сравниваем. */
    fun norm(): Fav = copy(
        lat = r(lat, 1e7), lon = r(lon, 1e7), ele = ele?.takeIf { !it.isNaN() }?.let { r(it, 10.0) },
        description = description?.takeIf { it.isNotEmpty() }, address = address?.takeIf { it.isNotEmpty() },
        icon = icon?.takeIf { it.isNotEmpty() }, color = color?.takeIf { it != 0 },
    )

    private fun r(v: Double, k: Double) = Math.round(v * k) / k
}

/** Состояние после прошлой сверки: как точка выглядела со стороны хранилища и со стороны OsmAnd. */
@Serializable
data class BridgeBase(val store: Fav, val osmand: Fav)

/**
 * Сверка избранного OsmAnd с хранилищем — трёхсторонняя, по полям, относительно прошлой сверки
 * ([BridgeBase]): поле, изменённое только в OsmAnd, переходит в хранилище; изменённое в
 * хранилище — в OsmAnd; изменённое с обеих сторон — побеждает хранилище.
 *
 * Сама сверка ничего не меняет, а возвращает [Plan]: применяет его приложение (OsmAnd — через
 * свои механизмы, хранилище — одним коммитом), а потом записывает новую базу. Точек папки
 * «Игнор» ([Roots]) в OsmAnd нет.
 */
object FavoritesBridge {
    /**
     * Больше стольких точек пропало из OsmAnd за раз — не удалять их из хранилища (и со всех устройств),
     * спросить: возможно, испортился файл избранного. Удаления из хранилища применяются без вопроса.
     */
    const val MAX_DELETES = 20

    /** Изменение точки OsmAnd: [index] — номер в списке, переданном в [plan]; null — новая. */
    data class ToOsmAnd(val index: Int?, val fav: Fav)

    data class Plan(
        /** Записать (добавить или переписать) в OsmAnd. */
        val osmandPut: List<ToOsmAnd>,
        /** Удалить из OsmAnd: номера в списке. */
        val osmandDelete: List<Int>,
        /** Записать в хранилище (новые и изменённые; удалённые — с пометкой `deleted`). */
        val storePut: List<Point>,
        /** Новые группы хранилища (новая категория в OsmAnd). */
        val storeGroups: List<Group>,
        /**
         * База по id после применения. Для записей в OsmAnd в ней стоит то, что туда пишем; если
         * OsmAnd хранит иначе (незнакомый значок), это всплывёт как правка с его стороны только в
         * полях, которые он сам поменял, — потому база OsmAnd обновляется прочитанным после записи
         * ([rebase]).
         */
        val base: Map<String, BridgeBase>,
        /** Сколько точек удалено бы с каждой стороны. */
        val deletesInOsmAnd: Int,
        val deletesInStore: Int,
    ) {
        val tooManyDeletes get() = deletesInStore > MAX_DELETES
        val isEmpty get() = osmandPut.isEmpty() && osmandDelete.isEmpty() && storePut.isEmpty()
    }

    /** Как точка хранилища выглядит в OsmAnd. Значок — свой, иначе группы (как при выгрузке в GPX). */
    fun toFav(p: Point, groups: Map<String, Group>): Fav {
        val g = p.groupId?.let { groups[it] }?.takeIf { !it.deleted }
        return Fav(
            rumbId = p.id, lat = p.lat, lon = p.lon, name = p.name, category = g?.name.orEmpty(),
            description = p.description, address = p.address, icon = p.icon ?: g?.icon,
            color = p.color?.let(::parseColor), background = shapeOf(p),
            hidden = p.status == PointStatus.ARCHIVED, ele = p.ele, time = p.time?.let(::parseTime),
        ).norm()
    }

    /** Форма значка: своя, иначе по статусу, иначе круг — пишется у каждой точки. */
    private fun shapeOf(p: Point) = p.background ?: p.status?.osmandBackground ?: "circle"

    /**
     * [trustOsmAnd] = false — сверка сразу после загрузки избранного: OsmAnd при чтении своих GPX
     * меняет кое-что сам (незнакомый значок заменяет своим), а человек между запусками избранное
     * не правит. Тогда расхождения полей со стороны OsmAnd в хранилище не идут, а запоминаются как
     * его вид точки; правки хранилища и новые точки OsmAnd обрабатываются как обычно.
     */
    fun plan(points: Collection<Point>, groups: Collection<Group>, favs: List<Fav>, base: Map<String, BridgeBase>, trustOsmAnd: Boolean = true): Plan {
        val groupById = groups.associateBy { it.id }
        val groupByName = HashMap<String, Group>().apply { groups.filter { !it.deleted }.forEach { putIfAbsent(it.name, it) } }
        val newGroups = ArrayList<Group>()
        fun groupIdFor(category: String): String? {
            if (category.isEmpty()) return null
            groupByName[category]?.let { return it.id }
            return Group(newId(), category).also { groupByName[category] = it; newGroups += it }.id
        }

        val pointById = points.associateBy { it.id }
        val favById = HashMap<String, Int>()
        val dupFavs = ArrayList<Int>()
        favs.forEachIndexed { i, f ->
            val id = f.rumbId ?: return@forEachIndexed
            val was = favById.putIfAbsent(id, i) ?: return@forEachIndexed
            // точка записана дважды — оставить копию из той папки, где она лежит в хранилище
            val folder = pointById[id]?.let { toFav(it, groupById).category }
            if (favs[was].category != folder && f.category == folder) { favById[id] = i; dupFavs += was } else dupFavs += i
        }

        val roots = Roots(groupById.values)
        val put = ArrayList<ToOsmAnd>(); val del = ArrayList<Int>(dupFavs); val store = ArrayList<Point>()
        val newBase = HashMap<String, BridgeBase>()
        var delOsm = dupFavs.size; var delStore = 0

        val ids = LinkedHashSet<String>().apply { addAll(pointById.keys); addAll(favById.keys); addAll(base.keys) }
        for (id in ids) {
            // папки «Игнор» в OsmAnd нет: точка оттуда уходит без удаления в хранилище, а вернётся как новая
            val s = pointById[id]?.takeIf { !it.deleted && !roots.ignored(it) }
            val fi = favById[id]
            val f = fi?.let { favs[it].norm() }
            val b = base[id]
            when {
                s == null && f == null -> {}
                s != null && f == null -> {
                    val sv = toFav(s, groupById)
                    if (b != null && sv == b.store) {
                        // удалена в OsmAnd, в хранилище с прошлой сверки не менялась — удалить и там
                        store += s.copy(deleted = true); delStore++
                    } else {
                        put += ToOsmAnd(null, sv); newBase[id] = BridgeBase(sv, sv)
                    }
                }
                s == null && f != null -> {
                    val existed = pointById[id]
                    if (b != null || existed != null) {
                        del += fi!!; delOsm++  // удалена в хранилище
                    } else {
                        // точка с нашим id, которой в хранилище нет (хранилище подменили) — новая
                        val p = newPoint(f, id, ::groupIdFor)
                        store += p; newBase[id] = BridgeBase(toFav(p, groupById + newGroups.associateBy { it.id }), f)
                    }
                }
                else -> {
                    val s = s!!; val f = f!!
                    val sv = toFav(s, groupById)
                    if (b == null) {
                        // базы нет (первая сверка): правда — хранилище
                        if (sv != f) put += ToOsmAnd(fi, sv)
                        newBase[id] = BridgeBase(sv, sv)
                    } else {
                        var s2: Point = s
                        var storeChanged = false
                        for (fld in FIELDS) {
                            val fc = trustOsmAnd && fld.get(f) != fld.get(b.osmand)
                            val sc = fld.get(sv) != fld.get(b.store)
                            if (sc) storeChanged = true
                            if (fc && !sc) s2 = fld.apply(s2, f, ::groupIdFor)
                        }
                        val sv2 = if (s2 != s) toFav(s2, groupById + newGroups.associateBy { it.id }) else sv
                        if (s2 != s) store += s2
                        if (storeChanged && sv2 != f) { put += ToOsmAnd(fi, sv2); newBase[id] = BridgeBase(sv2, sv2) }
                        else newBase[id] = BridgeBase(sv2, f)
                    }
                }
            }
        }

        // новые точки OsmAnd (без нашего id)
        favs.forEachIndexed { i, raw ->
            if (raw.rumbId != null) return@forEachIndexed
            val f = raw.norm()
            val p = newPoint(f, newId(), ::groupIdFor)
            store += p
            val withId = f.copy(rumbId = p.id)
            put += ToOsmAnd(i, withId)
            newBase[p.id] = BridgeBase(toFav(p, groupById + newGroups.associateBy { it.id }), withId)
        }
        return Plan(put, del, store, newGroups, newBase, delOsm, delStore)
    }

    /**
     * База после записи: сторона OsmAnd — как он сохранил на деле (мог не всё как есть). Точек,
     * которых в OsmAnd нет (не принял), в базе нет: иначе следующая сверка сочла бы их удалёнными
     * в OsmAnd и пометила удалёнными в хранилище.
     */
    fun rebase(base: Map<String, BridgeBase>, readBack: List<Fav>): Map<String, BridgeBase> {
        val byId = readBack.mapNotNull { f -> f.rumbId?.let { it to f.norm() } }.toMap()
        return base.mapNotNull { (id, b) -> byId[id]?.let { id to b.copy(osmand = it) } }.toMap()
    }

    private val BASE = MapSerializer(String.serializer(), BridgeBase.serializer())

    /** База прошлой сверки из файла (он лежит у приложения, не в хранилище); нет или битый — пусто. */
    fun loadBase(file: File): Map<String, BridgeBase> =
        if (!file.isFile) emptyMap() else runCatching { DataStore.json.decodeFromString(BASE, file.readText()) }.getOrDefault(emptyMap())

    fun saveBase(file: File, base: Map<String, BridgeBase>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(DataStore.json.encodeToString(BASE, base))
        if (!tmp.renameTo(file)) { tmp.copyTo(file, true); tmp.delete() }
    }

    private fun newPoint(f: Fav, id: String, groupIdFor: (String) -> String?): Point {
        val bg = f.background?.takeUnless { it == "circle" }
        return Point(
            id = id, lat = f.lat, lon = f.lon, name = f.name, groupId = groupIdFor(f.category),
            ele = f.ele, description = f.description, time = f.time?.let { Instant.ofEpochSecond(it).toString() },
            icon = f.icon, color = f.color?.let(::formatColor), background = bg, address = f.address,
        ).withStatus(PointStatus.fromOsmandBackground(f.background))
    }

    /** Поле избранного: как прочитать и как перенести правку OsmAnd в точку хранилища. */
    private class Field(val get: (Fav) -> Any?, val apply: (Point, Fav, (String) -> String?) -> Point)

    private val FIELDS = listOf(
        Field({ it.lat }) { p, f, _ -> p.copy(lat = f.lat) },
        Field({ it.lon }) { p, f, _ -> p.copy(lon = f.lon) },
        Field({ it.name }) { p, f, _ -> p.copy(name = f.name) },
        Field({ it.category }) { p, f, g -> p.copy(groupId = g(f.category)) },
        Field({ it.description }) { p, f, _ -> p.copy(description = f.description) },
        Field({ it.address }) { p, f, _ -> p.copy(address = f.address) },
        Field({ it.icon }) { p, f, _ -> p.copy(icon = f.icon) },
        Field({ it.color }) { p, f, _ -> p.copy(color = f.color?.let(::formatColor)) },
        Field({ it.background }) { p, f, _ -> withBackground(p, f.background) },
        // Только из хранилища в OsmAnd:
        // hidden — статус «архив»: скрытие точки в OsmAnd статус не меняет;
        // ele и time — OsmAnd ставит их сам (высоту досчитывает по картам), человек их там не правит.
    )

    /** Форму поменяли в OsmAnd: квадрат — «был», круг — снять «был», восьмиугольник — особая. */
    private fun withBackground(p: Point, bg: String?): Point {
        val st = PointStatus.fromOsmandBackground(bg)
        return when {
            st == PointStatus.VERIFIED -> p.copy(background = null).withStatus(PointStatus.VERIFIED)
            bg == PointStatus.SPECIAL_BACKGROUND -> p.copy(background = bg)
            bg == null || bg == "circle" -> {
                val q = if (p.background == PointStatus.SPECIAL_BACKGROUND) p.copy(background = null) else p
                if (q.status == PointStatus.VERIFIED) q.withStatus(null) else q
            }
            else -> p.copy(background = bg)  // другие формы OsmAnd — как есть
        }
    }

    /** «#AARRGGBB» или «#RRGGBB» → ARGB. */
    fun parseColor(s: String): Int? {
        val h = s.trim().removePrefix("#")
        val v = h.toLongOrNull(16) ?: return null
        return when (h.length) { 6 -> (0xFF000000 or v).toInt(); 8 -> v.toInt(); else -> null }
    }

    fun formatColor(c: Int): String = "#%08x".format(Locale.ROOT, c)

    private fun parseTime(s: String): Long? = runCatching { Instant.parse(s).epochSecond }.getOrNull()
}
