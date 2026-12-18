package osmand.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PointStatusTest {
    @Test
    fun mapsOsmandBackgroundShapes() {
        assertEquals(PointStatus.PLANNED, PointStatus.fromOsmandBackground("circle"))
        assertEquals(PointStatus.SEEN, PointStatus.fromOsmandBackground("square"))
        assertEquals(PointStatus.VERIFIED, PointStatus.fromOsmandBackground("octagon"))
        assertNull(PointStatus.fromOsmandBackground(null))
        assertNull(PointStatus.fromOsmandBackground("star"))
    }
}
