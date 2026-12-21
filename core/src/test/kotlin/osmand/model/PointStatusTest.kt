package osmand.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PointStatusTest {
    @Test
    fun mapsOsmandBackgroundShapes() {
        assertEquals(PointStatus.PLANNED, PointStatus.fromOsmandBackground("circle"))
        assertEquals(PointStatus.VERIFIED, PointStatus.fromOsmandBackground("square"))
        // восьмиугольник — особая форма, не статус
        assertNull(PointStatus.fromOsmandBackground("octagon"))
        assertNull(PointStatus.fromOsmandBackground(null))
        assertNull(PointStatus.fromOsmandBackground("star"))
    }

    @Test
    fun oldSeenReadsAsVerified() {
        val p = osmand.model.store.DataStore.json.decodeFromString(Point.serializer(), """{"id":"1","lat":0,"lon":0,"name":"A","status":"SEEN"}""")
        assertEquals(PointStatus.VERIFIED, p.status)
    }
}
