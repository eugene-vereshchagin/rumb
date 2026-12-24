package osmand.model

import osmand.model.bridge.BridgeBase
import osmand.model.bridge.Fav
import osmand.model.bridge.FavoritesBridge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FavoritesBridgeTest {
    private val food = Group("g1", "Еда", color = "#ff00ff00", icon = "restaurant")
    private val groups = listOf(food)
    private val gm = groups.associateBy { it.id }
    private val p1 = Point(id = "p1", lat = 41.7, lon = 44.8, name = "Кафе", groupId = "g1", time = "2026-12-18T14:16:09Z")

    /** Применить план к «OsmAnd» (список) и вернуть новое состояние избранного. */
    private fun applyToFavs(favs: List<Fav>, plan: FavoritesBridge.Plan): List<Fav> {
        val out = favs.toMutableList<Fav?>()
        plan.osmandPut.forEach { if (it.index == null) out += it.fav else out[it.index!!] = it.fav }
        plan.osmandDelete.forEach { out[it] = null }
        return out.filterNotNull()
    }

    private fun merge(points: List<Point>, plan: FavoritesBridge.Plan): List<Point> {
        val m = LinkedHashMap(points.associateBy { it.id }); plan.storePut.forEach { m[it.id] = it }; return m.values.toList()
    }

    @Test fun firstRunPutsStoreIntoOsmAnd() {
        val plan = FavoritesBridge.plan(listOf(p1), groups, emptyList(), emptyMap())
        val f = plan.osmandPut.single().fav
        assertNull(plan.osmandPut.single().index)
        assertEquals("p1", f.rumbId); assertEquals("Еда", f.category); assertEquals("restaurant", f.icon)
        assertEquals("circle", f.background); assertNull(f.color)
        assertEquals(1797603369L, f.time)
        assertTrue(plan.storePut.isEmpty())
        // вторая сверка — ничего
        val again = FavoritesBridge.plan(listOf(p1), groups, applyToFavs(emptyList(), plan), plan.base)
        assertTrue(again.isEmpty, "$again")
    }

    @Test fun statusShapeAndArchive() {
        val v = FavoritesBridge.toFav(p1.withStatus(PointStatus.VERIFIED), gm)
        assertEquals("square", v.background)
        assertTrue(FavoritesBridge.toFav(p1.copy(status = PointStatus.ARCHIVED), gm).hidden)
        assertEquals("octagon", FavoritesBridge.toFav(p1.copy(background = "octagon"), gm).background)
    }

    private fun synced(points: List<Point>): Pair<List<Fav>, Map<String, BridgeBase>> {
        val plan = FavoritesBridge.plan(points, groups, emptyList(), emptyMap())
        return applyToFavs(emptyList(), plan) to plan.base
    }

    @Test fun editInOsmAndGoesToStore() {
        val (favs, base) = synced(listOf(p1))
        val edited = listOf(favs[0].copy(name = "Кафе у моста", background = "square", category = "Новая/Папка"))
        val plan = FavoritesBridge.plan(listOf(p1), groups, edited, base)
        val p = plan.storePut.single()
        assertEquals("Кафе у моста", p.name)
        assertEquals(PointStatus.VERIFIED, p.status); assertEquals("square", p.background)
        val g = plan.storeGroups.single(); assertEquals("Новая/Папка", g.name); assertEquals(g.id, p.groupId)
        assertTrue(plan.osmandPut.isEmpty(), "OsmAnd не переписываем: правка его же")
        val again = FavoritesBridge.plan(merge(listOf(p1), plan), groups + plan.storeGroups, edited, plan.base)
        assertTrue(again.isEmpty, "$again")
    }

    @Test fun editInStoreGoesToOsmAnd() {
        val (favs, base) = synced(listOf(p1))
        val s = p1.copy(name = "Кафе (закрыто)", tags = listOf("еда"))
        val plan = FavoritesBridge.plan(listOf(s), groups, favs, base)
        assertEquals(0, plan.osmandPut.single().index)
        assertEquals("Кафе (закрыто)", plan.osmandPut.single().fav.name)
        assertTrue(plan.storePut.isEmpty())
    }

    @Test fun bothEditedDifferentFieldsMerge_sameFieldStoreWins() {
        val (favs, base) = synced(listOf(p1))
        val s = p1.copy(name = "Имя из хранилища")
        val f = listOf(favs[0].copy(name = "Имя из OsmAnd", description = "описание из OsmAnd"))
        val plan = FavoritesBridge.plan(listOf(s), groups, f, base)
        val p = plan.storePut.single()
        assertEquals("Имя из хранилища", p.name)
        assertEquals("описание из OsmAnd", p.description)
        val put = plan.osmandPut.single().fav
        assertEquals("Имя из хранилища", put.name); assertEquals("описание из OsmAnd", put.description)
    }

    @Test fun deletions() {
        val (favs, base) = synced(listOf(p1, p1.copy(id = "p2", name = "Второе")))
        // удалили в OsmAnd p1 → в хранилище пометка deleted
        val plan = FavoritesBridge.plan(listOf(p1, p1.copy(id = "p2", name = "Второе")), groups, favs.drop(1), base)
        assertTrue(plan.storePut.single { it.id == "p1" }.deleted)
        assertEquals(1, plan.deletesInStore)
        // удалили в хранилище p2 → из OsmAnd
        val plan2 = FavoritesBridge.plan(listOf(p1, p1.copy(id = "p2", deleted = true)), groups, favs, base)
        assertEquals(listOf(1), plan2.osmandDelete)
        // удалили в OsmAnd, а в хранилище точку правили — вернуть в OsmAnd
        val plan3 = FavoritesBridge.plan(listOf(p1.copy(name = "Правка"), p1.copy(id = "p2", name = "Второе")), groups, favs.drop(1), base)
        assertTrue(plan3.storePut.isEmpty()); assertEquals("Правка", plan3.osmandPut.single().fav.name)
    }

    @Test fun newInOsmAndGetsId() {
        val plan = FavoritesBridge.plan(emptyList(), groups, listOf(Fav(lat = 1.0, lon = 2.0, name = "Новая", category = "Еда", time = 1797603369L, background = "square")), emptyMap())
        val p = plan.storePut.single()
        assertEquals("g1", p.groupId); assertEquals(PointStatus.VERIFIED, p.status); assertEquals("2026-12-18T14:16:09Z", p.time)
        assertEquals(p.id, plan.osmandPut.single().fav.rumbId); assertEquals(0, plan.osmandPut.single().index)
        val again = FavoritesBridge.plan(listOf(p), groups, listOf(plan.osmandPut.single().fav), plan.base)
        assertTrue(again.isEmpty, "$again")
    }

    @Test fun lossyOsmAndDoesNotOverwriteStore() {
        // OsmAnd не знает значка и сохраняет без него: правка имени в OsmAnd не должна стереть значок в хранилище
        val s = p1.copy(icon = "unknown_icon")
        val plan = FavoritesBridge.plan(listOf(s), groups, emptyList(), emptyMap())
        val stored = applyToFavs(emptyList(), plan).map { it.copy(icon = null) }
        val base = FavoritesBridge.rebase(plan.base, stored)
        val plan2 = FavoritesBridge.plan(listOf(s), groups, stored.map { it.copy(name = "Новое имя") }, base)
        val p = plan2.storePut.single()
        assertEquals("Новое имя", p.name); assertEquals("unknown_icon", p.icon)
    }

    @Test fun tooManyDeletesAndRounding() {
        val pts = (1..25).map { p1.copy(id = "p$it") }
        val (favs, base) = synced(pts)
        assertTrue(FavoritesBridge.plan(pts, groups, emptyList(), base).tooManyDeletes)
        // удалено в хранилище (на другом устройстве) — применяется без вопроса, сколько бы ни было
        val gone = FavoritesBridge.plan(pts.map { it.copy(deleted = true) }, groups, favs, base)
        assertFalse(gone.tooManyDeletes); assertEquals(25, gone.osmandDelete.size); assertTrue(gone.storePut.isEmpty())
        // GPX OsmAnd округляет координаты — это не правка
        val rounded = favs.map { it.copy(lat = it.lat + 1e-9) }
        assertTrue(FavoritesBridge.plan(pts, groups, rounded, base).isEmpty)
        assertFalse(FavoritesBridge.plan(pts, groups, favs, base).tooManyDeletes)
    }

    /** Перенос не убрал копию из старой папки: остаётся копия из папки хранилища, порядок не важен. */
    @Test fun duplicateFromOldFolder() {
        val (favs, base) = synced(listOf(p1))
        val stale = favs.single().copy(category = "Старая папка")
        for (l in listOf(listOf(stale, favs.single()), listOf(favs.single(), stale))) for (trust in listOf(true, false)) {
            val plan = FavoritesBridge.plan(listOf(p1), groups, l, base, trustOsmAnd = trust)
            assertEquals(listOf(l.indexOf(stale)), plan.osmandDelete)
            assertTrue(plan.storePut.isEmpty() && plan.osmandPut.isEmpty())
        }
    }

    @Test fun colors() {
        assertEquals(0xFF00FF00.toInt(), FavoritesBridge.parseColor("#00ff00"))
        assertEquals(0x8000FF00.toInt(), FavoritesBridge.parseColor("#8000ff00"))
        assertEquals("#8000ff00", FavoritesBridge.formatColor(0x8000FF00.toInt()))
    }

    @Test fun notAcceptedByOsmAndIsNotDeletedFromStore() {
        // OsmAnd не принял точку (например, имя совпало) — в базе её нет, в хранилище она жива
        val plan = FavoritesBridge.plan(listOf(p1), groups, emptyList(), emptyMap())
        val base = FavoritesBridge.rebase(plan.base, emptyList())
        assertTrue(base.isEmpty())
        val again = FavoritesBridge.plan(listOf(p1), groups, emptyList(), base)
        assertTrue(again.storePut.isEmpty()); assertEquals(1, again.osmandPut.size)
    }

    @Test fun osmandAltitudeDoesNotGoToStore() {
        val (favs, base) = synced(listOf(p1))
        val plan = FavoritesBridge.plan(listOf(p1), groups, favs.map { it.copy(ele = 512.0) }, base)
        assertTrue(plan.storePut.isEmpty() && plan.osmandPut.isEmpty())
    }

    @Test fun afterLoadOsmAndNormalizationIsAbsorbed() {
        // после перезапуска OsmAnd показал свой значок вместо незнакомого — это не правка
        val s = p1.copy(icon = "location")
        val (favs, base) = synced(listOf(s))
        val loaded = favs.map { it.copy(icon = "suburb") }
        val plan = FavoritesBridge.plan(listOf(s), groups, loaded, base, trustOsmAnd = false)
        assertTrue(plan.storePut.isEmpty() && plan.osmandPut.isEmpty())
        assertEquals("suburb", plan.base["p1"]!!.osmand.icon)
        // дальше правка в OsmAnd другого поля — переходит, значок в хранилище не трогается
        val plan2 = FavoritesBridge.plan(listOf(s), groups, loaded.map { it.copy(name = "Новое") }, plan.base)
        assertEquals("Новое", plan2.storePut.single().name); assertEquals("location", plan2.storePut.single().icon)
        // а правка хранилища после загрузки идёт в OsmAnd как обычно
        val plan3 = FavoritesBridge.plan(listOf(s.copy(name = "Из хранилища")), groups, loaded, base, trustOsmAnd = false)
        assertEquals("Из хранилища", plan3.osmandPut.single().fav.name)
    }

    /** В «Игнор» — из OsmAnd уходит, в хранилище цела; обратно — появляется снова. */
    @Test fun ignoredFolderLeavesOsmAndButStaysInStore() {
        val first = FavoritesBridge.plan(listOf(p1), groups, emptyList(), emptyMap())
        val favs = applyToFavs(emptyList(), first)
        val ign = listOf(food.copy(name = "Чулан/Еда"), Group("x", "Чулан", role = FolderRole.IGNORED))
        val out = FavoritesBridge.plan(listOf(p1), ign, favs, first.base)
        assertEquals(1, out.osmandDelete.size); assertTrue(out.storePut.isEmpty()); assertTrue(out.base.isEmpty())
        val gone = applyToFavs(favs, out)
        // дальше тихо — и с новой базой, и со старой (сбой между записью в OsmAnd и базой)
        for (b in listOf(out.base, first.base)) {
            val again = FavoritesBridge.plan(listOf(p1), ign, gone, b)
            assertTrue(again.isEmpty, "$again"); assertEquals(0, again.deletesInStore)
        }
        val back = FavoritesBridge.plan(listOf(p1), groups, gone, out.base)
        assertEquals("Еда", back.osmandPut.single().fav.category); assertTrue(back.storePut.isEmpty())
    }

    /** Полторы тысячи точек уходят в «Игнор» без вопроса: это не удаление. */
    @Test fun ignoringManyIsNotHeld() {
        val many = (1..1500).map { p1.copy(id = "m$it", name = "Т$it") }
        val first = FavoritesBridge.plan(many, groups, emptyList(), emptyMap())
        val out = FavoritesBridge.plan(many, listOf(food.copy(name = "Чулан", role = FolderRole.IGNORED)), applyToFavs(emptyList(), first), first.base)
        assertEquals(1500, out.osmandDelete.size); assertFalse(out.tooManyDeletes); assertTrue(out.storePut.isEmpty())
    }

    @Test fun ignoredNames() {
        val r = Roots(listOf(Group("x", "Чулан", role = FolderRole.IGNORED), Group("i", "Игнор"))).ignoredGroups
        assertTrue(r.has("Чулан")); assertTrue(r.has("Чулан/Импорт/Чужое"))
        for (n in listOf("", null, "Чуланчик", "Планы/Чулан", "Игнор")) assertFalse(r.has(n), "$n")   // имя ничего не значит
        assertEquals("Чулан/Импорт", r.put("Импорт")); assertEquals("Импорт", r.back(r.put("Импорт")))
        assertEquals("Игнор", Roots(emptyList()).ignoredGroups.main)
    }
}
