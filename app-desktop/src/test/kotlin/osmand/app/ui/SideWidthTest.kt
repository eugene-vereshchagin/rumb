package osmand.app.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class SideWidthTest {
    @Test fun oneWidthAndRoomForMap() {
        assertEquals(867f, sideWidth(867f, 1592f, both = false))
        assertEquals(616f, sideWidth(867f, 1592f, both = true))   // меню и панель рядом: карте 360
        assertEquals(420f, sideWidth(420f, 1592f, both = true))
        assertEquals(280f, sideWidth(420f, 800f, both = true))
    }
}
