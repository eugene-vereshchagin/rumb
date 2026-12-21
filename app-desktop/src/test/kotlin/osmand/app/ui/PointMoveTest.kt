package osmand.app.ui

import osmand.model.Point
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PointMoveTest {
    private val p = Point("a", 41.69, 44.80, "Родник", ele = 500.0, address = "Тбилиси")

    @Test
    fun movedTo() {
        assertNull(PointMoveState.movedTo(p, p.lat + 1e-7, p.lon))       // ~1 см — не двигали
        val near = assertNotNull(PointMoveState.movedTo(p, p.lat + 1e-4, p.lon)) // ~11 м
        assertEquals("Тбилиси", near.address); assertEquals(500.0, near.ele)
        val far = assertNotNull(PointMoveState.movedTo(p, p.lat + 0.01, p.lon))  // ~1,1 км
        assertNull(far.address); assertNull(far.ele); assertEquals("Родник", far.name)
    }

    @Test
    fun panelComesBack() {
        val s = ScreenState()
        s.pointMove.start(p, Panel.MY_PLACES); s.panel = null
        s.cancelPointMove()
        assertFalse(s.pointMove.active); assertEquals(Panel.MY_PLACES, s.panel)
        // за время переноса открыли другую панель — она и остаётся
        s.pointMove.start(p, null); s.panel = Panel.MAPS
        s.cancelPointMove()
        assertEquals(Panel.MAPS, s.panel)
    }
}
