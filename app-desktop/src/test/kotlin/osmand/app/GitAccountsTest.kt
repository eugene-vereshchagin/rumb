package osmand.app

import osmand.app.sync.GitAccounts
import osmand.model.store.GitAuth
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GitAccountsTest {
    @Test
    fun storeAndFind() {
        val dir = Files.createTempDirectory("acc").toFile()
        val f = File(dir, "git-accounts.properties")
        GitAccounts(f).put("github.com", GitAuth("me", "tok"))
        // права только владельцу
        assertEquals(setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE), Files.getPosixFilePermissions(f.toPath()))
        val a = GitAccounts(f)
        assertEquals(GitAuth("me", "tok"), a.forUrl("https://github.com/me/rumb-data.git"))
        assertNull(a.forUrl("https://gitea.example.org/me/x.git"))
        assertNull(a.forUrl("/local/path"))
        a.put("github.com", null)
        assertNull(GitAccounts(f).get("github.com"))
        dir.deleteRecursively()
    }
}
