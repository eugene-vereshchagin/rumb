package osmand.app.ui

import osmand.model.Track
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrackFoldersTest {
    private fun t(folder: String) = Track(id = folder, name = folder, folder = folder, sha256 = "x", sizeBytes = 1)

    /** «Импорт» стоит и пустым — в обычном списке; в фильтре и «Игноре» — только то, что есть. */
    @Test fun importFolderIsAlwaysThere() {
        val own = listOf(t("Покатушки"), t("Адреса"))
        val all = trackFolders(own, standing = true)
        assertEquals(listOf("Адреса", "Импорт", "Покатушки"), all.keys.toList()); assertTrue(all.getValue("Импорт").isEmpty())
        assertEquals(listOf("Адреса", "Покатушки"), trackFolders(own, standing = false).keys.toList())
        assertEquals(listOf("Импорт/Друг"), trackFolders(listOf(t("Импорт/Друг")), standing = true).keys.toList())
    }
}
