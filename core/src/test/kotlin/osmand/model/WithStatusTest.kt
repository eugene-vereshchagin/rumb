package osmand.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WithStatusTest {
    private val p = Point(id = "1", lat = 0.0, lon = 0.0, name = "A")

    @Test
    fun shapeFollowsStatus() {
        val was = p.withStatus(PointStatus.VERIFIED)
        assertEquals("square", was.background)
        assertEquals("square", was.shape)
        // снять статус — снять и форму статуса: точка как была
        assertEquals(p, was.withStatus(null))
        // круг — по умолчанию, не записывается
        assertNull(p.withStatus(PointStatus.PLANNED).background)
        assertEquals("circle", p.withStatus(PointStatus.PLANNED).shape)
        assertNull(p.copy(background = "square", status = PointStatus.VERIFIED).withStatus(PointStatus.ARCHIVED).background)
        // особая форма (восьмиугольник) и своя форма остаются при любом статусе
        assertEquals("octagon", p.copy(background = "octagon").withStatus(PointStatus.VERIFIED).shape)
        assertEquals("comment", p.copy(background = "comment").withStatus(null).background)
        assertEquals("comment", p.copy(background = "comment").withStatus(PointStatus.NEEDS_SCOUTING).background)
    }
}
