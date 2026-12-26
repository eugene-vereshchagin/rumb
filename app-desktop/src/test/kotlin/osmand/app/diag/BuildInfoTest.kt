package osmand.app.diag

import java.io.File
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BuildInfoTest {
    @Test
    fun versionComesFromTheVersionFile() {
        val b = BuildInfo.current
        // на GitHub к версии в работе добавлен коммит
        assertEquals(File("../VERSION").readText().trim(), b.version.substringBefore('+'))
        assertNotNull(b.core); assertNotNull(b.osmand)
        assertTrue(Diagnostics.system().startsWith("Rumb ${b.version}"))
    }

    @Test
    fun coreIsForThisSystemAndNothingIsInvented() {
        val p = Properties().apply { setProperty("CORE_WINDOWS_ASSET", "osmand-core-windows-x64-1.zip"); setProperty("CORE_MACOS_ARM64_ASSET", "osmand-core-macos-arm64-2.zip"); setProperty("commit", "") }
        assertEquals("windows-x64-1", BuildInfo(p, "Windows 11", "amd64").core)
        assertEquals("macos-arm64-2", BuildInfo(p, "Mac OS X", "aarch64").core)
        val b = BuildInfo(p, "Linux", "amd64")
        assertNull(b.core); assertNull(b.commit); assertNull(b.date)
        assertEquals("dev", b.version)
    }
}
