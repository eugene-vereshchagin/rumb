package osmand.model

import osmand.model.store.GitHubCheck
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class GitHubCheckTest {
    @Test fun tokenAndAddress() {
        assertNull(GitHubCheck.tokenProblem("ghp_" + "a".repeat(36)))
        assertNull(GitHubCheck.tokenProblem("  github_pat_" + "B_1".repeat(20) + " "))
        assertNotNull(GitHubCheck.tokenProblem("мой пароль"))
        assertNotNull(GitHubCheck.tokenProblem("ghp_abc def"))
        assertNotNull(GitHubCheck.tokenProblem(""))
        assertEquals("me" to "rumb-data", GitHubCheck.ownerRepo("https://github.com/me/rumb-data.git"))
        assertEquals("me" to "rumb.data", GitHubCheck.ownerRepo("https://github.com/me/rumb.data/"))
        assertNull(GitHubCheck.ownerRepo("https://gitlab.com/me/x"))
    }
}
