package osmand.app.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class WindowsDialogsTest {
    @Test
    fun `фильтр kdialog переводится в список расширений без повторов`() {
        assertEquals("gpx,plt", WindowsDialogs.extensions("*.gpx *.plt *.GPX *.PLT"))
        assertEquals("gpx", WindowsDialogs.extensions("*.gpx"))
    }
}
