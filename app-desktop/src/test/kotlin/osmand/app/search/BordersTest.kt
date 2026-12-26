package osmand.app.search

import osmand.app.AppSettings
import osmand.bridge.search.BorderKind
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BordersTest {
    private val tile = 1 shl 21 // плитка масштаба 10
    private val mid = 1 shl 30

    @Test
    fun smallMoveKeepsTheBox() {
        fun box(d: Int) = borderBox(mid + 100 + d, mid + 100, mid + 5 * tile + d, mid + 3 * tile, mid + 2 * tile + d, mid + tile, 10)
        assertEquals(box(0), box(tile / 2))
        val (l, t, r, b) = box(0)
        assertTrue(l <= mid && t <= mid && r >= mid + 5 * tile && b >= mid + 3 * tile, "видимое — внутри")
    }

    @Test
    fun horizonIsCutAndEdgesHold() {
        val (l, _, r, _) = borderBox(0, 0, Int.MAX_VALUE, Int.MAX_VALUE, mid, mid, 10)
        assertTrue(r - l <= (2 * BorderService.RADIUS + 8) * tile && r > mid && l < mid)
        // мир целиком и область через 180-й меридиан
        assertEquals(listOf(0, 0, Int.MAX_VALUE, Int.MAX_VALUE), borderBox(0, 0, Int.MAX_VALUE, Int.MAX_VALUE, mid, mid, 2))
        assertEquals(Int.MAX_VALUE, borderBox(Int.MAX_VALUE - tile, mid, tile, mid + tile, Int.MAX_VALUE - 5, mid, 10)[2])
    }

    @Test
    fun widerWhenTilted() {
        assertEquals(1f, osmand.app.ui.tiltWidth(90f)); assertEquals(1f, osmand.app.ui.tiltWidth(85f))
        assertTrue(osmand.app.ui.tiltWidth(25f) in 1.5f..2f)
    }

    @Test
    fun kindsSurviveRestart() {
        val f = File.createTempFile("borders", ".properties")
        try {
            AppSettings(File("maps"), borders = true, borderKinds = setOf(BorderKind.REGION)).save(f)
            assertEquals(true to setOf(BorderKind.REGION), AppSettings.load(f).let { it.borders to it.borderKinds })
        } finally { f.delete() }
    }
}
