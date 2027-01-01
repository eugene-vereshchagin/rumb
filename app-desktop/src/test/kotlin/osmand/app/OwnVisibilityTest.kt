package osmand.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Слой («Мои треки») и «глаз» у трека: отмеченное должно появиться на карте. */
class OwnVisibilityTest {
    private val base = AppSettings(mapsDir = File("/tmp/claude-maps"), showTracks = false, showPoints = false, visibleTracks = setOf("a"), hiddenGroups = setOf("x", "y"))

    @Test
    fun markingTrackTurnsLayerOn() {
        val s = base.withTracksShown(listOf("b", "c"))
        assertTrue(s.showTracks); assertEquals(setOf("a", "b", "c"), s.visibleTracks); assertEquals(false, s.showPoints)
        assertTrue(base.withTracksShown("a").showTracks)
    }

    @Test
    fun showingFolderTurnsPointsOn() {
        val s = base.withFoldersShown(listOf("x"))
        assertTrue(s.showPoints); assertEquals(setOf("y"), s.hiddenGroups); assertEquals(false, s.showTracks)
    }
}
