package osmand.app.ui

import osmand.app.places.PlacesData
import osmand.model.Group
import osmand.model.Point
import osmand.model.PointStatus
import kotlin.test.Test
import kotlin.test.assertEquals

/** «Показывать архивные точки в этой папке»: чего нет в списках. */
class ArchivedAwayTest {
    private fun p(id: String, group: String?, st: PointStatus?) = Point(id = id, lat = 1.0, lon = 2.0, name = id, groupId = group, status = st)

    @Test
    fun hiddenUnlessFolderShowsThem() {
        val pts = listOf(p("a1", "a", PointStatus.ARCHIVED), p("a2", "a", PointStatus.PLANNED), p("b1", "b", PointStatus.ARCHIVED),
            p("none", null, PointStatus.ARCHIVED), p("sh", "s~friend~g", PointStatus.ARCHIVED))
        val data = PlacesData(pts, listOf(Group("a", "А"), Group("b", "Б", showArchived = true), Group("s~friend~g", "Друг/В")))
        assertEquals(setOf("a1"), archivedAway(pts, data, null))
        assertEquals(setOf("a1"), archivedAway(pts, data, PointStatus.PLANNED))
        assertEquals(emptySet(), archivedAway(pts, data, PointStatus.ARCHIVED))
    }
}
