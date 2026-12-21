package osmand.model

import osmand.model.settings.SettingsFolder
import osmand.model.store.DataStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsFolderTest {
    @Test fun secretKeys() {
        for (k in listOf("user_password", "user_access_token", "user_access_token_secret", "backup_user_email", "backup_device_id",
            "billing_user_token", "user_name", "user_android_id", "user_osm_bug_name", "mapillary_filter_username", "osmOauthToken"))
            assertTrue(SettingsFolder.isSecretKey(k), k)
        for (k in listOf("gpx_pass_whole_route", "keep_passed_markers_on_map", "map_preferred_locale", "show_compass_ruler",
            "custom_app_modes_keys", "key_show_widget", "app_mode", "default_speed"))
            assertFalse(SettingsFolder.isSecretKey(k), k)
    }

    private fun osf(vararg files: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { b ->
        ZipOutputStream(b).use { z -> files.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    @Test fun roundTripWithoutSecrets() {
        val src = osf(
            "items.json" to """{"version":1,"items":[{"type":"GLOBAL","file":"general_settings.json"}]}""",
            "general_settings.json" to """{"zoom":"5","user_password":"p@ss","user_name":"me","nested":{"backup_access_token":"t","a":1}}""",
            "rendering/my.render.xml" to "<renderingStyle/>",
        )
        val files = SettingsFolder.fromOsf(src.inputStream())
        val g = files.getValue("general_settings.json").toString(Charsets.UTF_8)
        assertFalse("p@ss" in g || "user_name" in g || "backup_access_token" in g, g)
        assertTrue("\"zoom\": \"5\"" in g && "\"a\": 1" in g, g)
        assertEquals("<renderingStyle/>", files.getValue("rendering/my.render.xml").toString(Charsets.UTF_8))
        // обратно — zip с теми же именами, items.json первым
        val names = ZipInputStream(SettingsFolder.toOsf(files).inputStream()).use { z -> generateSequence { z.nextEntry?.name }.toList() }
        assertEquals("items.json", names.first())
        assertEquals(files.keys, names.toSet())
        assertEquals("redmi-note-12", SettingsFolder.deviceSlug("Redmi Note 12"))
        assertEquals("магнитола-teyes", SettingsFolder.deviceSlug("Магнитола TEYES"))
    }

    @Test fun storeFolderReplacesAndRemoves() {
        val dir = Files.createTempDirectory("settings").toFile()
        try {
            DataStore.open(dir).use { s ->
                s.change("настройки 1") { putSettings("phone", mapOf("items.json" to "1".toByteArray(), "a/b.json" to "x".toByteArray())) }
                assertEquals(listOf("phone"), s.settingsDevices())
                assertEquals(null, s.change("то же") { putSettings("phone", mapOf("items.json" to "1".toByteArray(), "a/b.json" to "x".toByteArray())) })
                s.change("настройки 2") { putSettings("phone", mapOf("items.json" to "2".toByteArray())) }
                assertEquals(setOf("items.json"), s.settingsFiles("phone").keys)
                assertFalse(File(dir, "settings/phone/a").exists())
            }
        } finally { dir.deleteRecursively() }
    }
}
