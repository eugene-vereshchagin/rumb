package osmand.app

import osmand.app.location.LocationKind
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocationKindTest {
    @Test fun `gpsd на Windows не предлагается, но выбранный виден`() {
        assertFalse(LocationKind.GPSD in LocationKind.offered(LocationKind.OFF, windows = true))
        assertTrue(LocationKind.GPSD in LocationKind.offered(LocationKind.GPSD, windows = true))
        assertTrue(LocationKind.GPSD in LocationKind.offered(LocationKind.OFF, windows = false))
    }
}
