package osmand.app.diag

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScrubTest {
    @Test fun removesPersonal() {
        val home = System.getProperty("user.home")
        val s = Scrub.text("$home/.local/share/rumb/store token=ghp_abcdefghijklmnopqrstuvwxyz0123 https://bob:secret@github.com/x.git " +
            "mail me@example.org cam=Camera(lat=55.751244, lon=37.618423) render=12.3 мс id 0.5")
        assertFalse(home in s, s); assertFalse("ghp_" in s, s); assertFalse("secret" in s, s); assertFalse("me@example.org" in s, s)
        assertFalse("55.751244" in s, s); assertTrue("55.*" in s && "37.*" in s, s)
        assertTrue("render=12.3" in s && "0.5" in s, s)
        assertTrue(s.startsWith("~/.local"), s)
    }

    @Test fun hsErrWithoutEnvironment() {
        val r = Scrub.hsErr("A\nEnvironment Variables:\nGH_TOKEN=x\nPATH=/bin\n\nB\n")
        assertFalse("GH_TOKEN" in r); assertTrue("A" in r && "B" in r)
        assertEquals(1, Regex("убрано").findAll(r).count())
    }
}
