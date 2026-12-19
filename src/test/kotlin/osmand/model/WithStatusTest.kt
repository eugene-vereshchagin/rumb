package osmand.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WithStatusTest {
    private val p = Point(id = "1", lat = 0.0, lon = 0.0, name = "A")

    @Test
    fun shapeFollowsStatus() {
        val seen = p.withStatus(PointStatus.SEEN)
        assertEquals("square", seen.background)
        // снять статус — снять и форму статуса: точка как была
        assertEquals(p, seen.withStatus(null))
        assertNull(p.copy(background = "octagon", status = PointStatus.VERIFIED).withStatus(PointStatus.ARCHIVED).background)
        // своя форма, не означающая статус, остаётся
        assertEquals("comment", p.copy(background = "comment").withStatus(null).background)
        assertEquals("comment", p.copy(background = "comment").withStatus(PointStatus.NEEDS_SCOUTING).background)
    }
}
