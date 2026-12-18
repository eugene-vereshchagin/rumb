package osmand.app

import com.sun.net.httpserver.HttpServer
import osmand.app.sync.BadToken
import osmand.app.sync.GitHub
import osmand.model.store.StoreSync
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitHubCheckTest {
    private val good = "ghp_" + "a".repeat(36)

    @Test
    fun tokenFormat() {
        assertNotNull(GitHub.tokenProblem(""))
        assertNotNull(GitHub.tokenProblem("hunter2"))
        assertNotNull(GitHub.tokenProblem("ghp_abc def"))
        assertNotNull(GitHub.tokenProblem("ghp_short"))
        assertNull(GitHub.tokenProblem(" $good\n"))
        assertNull(GitHub.tokenProblem("github_pat_" + "A1_".repeat(25)))
    }

    @Test
    fun remoteAddresses() {
        assertEquals("https://github.com/me/rumb-data.git", StoreSync.normalizeRemote("me/rumb-data").getOrThrow())
        assertEquals("https://github.com/me/rumb-data.git", StoreSync.normalizeRemote("https://github.com/me/rumb-data/").getOrThrow())
        assertEquals("https://github.com/me/rumb-data.git", StoreSync.normalizeRemote("github.com/me/rumb-data.git").getOrThrow())
        assertEquals("https://git.example.org/a/b.git", StoreSync.normalizeRemote("https://git.example.org/a/b.git").getOrThrow())
        for (bad in listOf("", "git@github.com:me/x.git", "http://github.com/me/x", "https://github.com/me", "что-то", "https://github.com/a/b/c", "/no/such/dir"))
            assertTrue(StoreSync.normalizeRemote(bad).isFailure, bad)
    }

    @Test
    fun serverChecks() {
        val srv = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        fun reply(ex: com.sun.net.httpserver.HttpExchange, code: Int, body: String, scopes: String? = null) {
            scopes?.let { ex.responseHeaders.add("X-OAuth-Scopes", it) }
            val b = body.toByteArray(); ex.sendResponseHeaders(code, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        val badTok = "ghp_" + "b".repeat(36); val noRepo = "ghp_" + "c".repeat(36)
        srv.createContext("/user") { ex ->
            when (ex.requestHeaders.getFirst("Authorization")) {
                "Bearer $good" -> reply(ex, 200, """{"login":"me"}""", "repo, gist")
                "Bearer $noRepo" -> reply(ex, 200, """{"login":"me"}""", "gist")
                else -> reply(ex, 401, """{"message":"Bad credentials"}""")
            }
        }
        srv.createContext("/repos/me/") { ex ->
            when (ex.requestURI.path) {
                "/repos/me/priv" -> reply(ex, 200, """{"private":true,"clone_url":"https://github.com/me/priv.git","permissions":{"push":true}}""")
                "/repos/me/pub" -> reply(ex, 200, """{"private":false,"clone_url":"https://github.com/me/pub.git","permissions":{"push":true}}""")
                "/repos/me/ro" -> reply(ex, 200, """{"private":true,"clone_url":"https://github.com/me/ro.git","permissions":{"push":false}}""")
                else -> reply(ex, 404, """{"message":"Not Found"}""")
            }
        }
        srv.start()
        try {
            val gh = GitHub("", "http://127.0.0.1:${srv.address.port}")
            assertEquals("me", gh.login(good))
            assertFailsWith<BadToken> { gh.login(badTok) }
            assertTrue(assertFailsWith<IllegalStateException> { gh.login(noRepo) }.message!!.contains("repo"))
            assertFailsWith<IllegalStateException> { gh.login("password123") }
            assertEquals("https://github.com/me/priv.git", gh.checkDataRepo(good, "https://github.com/me/priv.git"))
            assertTrue(assertFailsWith<IllegalStateException> { gh.checkDataRepo(good, "https://github.com/me/pub.git") }.message!!.contains("публичный"))
            assertFailsWith<IllegalStateException> { gh.checkDataRepo(good, "https://github.com/me/ro.git") }
            assertTrue(assertFailsWith<IllegalStateException> { gh.checkDataRepo(good, "https://github.com/me/none.git") }.message!!.contains("не найден"))
        } finally { srv.stop(0) }
    }
}
